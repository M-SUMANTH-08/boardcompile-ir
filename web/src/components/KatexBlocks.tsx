"use client";

import katex from "katex";
import { useMemo } from "react";

interface KatexBlocksProps {
  blocks: string[];
}

function normalizeEquationForKatex(raw: string): string {
  const trimmed = raw.trim();
  if (!trimmed) {
    return trimmed;
  }
  // Gently convert plain ASCII arrows when no LaTeX command already handles them.
  if (!trimmed.includes("\\rightarrow") && !trimmed.includes("\\leftrightarrow")) {
    return trimmed
      .replace(/<->/g, " \\leftrightarrow ")
      .replace(/->/g, " \\rightarrow ");
  }
  return trimmed;
}

export function KatexBlocks({ blocks }: KatexBlocksProps) {
  const renderedBlocks = useMemo(() => {
    return blocks
      .map((raw) => raw.trim())
      .filter((raw) => raw.length > 0)
      .map((latex, index) => ({
        index,
        latex,
        html: katex.renderToString(normalizeEquationForKatex(latex), {
          displayMode: true,
          throwOnError: false,
          strict: false,
        }),
      }));
  }, [blocks]);

  if (renderedBlocks.length === 0) {
    return null;
  }

  return (
    <div className="space-y-2">
      {renderedBlocks.map((item) => (
        <div
          key={`${item.index}-${item.latex.slice(0, 24)}`}
          className="rounded-xl border border-[#E2E8F0] bg-[#F6F7FB] p-2.5"
        >
          <div className="flex items-center justify-between gap-2 mb-1">
            <span className="text-[10px] font-semibold uppercase tracking-wider text-[#64748B]">
              Eq {item.index + 1}
            </span>
            <code className="text-[10px] font-mono text-[#64748B] truncate max-w-[78%]">
              {item.latex}
            </code>
          </div>
          <div
            className="text-[#0F172A] py-0.5 overflow-x-auto no-scrollbar"
            dangerouslySetInnerHTML={{ __html: item.html }}
          />
        </div>
      ))}
    </div>
  );
}
