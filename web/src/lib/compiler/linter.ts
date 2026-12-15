import type {
  GraphDiagnostic,
  GraphDomain,
  GraphEdge,
  GraphIR,
  GraphNode,
  GraphNodeType,
} from "./schema";

const STRUCTURAL_LINT_DOMAINS = new Set<GraphDomain>(["SOFTWARE", "DATABASE"]);

const DETERMINISTIC_CODES = new Set<string>([
  "INFINITE_LOOP",
  "UNREACHABLE_NODE",
  "MISSING_BRANCH",
]);

const TERMINAL_ESCAPE_TYPES = new Set<GraphNodeType>([
  "END",
  "DATABASE",
  "ERROR",
]);

interface GraphIndex {
  nodeMap: Map<string, GraphNode>;
  outEdges: Map<string, GraphEdge[]>;
  inDegree: Map<string, number>;
  adj: Map<string, string[]>;
  revAdj: Map<string, string[]>;
}

function buildGraphIndex(ir: GraphIR): GraphIndex {
  const nodeMap = new Map<string, GraphNode>();
  const outEdges = new Map<string, GraphEdge[]>();
  const inDegree = new Map<string, number>();
  const adj = new Map<string, string[]>();
  const revAdj = new Map<string, string[]>();

  for (const node of ir.nodes) {
    nodeMap.set(node.id, node);
    outEdges.set(node.id, []);
    inDegree.set(node.id, 0);
    adj.set(node.id, []);
    revAdj.set(node.id, []);
  }

  for (const edge of ir.edges) {
    if (!nodeMap.has(edge.from) || !nodeMap.has(edge.to)) {
      continue;
    }
    outEdges.get(edge.from)?.push(edge);
    inDegree.set(edge.to, (inDegree.get(edge.to) ?? 0) + 1);

    const neighbors = adj.get(edge.from);
    if (neighbors && !neighbors.includes(edge.to)) {
      neighbors.push(edge.to);
    }

    const parents = revAdj.get(edge.to);
    if (parents && !parents.includes(edge.from)) {
      parents.push(edge.from);
    }
  }

  return { nodeMap, outEdges, inDegree, adj, revAdj };
}

function bfsReachable(
  startIds: string[],
  adjacency: Map<string, string[]>,
): Set<string> {
  const visited = new Set<string>();
  const queue: string[] = [];

  for (const id of startIds) {
    if (!visited.has(id)) {
      visited.add(id);
      queue.push(id);
    }
  }

  let head = 0;
  while (head < queue.length) {
    const current = queue[head++];
    const nextIds = adjacency.get(current) ?? [];
    for (const nextId of nextIds) {
      if (!visited.has(nextId)) {
        visited.add(nextId);
        queue.push(nextId);
      }
    }
  }

  return visited;
}

function resolveBranchCondition(
  edge: GraphEdge,
): "true" | "false" | "always" | null {
  if (edge.condition === "true" || edge.condition === "false") {
    return edge.condition;
  }
  const normalizedLabel = edge.label.trim().toLowerCase();
  if (!normalizedLabel) {
    return edge.condition ?? null;
  }
  if (
    normalizedLabel === "true" ||
    normalizedLabel === "yes" ||
    normalizedLabel === "valid"
  ) {
    return "true";
  }
  if (
    normalizedLabel === "false" ||
    normalizedLabel === "no" ||
    normalizedLabel === "invalid"
  ) {
    return "false";
  }
  return edge.condition ?? null;
}

/**
 * Computes strongly connected components via Tarjan's DFS algorithm.
 */
