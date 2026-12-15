"use client";

import {
  Component,
  useEffect,
  useId,
  useMemo,
  useRef,
  useState,
  type ReactNode,
} from "react";
import { createMermaidIdMapper } from "@/lib/compiler/codegen";
import type { GraphEdge, GraphNode } from "@/lib/compiler/schema";

interface MermaidDiagramProps {
  code: string;
  nodes?: GraphNode[];
  edges?: GraphEdge[];
  onNodeClick?: (nodeId: string) => void;
  onSvgReady?: (svgMarkup: string) => void;
  ariaLabel?: string;
}

let mermaidInitialized = false;

interface BoundaryProps {
  fallback: ReactNode;
  children: ReactNode;
}

interface BoundaryState {
  hasError: boolean;
}

class MermaidErrorBoundary extends Component<BoundaryProps, BoundaryState> {
  state: BoundaryState = { hasError: false };

  static getDerivedStateFromError(): BoundaryState {
    return { hasError: true };
  }

  componentDidCatch(): void {
    // Fallback card view handles display safely without crashing parent tree.
  }

  render() {
    if (this.state.hasError) {
      return this.props.fallback;
    }
    return this.props.children;
  }
}

function MermaidFallbackCards({
  nodes,
  edges,
  onNodeClick,
  reason,
}: {
  nodes: GraphNode[];
  edges: GraphEdge[];
  onNodeClick?: (nodeId: string) => void;
  reason?: string | null;
}) {
  const nodeById = useMemo(
    () => new Map(nodes.map((node) => [node.id, node])),
    [nodes],
  );

  return (
    <div
      role="region"
      aria-label="Structured graph fallback view"
      className="rounded-xl border border-[#E2E8F0] bg-[#F8FAFC] p-3 space-y-2.5"
    >
      <div className="flex items-center justify-between gap-2">
        <span className="text-[11px] font-semibold text-[#1B2A4A]">
          Structured Flow Topology
        </span>
        {reason && (
          <span className="rounded-full border border-[#E2E8F0] bg-[#FFFFFF] px-2 py-0.5 text-[9px] font-medium text-[#64748B]">
            Card View Fallback
          </span>
        )}
      </div>

      {nodes.length === 0 ? (
        <p className="text-[11px] text-[#64748B]">No diagram nodes available.</p>
      ) : (
        <div className="grid grid-cols-1 gap-1.5">
          {nodes.map((node) => {
            const typeColors =
              node.type === "ERROR"
                ? "border-[#DC2626]/35 bg-[#FEF2F2] text-[#991B1B]"
                : node.type === "DECISION"
                  ? "border-[#D97706]/35 bg-[#FFFBEB] text-[#92400E]"
                  : node.type === "START" || node.type === "END"
                    ? "border-[#0F766E]/35 bg-[#F0FDFA] text-[#0F766E]"
                    : "border-[#E2E8F0] bg-[#FFFFFF] text-[#0F172A]";
            return (
              <button
                key={node.id}
                type="button"
                onClick={() => onNodeClick?.(node.id)}
                className={`w-full flex items-center justify-between gap-2 rounded-xl border px-2.5 py-2 text-left transition-colors ${
                  onNodeClick ? "cursor-pointer hover:border-[#1B2A4A]" : ""
                } ${typeColors}`}
              >
                <span className="text-xs font-medium truncate">
                  {node.label}
                </span>
                <span className="shrink-0 rounded-full border border-current/25 px-1.5 py-0.5 text-[9px] font-mono uppercase">
                  {node.type}
                </span>
              </button>
            );
          })}
        </div>
      )}

      {edges.length > 0 && (
        <div className="pt-1 border-t border-[#E2E8F0] space-y-1">
          <p className="text-[10px] font-semibold uppercase tracking-wider text-[#64748B]">
            Directed Transitions ({edges.length})
          </p>
          <div className="space-y-1">
            {edges.map((edge, idx) => {
              const fromLabel = nodeById.get(edge.from)?.label ?? edge.from;
              const toLabel = nodeById.get(edge.to)?.label ?? edge.to;
              const edgeNote =
                edge.label.trim() ||
                (edge.condition !== "always" ? edge.condition : "");
              return (
                <div
                  key={`${edge.from}-${edge.to}-${idx}`}
                  className="flex items-center gap-1.5 rounded-lg border border-[#E2E8F0] bg-[#FFFFFF] px-2 py-1.5 text-[11px] text-[#0F172A]"
                >
                  <span className="font-medium truncate max-w-[38%]">
                    {fromLabel}
                  </span>
                  <svg
                    width="18"
                    height="10"
                    viewBox="0 0 18 10"
                    fill="none"
                    aria-hidden="true"
                    className="shrink-0 text-[#0F766E]"
                  >
                    <path
                      d="M1 5H16M16 5L12 1.5M16 5L12 8.5"
                      stroke="currentColor"
                      strokeWidth="1.5"
                      strokeLinecap="round"
                      strokeLinejoin="round"
                    />
                  </svg>
                  {edgeNote && (
                    <span className="rounded bg-[#F0FDFA] px-1.5 py-0.5 text-[9px] font-semibold text-[#0F766E] shrink-0">
                      {edgeNote}
                    </span>
                  )}
                  <span className="font-medium truncate flex-1">{toLabel}</span>
                </div>
              );
            })}
          </div>
        </div>
      )}
    </div>
  );
}

