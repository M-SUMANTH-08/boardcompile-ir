import {
  createMermaidIdMapper,
  formatMermaidEdge,
  formatMermaidNode,
  resolveEdgeDisplayLabel,
  sanitizeMermaidLabel,
} from "./codegen";
import type { GraphEdge, GraphIR, GraphNode, GraphNodeType } from "./schema";

export interface RenamedNodeDiff {
  id: string;
  fromLabel: string;
  toLabel: string;
  fromType: GraphNodeType;
  toType: GraphNodeType;
}

export interface BoardDiffResult {
  fromVersion: number;
  toVersion: number;
  addedNodes: GraphNode[];
  removedNodes: GraphNode[];
  renamedNodes: RenamedNodeDiff[];
  unchangedNodes: GraphNode[];
  addedEdges: GraphEdge[];
  removedEdges: GraphEdge[];
  unchangedEdges: GraphEdge[];
  sqlChanged: boolean;
  equationsChanged: boolean;
  takeawaysChanged: boolean;
  diagnosticsChanged: boolean;
  hasChanges: boolean;
  summaryLines: string[];
  mermaidDiff: string;
}

function edgeKey(edge: GraphEdge): string {
  const condition = edge.condition ?? "always";
  const label = edge.label.trim();
  return `${edge.from}=>${edge.to}::${condition}::${label}`;
}

function formatEdgeSummary(edge: GraphEdge): string {
  const label = resolveEdgeDisplayLabel(edge);
  return label
    ? `${edge.from} --[${label}]--> ${edge.to}`
    : `${edge.from} --> ${edge.to}`;
}

/**
 * Computes a deterministic structural diff between two `GraphIR` revisions,
 * generating human-readable commit lines and a color-coded Mermaid `flowchart TD` diff diagram.
 */
export function computeBoardDiff(v1: GraphIR, v2: GraphIR): BoardDiffResult {
  const v1Nodes = new Map(v1.nodes.map((node) => [node.id, node]));
  const v2Nodes = new Map(v2.nodes.map((node) => [node.id, node]));

  const addedNodes: GraphNode[] = [];
  const removedNodes: GraphNode[] = [];
  const renamedNodes: RenamedNodeDiff[] = [];
  const unchangedNodes: GraphNode[] = [];

  for (const node of v2.nodes) {
    const prev = v1Nodes.get(node.id);
    if (!prev) {
      addedNodes.push(node);
    } else if (prev.label !== node.label || prev.type !== node.type) {
      renamedNodes.push({
        id: node.id,
        fromLabel: prev.label,
        toLabel: node.label,
        fromType: prev.type,
        toType: node.type,
      });
    } else {
      unchangedNodes.push(node);
    }
  }

  for (const node of v1.nodes) {
    if (!v2Nodes.has(node.id)) {
      removedNodes.push(node);
    }
  }

  const v1Edges = new Map(v1.edges.map((edge) => [edgeKey(edge), edge]));
  const v2Edges = new Map(v2.edges.map((edge) => [edgeKey(edge), edge]));

  const addedEdges: GraphEdge[] = [];
  const removedEdges: GraphEdge[] = [];
  const unchangedEdges: GraphEdge[] = [];

  for (const edge of v2.edges) {
    if (v1Edges.has(edgeKey(edge))) {
      unchangedEdges.push(edge);
    } else {
      addedEdges.push(edge);
    }
  }

  for (const edge of v1.edges) {
    if (!v2Edges.has(edgeKey(edge))) {
      removedEdges.push(edge);
    }
  }

  const sqlChanged = v1.sqlDdl.trim() !== v2.sqlDdl.trim();
  const equationsChanged =
    JSON.stringify(v1.equations) !== JSON.stringify(v2.equations);
  const takeawaysChanged =
    JSON.stringify(v1.takeaways) !== JSON.stringify(v2.takeaways);
  const diagnosticsChanged =
    JSON.stringify(v1.diagnostics) !== JSON.stringify(v2.diagnostics);

  const summaryLines: string[] = [];
  if (v1.title !== v2.title) {
    summaryLines.push(`~ Title changed: "${v1.title}" -> "${v2.title}"`);
  }
  if (v1.domain !== v2.domain) {
    summaryLines.push(`~ Domain switched: ${v1.domain} -> ${v2.domain}`);
  }
  for (const node of addedNodes) {
    summaryLines.push(`+ Added node "${node.label}" (${node.type})`);
  }
  for (const node of removedNodes) {
    summaryLines.push(`- Removed node "${node.label}" (${node.type})`);
  }
  for (const renamed of renamedNodes) {
    summaryLines.push(
      `~ Updated node "${renamed.id}": "${renamed.fromLabel}" (${renamed.fromType}) -> "${renamed.toLabel}" (${renamed.toType})`,
    );
  }
  for (const edge of addedEdges) {
    summaryLines.push(`+ Added edge ${formatEdgeSummary(edge)}`);
  }
  for (const edge of removedEdges) {
    summaryLines.push(`- Removed edge ${formatEdgeSummary(edge)}`);
  }
  if (sqlChanged) {
    summaryLines.push("~ Updated SQLite DDL schema");
  }
  if (equationsChanged) {
    summaryLines.push(
      `~ Updated equations (${v1.equations.length} -> ${v2.equations.length})`,
    );
  }
  if (takeawaysChanged) {
    summaryLines.push(
      `~ Updated takeaways (${v1.takeaways.length} -> ${v2.takeaways.length})`,
    );
  }
  if (diagnosticsChanged) {
    summaryLines.push(
      `~ Diagnostics updated (${v1.diagnostics.length} -> ${v2.diagnostics.length})`,
    );
  }
  if (summaryLines.length === 0) {
    summaryLines.push("No structural changes detected between revisions.");
  }

  const mermaidDiff = buildMermaidDiffDiagram(
    v1,
    v2,
    addedNodes,
    removedNodes,
    renamedNodes,
    addedEdges,
    removedEdges,
    unchangedEdges,
  );

  const hasChanges =
    addedNodes.length > 0 ||
    removedNodes.length > 0 ||
    renamedNodes.length > 0 ||
    addedEdges.length > 0 ||
    removedEdges.length > 0 ||
    sqlChanged ||
    equationsChanged ||
    takeawaysChanged ||
    diagnosticsChanged ||
    v1.title !== v2.title ||
    v1.domain !== v2.domain;

  return {
    fromVersion: v1.version,
    toVersion: v2.version,
    addedNodes,
    removedNodes,
    renamedNodes,
    unchangedNodes,
    addedEdges,
    removedEdges,
    unchangedEdges,
    sqlChanged,
    equationsChanged,
    takeawaysChanged,
    diagnosticsChanged,
    hasChanges,
    summaryLines,
    mermaidDiff,
  };
}

