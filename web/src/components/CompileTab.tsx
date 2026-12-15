"use client";

import { useMemo, useState } from "react";
import {
  Activity,
  AlertCircle,
  AlertTriangle,
  ArrowRight,
  BookmarkCheck,
  CalendarPlus,
  Camera,
  Check,
  CheckCircle2,
  ChevronDown,
  ChevronUp,
  Code2,
  Copy,
  Crop,
  Database,
  Download,
  Eye,
  EyeOff,
  Flag,
  Flame,
  Info,
  Lightbulb,
  Mic,
  Pencil,
  Play,
  RotateCcw,
  Send,
  SkipForward,
  Sliders,
  Square,
  X,
} from "lucide-react";
import type { CapturedBoardPhoto } from "@/hooks/useBoardCapture";
import {
  buildExamReminderIcs,
  getDefaultExamDateIso,
  type ReminderDaysBefore,
} from "@/lib/compiler/examVault";
import {
  DOMAIN_DISPLAY_LABELS,
  type DiagnosticSeverity,
  type ExamPrepSpec,
  type GraphIR,
} from "@/lib/compiler/schema";
import {
  type SandboxNodeStatus,
  type WhatIfEvaluationResult,
} from "@/lib/compiler/simulator";
import type { SqliteVerificationResult } from "@/lib/compiler/sqliteRunner";
import type { StepBranchChoice, StepRunState } from "@/lib/compiler/stepRunner";
import { mapNormalizedBBoxFromCropToFull } from "@/lib/vision/autoCropBoard";
import {
  projectBBoxToRawQuad,
  type BoardCorners,
} from "@/lib/vision/boardCleanup";
import { KatexBlocks } from "./KatexBlocks";
import { MermaidDiagram } from "./MermaidDiagram";
import type { TelemetryMetrics } from "./SiliconTab";

type CodeDrawerTab = "markdown" | "python" | "sql" | "json";

interface CompileTabProps {
  ir: GraphIR | null;
  capturedPhoto: CapturedBoardPhoto | null;
  compiledCorners: BoardCorners | null;
  compiledWithDeskew: boolean;
  compiledWithAutoCrop: boolean;
  autoCropEnabled: boolean;
  onToggleAutoCrop: () => void;
  cleanedBoardUrl: string | null;
  telemetry: TelemetryMetrics;
  mermaidCode: string;
  pythonCode: string;
  stepRun: StepRunState | null;
  isAutoStepping: boolean;
  sqliteResult: SqliteVerificationResult | null;
  isVerifyingSql: boolean;
  isApplyingEdit: boolean;
  editError: string | null;
  isSpeechSupported: boolean;
  isListening: boolean;
  onStartListening: () => void;
  onStopListening: () => void;
  transcript: string;
  onTranscriptChange: (value: string) => void;
  selectedNodeId: string | null;
  onSelectNode: (nodeId: string | null) => void;
  sandboxEval: WhatIfEvaluationResult | null;
  onUpdateControlValue: (controlId: string, value: number | boolean) => void;
  onResetSandbox: () => void;
  onSaveToExamVault: (payload: {
    professorNote: string;
    examDate: string;
    reminderDaysBefore: ReminderDaysBefore;
    examPrep: ExamPrepSpec;
  }) => void;
  onApplyEdit: (overrideText: string) => Promise<void>;
  onRenameNode: (nodeId: string, newLabel: string) => void;
  onToggleBranchChoice: (branch: StepBranchChoice) => void;
  onStepPlayToggle: () => void;
  onStepNext: () => void;
  onStepReset: () => void;
  onVerifySql: (customQuerySql?: string) => Promise<void>;
  onGoToCapture: () => void;
}

function downloadTextFile(
  filename: string,
  content: string,
  mimeType: string,
): void {
  const blob = new Blob([content], { type: mimeType });
  const url = URL.createObjectURL(blob);
  const link = document.createElement("a");
  link.href = url;
  link.download = filename;
  document.body.appendChild(link);
  link.click();
  link.remove();
  URL.revokeObjectURL(url);
}

function severityStyles(severity: DiagnosticSeverity): {
  card: string;
  badge: string;
  text: string;
  Icon: typeof AlertTriangle;
} {
  switch (severity) {
    case "ERROR":
      return {
        card: "border-[#DC2626]/25 bg-[#FEF2F2]",
        badge: "bg-[#DC2626] text-white",
        text: "text-[#991B1B]",
        Icon: AlertCircle,
      };
    case "WARNING":
      return {
        card: "border-[#D97706]/30 bg-[#FFFBEB]",
        badge: "bg-[#D97706] text-white",
        text: "text-[#92400E]",
        Icon: AlertTriangle,
      };
    case "INFO":
    default:
      return {
        card: "border-[#1B2A4A]/20 bg-[#F6F7FB]",
        badge: "bg-[#1B2A4A] text-white",
        text: "text-[#0F172A]",
        Icon: Info,
      };
  }
}

function quadToPointsString(quad: BoardCorners): string {
  return quad.map((pt) => `${pt.x * 100},${pt.y * 100}`).join(" ");
}

function quadBoundsPercent(quad: BoardCorners): {
  left: number;
  top: number;
  width: number;
  height: number;
  centerX: number;
} {
  const xs = quad.map((p) => p.x * 100);
  const ys = quad.map((p) => p.y * 100);
  const minX = Math.max(0, Math.min(...xs));
  const maxX = Math.min(100, Math.max(...xs));
  const minY = Math.max(0, Math.min(...ys));
  const maxY = Math.min(100, Math.max(...ys));
  return {
    left: minX,
    top: minY,
    width: Math.max(4, maxX - minX),
    height: Math.max(4, maxY - minY),
    centerX: (minX + maxX) * 0.5,
  };
}

function statusPillClasses(status: SandboxNodeStatus | undefined): string {
  if (status === "STALLED") {
    return "border-[#DC2626]/40 bg-[#FEE2E2] text-[#991B1B]";
  }
  if (status === "BOTTLENECK") {
    return "border-[#D97706]/40 bg-[#FEF3C7] text-[#92400E]";
  }
  return "border-[#0F766E]/30 bg-[#F0FDFA] text-[#0F766E]";
}

