"use client";

import { Bookmark, Cpu, Download, Smartphone } from "lucide-react";

export type IslandTone = "neutral" | "active" | "error" | "verified";

interface OriginIslandProps {
  label: string;
  tone: IslandTone;
  examVaultCount: number;
  onOpenExamVault: () => void;
}

export function OriginIsland({
  label,
  tone,
  examVaultCount,
  onOpenExamVault,
}: OriginIslandProps) {
  const dotClass =
    tone === "error"
      ? "bg-[#DC2626]"
      : tone === "verified"
        ? "bg-[#10B981]"
        : tone === "active"
          ? "bg-[#14B8A6] animate-pulse"
          : "bg-[#94A3B8]";

  const islandBorderClass =
    tone === "error"
      ? "ring-1 ring-[#DC2626]/40"
      : tone === "verified"
        ? "ring-1 ring-[#0F766E]/40"
        : "ring-1 ring-[#1B2A4A]/15";

  return (
    <header className="shrink-0 bg-[#FFFFFF] border-b border-[#E2E8F0] px-3.5 pt-2.5 pb-2 space-y-2">
      <div className="flex items-center justify-between gap-2">
        <div className="flex items-center gap-1.5 min-w-0">
          <span className="inline-flex h-6 w-6 shrink-0 items-center justify-center rounded-lg bg-[#1B2A4A] text-white">
            <Cpu className="h-3.5 w-3.5" aria-hidden="true" />
          </span>
          <span className="text-xs font-semibold tracking-tight text-[#0F172A] truncate">
            BoardCompile IR
          </span>
        </div>

        <div
          role="status"
          aria-live="polite"
          className={`flex items-center gap-2 rounded-full bg-[#1B2A4A] text-white px-3 py-1.5 max-w-[64%] transition-all duration-300 shadow-xs ${islandBorderClass}`}
        >
          <span
            className={`h-2 w-2 rounded-full shrink-0 transition-colors duration-300 ${dotClass}`}
          />
          <span className="text-[11px] font-medium tracking-tight truncate">
            {label}
          </span>
        </div>
      </div>

      <div className="flex items-center justify-between gap-2 pt-1.5 border-t border-[#E2E8F0]/70">
        <button
          type="button"
          onClick={onOpenExamVault}
          className="inline-flex items-center gap-1.5 rounded-xl border border-[#E2E8F0] bg-[#F6F7FB] hover:bg-[#E2E8F0]/60 px-2.5 py-1.5 text-[10px] font-semibold text-[#1B2A4A] transition-colors cursor-pointer shrink-0"
        >
          <Bookmark className="h-3 w-3 text-[#DC2626]" aria-hidden="true" />
          <span>Exam Vault</span>
          <span
            className={`inline-flex h-4 min-w-4 items-center justify-center rounded-full px-1 text-[9px] font-bold ${
              examVaultCount > 0
                ? "bg-[#1B2A4A] text-white"
                : "bg-[#E2E8F0] text-[#64748B]"
            }`}
          >
            {examVaultCount}
          </span>
        </button>

        <a
          href="/downloads/BoardCompileIR.apk"
          download="BoardCompileIR.apk"
          title="Native Kotlin · 64 MB Offline ML Kit"
          className="shrink-0 inline-flex items-center gap-1.5 rounded-xl border border-[#1B2A4A]/20 bg-[#F6F7FB] hover:bg-[#E2E8F0]/60 px-2.5 py-1 transition-colors"
        >
          <Smartphone
            className="h-3.5 w-3.5 text-[#1B2A4A] shrink-0"
            aria-hidden="true"
          />
          <span className="flex flex-col leading-tight text-left">
            <span className="inline-flex items-center gap-1 text-[10px] font-semibold text-[#1B2A4A]">
              <span>Download Android APK</span>
              <Download className="h-2.5 w-2.5 text-[#0F766E]" aria-hidden="true" />
            </span>
            <span className="text-[9px] text-[#64748B]">
              Native Kotlin · 64 MB Offline ML Kit
            </span>
          </span>
        </a>
      </div>
    </header>
  );
}
