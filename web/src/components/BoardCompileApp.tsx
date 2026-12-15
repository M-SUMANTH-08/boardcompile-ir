"use client";

import {
  useCallback,
  useEffect,
  useMemo,
  useState,
  useSyncExternalStore,
} from "react";
import { Activity, Camera, Cpu, GitCompare } from "lucide-react";
import {
  useBoardCapture,
  type CapturedBoardPhoto,
} from "@/hooks/useBoardCapture";
import {
  compileToMermaid,
  compileToPython,
  extractDiagnosticNodeSets,
} from "@/lib/compiler/codegen";
import { computeBoardDiff } from "@/lib/compiler/diff";
import {
  getServerExamVaultSnapshot,
  loadExamVault,
  removeFromExamVault,
  saveToExamVault,
  subscribeExamVault,
  type ReminderDaysBefore,
} from "@/lib/compiler/examVault";
import {
  lintGraph,
  reconcileDiagnosticsOnClientEdit,
} from "@/lib/compiler/linter";
import {
  GraphIRSchema,
  type ExamPrepSpec,
  type GraphIR,
} from "@/lib/compiler/schema";
import {
  buildInitialControlValues,
  evaluateWhatIfSimulation,
  type ControlValueMap,
} from "@/lib/compiler/simulator";
import {
  verifySqlDdl,
  type SqliteVerificationResult,
} from "@/lib/compiler/sqliteRunner";
import {
  advanceStepRun,
  createInitialStepRun,
  type StepBranchChoice,
  type StepRunState,
} from "@/lib/compiler/stepRunner";
import { resizeImageForCompile } from "@/lib/vision/autoCropBoard";
import {
  DEFAULT_BOARD_CORNERS,
  deskewAndEnhanceBoard,
  type BoardCorners,
} from "@/lib/vision/boardCleanup";
import { BoardDiffTab } from "./BoardDiffTab";
import { CaptureTab } from "./CaptureTab";
import { CompileTab } from "./CompileTab";
import { ExamVaultModal } from "./ExamVaultModal";
import { OriginIsland, type IslandTone } from "./OriginIsland";
import { SiliconTab, type TelemetryMetrics } from "./SiliconTab";

type ActiveTab = "capture" | "compile" | "diff" | "silicon";
type PipelineStage = "idle" | "deskewing" | "compiling";

const SCAN_PHASE_LABELS = [
  "Preparing photo...",
  "Extracting GraphIR...",
  "Linting logic...",
  "Building sandbox...",
] as const;

const CLIENT_COMPILE_TIMEOUT_MS = 35_000;

type CompileApiResult =
  | { ok: true; ir: GraphIR }
  | { ok: false; error: string };

async function postCompileWithTimeout(
  payload: Record<string, unknown>,
  timeoutMs = CLIENT_COMPILE_TIMEOUT_MS,
): Promise<CompileApiResult> {
  const controller = new AbortController();
  const timer = window.setTimeout(() => controller.abort(), timeoutMs);
  try {
    const response = await fetch("/api/compile", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(payload),
      signal: controller.signal,
    });

    const rawText = await response.text();
    let rawJson: unknown = null;
    try {
      rawJson = rawText ? (JSON.parse(rawText) as unknown) : null;
    } catch {
      return {
        ok: false,
        error: `Server returned invalid non-JSON response (HTTP ${response.status}).`,
      };
    }

    if (!response.ok) {
      const apiErr =
        rawJson &&
        typeof rawJson === "object" &&
        "error" in rawJson &&
        typeof (rawJson as { error?: unknown }).error === "string"
          ? (rawJson as { error: string }).error.trim()
          : "";
      return {
        ok: false,
        error: apiErr || `Compilation failed with HTTP ${response.status}.`,
      };
    }

    const parsed = GraphIRSchema.safeParse(rawJson);
    if (!parsed.success) {
      const detail = parsed.error.issues
        .map((issue) => `${issue.path.join(".") || "root"}: ${issue.message}`)
        .join("; ");
      return {
        ok: false,
        error: `Compiled IR validation failed: ${detail}`,
      };
    }
    return { ok: true, ir: parsed.data };
  } catch (error: unknown) {
    if (error instanceof DOMException && error.name === "AbortError") {
      return {
        ok: false,
        error: "Compilation timed out after 35s. Tap Retry Compile to try again.",
      };
    }
    const message =
      error instanceof Error && error.message.trim()
        ? error.message
        : "Network request failed while contacting /api/compile.";
    return { ok: false, error: message };
  } finally {
    window.clearTimeout(timer);
  }
}