function findStronglyConnectedComponents(
  nodes: GraphNode[],
  adj: Map<string, string[]>,
): string[][] {
  let indexCounter = 0;
  const indices = new Map<string, number>();
  const lowlink = new Map<string, number>();
  const onStack = new Set<string>();
  const stack: string[] = [];
  const components: string[][] = [];

  function strongConnect(nodeId: string): void {
    const currentIndex = indexCounter++;
    indices.set(nodeId, currentIndex);
    lowlink.set(nodeId, currentIndex);
    stack.push(nodeId);
    onStack.add(nodeId);

    for (const nextId of adj.get(nodeId) ?? []) {
      if (!indices.has(nextId)) {
        strongConnect(nextId);
        const currentLow = lowlink.get(nodeId) ?? currentIndex;
        const nextLow = lowlink.get(nextId) ?? currentIndex;
        lowlink.set(nodeId, Math.min(currentLow, nextLow));
      } else if (onStack.has(nextId)) {
        const currentLow = lowlink.get(nodeId) ?? currentIndex;
        const nextIndex = indices.get(nextId) ?? currentIndex;
        lowlink.set(nodeId, Math.min(currentLow, nextIndex));
      }
    }

    if (lowlink.get(nodeId) === indices.get(nodeId)) {
      const scc: string[] = [];
      while (stack.length > 0) {
        const memberId = stack.pop()!;
        onStack.delete(memberId);
        scc.push(memberId);
        if (memberId === nodeId) {
          break;
        }
      }
      components.push(scc);
    }
  }

  for (const node of nodes) {
    if (!indices.has(node.id)) {
      strongConnect(node.id);
    }
  }

  return components;
}

/**
 * Runs deterministic DFS/BFS static analysis strictly for `SOFTWARE` and `DATABASE`
 * graphs. Biological, business, math, and general diagrams are intentionally exempt
 * so legitimate feedback cycles (e.g. ATP/ADP shuttle or Calvin Cycle) are never
 * falsely flagged as `INFINITE_LOOP`.
 */
export function lintGraph(ir: GraphIR): GraphDiagnostic[] {
  if (ir.nodes.length === 0 || !STRUCTURAL_LINT_DOMAINS.has(ir.domain)) {
    return [];
  }

  const diagnostics: GraphDiagnostic[] = [];
  const { nodeMap, outEdges, inDegree, adj, revAdj } = buildGraphIndex(ir);
  const nodeOrder = new Map<string, number>(
    ir.nodes.map((node, idx) => [node.id, idx]),
  );

  // 1. Reachability via BFS (skip directional root-check for pure ER schemas with no START node).
  const startNodes = ir.nodes.filter((node) => node.type === "START");
  const isPureErSchema =
    ir.domain === "DATABASE" && startNodes.length === 0;

  if (isPureErSchema) {
    if (ir.nodes.length > 1 && ir.edges.length > 0) {
      for (const node of ir.nodes) {
        const totalDegree =
          (inDegree.get(node.id) ?? 0) + (outEdges.get(node.id)?.length ?? 0);
        if (totalDegree === 0) {
          diagnostics.push({
            code: "UNREACHABLE_NODE",
            severity: "WARNING",
            message: `Isolated entity "${node.label}" has no relationships to other schema tables.`,
            nodeIds: [node.id],
          });
        }
      }
    }
  } else {
    const entryNodes =
      startNodes.length > 0
        ? startNodes
        : ir.nodes.filter((node) => (inDegree.get(node.id) ?? 0) === 0);
    const roots = entryNodes.length > 0 ? entryNodes : [ir.nodes[0]];
    const reachable = bfsReachable(
      roots.map((n) => n.id),
      adj,
    );

    for (const node of ir.nodes) {
      if (!reachable.has(node.id)) {
        diagnostics.push({
          code: "UNREACHABLE_NODE",
          severity: "WARNING",
          message: `Unreachable node "${node.label}": no directed path reaches it from "${roots[0].label}".`,
          nodeIds: [node.id],
        });
      }
    }
  }

  // 2. Decision branch completeness check.
  for (const node of ir.nodes) {
    if (node.type !== "DECISION") {
      continue;
    }
    const outgoing = outEdges.get(node.id) ?? [];
    let hasTrue = false;
    let hasFalse = false;
    for (const edge of outgoing) {
      const cond = resolveBranchCondition(edge);
      if (cond === "true") {
        hasTrue = true;
      } else if (cond === "false") {
        hasFalse = true;
      }
    }

    const missing: Array<"true" | "false"> = [];
    if (!hasTrue) missing.push("true");
    if (!hasFalse) missing.push("false");

    if (missing.length > 0) {
      diagnostics.push({
        code: "MISSING_BRANCH",
        severity: "ERROR",
        message: `Decision "${node.label}" is missing outgoing ${missing.join(" & ")} branch(es).`,
        nodeIds: [node.id],
      });
    }
  }

  // 3. Infinite loop check: Tarjan SCC directed cycles without escape to a terminal node.
  const terminalIds = ir.nodes
    .filter((node) => TERMINAL_ESCAPE_TYPES.has(node.type))
    .map((node) => node.id);
  const canEscape = bfsReachable(terminalIds, revAdj);
  const sccs = findStronglyConnectedComponents(ir.nodes, adj);

  for (const component of sccs) {
    const isDirectedCycle =
      component.length > 1 ||
      (component.length === 1 &&
        (adj.get(component[0]) ?? []).includes(component[0]));

    if (!isDirectedCycle) {
      continue;
    }

    const hasEscapePath = component.some((id) => canEscape.has(id));
    if (hasEscapePath) {
      continue;
    }

    const orderedCycleIds = [...component].sort(
      (a, b) => (nodeOrder.get(a) ?? 0) - (nodeOrder.get(b) ?? 0),
    );
    const cycleNodes = orderedCycleIds
      .map((id) => nodeMap.get(id))
      .filter((node): node is GraphNode => node !== undefined);

    if (cycleNodes.length === 0) {
      continue;
    }

    const primaryNode =
      cycleNodes.find((node) => node.type === "DECISION") ?? cycleNodes[0];
    const cycleLabels = cycleNodes.map((node) => node.label).join(" -> ");

    diagnostics.push({
      code: "INFINITE_LOOP",
      severity: "ERROR",
      message: `Unescaped infinite loop on "${primaryNode.label}" (${cycleLabels}) with no terminal exit path.`,
      nodeIds: orderedCycleIds,
    });
  }

  return diagnostics;
}

