"use client";

import { Activity, Cpu, Layers, ShieldCheck } from "lucide-react";

export interface TelemetryMetrics {
  deskewMs: number | null;
  irExtractMs: number | null;
  typedIrMs: number | null;
  linterCodegenMs: number | null;
  sqliteVerifyMs: number | null;
  runtimeMs: number | null;
  lastModeLabel: string;
}

interface SiliconTabProps {
  telemetry: TelemetryMetrics;
}

function formatMs(value: number | null): string {
  return value === null ? "—" : `${value} ms`;
}

export function SiliconTab({ telemetry }: SiliconTabProps) {
  const stages = [
    {
      label: "1. Vision Lexer",
      ms: telemetry.irExtractMs,
      color: "bg-[#1B2A4A]",
    },
    {
      label: "2. Typed GraphIR",
      ms: telemetry.typedIrMs,
      color: "bg-[#0EA5E9]",
    },
    {
      label: "3. Deterministic Linter",
      ms: telemetry.linterCodegenMs,
      color: "bg-[#334155]",
    },
    {
      label: "4. Runtime Execution",
      ms: telemetry.sqliteVerifyMs ?? telemetry.runtimeMs,
      color: "bg-[#0F766E]",
    },
  ];

  const totalMeasuredMs = stages.reduce(
    (sum, stage) => sum + (stage.ms ?? 0),
    0,
  );

  return (
    <div className="space-y-3 pb-4">
      <section className="rounded-2xl border border-[#E2E8F0] bg-[#FFFFFF] p-3 shadow-xs space-y-2.5">
        <div className="flex items-center justify-between gap-2">
          <div className="flex items-center gap-1.5">
            <Activity className="h-4 w-4 text-[#0F766E]" aria-hidden="true" />
            <h2 className="text-xs font-semibold text-[#0F172A]">
              4-Stage Pipeline Telemetry
            </h2>
          </div>
          <span className="rounded-full border border-[#E2E8F0] bg-[#F6F7FB] px-2 py-0.5 text-[10px] font-medium text-[#64748B]">
            {telemetry.lastModeLabel}
          </span>
        </div>

        <div className="grid grid-cols-2 gap-2">
          {stages.map((stage) => (
            <div
              key={stage.label}
              className="rounded-xl border border-[#E2E8F0] bg-[#F6F7FB] p-2.5"
            >
              <p className="text-[10px] font-medium text-[#64748B]">
                {stage.label}
              </p>
              <p className="mt-0.5 text-base font-bold text-[#0F172A] tabular-nums">
                {formatMs(stage.ms)}
              </p>
            </div>
          ))}
        </div>

        <div className="space-y-1.5 pt-1">
          <div className="flex items-center justify-between text-[11px]">
            <span className="font-medium text-[#64748B]">
              Stage Timing Breakdown
            </span>
            <span className="font-mono font-semibold text-[#0F172A]">
              {totalMeasuredMs > 0
                ? `${totalMeasuredMs.toFixed(1)} ms total`
                : "Compile a board to measure"}
            </span>
          </div>

          <div className="h-2.5 w-full overflow-hidden rounded-full bg-[#E2E8F0] flex">
            {totalMeasuredMs > 0 &&
              stages.map((stage) => {
                const pct =
                  stage.ms && totalMeasuredMs > 0
                    ? Math.max(4, (stage.ms / totalMeasuredMs) * 100)
                    : 0;
                if (pct <= 0) {
                  return null;
                }
                return (
                  <div
                    key={stage.label}
                    style={{ width: `${pct}%` }}
                    className={`${stage.color} h-full transition-all duration-300`}
                    title={`${stage.label}: ${stage.ms} ms`}
                  />
                );
              })}
          </div>

          <div className="grid grid-cols-2 gap-x-3 gap-y-1 pt-1">
            {stages.map((stage) => (
              <div
                key={stage.label}
                className="flex items-center justify-between text-[10px] text-[#64748B]"
              >
                <span className="inline-flex items-center gap-1.5 truncate">
                  <span className={`h-2 w-2 rounded-full ${stage.color}`} />
                  <span className="truncate">{stage.label}</span>
                </span>
                <span className="font-mono text-[#0F172A]">
                  {formatMs(stage.ms)}
                </span>
              </div>
            ))}
          </div>
        </div>
      </section>

      <section className="rounded-2xl border border-[#E2E8F0] bg-[#FFFFFF] p-3 shadow-xs space-y-2.5">
        <div className="flex items-center gap-1.5">
          <Cpu className="h-4 w-4 text-[#1B2A4A]" aria-hidden="true" />
          <h3 className="text-xs font-semibold text-[#0F172A]">
            Dual-Runtime Architecture (Web PWA + Native APK)
          </h3>
        </div>

        <div className="space-y-2">
          <div className="rounded-xl border border-[#E2E8F0] bg-[#F6F7FB] p-2.5 space-y-1">
            <div className="flex items-center justify-between">
              <span className="inline-flex items-center gap-1 text-[11px] font-semibold text-[#1B2A4A]">
                <Layers className="h-3.5 w-3.5" aria-hidden="true" />
                <span>Web Runtime (Next.js PWA)</span>
              </span>
              <span className="rounded-full bg-[#FFFFFF] border border-[#E2E8F0] px-2 py-0.5 text-[10px] font-medium text-[#64748B]">
                Active
              </span>
            </div>
            <ul className="text-[11px] text-[#475569] space-y-0.5 list-disc pl-4">
              <li>1-step rear camera / upload capture + optional 4-corner homography deskew</li>
              <li>Universal gemini-3.5-flash-lite GraphIR backend (/api/compile)</li>
              <li>Interactive Spatial AR, Live What-If Sandbox, Exam Vault & .ics recall</li>
              <li>In-browser SQLite 3 via sql.js WebAssembly (/sql-wasm.wasm)</li>
            </ul>
          </div>

          <div className="rounded-xl border border-[#0F766E]/30 bg-[#F0FDFA] p-2.5 space-y-1">
            <div className="flex items-center justify-between">
              <span className="inline-flex items-center gap-1 text-[11px] font-semibold text-[#0F766E]">
                <ShieldCheck className="h-3.5 w-3.5" aria-hidden="true" />
                <span>Native iQOO 16 APK (Kotlin + ML Kit)</span>
              </span>
              <span className="rounded-full bg-[#0F766E] px-2 py-0.5 text-[10px] font-semibold text-white">
                64 MB APK
              </span>
            </div>
            <ul className="text-[11px] text-[#0F172A] space-y-0.5 list-disc pl-4">
              <li>Calls the same CORS-enabled /api/compile endpoint with zero keys on device</li>
              <li>Hardware CameraX viewfinder + 64 MB offline ML Kit OCR + native SQLite DDL verification</li>
              <li>Backward-compatible GraphIR contract across Biology, Business, Software, DB & Math</li>
            </ul>
          </div>
        </div>
      </section>
    </div>
  );
}