export function CompileTab({
  ir,
  capturedPhoto,
  compiledCorners,
  compiledWithDeskew,
  compiledWithAutoCrop,
  autoCropEnabled,
  onToggleAutoCrop,
  cleanedBoardUrl,
  telemetry,
  mermaidCode,
  pythonCode,
  stepRun,
  isAutoStepping,
  sqliteResult,
  isVerifyingSql,
  isApplyingEdit,
  editError,
  isSpeechSupported,
  isListening,
  onStartListening,
  onStopListening,
  transcript,
  onTranscriptChange,
  selectedNodeId,
  onSelectNode,
  sandboxEval,
  onUpdateControlValue,
  onResetSandbox,
  onSaveToExamVault,
  onApplyEdit,
  onRenameNode,
  onToggleBranchChoice,
  onStepPlayToggle,
  onStepNext,
  onStepReset,
  onVerifySql,
  onGoToCapture,
}: CompileTabProps) {
  const [editingNodeId, setEditingNodeId] = useState<string | null>(null);
  const [draftLabel, setDraftLabel] = useState("");
  const [arOverlayEnabled, setArOverlayEnabled] = useState(true);
  const [examDossierOpen, setExamDossierOpen] = useState(false);
  const [professorNote, setProfessorNote] = useState("");
  const [examDate, setExamDate] = useState(() => getDefaultExamDateIso(7));
  const [reminderDaysBefore, setReminderDaysBefore] =
    useState<ReminderDaysBefore>(3);
  const [savedVaultNotice, setSavedVaultNotice] = useState(false);
  const [devAccordionOpen, setDevAccordionOpen] = useState(false);
  const [drawerTab, setDrawerTab] = useState<CodeDrawerTab>("markdown");
  const [renderedSvg, setRenderedSvg] = useState<string>("");
  const [copiedNotice, setCopiedNotice] = useState(false);
  const [editedQuerySql, setEditedQuerySql] = useState<string | null>(null);

  const showCroppedAr = Boolean(
    !cleanedBoardUrl &&
      !compiledWithDeskew &&
      capturedPhoto &&
      autoCropEnabled &&
      capturedPhoto.trimmedPercent > 0,
  );

  const arBoxes = useMemo(() => {
    if (!ir || !capturedPhoto) {
      return [];
    }
    const useHomography = compiledWithDeskew && compiledCorners !== null;
    const severityByNode = new Map<string, DiagnosticSeverity>();
    for (const diag of ir.diagnostics ?? []) {
      for (const id of diag.nodeIds ?? []) {
        const prev = severityByNode.get(id);
        if (
          !prev ||
          diag.severity === "ERROR" ||
          (diag.severity === "WARNING" && prev === "INFO")
        ) {
          severityByNode.set(id, diag.severity);
        }
      }
    }

    return (ir.nodes ?? [])
      .filter((node) => node.bbox !== undefined)
      .map((node) => {
        const rawBBox =
          compiledWithAutoCrop && !showCroppedAr && !useHomography
            ? mapNormalizedBBoxFromCropToFull(
                node.bbox!,
                capturedPhoto.cropRegion,
              )
            : node.bbox!;
        const [x, y, w, h] = rawBBox;
        const quad: BoardCorners = useHomography
          ? projectBBoxToRawQuad(rawBBox, compiledCorners)
          : [
              { x, y },
              { x: x + w, y },
              { x: x + w, y: y + h },
              { x, y: y + h },
            ];
        const bounds = quadBoundsPercent(quad);
        return {
          node,
          quad,
          bounds,
          severity: severityByNode.get(node.id) ?? null,
          sandboxStatus: sandboxEval?.nodeStatuses[node.id],
        };
      });
  }, [
    capturedPhoto,
    compiledCorners,
    compiledWithAutoCrop,
    compiledWithDeskew,
    ir,
    sandboxEval,
    showCroppedAr,
  ]);

  if (!ir) {
    return (
      <div className="pb-4">
        <section className="rounded-2xl border border-[#E2E8F0] bg-[#FFFFFF] p-6 text-center shadow-xs space-y-2.5">
          <div className="mx-auto h-11 w-11 rounded-2xl border border-[#E2E8F0] bg-[#F6F7FB] flex items-center justify-center text-[#1B2A4A]">
            <Camera className="h-5 w-5" aria-hidden="true" />
          </div>
          <h2 className="text-xs font-semibold text-[#0F172A]">
            Ready — Snap or Upload Any Board
          </h2>
          <p className="text-[11px] text-[#64748B] leading-relaxed">
            No static diagrams are preloaded. Snap or upload any whiteboard in
            Capture to compile its GraphIR, stress-test sandbox, and exam
            dossier.
          </p>
          <button
            type="button"
            onClick={onGoToCapture}
            className="inline-flex items-center gap-1.5 rounded-xl bg-[#1B2A4A] px-3.5 py-2 text-xs font-semibold text-white hover:bg-[#1B2A4A]/95 cursor-pointer"
          >
            <Camera className="h-3.5 w-3.5" aria-hidden="true" />
            <span>Open Scanner</span>
          </button>
        </section>
      </div>
    );
  }

  const safeNodes = ir.nodes ?? [];
  const safeEdges = ir.edges ?? [];
  const safeDiagnostics = ir.diagnostics ?? [];
  const safeEquations = ir.equations ?? [];
  const safeTakeaways = ir.takeaways ?? [];
  const hasSql = (ir.sqlDdl ?? "").trim().length > 0;
  const hasDecisions = safeNodes.some((n) => n.type === "DECISION");
  const hasEquationsOrInsights =
    safeEquations.length > 0 || safeTakeaways.length > 0;
  const isMathPhysicsEngineering =
    ir.domain === "MATH" ||
    ir.domain === "PHYSICS" ||
    ir.domain === "ENGINEERING";
  const hasControlFlowBranches =
    safeNodes.some((n) => n.type === "DECISION") ||
    safeEdges.some((e) => e.condition !== "always");
  const isEquationSheet =
    isMathPhysicsEngineering &&
    (safeEquations.length > 0 || safeEdges.length === 0 || !hasControlFlowBranches);
  const selectedNode = selectedNodeId
    ? safeNodes.find((n) => n.id === selectedNodeId) ?? null
    : null;

  const activeExamPrep: ExamPrepSpec = {
    vivaQuestions: ir.examPrep?.vivaQuestions ?? [],
    commonTraps: ir.examPrep?.commonTraps ?? [],
    quickRevisionBullets:
      ir.examPrep?.quickRevisionBullets ?? safeTakeaways.slice(0, 3),
  };

  const activeQuerySql =
    editedQuerySql ?? ir.simulation?.sampleQuerySql ?? "";

  const openNodeEditor = (nodeId: string) => {
    const node = ir.nodes.find((item) => item.id === nodeId);
    if (!node) {
      return;
    }
    onSelectNode(node.id);
    setEditingNodeId(node.id);
    setDraftLabel(node.label);
  };

  const commitNodeRename = (event: React.FormEvent) => {
    event.preventDefault();
    if (!editingNodeId) {
      return;
    }
    const trimmed = draftLabel.trim();
    if (trimmed.length > 0) {
      onRenameNode(editingNodeId, trimmed);
    }
    setEditingNodeId(null);
  };

  const handleSubmitEdit = async (event: React.FormEvent) => {
    event.preventDefault();
    const trimmed = transcript.trim();
    if (!trimmed || isApplyingEdit) {
      return;
    }
    if (isListening) {
      onStopListening();
    }
    await onApplyEdit(trimmed);
  };

  const handleSaveVault = () => {
    onSaveToExamVault({
      professorNote: professorNote.trim(),
      examDate,
      reminderDaysBefore,
      examPrep: activeExamPrep,
    });
    setSavedVaultNotice(true);
    window.setTimeout(() => setSavedVaultNotice(false), 1800);
  };

  const handleExportIcs = () => {
    const ics = buildExamReminderIcs({
      title: ir.title,
      domain: ir.domain,
      summary: ir.summary,
      professorNote: professorNote.trim(),
      examDate,
      reminderDaysBefore,
      examPrep: activeExamPrep,
    });
    downloadTextFile(`${slugTitle}-exam-reminder.ics`, ics, "text/calendar;charset=utf-8");
  };

  const markdownBundle = [
    `# ${ir.title} [${ir.domain}] (v${ir.version})`,
    ir.summary ? `\n${ir.summary}` : "",
    ir.spokenOverrideApplied
      ? `\n> Edit Applied: ${ir.spokenOverrideApplied}`
      : "",
    "",
    ir.nodes.length > 0
      ? ["## Diagram", "```mermaid", mermaidCode, "```"].join("\n")
      : "",
    ir.equations.length > 0
      ? [
          "## Equations",
          ...ir.equations.map((eq) => `$$\n${eq}\n$$`),
        ].join("\n\n")
      : "",
    ir.takeaways.length > 0
      ? [
          "## Key Takeaways",
          ...ir.takeaways.map((note) => `- ${note}`),
        ].join("\n")
      : "",
    hasSql ? ["## SQLite DDL", "```sql", ir.sqlDdl.trim(), "```"].join("\n") : "",
    "## Python Starter",
    "```python",
    pythonCode.trim(),
    "```",
  ]
    .filter((line) => line !== "")
    .join("\n\n");

  const resolvedDrawerTab: CodeDrawerTab =
    drawerTab === "sql" && !hasSql ? "markdown" : drawerTab;

  const activeDrawerContent =
    resolvedDrawerTab === "sql"
      ? ir.sqlDdl.trim()
      : resolvedDrawerTab === "python"
        ? pythonCode
        : resolvedDrawerTab === "json"
          ? JSON.stringify(ir, null, 2)
          : markdownBundle;

  const handleCopyDrawer = async () => {
    try {
      await navigator.clipboard.writeText(activeDrawerContent);
      setCopiedNotice(true);
      window.setTimeout(() => setCopiedNotice(false), 1600);
    } catch {
      // Ignore clipboard permission errors in restricted contexts.
    }
  };

  const slugTitle =
    ir.title
      .toLowerCase()
      .replace(/[^a-z0-9]+/g, "-")
      .replace(/^-|-$/g, "") || "boardcompile-ir";

  const drawerTabs: Array<{ id: CodeDrawerTab; label: string }> = [
    { id: "markdown", label: "Mermaid / MD" },
    { id: "python", label: "Python" },
    ...(hasSql ? [{ id: "sql" as const, label: "SQLite DDL" }] : []),
    { id: "json", label: "GraphIR JSON" },
  ];

  const errorAndWarningCount = safeDiagnostics.filter(
    (d) => d.severity === "ERROR" || d.severity === "WARNING",
  ).length;

  const runtimeMs =
    sqliteResult?.executionMs ??
    sandboxEval?.evaluationMs ??
    telemetry.runtimeMs;

  const isEdgeFallback =
    ir.compilerMeta?.engine.includes("Edge Fallback") ?? false;
  const stage1Sub = isEdgeFallback
    ? "Edge OCR"
    : telemetry.deskewMs
      ? compiledWithDeskew
        ? `+${telemetry.deskewMs}ms warp`
        : `+${telemetry.deskewMs}ms crop`
      : "Raw OCR";

  const voiceEditContent = (
    <>
      <div className="flex items-center justify-between">
        <span className="text-[11px] font-semibold text-[#0F172A]">
          Quick Voice / Text Edit
        </span>
        <span className="text-[10px] font-medium text-[#0F766E]">
          Generates v{ir.version + 1} for BoardDiff
        </span>
      </div>

      <form
        onSubmit={(e) => void handleSubmitEdit(e)}
        className="flex items-center gap-1.5"
      >
        {isSpeechSupported && (
          <button
            type="button"
            disabled={isApplyingEdit}
            onClick={isListening ? onStopListening : onStartListening}
            aria-label={isListening ? "Stop voice capture" : "Start voice capture"}
            className={`shrink-0 inline-flex h-9 w-9 items-center justify-center rounded-xl border transition-colors cursor-pointer ${
              isListening
                ? "border-[#0F766E] bg-[#0F766E] text-white"
                : "border-[#E2E8F0] bg-[#F6F7FB] text-[#1B2A4A] hover:bg-[#E2E8F0]/60"
            }`}
          >
            <Mic
              className={`h-4 w-4 ${isListening ? "animate-pulse" : ""}`}
              aria-hidden="true"
            />
          </button>
        )}

        <input
          type="text"
          value={transcript}
          onChange={(e) => onTranscriptChange(e.target.value)}
          placeholder="e.g. Add RuBP regeneration step or rename node..."
          className="min-w-0 flex-1 rounded-xl border border-[#E2E8F0] bg-[#F6F7FB] px-3 py-2 text-xs text-[#0F172A] placeholder:text-[#94A3B8] focus:border-[#1B2A4A] focus:bg-[#FFFFFF] focus:outline-none"
        />

        <button
          type="submit"
          disabled={isApplyingEdit || !transcript.trim()}
          className="shrink-0 inline-flex items-center gap-1 rounded-xl bg-[#1B2A4A] px-3 py-2 text-xs font-semibold text-white hover:bg-[#1B2A4A]/95 disabled:opacity-45 cursor-pointer"
        >
          <Send className="h-3.5 w-3.5 text-[#14B8A6]" aria-hidden="true" />
          <span>
            {isApplyingEdit ? "Updating..." : `Apply → v${ir.version + 1}`}
          </span>
        </button>
      </form>

      {editError && (
        <div
          role="alert"
          className="rounded-xl border border-[#DC2626]/30 bg-[#FEF2F2] px-2.5 py-2 text-[11px] text-[#991B1B]"
        >
          {editError}
        </div>
      )}
    </>
  );

  return (
    <div className="flex flex-col gap-3 pb-4 [&>section]:min-w-0 [&>section]:w-full">
      {/* 1. 4-Stage Compiler Telemetry Strip */}
      <section
        aria-label="4-stage compiler telemetry"
        className="order-1 rounded-2xl border border-[#E2E8F0] bg-[#FFFFFF] p-2.5 shadow-xs space-y-2"
      >
        <div className="flex items-center justify-between gap-2 px-0.5 flex-wrap">
          <div className="flex items-center gap-1.5 min-w-0">
            <Activity className="h-3.5 w-3.5 text-[#0F766E] shrink-0" aria-hidden="true" />
            <span className="text-[11px] font-semibold text-[#0F172A] truncate">
              4-Stage Compiler Pipeline
            </span>
          </div>
          <div className="flex items-center gap-1.5 flex-wrap">
            {ir.compilerMeta && (
              <span
                className={`rounded-full border px-2 py-0.5 text-[10px] font-semibold ${
                  isEdgeFallback
                    ? "border-[#D97706]/35 bg-[#FEF3C7] text-[#92400E]"
                    : "border-[#E2E8F0] bg-[#F6F7FB] text-[#1B2A4A]"
                }`}
              >
                {isEdgeFallback
                  ? "Edge Fallback · Local Compiler"
                  : `${ir.compilerMeta.engine}${ir.compilerMeta.attempts > 1 ? ` · #${ir.compilerMeta.attempts}` : ""}`}
              </span>
            )}
            <span className="rounded-full bg-[#0F766E]/10 border border-[#0F766E]/25 px-2 py-0.5 text-[10px] font-semibold text-[#0F766E]">
              {DOMAIN_DISPLAY_LABELS[ir.domain]}
            </span>
            <span className="text-[10px] font-mono text-[#64748B]">
              {safeNodes.length}N · {safeEdges.length}E
            </span>
          </div>
        </div>

        <div className="grid grid-cols-4 gap-1">
          {[
            {
              step: "1. Vision Lexer",
              ms: telemetry.irExtractMs,
              sub: stage1Sub,
            },
            {
              step: "2. Typed GraphIR",
              ms: telemetry.typedIrMs,
              sub: `v${ir.version} Zod`,
            },
            {
              step: "3. Linter",
              ms: telemetry.linterCodegenMs,
              sub: `${safeDiagnostics.length} checks`,
            },
            {
              step: "4. Runtime",
              ms: runtimeMs,
              sub: hasSql ? "sql.js" : "Sandbox",
            },
          ].map((stage, idx) => (
            <div
              key={stage.step}
              className="relative rounded-xl border border-[#E2E8F0] bg-[#F6F7FB] px-1.5 py-1.5 min-w-0"
            >
              <div className="flex items-center justify-between gap-0.5">
                <span className="text-[9px] font-semibold text-[#1B2A4A] truncate">
                  {stage.step}
                </span>
                {idx < 3 && (
                  <ArrowRight
                    className="h-2.5 w-2.5 text-[#94A3B8] shrink-0"
                    aria-hidden="true"
                  />
                )}
              </div>
              <p className="mt-0.5 text-[11px] font-bold text-[#0F172A] tabular-nums truncate">
                {stage.ms !== null ? `${stage.ms}ms` : "—"}
              </p>
              <p className="text-[9px] text-[#64748B] truncate">{stage.sub}</p>
            </div>
          ))}
        </div>
      </section>

      {/* 2. Domain Synthesis Header + 1-Tap Flag for Exam */}
      <section className="order-2 rounded-2xl border border-[#E2E8F0] bg-[#FFFFFF] p-3 shadow-xs space-y-2.5">
        <div className="flex items-start justify-between gap-2">
          <div className="min-w-0 space-y-1">
            <div className="flex items-center gap-1.5 flex-wrap">
              <span className="rounded-full bg-[#1B2A4A] px-2 py-0.5 text-[10px] font-semibold text-white">
                v{ir.version}
              </span>
              {selectedNode && (
                <button
                  type="button"
                  onClick={() => onSelectNode(null)}
                  className="inline-flex items-center gap-1 rounded-full border border-[#1B2A4A]/30 bg-[#EFF6FF] px-2 py-0.5 text-[10px] font-semibold text-[#1B2A4A] cursor-pointer"
                >
                  <span>Focus: {selectedNode.label}</span>
                  <X className="h-2.5 w-2.5" aria-hidden="true" />
                </button>
              )}
            </div>
            <h2 className="text-sm font-semibold text-[#0F172A] leading-snug">
              {ir.title}
            </h2>
          </div>

          <button
            type="button"
            onClick={() => setExamDossierOpen((prev) => !prev)}
            aria-expanded={examDossierOpen}
            className={`shrink-0 inline-flex items-center gap-1.5 rounded-xl border px-2.5 py-1.5 text-[11px] font-semibold transition-colors cursor-pointer ${
              examDossierOpen
                ? "border-[#DC2626] bg-[#DC2626] text-white"
                : "border-[#DC2626]/30 bg-[#FEF2F2] text-[#991B1B] hover:bg-[#FEE2E2]"
            }`}
          >
            <Flag className="h-3.5 w-3.5" aria-hidden="true" />
            <span>Flag for Exam</span>
          </button>
        </div>

        {ir.summary && (
          <p className="text-xs leading-relaxed text-[#475569]">{ir.summary}</p>
        )}

        {ir.spokenOverrideApplied && (
          <div className="rounded-xl border border-[#0F766E]/25 bg-[#F0FDFA] px-2.5 py-1.5 text-[11px] text-[#0F766E]">
            <span className="font-semibold">Applied Edit: </span>
            <span>{ir.spokenOverrideApplied}</span>
          </div>
        )}

        {/* Exam-Ready Dossier Panel (Revealed on Flag for Exam) */}
        {examDossierOpen && (
          <div className="rounded-2xl border border-[#DC2626]/25 bg-[#FEF2F2]/50 p-3 space-y-3">
            <div className="flex items-center justify-between gap-2">
              <span className="inline-flex items-center gap-1.5 text-xs font-semibold text-[#991B1B]">
                <Flag className="h-3.5 w-3.5 text-[#DC2626]" aria-hidden="true" />
                <span>Exam-Ready Dossier</span>
              </span>
              <span className="text-[10px] font-medium text-[#64748B]">
                Recall & Calendar Export
              </span>
            </div>

            {activeExamPrep.vivaQuestions.length > 0 && (
              <div className="space-y-1">
                <p className="text-[10px] font-semibold uppercase tracking-wider text-[#1B2A4A]">
                  High-Probability Viva Questions
                </p>
                <ol className="space-y-1">
                  {activeExamPrep.vivaQuestions.map((q, i) => (
                    <li
                      key={`viva-${i}`}
                      className="rounded-xl border border-[#E2E8F0] bg-[#FFFFFF] px-2.5 py-1.5 text-[11px] text-[#0F172A]"
                    >
                      <span className="font-semibold text-[#1B2A4A]">
                        Q{i + 1}.{" "}
                      </span>
                      {q}
                    </li>
                  ))}
                </ol>
              </div>
            )}

            {activeExamPrep.commonTraps.length > 0 && (
              <div className="space-y-1">
                <p className="text-[10px] font-semibold uppercase tracking-wider text-[#991B1B]">
                  Exam Trap Alerts
                </p>
                <ul className="space-y-1">
                  {activeExamPrep.commonTraps.map((trap, i) => (
                    <li
                      key={`trap-${i}`}
                      className="flex items-start gap-1.5 rounded-xl border border-[#DC2626]/25 bg-[#FFFFFF] px-2.5 py-1.5 text-[11px] text-[#991B1B]"
                    >
                      <AlertTriangle
                        className="h-3.5 w-3.5 shrink-0 mt-0.5 text-[#DC2626]"
                        aria-hidden="true"
                      />
                      <span>{trap}</span>
                    </li>
                  ))}
                </ul>
              </div>
            )}

            {activeExamPrep.quickRevisionBullets.length > 0 && (
              <div className="space-y-1">
                <p className="text-[10px] font-semibold uppercase tracking-wider text-[#0F766E]">
                  Quick Revision Bullets
                </p>
                <ul className="space-y-1">
                  {activeExamPrep.quickRevisionBullets.map((bullet, i) => (
                    <li
                      key={`rev-${i}`}
                      className="flex items-start gap-1.5 rounded-xl border border-[#0F766E]/25 bg-[#F0FDFA] px-2.5 py-1.5 text-[11px] text-[#0F172A]"
                    >
                      <span className="mt-1 h-1.5 w-1.5 rounded-full bg-[#0F766E] shrink-0" />
                      <span>{bullet}</span>
                    </li>
                  ))}
                </ul>
              </div>
            )}

            <div className="space-y-2 pt-1 border-t border-[#E2E8F0]">
              <div>
                <label
                  htmlFor="professor-note-input"
                  className="block text-[10px] font-semibold text-[#475569] mb-1"
                >
                  Professor Note (Optional)
                </label>
                <input
                  id="professor-note-input"
                  type="text"
                  value={professorNote}
                  onChange={(e) => setProfessorNote(e.target.value)}
                  placeholder="Sir marked important for exam"
                  className="w-full rounded-xl border border-[#E2E8F0] bg-[#FFFFFF] px-2.5 py-1.5 text-xs text-[#0F172A] placeholder:text-[#94A3B8] focus:border-[#1B2A4A] focus:outline-none"
                />
              </div>

              <div className="grid grid-cols-2 gap-2">
                <div>
                  <label
                    htmlFor="exam-date-input"
                    className="block text-[10px] font-semibold text-[#475569] mb-1"
                  >
                    Exam Date
                  </label>
                  <input
                    id="exam-date-input"
                    type="date"
                    value={examDate}
                    onChange={(e) => setExamDate(e.target.value)}
                    className="w-full rounded-xl border border-[#E2E8F0] bg-[#FFFFFF] px-2.5 py-1.5 text-xs text-[#0F172A] focus:border-[#1B2A4A] focus:outline-none"
                  />
                </div>

                <div>
                  <span className="block text-[10px] font-semibold text-[#475569] mb-1">
                    Calendar Alarm Lead
                  </span>
                  <div className="grid grid-cols-2 gap-1 rounded-xl border border-[#E2E8F0] bg-[#FFFFFF] p-0.5">
                    {([3, 4] as const).map((days) => (
                      <button
                        key={days}
                        type="button"
                        onClick={() => setReminderDaysBefore(days)}
                        className={`rounded-lg py-1 text-[10px] font-semibold transition-colors cursor-pointer ${
                          reminderDaysBefore === days
                            ? "bg-[#1B2A4A] text-white"
                            : "text-[#64748B] hover:text-[#0F172A]"
                        }`}
                      >
                        {days} Days
                      </button>
                    ))}
                  </div>
                </div>
              </div>

              <div className="flex items-center gap-2 pt-0.5">
                <button
                  type="button"
                  onClick={handleSaveVault}
                  className="flex-1 inline-flex items-center justify-center gap-1.5 rounded-xl bg-[#0F766E] px-3 py-2 text-xs font-semibold text-white hover:bg-[#0F766E]/90 cursor-pointer"
                >
                  <BookmarkCheck className="h-3.5 w-3.5" aria-hidden="true" />
                  <span>
                    {savedVaultNotice ? "Saved to Vault ✓" : "Save to Exam Vault"}
                  </span>
                </button>

                <button
                  type="button"
                  onClick={handleExportIcs}
                  className="flex-1 inline-flex items-center justify-center gap-1.5 rounded-xl bg-[#1B2A4A] px-3 py-2 text-xs font-semibold text-white hover:bg-[#1B2A4A]/95 cursor-pointer"
                >
                  <CalendarPlus className="h-3.5 w-3.5 text-[#14B8A6]" aria-hidden="true" />
                  <span>Export Exam Reminder (.ics)</span>
                </button>
              </div>
            </div>
          </div>
        )}
      </section>

      {/* 3. Interactive Spatial AR Photo Canvas (Clickable Bounding Boxes) */}
      {(capturedPhoto || cleanedBoardUrl) && (
        <section
          className={`${
            isEquationSheet ? "order-5" : "order-3"
          } rounded-2xl border border-[#E2E8F0] bg-[#FFFFFF] p-3 shadow-xs space-y-2`}
        >
          <div className="flex items-center justify-between gap-2 flex-wrap">
            <div>
              <h3 className="text-xs font-semibold text-[#0F172A]">
                Spatial AR Board Overlay
              </h3>
              <p className="text-[11px] text-[#64748B]">
                Tap any glowing pin on the board to cross-highlight nodes
              </p>
            </div>
            <div className="flex items-center gap-1.5">
              {capturedPhoto &&
                !cleanedBoardUrl &&
                !compiledWithDeskew &&
                capturedPhoto.trimmedPercent > 0 && (
                  <button
                    type="button"
                    onClick={onToggleAutoCrop}
                    aria-pressed={autoCropEnabled}
                    className={`inline-flex items-center gap-1 rounded-full border px-2 py-0.5 text-[10px] font-semibold transition-all ease-origin duration-300 cursor-pointer ${
                      autoCropEnabled
                        ? "border-[#0F766E]/35 bg-[#F0FDFA] text-[#0F766E]"
                        : "border-[#E2E8F0] bg-[#F6F7FB] text-[#475569]"
                    }`}
                  >
                    <Crop className="h-3 w-3" aria-hidden="true" />
                    <span>
                      {autoCropEnabled
                        ? `Auto-Crop: ON (${capturedPhoto.trimmedPercent}%)`
                        : "Auto-Crop: OFF"}
                    </span>
                  </button>
                )}

              <button
                type="button"
                onClick={() => setArOverlayEnabled((prev) => !prev)}
                aria-pressed={arOverlayEnabled}
                className={`inline-flex items-center gap-1 rounded-full border px-2 py-0.5 text-[10px] font-semibold transition-colors ease-origin duration-200 cursor-pointer ${
                  arOverlayEnabled
                    ? "border-[#0F766E]/30 bg-[#F0FDFA] text-[#0F766E]"
                    : "border-[#E2E8F0] bg-[#F6F7FB] text-[#64748B]"
                }`}
              >
                {arOverlayEnabled ? (
                  <Eye className="h-3 w-3" aria-hidden="true" />
                ) : (
                  <EyeOff className="h-3 w-3" aria-hidden="true" />
                )}
                <span>AR</span>
              </button>
            </div>
          </div>

          {capturedPhoto ? (
            <div
              style={{
                aspectRatio: showCroppedAr
                  ? `${capturedPhoto.croppedWidth} / ${capturedPhoto.croppedHeight}`
                  : `${capturedPhoto.width} / ${capturedPhoto.height}`,
              }}
              className="relative w-full max-h-[42dvh] mx-auto overflow-hidden rounded-xl border border-[#E2E8F0] bg-[#F6F7FB] select-none transition-all ease-origin duration-300"
            >
              {/* eslint-disable-next-line @next/next/no-img-element */}
              <img
                src={
                  cleanedBoardUrl ??
                  (showCroppedAr
                    ? capturedPhoto.croppedImageUrl
                    : capturedPhoto.originalImageUrl)
                }
                alt="Captured whiteboard with interactive spatial AR boxes"
                className="h-full w-full object-fill pointer-events-none transition-opacity ease-origin duration-300"
              />

              {arOverlayEnabled && (
                <>
                  <svg
                    viewBox="0 0 100 100"
                    preserveAspectRatio="none"
                    className="pointer-events-none absolute inset-0 h-full w-full"
                  >
                    {arBoxes.map((box) => {
                      const isSelected = selectedNodeId === box.node.id;
                      const stroke = isSelected
                        ? "#1B2A4A"
                        : box.sandboxStatus === "STALLED"
                          ? "#DC2626"
                          : box.sandboxStatus === "BOTTLENECK"
                            ? "#D97706"
                            : box.severity === "ERROR"
                              ? "#DC2626"
                              : box.severity === "WARNING"
                                ? "#D97706"
                                : "#0F766E";
                      const fill = isSelected
                        ? "rgba(27, 42, 74, 0.18)"
                        : box.sandboxStatus === "STALLED" || box.severity === "ERROR"
                          ? "rgba(220, 38, 38, 0.14)"
                          : box.sandboxStatus === "BOTTLENECK" || box.severity === "WARNING"
                            ? "rgba(217, 119, 6, 0.14)"
                            : "rgba(15, 118, 110, 0.08)";

                      return (
                        <polygon
                          key={box.node.id}
                          points={quadToPointsString(box.quad)}
                          fill={fill}
                          stroke={stroke}
                          strokeWidth={isSelected ? "1.05" : "0.55"}
                          strokeDasharray={
                            box.sandboxStatus === "STALLED" ? "1.5 1" : undefined
                          }
                        />
                      );
                    })}
                  </svg>

                  {/* Clickable Bounding Box Hit Targets */}
                  <div className="absolute inset-0">
                    {arBoxes.map((box) => {
                      const isSelected = selectedNodeId === box.node.id;
                      const badgeBg = isSelected
                        ? "bg-[#1B2A4A] text-white ring-2 ring-white"
                        : box.sandboxStatus === "STALLED" || box.severity === "ERROR"
                          ? "bg-[#DC2626] text-white"
                          : box.sandboxStatus === "BOTTLENECK" || box.severity === "WARNING"
                            ? "bg-[#D97706] text-white"
                            : "bg-[#0F766E]/90 text-white";
                      return (
                        <button
                          key={`hit-${box.node.id}`}
                          type="button"
                          onClick={() =>
                            onSelectNode(isSelected ? null : box.node.id)
                          }
                          aria-label={`Select node ${box.node.label}`}
                          aria-pressed={isSelected}
                          style={{
                            left: `${box.bounds.left}%`,
                            top: `${box.bounds.top}%`,
                            width: `${box.bounds.width}%`,
                            height: `${box.bounds.height}%`,
                          }}
                          className="group absolute cursor-pointer focus:outline-none"
                        >
                          <span
                            className={`absolute left-1/2 -top-0.5 -translate-x-1/2 -translate-y-full rounded-full px-1.5 py-0.5 text-[9px] font-semibold whitespace-nowrap max-w-[130px] truncate transition-all ease-origin duration-300 ${
                              isSelected
                                ? "scale-105 shadow-[0_0_12px_rgba(27,42,74,0.38)]"
                                : "shadow-[0_0_8px_rgba(15,118,110,0.28)] group-hover:scale-105"
                            } ${badgeBg}`}
                          >
                            {box.node.label}
                          </span>
                        </button>
                      );
                    })}
                  </div>
                </>
              )}
            </div>
          ) : (
            cleanedBoardUrl && (
              <div className="overflow-hidden rounded-xl border border-[#E2E8F0] bg-[#F6F7FB]">
                {/* eslint-disable-next-line @next/next/no-img-element */}
                <img
                  src={cleanedBoardUrl}
                  alt="Deskewed whiteboard"
                  className="w-full max-h-40 object-contain mx-auto"
                />
              </div>
            )
          )}
        </section>
      )}

      {/* 4. Interactive Compiled Diagram + Node Chips + Quick Voice/Text Edit */}
      {!isEquationSheet && safeNodes.length > 0 && (
        <section className="order-4 rounded-2xl border border-[#E2E8F0] bg-[#FFFFFF] p-3 shadow-xs space-y-2.5">
          <div className="flex items-center justify-between gap-2">
            <div>
              <h3 className="text-xs font-semibold text-[#0F172A]">
                Interactive Compiled Graph
              </h3>
              <p className="text-[11px] text-[#64748B]">
                Tap any node to rename · Live sandbox states reflected below
              </p>
            </div>
            <span className="text-[10px] font-mono text-[#64748B]">
              {safeNodes.length} nodes · {safeEdges.length} edges
            </span>
          </div>

          <MermaidDiagram
            code={mermaidCode}
            nodes={safeNodes}
            edges={safeEdges}
            onNodeClick={openNodeEditor}
            onSvgReady={setRenderedSvg}
            ariaLabel={`${ir.title} Mermaid diagram`}
          />

          <div className="flex flex-wrap gap-1.5 pt-0.5">
            {safeNodes.map((node) => {
              const isSelected = selectedNodeId === node.id;
              const isActiveStep = stepRun?.currentNodeId === node.id;
              const status = sandboxEval?.nodeStatuses[node.id];
              return (
                <button
                  key={node.id}
                  type="button"
                  onClick={() => openNodeEditor(node.id)}
                  className={`inline-flex items-center gap-1 rounded-full border px-2 py-0.5 text-[10px] font-medium transition-colors cursor-pointer ${
                    isSelected
                      ? "border-[#1B2A4A] bg-[#EFF6FF] text-[#1B2A4A] ring-1 ring-[#1B2A4A]"
                      : isActiveStep
                        ? "border-[#0F766E] bg-[#CCFBF1] text-[#0F172A]"
                        : status === "STALLED"
                          ? "border-[#DC2626]/45 bg-[#FEE2E2] text-[#991B1B]"
                          : status === "BOTTLENECK"
                            ? "border-[#D97706]/45 bg-[#FEF3C7] text-[#92400E]"
                            : "border-[#E2E8F0] bg-[#F6F7FB] text-[#0F172A] hover:border-[#1B2A4A]/40"
                  }`}
                >
                  <Pencil className="h-2.5 w-2.5" aria-hidden="true" />
                  <span>{node.label}</span>
                  {status && status !== "ACTIVE" && (
                    <span className="text-[8px] font-bold uppercase opacity-80">
                      · {status}
                    </span>
                  )}
                </button>
              );
            })}
          </div>

          {editingNodeId && (
            <form
              onSubmit={commitNodeRename}
              className="rounded-xl border border-[#1B2A4A]/25 bg-[#F6F7FB] p-2.5 space-y-2"
            >
              <div className="flex items-center justify-between">
                <span className="text-[11px] font-semibold text-[#1B2A4A]">
                  Rename Node ({editingNodeId})
                </span>
                <button
                  type="button"
                  onClick={() => setEditingNodeId(null)}
                  aria-label="Close node editor"
                  className="text-[#64748B] hover:text-[#0F172A] cursor-pointer"
                >
                  <X className="h-3.5 w-3.5" aria-hidden="true" />
                </button>
              </div>
              <div className="flex items-center gap-2">
                <input
                  type="text"
                  autoFocus
                  value={draftLabel}
                  onChange={(e) => setDraftLabel(e.target.value)}
                  className="flex-1 rounded-lg border border-[#E2E8F0] bg-[#FFFFFF] px-2.5 py-1.5 text-xs text-[#0F172A] focus:border-[#1B2A4A] focus:outline-none"
                />
                <button
                  type="submit"
                  className="rounded-lg bg-[#1B2A4A] px-3 py-1.5 text-xs font-semibold text-white cursor-pointer"
                >
                  Save
                </button>
              </div>
            </form>
          )}

          {/* Quick Voice / Text Edit Bar -> Generates v{N+1} */}
          <div className="pt-2 border-t border-[#E2E8F0]/80 space-y-1.5">
            {voiceEditContent}
          </div>
        </section>
      )}

      {isEquationSheet && (
        <section className="order-6 rounded-2xl border border-[#E2E8F0] bg-[#FFFFFF] p-3 shadow-xs space-y-1.5">
          {voiceEditContent}
        </section>
      )}

      {/* 5. Live What-If Stress-Test Sandbox */}
      {(ir.simulation || hasSql) && sandboxEval && (
        <section
          className={`${
            isEquationSheet ? "order-4" : "order-5"
          } rounded-2xl border border-[#E2E8F0] bg-[#FFFFFF] p-3 shadow-xs space-y-2.5`}
        >
          <div className="flex items-start justify-between gap-2">
            <div className="min-w-0">
              <div className="flex items-center gap-1.5 flex-wrap">
                <Sliders className="h-3.5 w-3.5 text-[#0F766E]" aria-hidden="true" />
                <h3 className="text-xs font-semibold text-[#0F172A] truncate">
                  {ir.simulation?.title ?? "Live What-If Stress-Test Sandbox"}
                </h3>
              </div>
              <p className="mt-0.5 text-[10px] text-[#64748B]">
                {ir.simulation?.mode === "FORMULA_SLIDERS" ? (
                  <>
                    Interactive Parameter Solver ·{" "}
                    <strong className="text-[#0F766E]">
                      Live Symbolic Recalculation
                    </strong>
                  </>
                ) : (
                  <>
                    Mode: {ir.simulation?.mode ?? "SQL_QUERY"} · Live throughput{" "}
                    <strong className="text-[#0F172A]">
                      {sandboxEval.throughputPercent}%
                    </strong>
                  </>
                )}
              </p>
            </div>

            <div className="flex items-center gap-1.5 shrink-0">
              {selectedNode && (
                <span
                  className={`rounded-full border px-2 py-0.5 text-[9px] font-bold ${statusPillClasses(
                    sandboxEval.nodeStatuses[selectedNode.id],
                  )}`}
                >
                  {selectedNode.label}:{" "}
                  {sandboxEval.nodeStatuses[selectedNode.id] ?? "ACTIVE"}
                </span>
              )}
              {sandboxEval.hasActiveStress && (
                <button
                  type="button"
                  onClick={onResetSandbox}
                  className="inline-flex items-center gap-1 rounded-full border border-[#E2E8F0] bg-[#F6F7FB] px-2 py-0.5 text-[10px] font-semibold text-[#1B2A4A] hover:bg-[#E2E8F0]/60 cursor-pointer"
                >
                  <RotateCcw className="h-2.5 w-2.5" aria-hidden="true" />
                  <span>Reset</span>
                </button>
              )}
            </div>
          </div>

          {/* Computed Live Formula / Engineering Readouts */}
          {sandboxEval.liveMetrics.length > 0 && (
            <div className="grid grid-cols-2 sm:grid-cols-3 gap-1.5">
              {sandboxEval.liveMetrics.map((metric) => (
                <div
                  key={metric.label}
                  className="rounded-xl border border-[#1B2A4A]/20 bg-[#F8FAFC] px-2.5 py-2"
                >
                  <p className="text-[9px] font-semibold uppercase tracking-wide text-[#64748B] truncate">
                    {metric.label}
                  </p>
                  <p className="mt-0.5 text-xs font-bold text-[#1B2A4A] tabular-nums truncate">
                    {metric.value}
                  </p>
                </div>
              ))}
            </div>
          )}

          {/* Live Sandbox Status Summary Bar */}
          {!isEquationSheet && ir.nodes.length > 0 && (
            <div className="grid grid-cols-3 gap-1.5 text-center">
              <div className="rounded-xl border border-[#0F766E]/25 bg-[#F0FDFA] py-1.5 px-2">
                <p className="text-[9px] font-semibold text-[#0F766E]">ACTIVE</p>
                <p className="text-xs font-bold text-[#0F172A] tabular-nums">
                  {sandboxEval.activeNodeIds.length}
                </p>
              </div>
              <div className="rounded-xl border border-[#D97706]/30 bg-[#FFFBEB] py-1.5 px-2">
                <p className="text-[9px] font-semibold text-[#92400E]">
                  BOTTLENECK
                </p>
                <p className="text-xs font-bold text-[#92400E] tabular-nums">
                  {sandboxEval.bottleneckNodeIds.length}
                </p>
              </div>
              <div className="rounded-xl border border-[#DC2626]/30 bg-[#FEF2F2] py-1.5 px-2">
                <p className="text-[9px] font-semibold text-[#991B1B]">
                  STALLED
                </p>
                <p className="text-xs font-bold text-[#991B1B] tabular-nums">
                  {sandboxEval.stalledNodeIds.length}
                </p>
              </div>
            </div>
          )}

          {/* Controls: Toggles & Sliders */}
          {sandboxEval.controlEvaluations.length > 0 && (
            <div className="space-y-2">
              {sandboxEval.controlEvaluations.map((ev) => {
                const ctrl = ev.control;
                const highlightsSelected =
                  selectedNodeId !== null &&
                  ctrl.affectedNodeIds.includes(selectedNodeId);

                if (ctrl.type === "toggle") {
                  const checked = Boolean(ev.value);
                  return (
                    <div
                      key={ctrl.id}
                      className={`rounded-xl border p-2.5 transition-colors ${
                        highlightsSelected
                          ? "border-[#1B2A4A] bg-[#EFF6FF]/60 ring-1 ring-[#1B2A4A]/30"
                          : checked
                            ? "border-[#DC2626]/35 bg-[#FEF2F2]"
                            : "border-[#E2E8F0] bg-[#F6F7FB]"
                      }`}
                    >
                      <div className="flex items-center justify-between gap-2">
                        <div className="min-w-0">
                          <p className="text-xs font-semibold text-[#0F172A]">
                            {ctrl.label}
                          </p>
                          <p className="text-[10px] text-[#64748B]">
                            {ev.metricLabel} · {ctrl.impactSummary}
                          </p>
                        </div>

                        <button
                          type="button"
                          role="switch"
                          aria-checked={checked}
                          onClick={() =>
                            onUpdateControlValue(ctrl.id, !checked)
                          }
                          className={`relative inline-flex h-6 w-11 shrink-0 items-center rounded-full transition-colors cursor-pointer ${
                            checked ? "bg-[#DC2626]" : "bg-[#CBD5E1]"
                          }`}
                        >
                          <span
                            className={`inline-block h-4 w-4 transform rounded-full bg-white shadow-xs transition-transform ${
                              checked ? "translate-x-6" : "translate-x-1"
                            }`}
                          />
                        </button>
                      </div>
                    </div>
                  );
                }

                const min = ctrl.min ?? 0;
                const max = ctrl.max ?? 100;
                const step = ctrl.step ?? 1;
                const numVal =
                  typeof ev.value === "number"
                    ? ev.value
                    : typeof ctrl.defaultValue === "number"
                      ? ctrl.defaultValue
                      : min;

                return (
                  <div
                    key={ctrl.id}
                    className={`rounded-xl border p-2.5 space-y-1.5 transition-colors ${
                      highlightsSelected
                        ? "border-[#1B2A4A] bg-[#EFF6FF]/60 ring-1 ring-[#1B2A4A]/30"
                        : ev.severity === "STALLED"
                          ? "border-[#DC2626]/35 bg-[#FEF2F2]"
                          : ev.severity === "BOTTLENECK"
                            ? "border-[#D97706]/35 bg-[#FFFBEB]"
                            : "border-[#E2E8F0] bg-[#F6F7FB]"
                    }`}
                  >
                    <div className="flex items-center justify-between gap-2">
                      <label
                        htmlFor={`slider-${ctrl.id}`}
                        className="text-xs font-semibold text-[#0F172A]"
                      >
                        {ctrl.label}
                      </label>
                      <span
                        className={`rounded-full px-2 py-0.5 text-[10px] font-mono font-semibold ${
                          ev.severity === "STALLED"
                            ? "bg-[#DC2626] text-white"
                            : ev.severity === "BOTTLENECK"
                              ? "bg-[#D97706] text-white"
                              : "bg-[#FFFFFF] border border-[#E2E8F0] text-[#0F172A]"
                        }`}
                      >
                        {ev.metricLabel}
                      </span>
                    </div>

                    <input
                      id={`slider-${ctrl.id}`}
                      type="range"
                      min={min}
                      max={max}
                      step={step}
                      value={numVal}
                      onChange={(e) =>
                        onUpdateControlValue(ctrl.id, Number(e.target.value))
                      }
                      className="w-full accent-[#1B2A4A] cursor-pointer"
                    />

                    <div className="flex items-center justify-between text-[9px] text-[#64748B]">
                      <span>
                        {min}
                        {ctrl.unit ? ` ${ctrl.unit}` : ""}
                      </span>
                      <span className="truncate max-w-[65%] text-center">
                        {ctrl.impactSummary}
                      </span>
                      <span>
                        {max}
                        {ctrl.unit ? ` ${ctrl.unit}` : ""}
                      </span>
                    </div>
                  </div>
                );
              })}
            </div>
          )}

          {/* Stress Alerts */}
          {sandboxEval.alerts.length > 0 && (
            <div className="space-y-1">
              {sandboxEval.alerts.map((alertText, i) => (
                <div
                  key={`alert-${i}`}
                  className="flex items-start gap-1.5 rounded-xl border border-[#D97706]/30 bg-[#FFFBEB] px-2.5 py-1.5 text-[11px] text-[#92400E]"
                >
                  <Flame
                    className="h-3.5 w-3.5 shrink-0 mt-0.5 text-[#D97706]"
                    aria-hidden="true"
                  />
                  <span>{alertText}</span>
                </div>
              ))}
            </div>
          )}

          {/* SQL Seed + Populated Query Execution Table (sql.js) */}
          {hasSql && (
            <div className="rounded-xl border border-[#E2E8F0] bg-[#F6F7FB] p-2.5 space-y-2">
              <div className="flex items-center justify-between gap-2">
                <span className="inline-flex items-center gap-1.5 text-[11px] font-semibold text-[#0F172A]">
                  <Database className="h-3.5 w-3.5 text-[#0F766E]" aria-hidden="true" />
                  <span>SQLite Live Seed & Verification Query</span>
                </span>
                <button
                  type="button"
                  disabled={isVerifyingSql}
                  onClick={() => void onVerifySql(activeQuerySql)}
                  className="rounded-full bg-[#0F766E] px-2.5 py-1 text-[10px] font-semibold text-white disabled:opacity-45 cursor-pointer"
                >
                  {isVerifyingSql ? "Running..." : "Run Query"}
                </button>
              </div>

              <textarea
                rows={3}
                value={activeQuerySql}
                onChange={(e) => setEditedQuerySql(e.target.value)}
                placeholder="INSERT INTO ...; SELECT * FROM ...;"
                className="w-full rounded-lg border border-[#E2E8F0] bg-[#FFFFFF] p-2 text-[11px] font-mono text-[#0F172A] focus:border-[#1B2A4A] focus:outline-none resize-y"
              />

              {sqliteResult && (
                <div className="space-y-1.5">
                  <div
                    className={`rounded-lg border px-2.5 py-1.5 text-[10px] flex items-center justify-between ${
                      sqliteResult.ok && !sqliteResult.queryError
                        ? "border-[#0F766E]/30 bg-[#F0FDFA] text-[#0F766E]"
                        : "border-[#DC2626]/30 bg-[#FEF2F2] text-[#991B1B]"
                    }`}
                  >
                    <span className="font-semibold">
                      {sqliteResult.ok
                        ? `sql.js Verified · ${sqliteResult.tablesCreated.length} table(s)`
                        : sqliteResult.error ?? "SQLite Error"}
                    </span>
                    <span className="font-mono">
                      {sqliteResult.executionMs} ms
                    </span>
                  </div>

                  {sqliteResult.queryError && (
                    <p className="rounded-lg border border-[#DC2626]/30 bg-[#FEF2F2] px-2.5 py-1.5 text-[10px] font-mono text-[#991B1B]">
                      Query error: {sqliteResult.queryError}
                    </p>
                  )}

                  {sqliteResult.queryResult &&
                    sqliteResult.queryResult.columns.length > 0 && (
                      <div className="overflow-x-auto rounded-lg border border-[#E2E8F0] bg-[#FFFFFF]">
                        <table className="w-full text-left border-collapse text-[10px]">
                          <thead>
                            <tr className="border-b border-[#E2E8F0] bg-[#F6F7FB]">
                              {sqliteResult.queryResult.columns.map((col) => (
                                <th
                                  key={col}
                                  className="px-2 py-1.5 font-mono font-semibold text-[#1B2A4A] whitespace-nowrap"
                                >
                                  {col}
                                </th>
                              ))}
                            </tr>
                          </thead>
                          <tbody>
                            {sqliteResult.queryResult.rows.length === 0 ? (
                              <tr>
                                <td
                                  colSpan={
                                    sqliteResult.queryResult.columns.length
                                  }
                                  className="px-2 py-2 text-center text-[#64748B]"
                                >
                                  0 rows returned
                                </td>
                              </tr>
                            ) : (
                              sqliteResult.queryResult.rows.map((row, rIdx) => (
                                <tr
                                  key={`row-${rIdx}`}
                                  className="border-b last:border-b-0 border-[#E2E8F0]/70"
                                >
                                  {row.map((cell, cIdx) => (
                                    <td
                                      key={`cell-${rIdx}-${cIdx}`}
                                      className="px-2 py-1 font-mono text-[#0F172A] whitespace-nowrap"
                                    >
                                      {cell === null ? "NULL" : String(cell)}
                                    </td>
                                  ))}
                                </tr>
                              ))
                            )}
                          </tbody>
                        </table>
                      </div>
                    )}
                </div>
              )}
            </div>
          )}
        </section>
      )}

      {/* 6. Equations & Insights Card */}
      {hasEquationsOrInsights && (
        <section
          className={`${
            isEquationSheet ? "order-3" : "order-6"
          } rounded-2xl border border-[#E2E8F0] bg-[#FFFFFF] p-3 shadow-xs space-y-2.5`}
        >
          <div className="flex items-center justify-between gap-2">
            <div className="flex items-center gap-1.5">
              <Lightbulb className="h-3.5 w-3.5 text-[#0F766E]" aria-hidden="true" />
              <h3 className="text-xs font-semibold text-[#0F172A]">
                {isEquationSheet
                  ? "Formula & Derivation Solver"
                  : "Equations & Insights"}
              </h3>
            </div>
            <span className="text-[10px] font-medium text-[#64748B]">
              {ir.equations.length} eq · {ir.takeaways.length} notes
            </span>
          </div>

          {ir.equations.length > 0 && <KatexBlocks blocks={ir.equations} />}

          {ir.takeaways.length > 0 && (
            <ul className="space-y-1.5">
              {ir.takeaways.map((note, index) => (
                <li
                  key={`${index}-${note.slice(0, 24)}`}
                  className="flex items-start gap-2 rounded-xl border border-[#E2E8F0] bg-[#F6F7FB] px-2.5 py-2 text-[11px] leading-relaxed text-[#0F172A]"
                >
                  <span className="mt-1 h-1.5 w-1.5 rounded-full bg-[#0F766E] shrink-0" />
                  <span>{note}</span>
                </li>
              ))}
            </ul>
          )}
        </section>
      )}

      {/* 7. Domain & Logic Diagnostics */}
      <section className="order-7 rounded-2xl border border-[#E2E8F0] bg-[#FFFFFF] p-3 shadow-xs space-y-2">
        <div className="flex items-center justify-between">
          <h3 className="text-xs font-semibold text-[#0F172A]">
            Domain & Logic Diagnostics
          </h3>
          {errorAndWarningCount === 0 ? (
            <span className="inline-flex items-center gap-1 rounded-full bg-[#F0FDFA] border border-[#0F766E]/30 px-2 py-0.5 text-[10px] font-semibold text-[#0F766E]">
              <CheckCircle2 className="h-3 w-3" aria-hidden="true" />
              <span>Verified Clean</span>
            </span>
          ) : (
            <span className="inline-flex items-center gap-1 rounded-full bg-[#FEF2F2] border border-[#DC2626]/30 px-2 py-0.5 text-[10px] font-semibold text-[#DC2626]">
              <AlertTriangle className="h-3 w-3" aria-hidden="true" />
              <span>{errorAndWarningCount} Finding(s)</span>
            </span>
          )}
        </div>

        {safeDiagnostics.length === 0 ? (
          <p className="text-[11px] text-[#0F766E]">
            No missing steps, unbalanced expressions, or structural graph bugs
            detected for this {DOMAIN_DISPLAY_LABELS[ir.domain]} board.
          </p>
        ) : (
          <div className="space-y-1.5">
            {safeDiagnostics.map((diag, index) => {
              const style = severityStyles(diag.severity);
              const Icon = style.Icon;
              const matchesSelected =
                selectedNodeId !== null && diag.nodeIds.includes(selectedNodeId);
              return (
                <div
                  key={`${diag.code}-${index}`}
                  className={`rounded-xl border p-2.5 transition-all ${style.card} ${
                    matchesSelected ? "ring-2 ring-[#1B2A4A]" : ""
                  }`}
                >
                  <div className="flex items-center justify-between gap-2">
                    <span
                      className={`inline-flex items-center gap-1 rounded-full px-2 py-0.5 text-[10px] font-semibold ${style.badge}`}
                    >
                      <Icon className="h-2.5 w-2.5" aria-hidden="true" />
                      <span>{diag.code}</span>
                    </span>
                    <div className="flex items-center gap-1.5">
                      {matchesSelected && (
                        <span className="rounded-full bg-[#1B2A4A] px-1.5 py-0.5 text-[9px] font-semibold text-white">
                          Selected
                        </span>
                      )}
                      {diag.nodeIds.length > 0 && (
                        <span className={`text-[10px] font-mono ${style.text}`}>
                          {diag.nodeIds.map((id) => `#${id}`).join(" ")}
                        </span>
                      )}
                    </div>
                  </div>
                  <p className={`mt-1 text-xs leading-snug font-medium ${style.text}`}>
                    {diag.message}
                  </p>
                </div>
              );
            })}
          </div>
        )}
      </section>

      {/* 8. Step-Run Walkthrough */}
      {!isEquationSheet && safeNodes.length > 0 && stepRun && (
        <section className="order-8 rounded-2xl border border-[#E2E8F0] bg-[#FFFFFF] p-3 shadow-xs space-y-2.5">
          <div className="flex items-center justify-between gap-2">
            <div className="min-w-0">
              <h3 className="text-xs font-semibold text-[#0F172A]">
                Step-Run Walkthrough
              </h3>
              <p className="text-[11px] text-[#64748B] truncate">
                {stepRun.statusMessage}
              </p>
            </div>

            <div className="inline-flex rounded-full border border-[#E2E8F0] bg-[#F6F7FB] p-0.5 shrink-0">
              {(["true", "false"] as const).map((choice) => (
                <button
                  key={choice}
                  type="button"
                  onClick={() => onToggleBranchChoice(choice)}
                  className={`rounded-full px-2 py-0.5 text-[10px] font-semibold transition-colors cursor-pointer ${
                    stepRun.branchChoice === choice
                      ? choice === "true"
                        ? "bg-[#0F766E] text-white"
                        : "bg-[#1B2A4A] text-white"
                      : "text-[#64748B]"
                  }`}
                >
                  {hasDecisions
                    ? choice === "true"
                      ? "True"
                      : "False"
                    : choice === "true"
                      ? "Path A"
                      : "Path B"}
                </button>
              ))}
            </div>
          </div>

          <div className="flex items-center gap-1.5">
            <button
              type="button"
              onClick={onStepPlayToggle}
              className={`flex-1 inline-flex items-center justify-center gap-1.5 rounded-xl px-3 py-2 text-xs font-semibold text-white cursor-pointer ${
                isAutoStepping ? "bg-[#0F766E]" : "bg-[#1B2A4A]"
              }`}
            >
              {isAutoStepping ? (
                <>
                  <Square className="h-3.5 w-3.5" aria-hidden="true" />
                  <span>Pause</span>
                </>
              ) : (
                <>
                  <Play className="h-3.5 w-3.5" aria-hidden="true" />
                  <span>Step Run</span>
                </>
              )}
            </button>

            <button
              type="button"
              onClick={onStepNext}
              disabled={stepRun.status !== "running"}
              className="inline-flex items-center justify-center gap-1 rounded-xl border border-[#E2E8F0] bg-[#FFFFFF] px-3 py-2 text-xs font-semibold text-[#0F172A] disabled:opacity-45 cursor-pointer"
            >
              <SkipForward className="h-3.5 w-3.5" aria-hidden="true" />
              <span>Next</span>
            </button>

            <button
              type="button"
              onClick={onStepReset}
              aria-label="Reset Step Run"
              className="inline-flex items-center justify-center rounded-xl border border-[#E2E8F0] bg-[#FFFFFF] p-2 text-[#64748B] hover:text-[#0F172A] cursor-pointer"
            >
              <RotateCcw className="h-3.5 w-3.5" aria-hidden="true" />
            </button>
          </div>

          {stepRun.trace.length > 0 && (
            <div className="max-h-28 overflow-y-auto rounded-xl border border-[#E2E8F0] bg-[#F6F7FB] p-2 space-y-1">
              {stepRun.trace.map((entry) => (
                <div
                  key={`${entry.step}-${entry.nodeId}`}
                  className="flex items-center justify-between gap-2 text-[11px]"
                >
                  <span className="font-mono text-[#64748B]">#{entry.step}</span>
                  <span className="flex-1 truncate text-[#0F172A]">
                    {entry.note}
                  </span>
                </div>
              ))}
            </div>
          )}
        </section>
      )}

      {/* 9. Progressive Disclosure: Collapsible Developer Artifacts & Export Accordion */}
      <section className="order-9 rounded-2xl border border-[#E2E8F0] bg-[#FFFFFF] shadow-xs overflow-hidden">
        <button
          type="button"
          onClick={() => setDevAccordionOpen((prev) => !prev)}
          aria-expanded={devAccordionOpen}
          className="w-full flex items-center justify-between px-3 py-2.5 text-left hover:bg-[#F6F7FB] transition-colors cursor-pointer"
        >
          <span className="inline-flex items-center gap-1.5 text-xs font-semibold text-[#0F172A]">
            <Code2 className="h-3.5 w-3.5 text-[#1B2A4A]" aria-hidden="true" />
            <span>Developer Artifacts & Export</span>
            <span className="text-[10px] font-normal text-[#64748B]">
              (Mermaid, Python, {hasSql ? "SQL, " : ""}GraphIR JSON)
            </span>
          </span>
          {devAccordionOpen ? (
            <ChevronUp className="h-4 w-4 text-[#64748B]" aria-hidden="true" />
          ) : (
            <ChevronDown className="h-4 w-4 text-[#64748B]" aria-hidden="true" />
          )}
        </button>

        {devAccordionOpen && (
          <div className="border-t border-[#E2E8F0] p-3 space-y-2.5">
            <div className="flex items-center justify-between gap-2 overflow-x-auto no-scrollbar">
              <div className="inline-flex rounded-full border border-[#E2E8F0] bg-[#F6F7FB] p-0.5">
                {drawerTabs.map((tab) => (
                  <button
                    key={tab.id}
                    type="button"
                    onClick={() => setDrawerTab(tab.id)}
                    className={`rounded-full px-2.5 py-1 text-[10px] font-semibold transition-colors whitespace-nowrap cursor-pointer ${
                      resolvedDrawerTab === tab.id
                        ? "bg-[#1B2A4A] text-white"
                        : "text-[#64748B] hover:text-[#0F172A]"
                    }`}
                  >
                    {tab.label}
                  </button>
                ))}
              </div>
            </div>

            <pre className="max-h-48 overflow-auto rounded-xl border border-[#E2E8F0] bg-[#F6F7FB] p-2.5 text-[11px] font-mono leading-relaxed text-[#0F172A]">
              <code>{activeDrawerContent}</code>
            </pre>

            <div className="flex flex-wrap items-center gap-1.5">
              <button
                type="button"
                onClick={() => void handleCopyDrawer()}
                className="inline-flex items-center gap-1 rounded-xl border border-[#E2E8F0] bg-[#FFFFFF] px-2.5 py-1.5 text-[11px] font-semibold text-[#0F172A] hover:bg-[#F6F7FB] cursor-pointer"
              >
                {copiedNotice ? (
                  <Check className="h-3 w-3 text-[#0F766E]" aria-hidden="true" />
                ) : (
                  <Copy className="h-3 w-3" aria-hidden="true" />
                )}
                <span>{copiedNotice ? "Copied" : "Copy"}</span>
              </button>

              <button
                type="button"
                onClick={() =>
                  downloadTextFile(
                    `${slugTitle}.md`,
                    markdownBundle,
                    "text/markdown;charset=utf-8",
                  )
                }
                className="inline-flex items-center gap-1 rounded-xl border border-[#E2E8F0] bg-[#F6F7FB] px-2.5 py-1.5 text-[11px] font-semibold text-[#1B2A4A] cursor-pointer"
              >
                <Download className="h-3 w-3" aria-hidden="true" />
                <span>.md</span>
              </button>

              <button
                type="button"
                disabled={!renderedSvg}
                onClick={() =>
                  downloadTextFile(
                    `${slugTitle}.svg`,
                    renderedSvg,
                    "image/svg+xml;charset=utf-8",
                  )
                }
                className="inline-flex items-center gap-1 rounded-xl border border-[#E2E8F0] bg-[#F6F7FB] px-2.5 py-1.5 text-[11px] font-semibold text-[#1B2A4A] disabled:opacity-40 cursor-pointer"
              >
                <Download className="h-3 w-3" aria-hidden="true" />
                <span>.svg</span>
              </button>

              {hasSql && (
                <button
                  type="button"
                  onClick={() =>
                    downloadTextFile(
                      `${slugTitle}.sql`,
                      ir.sqlDdl.trim(),
                      "application/sql;charset=utf-8",
                    )
                  }
                  className="inline-flex items-center gap-1 rounded-xl border border-[#E2E8F0] bg-[#F6F7FB] px-2.5 py-1.5 text-[11px] font-semibold text-[#1B2A4A] cursor-pointer"
                >
                  <Download className="h-3 w-3" aria-hidden="true" />
                  <span>.sql</span>
                </button>
              )}

              <button
                type="button"
                onClick={() =>
                  downloadTextFile(
                    `${slugTitle}.py`,
                    pythonCode,
                    "text/x-python;charset=utf-8",
                  )
                }
                className="inline-flex items-center gap-1 rounded-xl border border-[#E2E8F0] bg-[#F6F7FB] px-2.5 py-1.5 text-[11px] font-semibold text-[#1B2A4A] cursor-pointer"
              >
                <Download className="h-3 w-3" aria-hidden="true" />
                <span>.py</span>
              </button>

              <button
                type="button"
                onClick={() =>
                  downloadTextFile(
                    `${slugTitle}.json`,
                    JSON.stringify(ir, null, 2),
                    "application/json;charset=utf-8",
                  )
                }
                className="inline-flex items-center gap-1 rounded-xl border border-[#E2E8F0] bg-[#F6F7FB] px-2.5 py-1.5 text-[11px] font-semibold text-[#1B2A4A] cursor-pointer"
              >
                <Download className="h-3 w-3" aria-hidden="true" />
                <span>.json</span>
              </button>
            </div>
          </div>
        )}
      </section>
    </div>
  );
}
