import type {
  GraphIR,
  SimulationControl,
  SimulationSpec,
} from "./schema";

export type SandboxNodeStatus = "ACTIVE" | "STALLED" | "BOTTLENECK";
export type ControlValueMap = Record<string, number | boolean>;

export interface ControlEvaluation {
  control: SimulationControl;
  value: number | boolean;
  triggered: boolean;
  severity: "NORMAL" | "BOTTLENECK" | "STALLED";
  affectedNodeIds: string[];
  metricLabel: string;
}

export interface LiveSimulationMetric {
  label: string;
  value: string;
}

export interface WhatIfEvaluationResult {
  nodeStatuses: Record<string, SandboxNodeStatus>;
  stalledNodeIds: string[];
  bottleneckNodeIds: string[];
  activeNodeIds: string[];
  throughputPercent: number;
  liveMetrics: LiveSimulationMetric[];
  alerts: string[];
  controlEvaluations: ControlEvaluation[];
  hasActiveStress: boolean;
  evaluationMs: number;
}

/**
 * Initializes sandbox control values from `simulation.controls` defaults.
 */
export function buildInitialControlValues(
  simulation?: SimulationSpec | null,
): ControlValueMap {
  if (!simulation) {
    return {};
  }
  const values: ControlValueMap = {};
  for (const control of simulation.controls) {
    values[control.id] = control.defaultValue;
  }
  return values;
}

function collectDownstreamNodes(
  seedIds: string[],
  adj: Map<string, string[]>,
): Set<string> {
  const visited = new Set<string>();
  const queue: string[] = [];

  for (const id of seedIds) {
    if (!visited.has(id)) {
      visited.add(id);
      queue.push(id);
    }
  }

  let head = 0;
  while (head < queue.length) {
    const curr = queue[head++];
    for (const next of adj.get(curr) ?? []) {
      if (!visited.has(next)) {
        visited.add(next);
        queue.push(next);
      }
    }
  }

  return visited;
}

/**
 * Deterministically evaluates the live What-If Stress-Test Sandbox against
 * `GraphIR`, propagating knockout stalls downstream and flagging slider bottlenecks.
 */
