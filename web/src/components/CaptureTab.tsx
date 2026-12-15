"use client";

import { useMemo, useRef, useState } from "react";
import {
  AlertCircle,
  Camera,
  ChevronDown,
  ChevronUp,
  Crop,
  Eye,
  EyeOff,
  GitCompare,
  ImageUp,
  Mic,
  RefreshCw,
  RotateCcw,
  SlidersHorizontal,
  Sparkles,
  Square,
  ZoomIn,
} from "lucide-react";
import type {
  CameraZoomLevel,
  CapturedBoardPhoto,
} from "@/hooks/useBoardCapture";
import type { BoardDiffResult } from "@/lib/compiler/diff";
import type {
  DiagnosticSeverity,
  GraphIR,
} from "@/lib/compiler/schema";
import { mapNormalizedBBoxFromCropToFull } from "@/lib/vision/autoCropBoard";
import {
  DEFAULT_BOARD_CORNERS,
  projectBBoxToRawQuad,
  projectPointToRaw,
  type BoardCorners,
  type Point2D,
} from "@/lib/vision/boardCleanup";

interface CaptureTabProps {
  videoRef: React.RefObject<HTMLVideoElement | null>;
  isCameraSupported: boolean;
  isCameraActive: boolean;
  isStartingCamera: boolean;
  cameraError: string | null;
  zoomLevel: CameraZoomLevel;
  nativeZoomSupported: boolean;
  capturedPhoto: CapturedBoardPhoto | null;
  corners: BoardCorners;
  compiledCorners: BoardCorners | null;
  compiledWithDeskew: boolean;
  compiledWithAutoCrop: boolean;
  autoCropEnabled: boolean;
  onToggleAutoCrop: () => void;
  isCompiling: boolean;
  scanPhaseLabel: string;
  compileError: string | null;
  isSpeechSupported: boolean;
  isListening: boolean;
  transcript: string;
  interimTranscript: string;
  speechError: string | null;
  currentIr: GraphIR | null;
  boardDiff: BoardDiffResult | null;
  compareAsRevision: boolean;
  onToggleCompareAsRevision: (enabled: boolean) => void;
  onStartCamera: () => Promise<void>;
  onStopCamera: () => void;
  onSetZoomLevel: (zoom: CameraZoomLevel) => Promise<void>;
  onSnapAndCompile: () => Promise<void>;
  onUploadAndCompile: (file: File) => Promise<void>;
  onDeskewAndRecompile: () => Promise<void>;
  onRetryCompile: () => Promise<void>;
  onClearPhoto: () => void;
  onCornersChange: (corners: BoardCorners) => void;
  onTranscriptChange: (value: string) => void;
  onStartListening: () => void;
  onStopListening: () => void;
}

const CORNER_LABELS = ["TL", "TR", "BR", "BL"] as const;
const DOMAIN_PILLS = [
  "Biology",
  "Business",
  "Software",
  "Database",
  "Math",
  "General",
] as const;

function clampNorm(value: number): number {
  return Math.min(0.98, Math.max(0.02, value));
}

function quadToPointsString(quad: BoardCorners): string {
  return quad.map((pt) => `${pt.x * 100},${pt.y * 100}`).join(" ");
}

function quadCentroid(quad: BoardCorners): Point2D {
  return {
    x: (quad[0].x + quad[1].x + quad[2].x + quad[3].x) * 0.25,
    y: (quad[0].y + quad[1].y + quad[2].y + quad[3].y) * 0.25,
  };
}

function bboxToRectQuad(bbox: [number, number, number, number]): BoardCorners {
  const [x, y, w, h] = bbox;
  return [
    { x, y },
    { x: x + w, y },
    { x: x + w, y: y + h },
    { x, y: y + h },
  ];
}

