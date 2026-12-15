import type { GraphEdge, GraphIR, GraphNode, GraphNodeType } from "./schema";

export type StepBranchChoice = "true" | "false";

export type StepRunStatus =
  | "idle"
  | "running"
  | "completed"
  | "halted_loop"
  | "error";

export interface StepTraceEntry {
  step: number;
  nodeId: string;
  nodeLabel: string;
  nodeType: GraphNodeType;
  note: string;
}

export interface StepRunState {
  currentNodeId: string | null;
  visitedNodeIds: string[];
  stepCount: number;
  status: StepRunStatus;
  branchChoice: StepBranchChoice;
  stateVisitCounts: Record<string, number>;
  trace: StepTraceEntry[];
  statusMessage: string;
}

const MAX_EXECUTION_STEPS = 24;
const MAX_REPEAT_STATE_VISITS = 3;

function pickEntryNode(ir: GraphIR): GraphNode | undefined {
  if (ir.nodes.length === 0) {
    return undefined;
  }
  const explicitStart = ir.nodes.find((node) => node.type === "START");
  if (explicitStart) {
    return explicitStart;
  }
  const inDegrees = new Map<string, number>();
  for (const node of ir.nodes) {
    inDegrees.set(node.id, 0);
  }
  for (const edge of ir.edges) {
    if (inDegrees.has(edge.to) && inDegrees.has(edge.from)) {
      inDegrees.set(edge.to, (inDegrees.get(edge.to) ?? 0) + 1);
    }
  }
  return ir.nodes.find((node) => (inDegrees.get(node.id) ?? 0) === 0) ?? ir.nodes[0];
}

function selectOutgoingEdge(
  node: GraphNode,
  outgoing: GraphEdge[],
  branchChoice: StepBranchChoice,
): GraphEdge | undefined {
  if (outgoing.length === 0) {
    return undefined;
  }
  if (node.type === "DECISION") {
    const exact = outgoing.find((edge) => edge.condition === branchChoice);
    if (exact) {
      return exact;
    }
    const labelMatch = outgoing.find((edge) => {
      const normalized = edge.label.trim().toLowerCase();
      return branchChoice === "true"
        ? normalized === "true" || normalized === "yes" || normalized === "valid"
        : normalized === "false" || normalized === "no" || normalized === "invalid";
    });
    if (labelMatch) {
      return labelMatch;
    }
  }

  // Allow Path B toggle on multi-outgoing non-decision nodes across Biology/Business graphs.
  if (branchChoice === "false" && outgoing.length > 1) {
    return outgoing[1];
  }

  return outgoing.find((edge) => edge.condition === "always") ?? outgoing[0];
}

/**
 * Initializes a deterministic client-side Step-Run simulation across any domain's `GraphIR`.
 */
export function createInitialStepRun(
  ir: GraphIR,
  branchChoice: StepBranchChoice = "true",
): StepRunState {
  const entryNode = pickEntryNode(ir);
  if (!entryNode) {
    return {
      currentNodeId: null,
      visitedNodeIds: [],
      stepCount: 0,
      status: "idle",
      branchChoice,
      stateVisitCounts: {},
      trace: [],
      statusMessage: "No graph nodes in this IR.",
    };
  }

  const initialStateKey = `${entryNode.id}:${branchChoice}`;

  return {
    currentNodeId: entryNode.id,
    visitedNodeIds: [entryNode.id],
    stepCount: 1,
    status: "running",
    branchChoice,
    stateVisitCounts: { [initialStateKey]: 1 },
    trace: [
      {
        step: 1,
        nodeId: entryNode.id,
        nodeLabel: entryNode.label,
        nodeType: entryNode.type,
        note: `Entered ${entryNode.label}`,
      },
    ],
    statusMessage: `Step 1: at "${entryNode.label}"`,
  };
}

/**
 * Advances the deterministic Step-Run state machine by one graph transition,
 * catching unescaped software loops, decision dead ends, and clean cycle passes.
 */