export function evaluateWhatIfSimulation(
  ir: GraphIR,
  controlValues: ControlValueMap,
): WhatIfEvaluationResult {
  const startedAt =
    typeof performance !== "undefined" ? performance.now() : Date.now();

  const nodeMap = new Map(ir.nodes.map((node) => [node.id, node]));
  const adj = new Map<string, string[]>();
  for (const node of ir.nodes) {
    adj.set(node.id, []);
  }
  for (const edge of ir.edges) {
    if (nodeMap.has(edge.from) && nodeMap.has(edge.to)) {
      adj.get(edge.from)?.push(edge.to);
    }
  }

  const stalledSet = new Set<string>();
  const bottleneckSet = new Set<string>();
  const alerts: string[] = [];
  const controlEvaluations: ControlEvaluation[] = [];

  const controls = ir.simulation?.controls ?? [];
  let sliderRatioSum = 0;
  let sliderCount = 0;

  for (const control of controls) {
    const validAffected = control.affectedNodeIds.filter((id) =>
      nodeMap.has(id),
    );
    const rawVal = controlValues[control.id];

    if (control.type === "toggle") {
      const enabled =
        typeof rawVal === "boolean"
          ? rawVal
          : Boolean(control.defaultValue);

      if (enabled) {
        const seeds =
          validAffected.length > 0
            ? validAffected
            : ir.nodes.slice(0, 1).map((n) => n.id);
        const cascaded = collectDownstreamNodes(seeds, adj);
        for (const id of cascaded) {
          stalledSet.add(id);
        }
        const affectedLabels = Array.from(cascaded)
          .map((id) => nodeMap.get(id)?.label ?? id)
          .slice(0, 4)
          .join(" → ");
        alerts.push(
          `${control.label} ON: stalled ${cascaded.size} node(s) (${affectedLabels}${cascaded.size > 4 ? "…" : ""}). ${control.impactSummary}`,
        );
        controlEvaluations.push({
          control,
          value: true,
          triggered: true,
          severity: "STALLED",
          affectedNodeIds: Array.from(cascaded),
          metricLabel: `Stalled (${cascaded.size} nodes)`,
        });
      } else {
        controlEvaluations.push({
          control,
          value: false,
          triggered: false,
          severity: "NORMAL",
          affectedNodeIds: validAffected,
          metricLabel: "Active (Nominal)",
        });
      }
      continue;
    }

    // Slider parameter stress evaluation
    const min = control.min ?? 0;
    const max = control.max ?? 100;
    const span = Math.max(1e-6, max - min);
    const defaultNum =
      typeof control.defaultValue === "number"
        ? control.defaultValue
        : min + span * 0.5;
    const currentNum =
      typeof rawVal === "number" ? rawVal : defaultNum;

    const norm = Math.min(1, Math.max(0, (currentNum - min) / span));
    const unitSuffix = control.unit ? ` ${control.unit}` : "";
    const stepTol = (control.step ?? span * 0.05) * 0.5;
    const movedFromDefault = Math.abs(currentNum - defaultNum) > stepTol;

    // Effective normalized throughput contribution relative to baseline
    const relFactor =
      defaultNum > 0
        ? Math.min(1.6, Math.max(0, currentNum / defaultNum))
        : norm * 1.5;
    sliderRatioSum += relFactor;
    sliderCount++;

    if (min === 0 && defaultNum > 0 && currentNum <= min + 1e-6) {
      const seeds =
        validAffected.length > 0
          ? validAffected
          : ir.nodes.slice(0, 1).map((n) => n.id);
      const cascaded = collectDownstreamNodes(seeds, adj);
      for (const id of cascaded) {
        stalledSet.add(id);
      }
      alerts.push(
        `${control.label} at 0${unitSuffix}: downstream flow stalled. ${control.impactSummary}`,
      );
      controlEvaluations.push({
        control,
        value: currentNum,
        triggered: true,
        severity: "STALLED",
        affectedNodeIds: Array.from(cascaded),
        metricLabel: `${currentNum}${unitSuffix} (Stalled)`,
      });
    } else if (movedFromDefault && (norm <= 0.25 || norm >= 0.82)) {
      for (const id of validAffected) {
        if (!stalledSet.has(id)) {
          bottleneckSet.add(id);
        }
      }
      const directionLabel = norm <= 0.25 ? "Low supply" : "Saturation load";
      alerts.push(
        `${control.label} (${currentNum}${unitSuffix} · ${directionLabel}): ${control.impactSummary}`,
      );
      controlEvaluations.push({
        control,
        value: currentNum,
        triggered: true,
        severity: "BOTTLENECK",
        affectedNodeIds: validAffected,
        metricLabel: `${currentNum}${unitSuffix} (Bottleneck)`,
      });
    } else {
      controlEvaluations.push({
        control,
        value: currentNum,
        triggered: false,
        severity: "NORMAL",
        affectedNodeIds: validAffected,
        metricLabel: `${currentNum}${unitSuffix}`,
      });
    }
  }

  const nodeStatuses: Record<string, SandboxNodeStatus> = {};
  const stalledNodeIds: string[] = [];
  const bottleneckNodeIds: string[] = [];
  const activeNodeIds: string[] = [];

  for (const node of ir.nodes) {
    if (stalledSet.has(node.id)) {
      nodeStatuses[node.id] = "STALLED";
      stalledNodeIds.push(node.id);
    } else if (bottleneckSet.has(node.id)) {
      nodeStatuses[node.id] = "BOTTLENECK";
      bottleneckNodeIds.push(node.id);
    } else {
      nodeStatuses[node.id] = "ACTIVE";
      activeNodeIds.push(node.id);
    }
  }

  const totalNodes = Math.max(1, ir.nodes.length);
  const survivalRatio = (totalNodes - stalledNodeIds.length) / totalNodes;
  const bottleneckPenalty = bottleneckNodeIds.length > 0 ? 0.82 : 1;
  const sliderFactor =
    sliderCount > 0 ? Math.min(1.5, sliderRatioSum / sliderCount) : 1;

  const throughputPercent = Math.max(
    0,
    Math.min(
      150,
      Math.round(survivalRatio * bottleneckPenalty * sliderFactor * 100),
    ),
  );

  const finishedAt =
    typeof performance !== "undefined" ? performance.now() : Date.now();

  const liveMetrics = computeLiveFormulaMetrics(
    controlEvaluations,
    throughputPercent,
  );

  return {
    nodeStatuses,
    stalledNodeIds,
    bottleneckNodeIds,
    activeNodeIds,
    throughputPercent,
    liveMetrics,
    alerts,
    controlEvaluations,
    hasActiveStress:
      stalledNodeIds.length > 0 ||
      bottleneckNodeIds.length > 0 ||
      alerts.length > 0,
    evaluationMs: Math.max(
      0.1,
      Number((finishedAt - startedAt).toFixed(2)),
    ),
  };
}