function buildMermaidDiffDiagram(
  v1: GraphIR,
  v2: GraphIR,
  addedNodes: GraphNode[],
  removedNodes: GraphNode[],
  renamedNodes: RenamedNodeDiff[],
  addedEdges: GraphEdge[],
  removedEdges: GraphEdge[],
  unchangedEdges: GraphEdge[],
): string {
  const unionNodes: GraphNode[] = [...v2.nodes, ...removedNodes];
  if (unionNodes.length === 0) {
    return [
      "flowchart TD",
      `  n_v1(["v${v1.version}: ${sanitizeMermaidLabel(v1.title)}"])`,
      `  n_v2(["v${v2.version}: ${sanitizeMermaidLabel(v2.title)}"])`,
      '  n_v1 -->|"diff"| n_v2',
      "  classDef addedNode fill:#CCFBF1,stroke:#0F766E,stroke-width:2px,color:#0F172A;",
      "  class n_v2 addedNode",
    ].join("\n");
  }

  const mapId = createMermaidIdMapper(unionNodes.map((node) => node.id));
  const unionIds = new Set(unionNodes.map((node) => node.id));
  const addedSet = new Set(addedNodes.map((node) => node.id));
  const removedSet = new Set(removedNodes.map((node) => node.id));
  const renamedMap = new Map(renamedNodes.map((item) => [item.id, item]));

  const lines: string[] = ["flowchart TD"];

  for (const node of unionNodes) {
    const renamed = renamedMap.get(node.id);
    const displayLabel = renamed
      ? `${renamed.fromLabel} -> ${renamed.toLabel}`
      : node.label;
    lines.push(`  ${formatMermaidNode(mapId(node.id), node, displayLabel)}`);
  }

  const linkStyles: string[] = [];
  let linkIndex = 0;

  const emitEdgeList = (
    edges: GraphEdge[],
    status: "unchanged" | "added" | "removed",
  ): void => {
    for (const edge of edges) {
      if (!unionIds.has(edge.from) || !unionIds.has(edge.to)) {
        continue;
      }
      const rawLabel = resolveEdgeDisplayLabel(edge);
      const taggedLabel =
        status === "added"
          ? `+ ${rawLabel ?? "added"}`
          : status === "removed"
            ? `- ${rawLabel ?? "removed"}`
            : rawLabel;

      lines.push(
        `  ${formatMermaidEdge(
          mapId(edge.from),
          mapId(edge.to),
          taggedLabel,
          status === "removed",
        )}`,
      );

      if (status === "added") {
        linkStyles.push(
          `  linkStyle ${linkIndex} stroke:#0F766E,stroke-width:2.5px;`,
        );
      } else if (status === "removed") {
        linkStyles.push(
          `  linkStyle ${linkIndex} stroke:#DC2626,stroke-width:2px,stroke-dasharray: 5 5;`,
        );
      } else {
        linkStyles.push(
          `  linkStyle ${linkIndex} stroke:#94A3B8,stroke-width:1.5px;`,
        );
      }
      linkIndex++;
    }
  };

  emitEdgeList(unchangedEdges, "unchanged");
  emitEdgeList(addedEdges, "added");
  emitEdgeList(removedEdges, "removed");

  lines.push(
    "  classDef addedNode fill:#CCFBF1,stroke:#0F766E,stroke-width:2.5px,color:#0F172A;",
  );
  lines.push(
    "  classDef removedNode fill:#FEE2E2,stroke:#DC2626,stroke-width:2px,stroke-dasharray: 5 5,color:#991B1B;",
  );
  lines.push(
    "  classDef renamedNode fill:#EFF6FF,stroke:#1B2A4A,stroke-width:2px,color:#1B2A4A;",
  );
  lines.push(
    "  classDef unchangedNode fill:#FFFFFF,stroke:#CBD5E1,stroke-width:1.5px,color:#475569;",
  );

  for (const node of unionNodes) {
    const mermaidId = mapId(node.id);
    let className = "unchangedNode";
    if (addedSet.has(node.id)) {
      className = "addedNode";
    } else if (removedSet.has(node.id)) {
      className = "removedNode";
    } else if (renamedMap.has(node.id)) {
      className = "renamedNode";
    }
    lines.push(`  class ${mermaidId} ${className}`);
  }

  lines.push(...linkStyles);
  return lines.join("\n");
}