export function BoardCompileApp() {
  const capture = useBoardCapture();

  const examVaultEntries = useSyncExternalStore(
    subscribeExamVault,
    loadExamVault,
    getServerExamVaultSnapshot,
  );

  const [activeTab, setActiveTab] = useState<ActiveTab>("capture");
  const [examVaultOpen, setExamVaultOpen] = useState(false);

  const [corners, setCorners] = useState<BoardCorners>(DEFAULT_BOARD_CORNERS);
  const [compiledCorners, setCompiledCorners] = useState<BoardCorners | null>(
    null,
  );
  const [compiledWithDeskew, setCompiledWithDeskew] = useState(false);
  const [autoCropEnabled, setAutoCropEnabled] = useState(false);
  const [compiledWithAutoCrop, setCompiledWithAutoCrop] = useState(true);
  const [scanPhaseIdx, setScanPhaseIdx] = useState(0);

  const [pipelineStage, setPipelineStage] = useState<PipelineStage>("idle");
  const [compileError, setCompileError] = useState<string | null>(null);
  const [compareAsRevision, setCompareAsRevision] = useState(false);

  const [v1Ir, setV1Ir] = useState<GraphIR | null>(null);
  const [v2Ir, setV2Ir] = useState<GraphIR | null>(null);
  const [currentIr, setCurrentIr] = useState<GraphIR | null>(null);
  const [selectedNodeId, setSelectedNodeId] = useState<string | null>(null);
  const [controlValues, setControlValues] = useState<ControlValueMap>({});

  const [cleanedBoardUrl, setCleanedBoardUrl] = useState<string | null>(null);
  const [sqliteResult, setSqliteResult] =
    useState<SqliteVerificationResult | null>(null);
  const [isVerifyingSql, setIsVerifyingSql] = useState(false);

  const [telemetry, setTelemetry] = useState<TelemetryMetrics>({
    deskewMs: null,
    irExtractMs: null,
    typedIrMs: null,
    linterCodegenMs: null,
    sqliteVerifyMs: null,
    runtimeMs: null,
    lastModeLabel: "Idle",
  });

  const [stepRun, setStepRun] = useState<StepRunState | null>(null);
  const [isAutoStepping, setIsAutoStepping] = useState(false);

  const diagnosticNodeSets = useMemo(
    () =>
      currentIr
        ? extractDiagnosticNodeSets(currentIr.diagnostics)
        : { errorNodeIds: [], warningNodeIds: [] },
    [currentIr],
  );

  const sandboxEval = useMemo(() => {
    if (!currentIr) {
      return null;
    }
    return evaluateWhatIfSimulation(currentIr, controlValues);
  }, [controlValues, currentIr]);

  const mermaidCode = useMemo(() => {
    if (!currentIr) {
      return "";
    }
    return compileToMermaid(currentIr, {
      activeNodeId: stepRun?.currentNodeId ?? null,
      visitedNodeIds: stepRun?.visitedNodeIds ?? [],
      bugNodeIds: diagnosticNodeSets.errorNodeIds,
      warnNodeIds: diagnosticNodeSets.warningNodeIds,
      stalledNodeIds: sandboxEval?.stalledNodeIds ?? [],
      bottleneckNodeIds: sandboxEval?.bottleneckNodeIds ?? [],
      selectedNodeId,
    });
  }, [
    currentIr,
    diagnosticNodeSets.errorNodeIds,
    diagnosticNodeSets.warningNodeIds,
    sandboxEval?.bottleneckNodeIds,
    sandboxEval?.stalledNodeIds,
    selectedNodeId,
    stepRun?.currentNodeId,
    stepRun?.visitedNodeIds,
  ]);

  const pythonCode = useMemo(
    () => (currentIr ? compileToPython(currentIr) : ""),
    [currentIr],
  );

  const boardDiff = useMemo(() => {
    if (!v1Ir || !v2Ir) {
      return null;
    }
    return computeBoardDiff(v1Ir, v2Ir);
  }, [v1Ir, v2Ir]);

  const effectiveAutoStepping =
    isAutoStepping && stepRun?.status === "running";

  useEffect(() => {
    if (pipelineStage !== "compiling") {
      return;
    }
    const timer = window.setInterval(() => {
      setScanPhaseIdx((prev) => (prev + 1) % SCAN_PHASE_LABELS.length);
    }, 650);
    return () => {
      window.clearInterval(timer);
    };
  }, [pipelineStage]);

  useEffect(() => {
    if (!effectiveAutoStepping || !currentIr) {
      return;
    }
    const timer = window.setInterval(() => {
      setStepRun((prev) => (prev ? advanceStepRun(currentIr, prev) : null));
    }, 700);
    return () => {
      window.clearInterval(timer);
    };
  }, [currentIr, effectiveAutoStepping]);

  const runSqlVerification = useCallback(
    async (sqlDdl: string, sampleQuerySql?: string) => {
      if (!sqlDdl.trim()) {
        setSqliteResult(null);
        return;
      }
      setIsVerifyingSql(true);
      try {
        const result = await verifySqlDdl(sqlDdl, sampleQuerySql);
        setSqliteResult(result);
        setTelemetry((prev) => ({
          ...prev,
          sqliteVerifyMs: result.executionMs,
          runtimeMs: result.executionMs,
        }));
      } finally {
        setIsVerifyingSql(false);
      }
    },
    [],
  );

  const applyCompiledIr = useCallback(
    async (params: {
      nextIr: GraphIR;
      deskewMs: number | null;
      irExtractMs: number;
      typedIrMs: number;
      isRevisionEdit: boolean;
      usedDeskew: boolean;
      usedAutoCrop: boolean;
      usedCorners: BoardCorners | null;
      modeLabelOverride?: string;
    }) => {
      const {
        nextIr,
        deskewMs,
        irExtractMs,
        typedIrMs,
        isRevisionEdit,
        usedDeskew,
        usedAutoCrop,
        usedCorners,
        modeLabelOverride,
      } = params;

      const stageStart = performance.now();
      lintGraph(nextIr);
      compileToMermaid(nextIr);
      compileToPython(nextIr);
      const initialControls = buildInitialControlValues(nextIr.simulation);
      const initialSandbox = evaluateWhatIfSimulation(nextIr, initialControls);
      const linterCodegenMs = Math.max(
        0.1,
        Number((performance.now() - stageStart).toFixed(2)),
      );

      setCurrentIr(nextIr);
      setSelectedNodeId(null);
      setControlValues(initialControls);

      if (isRevisionEdit && v1Ir) {
        if (v2Ir && nextIr.version > v2Ir.version) {
          setV1Ir(v2Ir);
        }
        setV2Ir(nextIr);
      } else {
        setV1Ir(nextIr);
        setV2Ir(null);
      }

      if (usedDeskew && usedCorners) {
        setCompiledWithDeskew(true);
        setCompiledCorners(usedCorners);
        setCompiledWithAutoCrop(false);
      } else if (!isRevisionEdit) {
        setCompiledWithDeskew(false);
        setCompiledCorners(null);
        setCompiledWithAutoCrop(usedAutoCrop);
      }

      setIsAutoStepping(false);
      setStepRun(
        nextIr.nodes.length > 0
          ? createInitialStepRun(nextIr, stepRun?.branchChoice ?? "true")
          : null,
      );

      const engineLabel =
        modeLabelOverride ??
        (nextIr.compilerMeta?.engine
          ? `${nextIr.compilerMeta.engine} · ${nextIr.domain}`
          : `Gemini 3.5 Flash Lite · ${nextIr.domain}`);

      setTelemetry((prev) => ({
        deskewMs: deskewMs ?? (isRevisionEdit ? prev.deskewMs : null),
        irExtractMs,
        typedIrMs,
        linterCodegenMs,
        sqliteVerifyMs: nextIr.sqlDdl.trim() ? prev.sqliteVerifyMs : null,
        runtimeMs: initialSandbox.evaluationMs,
        lastModeLabel: engineLabel,
      }));

      await runSqlVerification(
        nextIr.sqlDdl,
        nextIr.simulation?.sampleQuerySql,
      );
    },
    [runSqlVerification, stepRun?.branchChoice, v1Ir, v2Ir],
  );

  const compileFromPhoto = useCallback(
    async (params: {
      photo: CapturedBoardPhoto;
      useDeskew: boolean;
      activeCorners: BoardCorners;
      asRevision: boolean;
      useAutoCrop?: boolean;
    }) => {
      const { photo, useDeskew, activeCorners, asRevision } = params;
      const effectiveAutoCrop =
        !useDeskew && (params.useAutoCrop ?? autoCropEnabled);
      const usedCroppedPreview = effectiveAutoCrop && photo.trimmedPercent > 0;
      setCompileError(null);

      let payloadDataUrl = usedCroppedPreview
        ? photo.croppedImageUrl
        : photo.originalImageUrl;
      let preprocessMs: number | null = usedCroppedPreview
        ? photo.autoCropMs
        : null;

      try {
        if (useDeskew) {
          setPipelineStage("deskewing");
          const cleanup = await deskewAndEnhanceBoard(
            photo.originalImageUrl,
            activeCorners,
          );
          payloadDataUrl = cleanup.cleanedDataUrl;
          preprocessMs = cleanup.deskewMs;
          setCleanedBoardUrl(cleanup.cleanedDataUrl);
        } else {
          setCleanedBoardUrl(null);
        }

        setScanPhaseIdx(0);
        setPipelineStage("compiling");

        if (!usedCroppedPreview) {
          payloadDataUrl = await resizeImageForCompile(payloadDataUrl);
        }

        const irStart = performance.now();
        const previousForCall =
          asRevision && currentIr ? currentIr : undefined;

        const apiResult = await postCompileWithTimeout({
          imageBase64: payloadDataUrl,
          mimeType: "image/jpeg",
          spokenOverride: capture.transcript.trim() || undefined,
          previousIr: previousForCall,
        });

        if (!apiResult.ok) {
          throw new Error(apiResult.error);
        }

        const irExtractMs = Math.max(
          1,
          Math.round(performance.now() - irStart),
        );
        await applyCompiledIr({
          nextIr: apiResult.ir,
          deskewMs: preprocessMs,
          irExtractMs,
          typedIrMs: 0.4,
          isRevisionEdit: Boolean(previousForCall),
          usedDeskew: useDeskew,
          usedAutoCrop: effectiveAutoCrop,
          usedCorners: useDeskew ? activeCorners : null,
        });

        setCompileError(null);
        setCompareAsRevision(false);
        setActiveTab("compile");
      } catch (error: unknown) {
        const message =
          error instanceof Error
            ? error.message
            : "Board compilation failed unexpectedly.";
        setCompileError(message);
        setTelemetry((prev) => ({
          ...prev,
          lastModeLabel: "Error",
        }));
      } finally {
        setPipelineStage("idle");
      }
    },
    [applyCompiledIr, autoCropEnabled, capture.transcript, currentIr],
  );

  const handleUploadAndCompile = useCallback(
    async (file: File) => {
      setCompileError(null);
      setScanPhaseIdx(0);
      setPipelineStage("compiling");
      try {
        const photo = await capture.uploadImageFile(file);
        await compileFromPhoto({
          photo,
          useDeskew: false,
          useAutoCrop: autoCropEnabled,
          activeCorners: corners,
          asRevision: compareAsRevision,
        });
      } catch (error: unknown) {
        const message =
          error instanceof Error
            ? error.message
            : "Failed to process uploaded photo.";
        setCompileError(message);
      } finally {
        setPipelineStage("idle");
      }
    },
    [autoCropEnabled, capture, compareAsRevision, compileFromPhoto, corners],
  );

  const handleSnapAndCompile = useCallback(async () => {
    setCompileError(null);
    setScanPhaseIdx(0);
    setPipelineStage("compiling");
    try {
      const photo = await capture.capturePhoto();
      if (!photo) {
        return;
      }
      capture.stopCamera();
      await compileFromPhoto({
        photo,
        useDeskew: false,
        useAutoCrop: autoCropEnabled,
        activeCorners: corners,
        asRevision: compareAsRevision,
      });
    } catch (error: unknown) {
      const message =
        error instanceof Error
          ? error.message
          : "Camera capture failed unexpectedly.";
      setCompileError(message);
    } finally {
      setPipelineStage("idle");
    }
  }, [autoCropEnabled, capture, compareAsRevision, compileFromPhoto, corners]);

  const handleDeskewAndRecompile = useCallback(async () => {
    if (!capture.capturedPhoto) {
      return;
    }
    await compileFromPhoto({
      photo: capture.capturedPhoto,
      useDeskew: true,
      useAutoCrop: false,
      activeCorners: corners,
      asRevision: false,
    });
  }, [capture.capturedPhoto, compileFromPhoto, corners]);

  const handleRetryCompile = useCallback(async () => {
    if (!capture.capturedPhoto) {
      return;
    }
    await compileFromPhoto({
      photo: capture.capturedPhoto,
      useDeskew: compiledWithDeskew,
      useAutoCrop: !compiledWithDeskew && autoCropEnabled,
      activeCorners: corners,
      asRevision: compareAsRevision,
    });
  }, [
    autoCropEnabled,
    capture.capturedPhoto,
    compareAsRevision,
    compileFromPhoto,
    compiledWithDeskew,
    corners,
  ]);

  const handleApplyEdit = useCallback(
    async (overrideText: string) => {
      if (!currentIr) {
        return;
      }
      const trimmed = overrideText.trim();
      if (!trimmed) {
        return;
      }

      setCompileError(null);
      setScanPhaseIdx(0);
      setPipelineStage("compiling");
      const irStart = performance.now();

      try {
        const apiResult = await postCompileWithTimeout({
          previousIr: currentIr,
          spokenOverride: trimmed,
        });
        if (!apiResult.ok) {
          throw new Error(apiResult.error);
        }

        const irExtractMs = Math.max(
          1,
          Math.round(performance.now() - irStart),
        );
        await applyCompiledIr({
          nextIr: apiResult.ir,
          deskewMs: null,
          irExtractMs,
          typedIrMs: 0.4,
          isRevisionEdit: true,
          usedDeskew: compiledWithDeskew,
          usedAutoCrop: compiledWithAutoCrop,
          usedCorners: compiledCorners,
        });

        capture.setTranscript("");
      } catch (error: unknown) {
        const message =
          error instanceof Error
            ? error.message
            : "Live revision edit failed unexpectedly.";
        setCompileError(message);
        setTelemetry((prev) => ({
          ...prev,
          lastModeLabel: "Error",
        }));
      } finally {
        setPipelineStage("idle");
      }
    },
    [
      applyCompiledIr,
      capture,
      compiledCorners,
      compiledWithAutoCrop,
      compiledWithDeskew,
      currentIr,
    ],
  );

  const handleRenameNode = useCallback(
    (nodeId: string, newLabel: string) => {
      if (!currentIr) {
        return;
      }
      const t0 = performance.now();
      const draftIr: GraphIR = {
        ...currentIr,
        nodes: currentIr.nodes.map((node) =>
          node.id === nodeId ? { ...node, label: newLabel } : node,
        ),
      };
      const reconciledDiagnostics = reconcileDiagnosticsOnClientEdit(draftIr);
      const { errorNodeIds, warningNodeIds } = extractDiagnosticNodeSets(
        reconciledDiagnostics,
      );
      const updatedIr: GraphIR = {
        ...draftIr,
        diagnostics: reconciledDiagnostics,
        mermaid: compileToMermaid(
          { ...draftIr, diagnostics: reconciledDiagnostics },
          {
            direction: "TD",
            bugNodeIds: errorNodeIds,
            warnNodeIds: warningNodeIds,
          },
        ),
      };
      compileToPython(updatedIr);
      const linterCodegenMs = Math.max(
        0.1,
        Number((performance.now() - t0).toFixed(2)),
      );

      setCurrentIr(updatedIr);
      if (v2Ir && updatedIr.version === v2Ir.version) {
        setV2Ir(updatedIr);
      } else if (v1Ir && updatedIr.version === v1Ir.version) {
        setV1Ir(updatedIr);
      }

      setStepRun((prev) =>
        prev
          ? {
              ...prev,
              trace: prev.trace.map((item) =>
                item.nodeId === nodeId
                  ? { ...item, nodeLabel: newLabel }
                  : item,
              ),
            }
          : null,
      );
      setTelemetry((prev) => ({
        ...prev,
        linterCodegenMs,
      }));
    },
    [currentIr, v1Ir, v2Ir],
  );

  const handleUpdateControlValue = useCallback(
    (controlId: string, value: number | boolean) => {
      setControlValues((prev) => ({
        ...prev,
        [controlId]: value,
      }));
    },
    [],
  );

  const handleResetSandbox = useCallback(() => {
    if (!currentIr) {
      return;
    }
    setControlValues(buildInitialControlValues(currentIr.simulation));
  }, [currentIr]);

  const handleSaveToExamVault = useCallback(
    (payload: {
      professorNote: string;
      examDate: string;
      reminderDaysBefore: ReminderDaysBefore;
      examPrep: ExamPrepSpec;
    }) => {
      if (!currentIr) {
        return;
      }
      saveToExamVault({
        title: currentIr.title,
        domain: currentIr.domain,
        version: currentIr.version,
        summary: currentIr.summary,
        professorNote: payload.professorNote,
        examDate: payload.examDate,
        reminderDaysBefore: payload.reminderDaysBefore,
        examPrep: payload.examPrep,
        equations: currentIr.equations,
        takeaways: currentIr.takeaways,
      });
    },
    [currentIr],
  );

  const handleToggleBranchChoice = useCallback((branch: StepBranchChoice) => {
    setStepRun((prev) =>
      prev
        ? {
            ...prev,
            branchChoice: branch,
          }
        : null,
    );
  }, []);

  const handleStepPlayToggle = useCallback(() => {
    if (!currentIr) {
      return;
    }
    if (effectiveAutoStepping) {
      setIsAutoStepping(false);
      return;
    }
    if (!stepRun || stepRun.status !== "running") {
      setStepRun(
        createInitialStepRun(currentIr, stepRun?.branchChoice ?? "true"),
      );
    }
    setIsAutoStepping(true);
  }, [currentIr, effectiveAutoStepping, stepRun]);

  const handleStepNext = useCallback(() => {
    if (!currentIr) {
      return;
    }
    setIsAutoStepping(false);
    setStepRun((prev) => (prev ? advanceStepRun(currentIr, prev) : null));
  }, [currentIr]);

  const handleStepReset = useCallback(() => {
    if (!currentIr) {
      return;
    }
    setIsAutoStepping(false);
    setStepRun(
      createInitialStepRun(currentIr, stepRun?.branchChoice ?? "true"),
    );
  }, [currentIr, stepRun?.branchChoice]);

  const handleClearPhoto = useCallback(() => {
    capture.clearCapturedPhoto();
    setCleanedBoardUrl(null);
    setCompileError(null);
    setCompiledWithDeskew(false);
    setCompiledCorners(null);
    setCorners(DEFAULT_BOARD_CORNERS);
  }, [capture]);

  const errorOrWarningCount = useMemo(() => {
    if (!currentIr) {
      return 0;
    }
    return currentIr.diagnostics.filter(
      (d) => d.severity === "ERROR" || d.severity === "WARNING",
    ).length;
  }, [currentIr]);

  const scanPhaseLabel = SCAN_PHASE_LABELS[scanPhaseIdx];

  const islandState = useMemo((): { label: string; tone: IslandTone } => {
    if (capture.isListening) {
      return { label: "Listening...", tone: "active" };
    }
    if (pipelineStage === "deskewing") {
      return { label: "Flattening board...", tone: "active" };
    }
    if (pipelineStage === "compiling") {
      return { label: scanPhaseLabel, tone: "active" };
    }
    if (compileError) {
      return { label: "Compile Failed", tone: "error" };
    }
    if (activeTab === "capture" && capture.isCameraActive) {
      return {
        label: `Viewfinder · ${capture.zoomLevel}x`,
        tone: "neutral",
      };
    }
    if (currentIr) {
      const isEdgeFallback =
        currentIr.compilerMeta?.engine.includes("Edge Fallback") ?? false;
      if (errorOrWarningCount > 0) {
        return {
          label: isEdgeFallback
            ? `Edge Fallback · ${errorOrWarningCount} Findings`
            : `${errorOrWarningCount} ${errorOrWarningCount === 1 ? "Finding" : "Findings"} · v${currentIr.version}`,
          tone: "error",
        };
      }
      return {
        label: isEdgeFallback
          ? `Edge Fallback · Local Compiler`
          : `Verified Clean · v${currentIr.version}`,
        tone: "verified",
      };
    }
    return {
      label: "Ready — Snap or Upload Any Board",
      tone: "neutral",
    };
  }, [
    activeTab,
    capture.isCameraActive,
    capture.isListening,
    capture.zoomLevel,
    compileError,
    currentIr,
    errorOrWarningCount,
    pipelineStage,
    scanPhaseLabel,
  ]);

  const navItems: Array<{
    id: ActiveTab;
    label: string;
    icon: typeof Camera;
    badge?: string;
  }> = [
    { id: "capture", label: "Capture", icon: Camera },
    {
      id: "compile",
      label: "Results",
      icon: Cpu,
      badge: errorOrWarningCount > 0 ? String(errorOrWarningCount) : undefined,
    },
    { id: "diff", label: "BoardDiff", icon: GitCompare },
    { id: "silicon", label: "Telemetry", icon: Activity },
  ];

  return (
    <div className="min-h-dvh w-full bg-[#F6F7FB] sm:py-4 sm:px-4 flex items-center justify-center">
      <div className="w-full h-dvh sm:w-[412px] sm:h-[min(860px,calc(100dvh-2rem))] bg-[#F6F7FB] sm:rounded-[36px] sm:border sm:border-[#E2E8F0] sm:shadow-[0_24px_60px_-15px_rgba(15,23,42,0.12)] flex flex-col overflow-hidden">
        <OriginIsland
          label={islandState.label}
          tone={islandState.tone}
          examVaultCount={examVaultEntries.length}
          onOpenExamVault={() => setExamVaultOpen(true)}
        />

        <main className="flex-1 overflow-y-auto px-3 pt-3 no-scrollbar">
          {activeTab === "capture" && (
            <CaptureTab
              videoRef={capture.videoRef}
              isCameraSupported={capture.isCameraSupported}
              isCameraActive={capture.isCameraActive}
              isStartingCamera={capture.isStartingCamera}
              cameraError={capture.cameraError}
              zoomLevel={capture.zoomLevel}
              nativeZoomSupported={capture.nativeZoomSupported}
              capturedPhoto={capture.capturedPhoto}
              corners={corners}
              compiledCorners={compiledCorners}
              compiledWithDeskew={compiledWithDeskew}
              compiledWithAutoCrop={compiledWithAutoCrop}
              autoCropEnabled={autoCropEnabled}
              onToggleAutoCrop={() => setAutoCropEnabled((prev) => !prev)}
              isCompiling={pipelineStage !== "idle"}
              scanPhaseLabel={scanPhaseLabel}
              compileError={compileError}
              isSpeechSupported={capture.isSpeechSupported}
              isListening={capture.isListening}
              transcript={capture.transcript}
              interimTranscript={capture.interimTranscript}
              speechError={capture.speechError}
              currentIr={currentIr}
              boardDiff={boardDiff}
              compareAsRevision={compareAsRevision}
              onToggleCompareAsRevision={setCompareAsRevision}
              onStartCamera={capture.startCamera}
              onStopCamera={capture.stopCamera}
              onSetZoomLevel={capture.setZoomLevel}
              onSnapAndCompile={handleSnapAndCompile}
              onUploadAndCompile={handleUploadAndCompile}
              onDeskewAndRecompile={handleDeskewAndRecompile}
              onRetryCompile={handleRetryCompile}
              onClearPhoto={handleClearPhoto}
              onCornersChange={setCorners}
              onTranscriptChange={capture.setTranscript}
              onStartListening={capture.startListening}
              onStopListening={capture.stopListening}
            />
          )}

          {activeTab === "compile" && (
            <CompileTab
              key={currentIr ? `${currentIr.title}-${currentIr.version}` : "empty"}
              ir={currentIr}
              capturedPhoto={capture.capturedPhoto}
              compiledCorners={compiledCorners}
              compiledWithDeskew={compiledWithDeskew}
              compiledWithAutoCrop={compiledWithAutoCrop}
              autoCropEnabled={autoCropEnabled}
              onToggleAutoCrop={() => setAutoCropEnabled((prev) => !prev)}
              cleanedBoardUrl={cleanedBoardUrl}
              telemetry={telemetry}
              mermaidCode={mermaidCode}
              pythonCode={pythonCode}
              stepRun={stepRun}
              isAutoStepping={effectiveAutoStepping}
              sqliteResult={sqliteResult}
              isVerifyingSql={isVerifyingSql}
              isApplyingEdit={pipelineStage === "compiling"}
              editError={compileError}
              isSpeechSupported={capture.isSpeechSupported}
              isListening={capture.isListening}
              onStartListening={capture.startListening}
              onStopListening={capture.stopListening}
              transcript={capture.transcript}
              onTranscriptChange={capture.setTranscript}
              selectedNodeId={selectedNodeId}
              onSelectNode={setSelectedNodeId}
              sandboxEval={sandboxEval}
              onUpdateControlValue={handleUpdateControlValue}
              onResetSandbox={handleResetSandbox}
              onSaveToExamVault={handleSaveToExamVault}
              onApplyEdit={handleApplyEdit}
              onRenameNode={handleRenameNode}
              onToggleBranchChoice={handleToggleBranchChoice}
              onStepPlayToggle={handleStepPlayToggle}
              onStepNext={handleStepNext}
              onStepReset={handleStepReset}
              onVerifySql={(customQuerySql) =>
                currentIr
                  ? runSqlVerification(
                      currentIr.sqlDdl,
                      customQuerySql ?? currentIr.simulation?.sampleQuerySql,
                    )
                  : Promise.resolve()
              }
              onGoToCapture={() => setActiveTab("capture")}
            />
          )}

          {activeTab === "diff" && (
            <BoardDiffTab
              v1Ir={v1Ir}
              v2Ir={v2Ir}
              diff={boardDiff}
              isApplyingEdit={pipelineStage === "compiling"}
              editError={compileError}
              isSpeechSupported={capture.isSpeechSupported}
              isListening={capture.isListening}
              transcript={capture.transcript}
              onStartListening={capture.startListening}
              onStopListening={capture.stopListening}
              onTranscriptChange={capture.setTranscript}
              onApplyEdit={handleApplyEdit}
              onGoToCapture={() => setActiveTab("capture")}
            />
          )}

          {activeTab === "silicon" && <SiliconTab telemetry={telemetry} />}
        </main>

        <nav
          aria-label="Primary navigation"
          className="shrink-0 bg-[#FFFFFF] border-t border-[#E2E8F0] px-2 pt-1.5 pb-[max(0.5rem,env(safe-area-inset-bottom))] grid grid-cols-4 gap-1"
        >
          {navItems.map((item) => {
            const Icon = item.icon;
            const active = activeTab === item.id;
            return (
              <button
                key={item.id}
                type="button"
                onClick={() => {
                  if (item.id !== "capture" && capture.isCameraActive) {
                    capture.stopCamera();
                  }
                  setActiveTab(item.id);
                }}
                aria-current={active ? "page" : undefined}
                className={`relative flex flex-col items-center justify-center gap-0.5 rounded-xl py-1.5 transition-colors cursor-pointer ${
                  active
                    ? "text-[#1B2A4A]"
                    : "text-[#64748B] hover:text-[#0F172A]"
                }`}
              >
                <span
                  className={`relative flex h-7 w-11 items-center justify-center rounded-full transition-colors ${
                    active ? "bg-[#1B2A4A]/10" : "bg-transparent"
                  }`}
                >
                  <Icon className="h-4 w-4" aria-hidden="true" />
                  {item.badge && (
                    <span className="absolute -top-0.5 right-1 inline-flex h-3.5 min-w-3.5 items-center justify-center rounded-full bg-[#DC2626] px-1 text-[9px] font-bold text-white">
                      {item.badge}
                    </span>
                  )}
                </span>
                <span
                  className={`text-[10px] ${
                    active ? "font-semibold" : "font-medium"
                  }`}
                >
                  {item.label}
                </span>
              </button>
            );
          })}
        </nav>

        <ExamVaultModal
          open={examVaultOpen}
          entries={examVaultEntries}
          onClose={() => setExamVaultOpen(false)}
          onRemoveEntry={(id) => removeFromExamVault(id)}
        />
      </div>
    </div>
  );
}