function scaleResistanceOhms(val: number, unit: string): number {
  const u = unit.toLowerCase();
  if (u.includes("mω") || u.includes("mohm") || unit.includes("MΩ")) {
    return val * 1_000_000;
  }
  if (u.includes("k")) return val * 1_000;
  return val;
}

function scaleCapacitanceFarads(val: number, unit: string): number {
  const u = unit.toLowerCase();
  if (u.includes("pf")) return val * 1e-12;
  if (u.includes("nf")) return val * 1e-9;
  if (u.includes("uf") || u.includes("µf") || u.includes("μf")) return val * 1e-6;
  if (u.includes("mf")) return val * 1e-3;
  return val;
}

function formatFreqHz(hz: number): string {
  if (hz >= 1_000_000) return `${(hz / 1_000_000).toFixed(2)} MHz`;
  if (hz >= 1_000) return `${(hz / 1_000).toFixed(2)} kHz`;
  return `${hz.toFixed(1)} Hz`;
}

function formatTimeSec(sec: number): string {
  if (sec < 1e-6) return `${(sec * 1e9).toFixed(2)} ns`;
  if (sec < 1e-3) return `${(sec * 1e6).toFixed(1)} µs`;
  if (sec < 1) return `${(sec * 1e3).toFixed(2)} ms`;
  return `${sec.toFixed(2)} s`;
}

function computeLiveFormulaMetrics(
  evals: ControlEvaluation[],
  throughputPercent: number,
): LiveSimulationMetric[] {
  const sliders = evals.filter((ev) => ev.control.type === "slider");
  const rCtrl = sliders.find((ev) => {
    const l = ev.control.label.toLowerCase();
    const u = (ev.control.unit ?? "").toLowerCase();
    return (
      l === "r" ||
      l.startsWith("r ") ||
      l.includes("resist") ||
      u.includes("ω") ||
      u.includes("ohm")
    );
  });
  const cCtrl = sliders.find((ev) => {
    const l = ev.control.label.toLowerCase();
    const u = (ev.control.unit ?? "").toLowerCase();
    return l === "c" || l.startsWith("c ") || l.includes("capacit") || u.endsWith("f");
  });

  if (
    rCtrl &&
    cCtrl &&
    typeof rCtrl.value === "number" &&
    typeof cCtrl.value === "number" &&
    rCtrl.value > 0 &&
    cCtrl.value > 0
  ) {
    const rOhms = scaleResistanceOhms(rCtrl.value, rCtrl.control.unit ?? "");
    const cFarads = scaleCapacitanceFarads(cCtrl.value, cCtrl.control.unit ?? "");
    if (rOhms > 0 && cFarads > 0) {
      const tau = rOhms * cFarads;
      const fc = 1 / (2 * Math.PI * tau);
      return [
        { label: "Cutoff fc", value: formatFreqHz(fc) },
        { label: "Time Const τ", value: formatTimeSec(tau) },
      ];
    }
  }

  const vCtrl = sliders.find((ev) => {
    const l = ev.control.label.toLowerCase();
    const u = (ev.control.unit ?? "").toLowerCase();
    return l === "v" || l.includes("volt") || u === "v";
  });
  if (
    vCtrl &&
    rCtrl &&
    typeof vCtrl.value === "number" &&
    typeof rCtrl.value === "number" &&
    rCtrl.value > 0
  ) {
    const rOhms = scaleResistanceOhms(rCtrl.value, rCtrl.control.unit ?? "");
    if (rOhms > 0) {
      const amps = vCtrl.value / rOhms;
      const watts = vCtrl.value * amps;
      const formattedAmps =
        amps < 1e-3
          ? `${(amps * 1e6).toFixed(2)} µA`
          : amps < 1
            ? `${(amps * 1e3).toFixed(2)} mA`
            : `${amps.toFixed(2)} A`;
      return [
        { label: "Current I", value: formattedAmps },
        { label: "Power P", value: `${watts.toFixed(2)} W` },
      ];
    }
  }

  return sliders.length > 0
    ? [{ label: "Formula Yield", value: `${throughputPercent}%` }]
    : [];
}
