import type {
  GraphDiagnostic,
  GraphEdge,
  GraphIR,
  GraphNode,
} from "./schema";

export interface MermaidCompileOptions {
  activeNodeId?: string | null;
  visitedNodeIds?: string[];
  bugNodeIds?: string[];
  warnNodeIds?: string[];
  stalledNodeIds?: string[];
  bottleneckNodeIds?: string[];
  selectedNodeId?: string | null;
  direction?: "TD" | "LR";
}

const PYTHON_KEYWORDS = new Set([
  "False",
  "None",
  "True",
  "and",
  "as",
  "assert",
  "async",
  "await",
  "break",
  "class",
  "continue",
  "def",
  "del",
  "elif",
  "else",
  "except",
  "finally",
  "for",
  "from",
  "global",
  "if",
  "import",
  "in",
  "is",
  "lambda",
  "nonlocal",
  "not",
  "or",
  "pass",
  "raise",
  "return",
  "try",
  "while",
  "with",
  "yield",
]);

/**
 * Extracts deduplicated node ID arrays for `ERROR` and `WARNING` diagnostics.
 */
export function extractDiagnosticNodeSets(diagnostics: GraphDiagnostic[]): {
  errorNodeIds: string[];
  warningNodeIds: string[];
} {
  const errorSet = new Set<string>();
  const warningSet = new Set<string>();

  for (const diag of diagnostics) {
    if (diag.severity === "ERROR") {
      for (const id of diag.nodeIds) errorSet.add(id);
    } else if (diag.severity === "WARNING") {
      for (const id of diag.nodeIds) warningSet.add(id);
    }
  }

  return {
    errorNodeIds: Array.from(errorSet),
    warningNodeIds: Array.from(warningSet),
  };
}

/**
 * Sanitizes an arbitrary node or edge label for safe embedding inside quoted Mermaid strings.
 */