export function CaptureTab({
  videoRef,
  isCameraSupported,
  isCameraActive,
  isStartingCamera,
  cameraError,
  zoomLevel,
  nativeZoomSupported,
  capturedPhoto,
  corners,
  compiledCorners,
  compiledWithDeskew,
  compiledWithAutoCrop,
  autoCropEnabled,
  onToggleAutoCrop,
  isCompiling,
  scanPhaseLabel,
  compileError,
  isSpeechSupported,
  isListening,
  transcript,
  interimTranscript,
  speechError,
  currentIr,
  boardDiff,
  compareAsRevision,
  onToggleCompareAsRevision,
  onStartCamera,
  onStopCamera,
  onSetZoomLevel,
  onSnapAndCompile,
  onUploadAndCompile,
  onDeskewAndRecompile,
  onRetryCompile,
  onClearPhoto,
  onCornersChange,
  onTranscriptChange,
  onStartListening,
  onStopListening,
}: CaptureTabProps) {
  const stageRef = useRef<HTMLDivElement | null>(null);
  const fileInputRef = useRef<HTMLInputElement | null>(null);

  const [draggingCornerIndex, setDraggingCornerIndex] = useState<number | null>(
    null,
  );
  const [arOverlayEnabled, setArOverlayEnabled] = useState(true);
  const [perspectiveOpen, setPerspectiveOpen] = useState(false);
  const [voiceNoteOpen, setVoiceNoteOpen] = useState(false);
  const [uploadError, setUploadError] = useState<string | null>(null);

  const showCroppedView = Boolean(
    capturedPhoto &&
      !perspectiveOpen &&
      autoCropEnabled &&
      capturedPhoto.trimmedPercent > 0,
  );
  const displayedImageUrl = capturedPhoto
    ? showCroppedView
      ? capturedPhoto.croppedImageUrl
      : capturedPhoto.originalImageUrl
    : "";
  const displayedW = capturedPhoto
    ? showCroppedView
      ? capturedPhoto.croppedWidth
      : capturedPhoto.width
    : 4;
  const displayedH = capturedPhoto
    ? showCroppedView
      ? capturedPhoto.croppedHeight
      : capturedPhoto.height
    : 3;

  const arProjections = useMemo(() => {
    if (
      isCameraActive ||
      !capturedPhoto ||
      !arOverlayEnabled ||
      !currentIr ||
      isCompiling
    ) {
      return { nodeBoxes: [], fixArrows: [] };
    }

    try {
      const severityByNode = new Map<string, DiagnosticSeverity>();
      for (const diag of currentIr.diagnostics) {
        for (const nodeId of diag.nodeIds) {
          const existing = severityByNode.get(nodeId);
          if (
            !existing ||
            diag.severity === "ERROR" ||
            (diag.severity === "WARNING" && existing === "INFO")
          ) {
            severityByNode.set(nodeId, diag.severity);
          }
        }
      }

      const addedNodeIds = new Set(
        (boardDiff?.addedNodes ?? []).map((n) => n.id),
      );
      const useHomography = compiledWithDeskew && compiledCorners !== null;

      const normalizeForView = (
        rawBBox: [number, number, number, number],
      ): [number, number, number, number] => {
        if (compiledWithAutoCrop && !showCroppedView && !useHomography) {
          return mapNormalizedBBoxFromCropToFull(rawBBox, capturedPhoto.cropRegion);
        }
        return rawBBox;
      };

      const projectBox = (bbox: [number, number, number, number]): BoardCorners => {
        const mapped = normalizeForView(bbox);
        return useHomography
          ? projectBBoxToRawQuad(mapped, compiledCorners)
          : bboxToRectQuad(mapped);
      };

      const projectCenter = (bbox: [number, number, number, number]): Point2D => {
        const mapped = normalizeForView(bbox);
        const cx = mapped[0] + mapped[2] * 0.5;
        const cy = mapped[1] + mapped[3] * 0.5;
        return useHomography
          ? projectPointToRaw(cx, cy, compiledCorners)
          : { x: cx, y: cy };
      };

      const nodeBoxes = currentIr.nodes
        .filter((node) => node.bbox !== undefined)
        .map((node) => {
          const quad = projectBox(node.bbox!);
          const center = quadCentroid(quad);
          const severity = severityByNode.get(node.id) ?? null;
          const isAdded = addedNodeIds.has(node.id);
          return {
            id: node.id,
            label: isAdded ? `+ ${node.label}` : node.label,
            quad,
            center,
            severity,
            isAdded,
          };
        });

      const nodeMap = new Map(currentIr.nodes.map((node) => [node.id, node]));
      const fixArrows = (boardDiff?.addedEdges ?? [])
        .map((edge, idx) => {
          const fromNode = nodeMap.get(edge.from);
          const toNode = nodeMap.get(edge.to);
          if (!fromNode?.bbox || !toNode?.bbox) {
            return null;
          }
          return {
            id: `${edge.from}-${edge.to}-${idx}`,
            fromPt: projectCenter(fromNode.bbox),
            toPt: projectCenter(toNode.bbox),
          };
        })
        .filter((item): item is NonNullable<typeof item> => item !== null);

      return { nodeBoxes, fixArrows };
    } catch {
      return { nodeBoxes: [], fixArrows: [] };
    }
  }, [
    arOverlayEnabled,
    boardDiff,
    capturedPhoto,
    compiledCorners,
    compiledWithAutoCrop,
    compiledWithDeskew,
    currentIr,
    isCameraActive,
    isCompiling,
    showCroppedView,
  ]);

  const updateCornerFromPointer = (
    cornerIndex: number,
    clientX: number,
    clientY: number,
  ) => {
    const stage = stageRef.current;
    if (!stage) {
      return;
    }
    const rect = stage.getBoundingClientRect();
    if (rect.width <= 0 || rect.height <= 0) {
      return;
    }

    const nx = clampNorm((clientX - rect.left) / rect.width);
    const ny = clampNorm((clientY - rect.top) / rect.height);

    const updated: BoardCorners = [
      { ...corners[0] },
      { ...corners[1] },
      { ...corners[2] },
      { ...corners[3] },
    ];
    updated[cornerIndex] = { x: nx, y: ny };
    onCornersChange(updated);
  };

  const handleCornerPointerDown = (
    cornerIndex: number,
    event: React.PointerEvent<HTMLButtonElement>,
  ) => {
    event.preventDefault();
    event.stopPropagation();
    event.currentTarget.setPointerCapture(event.pointerId);
    setDraggingCornerIndex(cornerIndex);
  };

  const handleCornerPointerMove = (
    cornerIndex: number,
    event: React.PointerEvent<HTMLButtonElement>,
  ) => {
    if (draggingCornerIndex !== cornerIndex) {
      return;
    }
    updateCornerFromPointer(cornerIndex, event.clientX, event.clientY);
  };

  const handleCornerPointerUp = (
    cornerIndex: number,
    event: React.PointerEvent<HTMLButtonElement>,
  ) => {
    if (draggingCornerIndex === cornerIndex) {
      updateCornerFromPointer(cornerIndex, event.clientX, event.clientY);
      setDraggingCornerIndex(null);
    }
  };

  const handleFileInputChange = async (
    event: React.ChangeEvent<HTMLInputElement>,
  ) => {
    const file = event.target.files?.[0];
    event.target.value = "";
    if (!file) {
      return;
    }
    setUploadError(null);
    setPerspectiveOpen(false);
    try {
      onStopCamera();
      await onUploadAndCompile(file);
    } catch (error: unknown) {
      setUploadError(
        error instanceof Error ? error.message : "Failed to load image file.",
      );
    }
  };

  const stageAspectStyle =
    !isCameraActive && capturedPhoto
      ? {
          aspectRatio: `${displayedW} / ${displayedH}`,
        }
      : { aspectRatio: "4 / 3" };

  return (
    <div className="space-y-3 pb-4">
      <section className="rounded-2xl border border-[#E2E8F0] bg-[#FFFFFF] p-2.5 shadow-xs space-y-2.5">
        <div className="flex items-center justify-between gap-2 px-0.5 flex-wrap">
          <div className="flex items-center gap-1.5 min-w-0">
            <span className="text-xs font-semibold text-[#0F172A] truncate">
              {isCameraActive
                ? "Rear Camera Viewfinder"
                : capturedPhoto
                  ? currentIr
                    ? "Captured Board · AR Overlay"
                    : "Captured Board"
                  : "Whiteboard Scanner"}
            </span>
            {capturedPhoto && !isCameraActive && (
              <span className="shrink-0 rounded-full bg-[#F6F7FB] border border-[#E2E8F0] px-2 py-0.5 text-[10px] font-medium text-[#64748B]">
                {displayedW}×{displayedH}
              </span>
            )}
          </div>

          <div className="flex items-center gap-1.5 shrink-0">
            {capturedPhoto &&
              !isCameraActive &&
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
            {isCameraActive && (
              <div className="inline-flex items-center rounded-full border border-[#E2E8F0] bg-[#F6F7FB] p-0.5">
                {([1, 3] as const).map((zoom) => {
                  const active = zoomLevel === zoom;
                  return (
                    <button
                      key={zoom}
                      type="button"
                      onClick={() => void onSetZoomLevel(zoom)}
                      className={`rounded-full px-2 py-0.5 text-[10px] font-semibold transition-colors cursor-pointer ${
                        active
                          ? "bg-[#1B2A4A] text-white"
                          : "text-[#64748B] hover:text-[#0F172A]"
                      }`}
                    >
                      {zoom}x
                    </button>
                  );
                })}
              </div>
            )}

            {capturedPhoto && !isCameraActive && currentIr && (
              <button
                type="button"
                onClick={() => setArOverlayEnabled((prev) => !prev)}
                aria-pressed={arOverlayEnabled}
                className={`inline-flex items-center gap-1 rounded-full border px-2 py-0.5 text-[10px] font-semibold transition-colors cursor-pointer ${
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
            )}
          </div>
        </div>

        {/* Stage: Live Video, Captured Photo + AR, or Clean Empty State */}
        <div
          ref={stageRef}
          style={stageAspectStyle}
          className="relative w-full max-h-[52dvh] mx-auto overflow-hidden rounded-xl border border-[#E2E8F0] bg-[#F6F7FB] select-none"
        >
          {/* Live Camera Stream (no fake AR overlays over live camera feed) */}
          <video
            ref={videoRef}
            playsInline
            muted
            autoPlay
            className={`h-full w-full object-cover transition-transform duration-200 ${
              isCameraActive ? "block" : "hidden"
            } ${
              zoomLevel === 3 && !nativeZoomSupported ? "scale-[3]" : "scale-100"
            }`}
          />

          {isCameraActive && (
            <div className="pointer-events-none absolute inset-x-2.5 bottom-2.5 flex items-center justify-between">
              <span className="inline-flex items-center gap-1 rounded-full bg-[#1B2A4A]/85 px-2.5 py-1 text-[10px] font-medium text-white backdrop-blur-xs">
                <ZoomIn className="h-3 w-3" aria-hidden="true" />
                {zoomLevel === 3
                  ? nativeZoomSupported
                    ? "3x Optical/Hardware"
                    : "3x Crisp Crop"
                  : "1x Wide"}
              </span>
            </div>
          )}

          {/* Captured / Uploaded Photo + Real Compiled AR BBox Overlay */}
          {!isCameraActive && capturedPhoto && (
            <>
              {/* eslint-disable-next-line @next/next/no-img-element */}
              <img
                src={displayedImageUrl}
                alt="Captured whiteboard"
                className="h-full w-full object-fill pointer-events-none transition-opacity ease-origin duration-300"
              />

              <svg
                viewBox="0 0 100 100"
                preserveAspectRatio="none"
                className="pointer-events-none absolute inset-0 h-full w-full"
              >
                <defs>
                  <marker
                    id="ar-fix-arrow"
                    viewBox="0 0 10 10"
                    refX="8"
                    refY="5"
                    markerWidth="5"
                    markerHeight="5"
                    orient="auto-start-reverse"
                  >
                    <path d="M 0 1 L 10 5 L 0 9 z" fill="#0F766E" />
                  </marker>
                </defs>

                {perspectiveOpen && (
                  <polygon
                    points={quadToPointsString(corners)}
                    fill="rgba(27, 42, 74, 0.06)"
                    stroke="#1B2A4A"
                    strokeWidth="0.65"
                    strokeDasharray="1.8 1.2"
                  />
                )}

                {arProjections.nodeBoxes.map((box) => {
                  const stroke =
                    box.severity === "ERROR"
                      ? "#DC2626"
                      : box.severity === "WARNING"
                        ? "#D97706"
                        : box.isAdded
                          ? "#0F766E"
                          : "#1B2A4A";
                  const fill =
                    box.severity === "ERROR"
                      ? "rgba(220, 38, 38, 0.14)"
                      : box.severity === "WARNING"
                        ? "rgba(217, 119, 6, 0.12)"
                        : box.isAdded
                          ? "rgba(15, 118, 110, 0.14)"
                          : "rgba(27, 42, 74, 0.05)";
                  return (
                    <polygon
                      key={box.id}
                      points={quadToPointsString(box.quad)}
                      fill={fill}
                      stroke={stroke}
                      strokeWidth={box.severity || box.isAdded ? "0.7" : "0.45"}
                      strokeDasharray={box.isAdded ? "1.5 1" : undefined}
                    />
                  );
                })}

                {arProjections.fixArrows.map((arrow) => (
                  <line
                    key={arrow.id}
                    x1={arrow.fromPt.x * 100}
                    y1={arrow.fromPt.y * 100}
                    x2={arrow.toPt.x * 100}
                    y2={arrow.toPt.y * 100}
                    stroke="#0F766E"
                    strokeWidth="0.65"
                    strokeDasharray="1.6 1"
                    markerEnd="url(#ar-fix-arrow)"
                  />
                ))}
              </svg>

              {arOverlayEnabled && arProjections.nodeBoxes.length > 0 && (
                <div className="pointer-events-none absolute inset-0">
                  {arProjections.nodeBoxes.map((box) => {
                    const badgeBg =
                      box.severity === "ERROR"
                        ? "bg-[#DC2626] text-white"
                        : box.severity === "WARNING"
                          ? "bg-[#D97706] text-white"
                          : box.isAdded
                            ? "bg-[#0F766E] text-white"
                            : "bg-[#1B2A4A]/85 text-white";
                    return (
                      <div
                        key={`${box.id}-badge`}
                        style={{
                          left: `${Math.min(84, Math.max(16, box.center.x * 100))}%`,
                          top: `${Math.min(92, Math.max(6, box.quad[0].y * 100))}%`,
                        }}
                        className={`absolute -translate-x-1/2 -translate-y-full rounded-full px-1.5 py-0.5 text-[9px] font-semibold shadow-xs whitespace-nowrap max-w-[140px] truncate ${badgeBg}`}
                      >
                        {box.label}
                      </div>
                    );
                  })}
                </div>
              )}

              {/* Optional 4-Corner Handles (visible ONLY when "Adjust Perspective" drawer is expanded) */}
              {perspectiveOpen &&
                corners.map((corner, idx) => (
                  <button
                    key={CORNER_LABELS[idx]}
                    type="button"
                    aria-label={`Drag ${CORNER_LABELS[idx]} board corner`}
                    onPointerDown={(e) => handleCornerPointerDown(idx, e)}
                    onPointerMove={(e) => handleCornerPointerMove(idx, e)}
                    onPointerUp={(e) => handleCornerPointerUp(idx, e)}
                    onPointerCancel={(e) => handleCornerPointerUp(idx, e)}
                    style={{
                      left: `${corner.x * 100}%`,
                      top: `${corner.y * 100}%`,
                    }}
                    className={`absolute -translate-x-1/2 -translate-y-1/2 touch-none h-6 w-6 rounded-full border-2 border-white flex items-center justify-center text-[8px] font-bold text-white shadow-sm transition-transform cursor-grab active:cursor-grabbing ${
                      draggingCornerIndex === idx
                        ? "scale-125 bg-[#0F766E]"
                        : "bg-[#1B2A4A]"
                    }`}
                  >
                    {CORNER_LABELS[idx]}
                  </button>
                ))}

              {isCompiling && (
                <div className="pointer-events-none absolute inset-0 overflow-hidden bg-[#0F172A]/10 backdrop-blur-[0.5px]">
                  <div className="animate-laser-scan absolute left-0 right-0 h-0.5 bg-[#10B981] shadow-[0_0_14px_3px_rgba(16,185,129,0.75)]" />
                  <div className="animate-laser-scan absolute left-0 right-0 h-14 -translate-y-full bg-gradient-to-t from-[#10B981]/25 to-transparent" />
                  <div className="absolute bottom-3 left-1/2 -translate-x-1/2 flex items-center gap-2 rounded-full bg-[#1B2A4A]/95 px-3.5 py-1.5 shadow-sm">
                    <span className="h-2 w-2 rounded-full bg-[#10B981] animate-ping" />
                    <span className="text-[11px] font-semibold text-white whitespace-nowrap">
                      {scanPhaseLabel}
                    </span>
                  </div>
                </div>
              )}
            </>
          )}

          {/* Clean Initial Empty State */}
          {!isCameraActive && !capturedPhoto && (
            <div className="flex h-full w-full flex-col items-center justify-center px-5 text-center">
              <div className="h-11 w-11 rounded-2xl border border-[#E2E8F0] bg-[#FFFFFF] flex items-center justify-center text-[#1B2A4A] shadow-2xs">
                <Camera className="h-5 w-5" aria-hidden="true" />
              </div>
              <p className="mt-2.5 text-xs font-semibold text-[#0F172A]">
                Ready — Snap or Upload Any Board
              </p>
              <p className="mt-1 text-[11px] leading-relaxed text-[#64748B]">
                1-step live Gemini extraction across any subject with zero
                placeholder diagrams.
              </p>
              <div className="mt-2.5 flex flex-wrap items-center justify-center gap-1">
                {DOMAIN_PILLS.map((domain) => (
                  <span
                    key={domain}
                    className="rounded-full border border-[#E2E8F0] bg-[#FFFFFF] px-2 py-0.5 text-[9px] font-medium text-[#64748B]"
                  >
                    {domain}
                  </span>
                ))}
              </div>
            </div>
          )}
        </div>

        {/* Primary 1-Step Camera / Upload Toolbar */}
        <div className="flex flex-wrap items-center gap-1.5">
          {isCameraActive ? (
            <>
              <button
                type="button"
                disabled={isCompiling}
                onClick={() => void onSnapAndCompile()}
                className="flex-1 inline-flex items-center justify-center gap-1.5 rounded-xl bg-[#1B2A4A] px-3 py-2.5 text-xs font-semibold text-white hover:bg-[#1B2A4A]/95 disabled:opacity-50 cursor-pointer"
              >
                <Sparkles className="h-3.5 w-3.5 text-[#14B8A6]" aria-hidden="true" />
                <span>{isCompiling ? "Compiling..." : "Snap & Compile"}</span>
              </button>
              <button
                type="button"
                onClick={onStopCamera}
                className="inline-flex items-center justify-center gap-1 rounded-xl border border-[#E2E8F0] bg-[#FFFFFF] px-3 py-2.5 text-xs font-medium text-[#0F172A] cursor-pointer"
              >
                <Square className="h-3.5 w-3.5" aria-hidden="true" />
                <span>Cancel</span>
              </button>
            </>
          ) : (
            <>
              <button
                type="button"
                disabled={!isCameraSupported || isStartingCamera || isCompiling}
                onClick={() => void onStartCamera()}
                className="flex-1 inline-flex items-center justify-center gap-1.5 rounded-xl bg-[#1B2A4A] px-3 py-2.5 text-xs font-semibold text-white hover:bg-[#1B2A4A]/95 disabled:opacity-50 cursor-pointer"
              >
                <Camera className="h-3.5 w-3.5" aria-hidden="true" />
                <span>
                  {isStartingCamera
                    ? "Starting Camera..."
                    : capturedPhoto
                      ? "Retake Photo"
                      : "Snap Photo"}
                </span>
              </button>

              <button
                type="button"
                disabled={isCompiling}
                onClick={() => fileInputRef.current?.click()}
                className="flex-1 inline-flex items-center justify-center gap-1.5 rounded-xl border border-[#1B2A4A]/25 bg-[#FFFFFF] px-3 py-2.5 text-xs font-semibold text-[#1B2A4A] hover:bg-[#F6F7FB] disabled:opacity-50 cursor-pointer"
              >
                <ImageUp className="h-3.5 w-3.5 text-[#0F766E]" aria-hidden="true" />
                <span>Upload Board</span>
              </button>

              {capturedPhoto && (
                <button
                  type="button"
                  disabled={isCompiling}
                  onClick={() => {
                    setPerspectiveOpen(false);
                    onClearPhoto();
                  }}
                  className="inline-flex items-center justify-center rounded-xl border border-[#E2E8F0] bg-[#FFFFFF] px-2.5 py-2.5 text-[11px] font-medium text-[#64748B] hover:text-[#DC2626] disabled:opacity-50 cursor-pointer"
                >
                  Clear
                </button>
              )}
            </>
          )}

          <input
            ref={fileInputRef}
            type="file"
            accept="image/*"
            onChange={(e) => void handleFileInputChange(e)}
            className="hidden"
          />
        </div>

        {/* Optional Revision Compare Toggle when a previous IR already exists */}
        {currentIr && !isCameraActive && (
          <label className="flex items-center justify-between gap-2 rounded-xl border border-[#E2E8F0] bg-[#F6F7FB] px-3 py-2 text-[11px] cursor-pointer">
            <span className="inline-flex items-center gap-1.5 font-medium text-[#0F172A]">
              <GitCompare className="h-3.5 w-3.5 text-[#0F766E]" aria-hidden="true" />
              <span>Compare next photo against v{currentIr.version} (BoardDiff)</span>
            </span>
            <input
              type="checkbox"
              checked={compareAsRevision}
              onChange={(e) => onToggleCompareAsRevision(e.target.checked)}
              className="h-4 w-4 accent-[#0F766E] rounded cursor-pointer"
            />
          </label>
        )}

        {(cameraError || uploadError) && (
          <div className="rounded-xl border border-[#DC2626]/30 bg-[#FEF2F2] px-3 py-2 text-[11px] text-[#991B1B]">
            {cameraError ?? uploadError}
          </div>
        )}

        {compileError && (
          <div
            role="alert"
            className="rounded-xl border border-[#DC2626]/40 bg-[#FEF2F2] p-2.5 text-[11px] text-[#991B1B] space-y-2"
          >
            <div className="flex items-start gap-2">
              <AlertCircle className="h-4 w-4 shrink-0 text-[#DC2626] mt-0.5" aria-hidden="true" />
              <div className="min-w-0 flex-1">
                <p className="font-semibold">Compilation Error</p>
                <p className="mt-0.5 break-words">{compileError}</p>
              </div>
            </div>
            {capturedPhoto && !isCompiling && (
              <button
                type="button"
                onClick={() => void onRetryCompile()}
                className="inline-flex items-center gap-1 rounded-lg bg-[#DC2626] px-2.5 py-1 text-[11px] font-semibold text-white cursor-pointer"
              >
                <RefreshCw className="h-3 w-3" aria-hidden="true" />
                <span>Retry Compile</span>
              </button>
            )}
          </div>
        )}
      </section>

      {/* Optional Collapsible "Adjust Perspective" Drawer (Non-blocking) */}
      {capturedPhoto && !isCameraActive && (
        <section className="rounded-2xl border border-[#E2E8F0] bg-[#FFFFFF] shadow-xs overflow-hidden">
          <button
            type="button"
            onClick={() => setPerspectiveOpen((prev) => !prev)}
            aria-expanded={perspectiveOpen}
            className="w-full flex items-center justify-between px-3 py-2.5 text-left hover:bg-[#F6F7FB] transition-colors cursor-pointer"
          >
            <span className="inline-flex items-center gap-1.5 text-xs font-semibold text-[#0F172A]">
              <SlidersHorizontal className="h-3.5 w-3.5 text-[#1B2A4A]" aria-hidden="true" />
              <span>Adjust Perspective</span>
              <span className="text-[10px] font-normal text-[#64748B]">
                (Optional 4-corner deskew)
              </span>
            </span>
            {perspectiveOpen ? (
              <ChevronUp className="h-4 w-4 text-[#64748B]" aria-hidden="true" />
            ) : (
              <ChevronDown className="h-4 w-4 text-[#64748B]" aria-hidden="true" />
            )}
          </button>

          {perspectiveOpen && (
            <div className="border-t border-[#E2E8F0] px-3 py-2.5 space-y-2">
              <p className="text-[11px] text-[#64748B]">
                Drag the TL, TR, BR, BL handles onto the whiteboard corners,
                then flatten glare and recompile.
              </p>
              <div className="flex items-center gap-2">
                <button
                  type="button"
                  disabled={isCompiling}
                  onClick={() => void onDeskewAndRecompile()}
                  className="flex-1 inline-flex items-center justify-center gap-1.5 rounded-xl bg-[#0F766E] px-3 py-2 text-xs font-semibold text-white hover:bg-[#0F766E]/90 disabled:opacity-50 cursor-pointer"
                >
                  <Sparkles className="h-3.5 w-3.5" aria-hidden="true" />
                  <span>{isCompiling ? "Deskewing..." : "Deskew & Recompile"}</span>
                </button>
                <button
                  type="button"
                  onClick={() => onCornersChange(DEFAULT_BOARD_CORNERS)}
                  className="inline-flex items-center gap-1 rounded-xl border border-[#E2E8F0] bg-[#FFFFFF] px-2.5 py-2 text-[11px] font-medium text-[#64748B] hover:text-[#0F172A] cursor-pointer"
                >
                  <RotateCcw className="h-3.5 w-3.5" aria-hidden="true" />
                  <span>Reset</span>
                </button>
              </div>
            </div>
          )}
        </section>
      )}

      {/* Optional Pre-Capture Voice/Text Guidance Drawer */}
      <section className="rounded-2xl border border-[#E2E8F0] bg-[#FFFFFF] shadow-xs overflow-hidden">
        <button
          type="button"
          onClick={() => setVoiceNoteOpen((prev) => !prev)}
          aria-expanded={voiceNoteOpen}
          className="w-full flex items-center justify-between px-3 py-2.5 text-left hover:bg-[#F6F7FB] transition-colors cursor-pointer"
        >
          <span className="inline-flex items-center gap-1.5 text-xs font-semibold text-[#0F172A]">
            <Mic className="h-3.5 w-3.5 text-[#0F766E]" aria-hidden="true" />
            <span>Voice / Text Context Note</span>
            {transcript.trim() && (
              <span className="rounded-full bg-[#F0FDFA] border border-[#0F766E]/30 px-1.5 py-0.5 text-[9px] font-semibold text-[#0F766E]">
                Active
              </span>
            )}
          </span>
          {voiceNoteOpen ? (
            <ChevronUp className="h-4 w-4 text-[#64748B]" aria-hidden="true" />
          ) : (
            <ChevronDown className="h-4 w-4 text-[#64748B]" aria-hidden="true" />
          )}
        </button>

        {voiceNoteOpen && (
          <div className="border-t border-[#E2E8F0] p-3 space-y-2">
            <p className="text-[11px] text-[#64748B]">
              Optional instruction bundled automatically when you snap or upload
              a board.
            </p>
            <textarea
              rows={2}
              value={transcript}
              onChange={(e) => onTranscriptChange(e.target.value)}
              placeholder="Optional note or verbal override before scanning..."
              className="w-full rounded-xl border border-[#E2E8F0] bg-[#F6F7FB] px-3 py-2 text-xs text-[#0F172A] placeholder:text-[#94A3B8] focus:border-[#1B2A4A] focus:bg-[#FFFFFF] focus:outline-none resize-none"
            />
            {interimTranscript && (
              <p className="text-[11px] text-[#0F766E] italic">
                Hearing: “{interimTranscript}”
              </p>
            )}
            {speechError && (
              <p className="text-[11px] text-[#DC2626]">{speechError}</p>
            )}
            <div className="flex items-center gap-2">
              <button
                type="button"
                disabled={!isSpeechSupported}
                onClick={isListening ? onStopListening : onStartListening}
                className={`inline-flex items-center gap-1.5 rounded-xl px-3 py-1.5 text-xs font-semibold text-white disabled:opacity-45 cursor-pointer ${
                  isListening ? "bg-[#0F766E]" : "bg-[#1B2A4A]"
                }`}
              >
                <Mic
                  className={`h-3.5 w-3.5 ${isListening ? "animate-pulse" : ""}`}
                  aria-hidden="true"
                />
                <span>{isListening ? "Stop Mic" : "Dictate Note"}</span>
              </button>
              {transcript.trim() && (
                <button
                  type="button"
                  onClick={() => onTranscriptChange("")}
                  className="rounded-xl border border-[#E2E8F0] px-2.5 py-1.5 text-[11px] font-medium text-[#64748B] hover:text-[#0F172A] cursor-pointer"
                >
                  Clear Note
                </button>
              )}
            </div>
          </div>
        )}
      </section>
    </div>
  );
}
