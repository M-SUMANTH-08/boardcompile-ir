"use client";

import {
  Camera,
  GitCommitHorizontal,
  GitCompare,
  Mic,
  Send,
} from "lucide-react";
import type { BoardDiffResult } from "@/lib/compiler/diff";
import type { GraphIR } from "@/lib/compiler/schema";
import { MermaidDiagram } from "./MermaidDiagram";

interface BoardDiffTabProps {
  v1Ir: GraphIR | null;
  v2Ir: GraphIR | null;
  diff: BoardDiffResult | null;
  isApplyingEdit: boolean;
  editError: string | null;
  isSpeechSupported: boolean;
  isListening: boolean;
  transcript: string;
  onStartListening: () => void;
  onStopListening: () => void;
  onTranscriptChange: (value: string) => void;
  onApplyEdit: (overrideText: string) => Promise<void>;
  onGoToCapture: () => void;
}

export function BoardDiffTab({
  v1Ir,
  v2Ir,
  diff,
  isApplyingEdit,
  editError,
  isSpeechSupported,
  isListening,
  transcript,
  onStartListening,
  onStopListening,
  onTranscriptChange,
  onApplyEdit,
  onGoToCapture,
}: BoardDiffTabProps) {
  if (!v1Ir) {
    return (
      <div className="pb-4">
        <section className="rounded-2xl border border-[#E2E8F0] bg-[#FFFFFF] p-6 text-center shadow-xs space-y-2.5">
          <div className="mx-auto h-11 w-11 rounded-2xl border border-[#E2E8F0] bg-[#F6F7FB] flex items-center justify-center text-[#1B2A4A]">
            <GitCompare className="h-5 w-5" aria-hidden="true" />
          </div>
          <h2 className="text-xs font-semibold text-[#0F172A]">
            No Baseline Board Compiled
          </h2>
          <p className="text-[11px] text-[#64748B] leading-relaxed">
            Snap or upload a whiteboard first to create v1, then apply a spoken
            or typed edit (or scan a revised board) to inspect structural diffs.
          </p>
          <button
            type="button"
            onClick={onGoToCapture}
            className="inline-flex items-center gap-1.5 rounded-xl bg-[#1B2A4A] px-3.5 py-2 text-xs font-semibold text-white cursor-pointer"
          >
            <Camera className="h-3.5 w-3.5" aria-hidden="true" />
            <span>Open Scanner</span>
          </button>
        </section>
      </div>
    );
  }

  const handleSubmit = async (event: React.FormEvent) => {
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

  return (
    <div className="space-y-3 pb-4">
      <section className="rounded-2xl border border-[#E2E8F0] bg-[#FFFFFF] p-3 shadow-xs space-y-2.5">
        <div className="flex items-start justify-between gap-2">
          <div className="min-w-0">
            <h2 className="text-xs font-semibold text-[#0F172A]">
              Structural BoardDiff
            </h2>
            <p className="text-[11px] text-[#64748B] truncate">
              {v2Ir
                ? `Comparing v${v1Ir.version} → v${v2Ir.version} (${v2Ir.title})`
                : `Baseline v${v1Ir.version} (${v1Ir.title}) ready for revision`}
            </p>
          </div>
          <span className="shrink-0 inline-flex items-center gap-1 rounded-full border border-[#E2E8F0] bg-[#F6F7FB] px-2 py-0.5 text-[10px] font-semibold text-[#1B2A4A]">
            <GitCompare className="h-3 w-3" aria-hidden="true" />
            <span>
              {v2Ir ? `v${v1Ir.version} → v${v2Ir.version}` : `v${v1Ir.version}`}
            </span>
          </span>
        </div>

        <form onSubmit={(e) => void handleSubmit(e)} className="flex items-center gap-1.5">
          {isSpeechSupported && (
            <button
              type="button"
              disabled={isApplyingEdit}
              onClick={isListening ? onStopListening : onStartListening}
              aria-label={isListening ? "Stop voice capture" : "Start voice capture"}
              className={`shrink-0 inline-flex h-9 w-9 items-center justify-center rounded-xl border transition-colors cursor-pointer ${
                isListening
                  ? "border-[#0F766E] bg-[#0F766E] text-white"
                  : "border-[#E2E8F0] bg-[#F6F7FB] text-[#1B2A4A]"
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
            placeholder={`Edit v${(v2Ir ?? v1Ir).version} via voice or text...`}
            className="min-w-0 flex-1 rounded-xl border border-[#E2E8F0] bg-[#F6F7FB] px-3 py-2 text-xs text-[#0F172A] placeholder:text-[#94A3B8] focus:border-[#1B2A4A] focus:bg-[#FFFFFF] focus:outline-none"
          />
          <button
            type="submit"
            disabled={isApplyingEdit || !transcript.trim()}
            className="shrink-0 inline-flex items-center gap-1 rounded-xl bg-[#1B2A4A] px-3 py-2 text-xs font-semibold text-white disabled:opacity-45 cursor-pointer"
          >
            <Send className="h-3.5 w-3.5 text-[#14B8A6]" aria-hidden="true" />
            <span>
              {isApplyingEdit
                ? "Updating..."
                : `→ v${(v2Ir ?? v1Ir).version + 1}`}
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
      </section>

      {diff ? (
        <>
          <section className="rounded-2xl border border-[#E2E8F0] bg-[#FFFFFF] p-3 shadow-xs space-y-2.5">
            <div className="flex items-center justify-between gap-2">
              <h3 className="text-xs font-semibold text-[#0F172A]">
                Added & Removed Graph Elements
              </h3>
              <div className="flex items-center gap-2 text-[10px] font-semibold">
                <span className="text-[#0F766E]">
                  +{diff.addedNodes.length} nodes / +{diff.addedEdges.length} edges
                </span>
                <span className="text-[#DC2626]">
                  −{diff.removedNodes.length} nodes / −{diff.removedEdges.length} edges
                </span>
              </div>
            </div>

            <MermaidDiagram
              code={diff.mermaidDiff}
              ariaLabel="Structural GraphIR Diff Diagram"
            />
          </section>

          <section className="rounded-2xl border border-[#E2E8F0] bg-[#FFFFFF] p-3 shadow-xs space-y-2">
            <div className="flex items-center gap-1.5">
              <GitCommitHorizontal
                className="h-3.5 w-3.5 text-[#1B2A4A]"
                aria-hidden="true"
              />
              <h3 className="text-xs font-semibold text-[#0F172A]">
                Revision Changelog
              </h3>
            </div>

            <ul className="space-y-1.5">
              {diff.summaryLines.map((line, index) => {
                const isAdd = line.startsWith("+");
                const isRemove = line.startsWith("-");
                return (
                  <li
                    key={`${index}-${line}`}
                    className={`rounded-lg border px-2.5 py-1.5 text-[11px] font-mono ${
                      isAdd
                        ? "border-[#0F766E]/25 bg-[#F0FDFA] text-[#0F766E]"
                        : isRemove
                          ? "border-[#DC2626]/25 bg-[#FEF2F2] text-[#991B1B]"
                          : "border-[#E2E8F0] bg-[#F6F7FB] text-[#0F172A]"
                    }`}
                  >
                    {line}
                  </li>
                );
              })}
            </ul>
          </section>
        </>
      ) : (
        <section className="rounded-2xl border border-[#E2E8F0] bg-[#FFFFFF] p-5 text-center shadow-xs">
          <p className="text-xs font-semibold text-[#0F172A]">
            No v2 Revision Yet
          </p>
          <p className="mt-1 text-[11px] text-[#64748B]">
            Apply a voice or text edit above—or enable{" "}
            <strong>Compare next photo against v1</strong> in Capture—to view real{" "}
            <span className="font-mono text-[#0F766E]">+</span> added and{" "}
            <span className="font-mono text-[#DC2626]">−</span> removed nodes
            and edges.
          </p>
        </section>
      )}
    </div>
  );
}