export function sanitizeMermaidLabel(raw: string): string {
  const cleaned = raw
    .replace(/[\r\n]+/g, " ")
    .replace(/["'`()\[\]{};#<>]/g, " ")
    .replace(/\|/g, "/")
    .replace(/\s+/g, " ")
    .trim();

  return cleaned.length > 0 ? cleaned : "Node";
}

/**
 * Builds a deterministic, collision-free Mermaid node ID mapper.
 * Prefixing with `n_` prevents collisions with Mermaid reserved keywords such as `end` or `graph`.
 */
export function createMermaidIdMapper(ids: string[]): (id: string) => string {
  const mapping = new Map<string, string>();
  const used = new Set<string>();

  for (const rawId of ids) {
    if (mapping.has(rawId)) {
      continue;
    }
    const base = rawId.replace(/[^A-Za-z0-9_]/g, "_") || "node";
    let candidate = `n_${base}`;
    let suffix = 2;
    while (used.has(candidate)) {
      candidate = `n_${base}_${suffix++}`;
    }
    used.add(candidate);
    mapping.set(rawId, candidate);
  }

  return (id: string): string => {
    const existing = mapping.get(id);
    if (existing) {
      return existing;
    }
    const fallbackBase = id.replace(/[^A-Za-z0-9_]/g, "_") || "node";
    return `n_${fallbackBase}`;
  };
}

/**
 * Formats a `GraphNode` declaration using its semantic Mermaid shape.
 */
export function formatMermaidNode(
  mermaidId: string,
  node: GraphNode,
  overrideLabel?: string,
): string {
  const label = sanitizeMermaidLabel(overrideLabel ?? node.label);
  switch (node.type) {
    case "START":
    case "END":
      return `${mermaidId}(["${label}"])`;
    case "DECISION":
      return `${mermaidId}{"${label}"}`;
    case "DATABASE":
      return `${mermaidId}[("${label}")]`;
    case "ERROR":
      return `${mermaidId}[["${label}"]]`;
    case "CONCEPT":
      return `${mermaidId}("${label}")`;
    case "PROCESS":
    default:
      return `${mermaidId}["${label}"]`;
  }
}

/**
 * Formats a directed edge in Mermaid `flowchart` syntax.
 */
export function formatMermaidEdge(
  fromId: string,
  toId: string,
  label?: string,
  dashed = false,
): string {
  const arrow = dashed ? "-.->" : "-->";
  const trimmed = label?.trim();
  if (trimmed) {
    return `${fromId} ${arrow}|"${sanitizeMermaidLabel(trimmed)}"| ${toId}`;
  }
  return `${fromId} ${arrow} ${toId}`;
}

export function resolveEdgeDisplayLabel(edge: GraphEdge): string | undefined {
  const trimmed = edge.label.trim();
  if (trimmed) {
    return trimmed;
  }
  if (edge.condition === "true" || edge.condition === "false") {
    return edge.condition;
  }
  return undefined;
}

/**
 * Deterministically compiles a `GraphIR` to syntax-valid Mermaid `flowchart TD` (or `LR`) code.
 */
export function compileToMermaid(
  ir: GraphIR,
  options: MermaidCompileOptions = {},
): string {
  const safeNodes = ir.nodes ?? [];
  const safeEdges = ir.edges ?? [];
  const safeEquations = ir.equations ?? [];
  const safeTakeaways = ir.takeaways ?? [];
  const direction = options.direction ?? "TD";
  const lines: string[] = [`flowchart ${direction}`];

  if (safeNodes.length === 0) {
    const titleLabel = sanitizeMermaidLabel(ir.title ?? "Board");
    lines.push(`  n_root(["${titleLabel}"])`);
    if (safeEquations.length > 0) {
      lines.push(
        `  n_equations("${sanitizeMermaidLabel(`${safeEquations.length} Equations Extracted`)}")`,
      );
      lines.push("  n_root --> n_equations");
    } else if (safeTakeaways.length > 0) {
      lines.push(
        `  n_takeaways("${sanitizeMermaidLabel(`${safeTakeaways.length} Key Takeaways`)}")`,
      );
      lines.push("  n_root --> n_takeaways");
    }
    lines.push(
      "  classDef defaultNode fill:#FFFFFF,stroke:#1B2A4A,stroke-width:1.5px,color:#0F172A;",
    );
    lines.push("  class n_root defaultNode");
    return lines.join("\n");
  }

  const mapId = createMermaidIdMapper(safeNodes.map((node) => node.id));
  const nodeIds = new Set(safeNodes.map((node) => node.id));
  const bugSet = new Set(options.bugNodeIds ?? []);
  const warnSet = new Set(options.warnNodeIds ?? []);
  const stalledSet = new Set(options.stalledNodeIds ?? []);
  const bottleneckSet = new Set(options.bottleneckNodeIds ?? []);
  const visitedSet = new Set(options.visitedNodeIds ?? []);
  const activeId = options.activeNodeId ?? null;
  const selectedId = options.selectedNodeId ?? null;

  for (const node of safeNodes) {
    lines.push(`  ${formatMermaidNode(mapId(node.id), node)}`);
  }

  for (const edge of safeEdges) {
    if (!nodeIds.has(edge.from) || !nodeIds.has(edge.to)) {
      continue;
    }
    const edgeLabel = resolveEdgeDisplayLabel(edge);
    const isEdgeStalled = stalledSet.has(edge.from) || stalledSet.has(edge.to);
    lines.push(
      `  ${formatMermaidEdge(
        mapId(edge.from),
        mapId(edge.to),
        edgeLabel,
        isEdgeStalled,
      )}`,
    );
  }

  lines.push(
    "  classDef defaultNode fill:#FFFFFF,stroke:#1B2A4A,stroke-width:1.5px,color:#0F172A;",
  );
  lines.push(
    "  classDef conceptNode fill:#F8FAFC,stroke:#1B2A4A,stroke-width:1.5px,color:#0F172A;",
  );
  lines.push(
    "  classDef dbNode fill:#F0F9FF,stroke:#1B2A4A,stroke-width:1.5px,color:#0F172A;",
  );
  lines.push(
    "  classDef errorNode fill:#FEF2F2,stroke:#DC2626,stroke-width:1.5px,color:#991B1B;",
  );
  lines.push(
    "  classDef visitedNode fill:#F0FDFA,stroke:#0F766E,stroke-width:1.5px,color:#0F172A;",
  );
  lines.push(
    "  classDef warnNode fill:#FFFBEB,stroke:#D97706,stroke-width:2px,color:#92400E;",
  );
  lines.push(
    "  classDef bugNode fill:#FEE2E2,stroke:#DC2626,stroke-width:2.5px,color:#991B1B;",
  );
  lines.push(
    "  classDef stalledNode fill:#F1F5F9,stroke:#DC2626,stroke-width:2px,stroke-dasharray: 5 4,color:#64748B;",
  );
  lines.push(
    "  classDef bottleneckNode fill:#FEF3C7,stroke:#D97706,stroke-width:2.5px,color:#92400E;",
  );
  lines.push(
    "  classDef selectedNode fill:#EFF6FF,stroke:#1B2A4A,stroke-width:3.5px,color:#0F172A;",
  );
  lines.push(
    "  classDef activeNode fill:#CCFBF1,stroke:#0F766E,stroke-width:3px,color:#0F172A;",
  );

  for (const node of ir.nodes) {
    const mermaidId = mapId(node.id);
    let className = "defaultNode";
    if (activeId === node.id) {
      className = "activeNode";
    } else if (selectedId === node.id) {
      className = "selectedNode";
    } else if (stalledSet.has(node.id)) {
      className = "stalledNode";
    } else if (bottleneckSet.has(node.id)) {
      className = "bottleneckNode";
    } else if (bugSet.has(node.id)) {
      className = "bugNode";
    } else if (warnSet.has(node.id)) {
      className = "warnNode";
    } else if (visitedSet.has(node.id)) {
      className = "visitedNode";
    } else if (node.type === "ERROR") {
      className = "errorNode";
    } else if (node.type === "DATABASE") {
      className = "dbNode";
    } else if (node.type === "CONCEPT") {
      className = "conceptNode";
    }
    lines.push(`  class ${mermaidId} ${className}`);
  }

  return lines.join("\n");
}

function toPythonIdentifier(
  raw: string,
  used: Set<string>,
  prefix = "step",
): string {
  const snake = raw
    .trim()
    .replace(/([a-z0-9])([A-Z])/g, "$1_$2")
    .toLowerCase()
    .replace(/[^a-z0-9_]+/g, "_")
    .replace(/^_+|_+$/g, "");

  let base = snake || prefix;
  if (/^[0-9]/.test(base) || PYTHON_KEYWORDS.has(base)) {
    base = `${prefix}_${base}`;
  }

  let candidate = base;
  let counter = 2;
  while (used.has(candidate)) {
    candidate = `${base}_${counter++}`;
  }
  used.add(candidate);
  return candidate;
}

function escapePythonString(value: string): string {
  return value
    .replace(/\\/g, "\\\\")
    .replace(/"/g, '\\"')
    .replace(/[\r\n]+/g, " ");
}

/**
 * Deterministically emits clean Python 3 starter code reflecting the universal `GraphIR`.
 */
export function compileToPython(ir: GraphIR): string {
  const lines: string[] = [
    `"""${escapePythonString(ir.title)} [${ir.domain}] (BoardCompile IR v${ir.version})"""`,
    "",
    "from __future__ import annotations",
    "from typing import Any",
  ];

  const hasSql = ir.sqlDdl.trim().length > 0;
  if (hasSql) {
    lines.push("import sqlite3");
  }
  lines.push("");

  if (ir.summary.trim()) {
    lines.push(`# Summary: ${ir.summary.replace(/[\r\n]+/g, " ")}`);
  }
  if (ir.equations.length > 0) {
    lines.push("# Equations:");
    ir.equations.forEach((eq, index) => {
      lines.push(`#   [${index + 1}] ${eq.replace(/[\r\n]+/g, " ")}`);
    });
  }
  if (ir.takeaways.length > 0) {
    lines.push("# Takeaways:");
    ir.takeaways.forEach((note) => {
      lines.push(`#   - ${note.replace(/[\r\n]+/g, " ")}`);
    });
  }
  if (ir.summary.trim() || ir.equations.length > 0 || ir.takeaways.length > 0) {
    lines.push("");
  }

  if (hasSql) {
    const safeDdl = ir.sqlDdl.trim().replace(/"""/g, '\\"\\"\\"');
    lines.push('SQL_DDL = """');
    lines.push(safeDdl);
    lines.push('"""');
    lines.push("");
    lines.push("def init_sqlite_schema() -> sqlite3.Connection:");
    lines.push('    conn = sqlite3.connect(":memory:")');
    lines.push('    conn.execute("PRAGMA foreign_keys = ON;")');
    lines.push("    conn.executescript(SQL_DDL)");
    lines.push("    return conn");
    lines.push("");
  }

  if (ir.nodes.length === 0) {
    lines.push("def evaluate_board(**params: float) -> dict[str, Any]:");
    lines.push(
      `    """Starter scaffold for ${escapePythonString(ir.title)}."""`,
    );
    lines.push(
      `    return {"domain": "${ir.domain}", "status": "ready", "params": params}`,
    );
    lines.push("");
    return lines.join("\n");
  }

  const usedFnNames = new Set<string>(["run_workflow", "init_sqlite_schema"]);
  const nodeFnMap = new Map<string, string>();
  const nodeMap = new Map<string, GraphNode>();
  const outEdges = new Map<string, GraphEdge[]>();

  for (const node of ir.nodes) {
    nodeMap.set(node.id, node);
    outEdges.set(node.id, []);
    nodeFnMap.set(node.id, toPythonIdentifier(`handle_${node.id}`, usedFnNames));
  }

  for (const edge of ir.edges) {
    if (nodeMap.has(edge.from) && nodeMap.has(edge.to)) {
      outEdges.get(edge.from)?.push(edge);
    }
  }

  for (const node of ir.nodes) {
    const fnName = nodeFnMap.get(node.id)!;
    if (node.type === "DECISION") {
      lines.push(`def ${fnName}(ctx: dict[str, Any]) -> bool:`);
      lines.push(`    """Decision: ${escapePythonString(node.label)}."""`);
      lines.push(
        `    return bool(ctx.get("${escapePythonString(node.id)}", True))`,
      );
    } else {
      lines.push(`def ${fnName}(ctx: dict[str, Any]) -> None:`);
      lines.push(
        `    """${node.type}: ${escapePythonString(node.label)}."""`,
      );
      lines.push(
        `    ctx.setdefault("trace", []).append("${escapePythonString(node.id)}")`,
      );
      if (node.type === "ERROR") {
        lines.push(`    ctx["error"] = "${escapePythonString(node.label)}"`);
      }
    }
    lines.push("");
  }

  const entryNode =
    ir.nodes.find((node) => node.type === "START") ?? ir.nodes[0];

  lines.push(
    "def run_workflow(initial_context: dict[str, Any] | None = None, max_steps: int = 100) -> dict[str, Any]:",
  );
  if (ir.spokenOverrideApplied.trim()) {
    lines.push(
      `    """Edit applied: ${escapePythonString(ir.spokenOverrideApplied)}."""`,
    );
  }
  lines.push("    ctx: dict[str, Any] = dict(initial_context or {})");
  lines.push(`    state: str | None = "${escapePythonString(entryNode.id)}"`);
  lines.push("    steps = 0");
  lines.push("    while state is not None and steps < max_steps:");
  lines.push("        steps += 1");

  ir.nodes.forEach((node, idx) => {
    const branchKeyword = idx === 0 ? "if" : "elif";
    const fnName = nodeFnMap.get(node.id)!;
    const outgoing = outEdges.get(node.id) ?? [];
    lines.push(`        ${branchKeyword} state == "${escapePythonString(node.id)}":`);

    if (node.type === "DECISION") {
      const trueEdge = outgoing.find((edge) => edge.condition === "true");
      const falseEdge = outgoing.find((edge) => edge.condition === "false");
      const fallbackEdge = outgoing[0];
      lines.push(`            branch = ${fnName}(ctx)`);
      if (trueEdge || falseEdge) {
        lines.push("            if branch:");
        lines.push(
          trueEdge
            ? `                state = "${escapePythonString(trueEdge.to)}"`
            : "                state = None",
        );
        lines.push("            else:");
        lines.push(
          falseEdge
            ? `                state = "${escapePythonString(falseEdge.to)}"`
            : "                state = None",
        );
      } else if (fallbackEdge) {
        lines.push(
          `            state = "${escapePythonString(fallbackEdge.to)}"`,
        );
      } else {
        lines.push("            state = None");
      }
    } else {
      lines.push(`            ${fnName}(ctx)`);
      if (node.type === "ERROR") {
        lines.push(
          `            raise RuntimeError("${escapePythonString(node.label)}")`,
        );
      } else {
        const nextEdge = outgoing[0];
        lines.push(
          nextEdge
            ? `            state = "${escapePythonString(nextEdge.to)}"`
            : "            state = None",
        );
      }
    }
  });

  lines.push("        else:");
  lines.push("            break");
  lines.push("    if steps >= max_steps:");
  lines.push(
    '        raise RuntimeError("Execution halted: max_steps guard reached.")',
  );
  lines.push("    return ctx");
  lines.push("");

  return lines.join("\n");
}