function MermaidDiagramInner({
  code,
  nodes = [],
  edges = [],
  onNodeClick,
  onSvgReady,
  ariaLabel = "Compiled Mermaid diagram",
}: MermaidDiagramProps) {
  const containerRef = useRef<HTMLDivElement | null>(null);
  const uniquePrefix = useId().replace(/[^a-zA-Z0-9]/g, "");
  const renderCounterRef = useRef(0);

  const [renderResult, setRenderResult] = useState<{
    sourceCode: string;
    svg: string;
    error: string | null;
  }>({ sourceCode: "", svg: "", error: null });

  const safeNodes = useMemo(() => nodes ?? [], [nodes]);
  const safeEdges = useMemo(() => edges ?? [], [edges]);

  const reverseIdMap = useMemo(() => {
    const mapId = createMermaidIdMapper(safeNodes.map((node) => node.id));
    const lookup = new Map<string, string>();
    for (const node of safeNodes) {
      lookup.set(mapId(node.id), node.id);
    }
    return lookup;
  }, [safeNodes]);

  useEffect(() => {
    const trimmedCode = code.trim();
    if (!trimmedCode) {
      return;
    }

    let cancelled = false;
    const renderSeq = ++renderCounterRef.current;

    async function renderDiagram() {
      try {
        const mermaidModule = await import("mermaid");
        const mermaid = mermaidModule.default;

        if (!mermaidInitialized) {
          mermaid.initialize({
            startOnLoad: false,
            securityLevel: "strict",
            theme: "base",
            themeVariables: {
              background: "#FFFFFF",
              primaryColor: "#FFFFFF",
              primaryBorderColor: "#1B2A4A",
              primaryTextColor: "#0F172A",
              lineColor: "#475569",
              fontFamily:
                "Inter, Segoe UI, system-ui, -apple-system, sans-serif",
              fontSize: "13px",
            },
            flowchart: {
              htmlLabels: true,
              curve: "basis",
              padding: 12,
            },
          });
          mermaidInitialized = true;
        }

        const renderId = `mmd_${uniquePrefix}_${renderSeq}`;
        const result = await mermaid.render(renderId, trimmedCode);
        if (cancelled) {
          return;
        }
        setRenderResult({ sourceCode: trimmedCode, svg: result.svg, error: null });
        onSvgReady?.(result.svg);
      } catch (error: unknown) {
        if (cancelled) {
          return;
        }
        const message =
          error instanceof Error
            ? error.message
            : "Failed to render Mermaid diagram.";
        setRenderResult({ sourceCode: trimmedCode, svg: "", error: message });
      }
    }

    void renderDiagram();
    return () => {
      cancelled = true;
    };
  }, [code, onSvgReady, uniquePrefix]);

  const handleContainerClick = (event: React.MouseEvent<HTMLDivElement>) => {
    if (!onNodeClick || reverseIdMap.size === 0) {
      return;
    }

    const target = event.target as Element | null;
    const nodeGroup = target?.closest("g.node");
    if (!nodeGroup) {
      return;
    }

    const dataId = nodeGroup.getAttribute("data-id");
    if (dataId && reverseIdMap.has(dataId)) {
      onNodeClick(reverseIdMap.get(dataId)!);
      return;
    }

    const domId = nodeGroup.getAttribute("id") ?? "";
    for (const [mermaidId, originalId] of reverseIdMap.entries()) {
      if (
        domId === mermaidId ||
        domId.includes(`-${mermaidId}-`) ||
        domId.startsWith(`${mermaidId}-`)
      ) {
        onNodeClick(originalId);
        return;
      }
    }
  };

  const trimmedCode = code.trim();
  const activeSvg =
    renderResult.sourceCode === trimmedCode ? renderResult.svg : "";
  const activeError =
    renderResult.sourceCode === trimmedCode ? renderResult.error : null;

  if (!trimmedCode || activeError) {
    return (
      <MermaidFallbackCards
        nodes={safeNodes}
        edges={safeEdges}
        onNodeClick={onNodeClick}
        reason={activeError}
      />
    );
  }

  return (
    <div
      ref={containerRef}
      role="img"
      aria-label={ariaLabel}
      onClick={handleContainerClick}
      className={`w-full overflow-x-auto rounded-xl border border-[#E2E8F0] bg-[#FFFFFF] p-2.5 [&_svg]:mx-auto [&_svg]:max-w-full [&_svg]:h-auto ${
        onNodeClick ? "[&_g.node]:cursor-pointer" : ""
      }`}
      dangerouslySetInnerHTML={{ __html: activeSvg }}
    />
  );
}

export function MermaidDiagram(props: MermaidDiagramProps) {
  const safeNodes = props.nodes ?? [];
  const safeEdges = props.edges ?? [];

  return (
    <MermaidErrorBoundary
      key={props.code}
      fallback={
        <MermaidFallbackCards
          nodes={safeNodes}
          edges={safeEdges}
          onNodeClick={props.onNodeClick}
          reason="Fallback active"
        />
      }
    >
      <MermaidDiagramInner {...props} />
    </MermaidErrorBoundary>
  );
}