function diagnosticDedupKey(diag: GraphDiagnostic): string {
  const sortedIds = [...diag.nodeIds].sort().join(",");
  return `${diag.code.trim().toUpperCase()}::${sortedIds}`;
}

/**
 * Merges LLM domain diagnostics with deterministic structural linter findings,
 * stripping false `INFINITE_LOOP` diagnostics on biological/business/math/general boards.
 */
export function mergeDiagnostics(
  visionDiagnostics: GraphDiagnostic[],
  linterDiagnostics: GraphDiagnostic[],
  ir: GraphIR,
): GraphDiagnostic[] {
  const allowInfiniteLoop = STRUCTURAL_LINT_DOMAINS.has(ir.domain);
  const validNodeIds = new Set(ir.nodes.map((node) => node.id));
  const mergedMap = new Map<string, GraphDiagnostic>();

  for (const diag of linterDiagnostics) {
    const sanitized: GraphDiagnostic = {
      ...diag,
      nodeIds: diag.nodeIds.filter((id) => validNodeIds.has(id)),
    };
    mergedMap.set(diagnosticDedupKey(sanitized), sanitized);
  }

  for (const diag of visionDiagnostics) {
    const normalizedCode = diag.code.trim().toUpperCase();
    if (!allowInfiniteLoop && normalizedCode === "INFINITE_LOOP") {
      continue;
    }
    const sanitized: GraphDiagnostic = {
      ...diag,
      code: normalizedCode || "DOMAIN_NOTE",
      nodeIds: diag.nodeIds.filter((id) => validNodeIds.has(id)),
    };
    const key = diagnosticDedupKey(sanitized);
    if (!mergedMap.has(key)) {
      mergedMap.set(key, sanitized);
    }
  }

  return Array.from(mergedMap.values());
}

/**
 * Re-runs deterministic structural linting on client-side graph edits while preserving
 * non-structural domain insights.
 */
export function reconcileDiagnosticsOnClientEdit(
  ir: GraphIR,
): GraphDiagnostic[] {
  const nonStructural = ir.diagnostics.filter(
    (diag) => !DETERMINISTIC_CODES.has(diag.code.trim().toUpperCase()),
  );
  const freshLint = lintGraph(ir);
  return mergeDiagnostics(nonStructural, freshLint, ir);
}