export function advanceStepRun(
  ir: GraphIR,
  state: StepRunState,
): StepRunState {
  if (state.status !== "running" || !state.currentNodeId) {
    return state;
  }

  const nodeMap = new Map(ir.nodes.map((node) => [node.id, node]));
  const current = nodeMap.get(state.currentNodeId);
  if (!current) {
    return {
      ...state,
      status: "error",
      statusMessage: `Missing node "${state.currentNodeId}" in GraphIR.`,
    };
  }

  if (current.type === "ERROR") {
    return {
      ...state,
      status: "error",
      statusMessage: `Halted at error state "${current.label}".`,
    };
  }

  const outgoing = ir.edges.filter(
    (edge) => edge.from === current.id && nodeMap.has(edge.to),
  );

  if (
    (current.type === "END" || current.type === "DATABASE") &&
    outgoing.length === 0
  ) {
    return {
      ...state,
      status: "completed",
      statusMessage: `Execution reached terminal "${current.label}" in ${state.stepCount} step(s).`,
    };
  }

  const chosenEdge = selectOutgoingEdge(current, outgoing, state.branchChoice);
  if (!chosenEdge) {
    return {
      ...state,
      status: current.type === "DECISION" ? "error" : "completed",
      statusMessage:
        current.type === "DECISION"
          ? `Decision "${current.label}" has no outgoing "${state.branchChoice}" branch.`
          : `Completed walkthrough at "${current.label}" in ${state.stepCount} step(s).`,
    };
  }

  const nextNode = nodeMap.get(chosenEdge.to);
  if (!nextNode) {
    return {
      ...state,
      status: "error",
      statusMessage: `Dangling edge target "${chosenEdge.to}".`,
    };
  }

  const nextStepCount = state.stepCount + 1;
  const edgeDesc = chosenEdge.label.trim() || chosenEdge.condition || "next";
  const nextVisitKey = `${nextNode.id}:${state.branchChoice}`;
  const nextVisits = (state.stateVisitCounts[nextVisitKey] ?? 0) + 1;

  const updatedVisited = state.visitedNodeIds.includes(nextNode.id)
    ? state.visitedNodeIds
    : [...state.visitedNodeIds, nextNode.id];

  const updatedTrace: StepTraceEntry[] = [
    ...state.trace,
    {
      step: nextStepCount,
      nodeId: nextNode.id,
      nodeLabel: nextNode.label,
      nodeType: nextNode.type,
      note: `${current.label} --[${edgeDesc}]--> ${nextNode.label}`,
    },
  ];

  const isNaturalCycleDomain =
    ir.domain === "BIOLOGY" || ir.domain === "BUSINESS";

  if (
    nextVisits >= MAX_REPEAT_STATE_VISITS ||
    nextStepCount >= MAX_EXECUTION_STEPS
  ) {
    return {
      ...state,
      currentNodeId: nextNode.id,
      visitedNodeIds: updatedVisited,
      stepCount: nextStepCount,
      status: isNaturalCycleDomain ? "completed" : "halted_loop",
      stateVisitCounts: {
        ...state.stateVisitCounts,
        [nextVisitKey]: nextVisits,
      },
      trace: updatedTrace,
      statusMessage: isNaturalCycleDomain
        ? `Cycle pass verified through "${nextNode.label}" in ${nextStepCount} steps.`
        : `Loop guard halted at "${nextNode.label}" after ${nextStepCount} steps (${nextVisits} visits).`,
    };
  }

  const nextHasOutgoing = ir.edges.some(
    (edge) => edge.from === nextNode.id && nodeMap.has(edge.to),
  );
  if (
    (nextNode.type === "END" || nextNode.type === "DATABASE") &&
    !nextHasOutgoing
  ) {
    return {
      ...state,
      currentNodeId: nextNode.id,
      visitedNodeIds: updatedVisited,
      stepCount: nextStepCount,
      status: "completed",
      stateVisitCounts: {
        ...state.stateVisitCounts,
        [nextVisitKey]: nextVisits,
      },
      trace: updatedTrace,
      statusMessage: `Completed cleanly at "${nextNode.label}" in ${nextStepCount} steps.`,
    };
  }

  if (nextNode.type === "ERROR") {
    return {
      ...state,
      currentNodeId: nextNode.id,
      visitedNodeIds: updatedVisited,
      stepCount: nextStepCount,
      status: "error",
      stateVisitCounts: {
        ...state.stateVisitCounts,
        [nextVisitKey]: nextVisits,
      },
      trace: updatedTrace,
      statusMessage: `Triggered error exit "${nextNode.label}" at step ${nextStepCount}.`,
    };
  }

  return {
    ...state,
    currentNodeId: nextNode.id,
    visitedNodeIds: updatedVisited,
    stepCount: nextStepCount,
    status: "running",
    stateVisitCounts: {
      ...state.stateVisitCounts,
      [nextVisitKey]: nextVisits,
    },
    trace: updatedTrace,
    statusMessage: `Step ${nextStepCount}: ${current.label} -> ${nextNode.label}`,
  };
}
