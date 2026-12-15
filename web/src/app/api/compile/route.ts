import { GoogleGenAI, type GenerateContentConfig } from "@google/genai";
import { z } from "zod";
import {
  compileToMermaid,
  extractDiagnosticNodeSets,
} from "@/lib/compiler/codegen";
import { lintGraph, mergeDiagnostics } from "@/lib/compiler/linter";
import {
  GraphIRSchema,
  type ExamPrepSpec,
  type GraphIR,
  type NormalizedBBox,
  type SimulationMode,
} from "@/lib/compiler/schema";

const PRIMARY_MODEL = "gemini-3.5-flash-lite";
const MODEL_CASCADE = [
  "gemini-3.5-flash-lite",
  "gemini-3.5-flash",
] as const;
const PER_ATTEMPT_TIMEOUT_MS = 15_000;
const FAST_503_RETRY_DELAY_MS = 400;
const MAX_OUTPUT_TOKENS = 4096;
const RETRYABLE_HTTP_CODES = new Set([404, 429, 500, 502, 503, 504]);

function sleep(ms: number): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

function extractHttpStatus(err: unknown): number | null {
  if (typeof err === "object" && err !== null) {
    const rec = err as { status?: unknown; statusCode?: unknown; code?: unknown };
    for (const candidate of [rec.status, rec.statusCode, rec.code]) {
      if (typeof candidate === "number" && candidate >= 100 && candidate < 600) {
        return candidate;
      }
    }
  }
  const msg = err instanceof Error ? err.message : String(err ?? "");
  const codeMatch = /\b(400|404|429|500|502|503|504)\b/.exec(msg);
  return codeMatch ? Number(codeMatch[1]) : null;
}

function isRetryableError(err: unknown): boolean {
  const status = extractHttpStatus(err);
  if (status !== null) {
    return RETRYABLE_HTTP_CODES.has(status);
  }
  const name = err instanceof Error ? err.name.toLowerCase() : "";
  const msg = (err instanceof Error ? err.message : String(err ?? "")).toLowerCase();
  if (
    msg.includes("api key") ||
    msg.includes("api_key_invalid") ||
    msg.includes("permission_denied") ||
    msg.includes("invalid_argument")
  ) {
    return false;
  }
  return (
    name.includes("abort") ||
    name.includes("timeout") ||
    msg.includes("abort") ||
    msg.includes("timeout") ||
    msg.includes("timed out") ||
    msg.includes("econnreset") ||
    msg.includes("etimedout") ||
    msg.includes("fetch failed") ||
    msg.includes("network") ||
    msg.includes("resource_exhausted") ||
    msg.includes("unavailable") ||
    msg.includes("deadline_exceeded") ||
    msg.includes("overloaded") ||
    msg.includes("empty response") ||
    msg.includes("non-json") ||
    msg.includes("schema validation")
  );
}

export const maxDuration = 60;

const CORS_HEADERS: Record<string, string> = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
  "Access-Control-Allow-Headers": "Content-Type",
};

const CompileRequestSchema = z
  .object({
    imageBase64: z.string().nullish(),
    mimeType: z.string().nullish(),
    spokenOverride: z.string().nullish(),
    previousIr: GraphIRSchema.nullish(),
  })
  .superRefine((data, ctx) => {
    const hasImage = Boolean(data.imageBase64 && data.imageBase64.trim().length > 0);
    const hasOverride = Boolean(
      data.spokenOverride && data.spokenOverride.trim().length > 0,
    );
    const hasPrevious = Boolean(data.previousIr);

    if (!hasImage && !(hasPrevious && hasOverride)) {
      ctx.addIssue({
        code: z.ZodIssueCode.custom,
        message:
          "Provide imageBase64 to compile a whiteboard, or provide both previousIr and spokenOverride to apply a live edit.",
      });
    }
  });

const UNIVERSAL_IR_RESPONSE_JSON_SCHEMA = {
  type: "object",
  properties: {
    domain: {
      type: "string",
      enum: [
        "BIOLOGY",
        "BUSINESS",
        "SOFTWARE",
        "DATABASE",
        "MATH",
        "PHYSICS",
        "ENGINEERING",
        "PROCESS",
        "GENERAL",
      ],
    },
    title: { type: "string" },
    version: { type: "integer", minimum: 1 },
    summary: {
      type: "string",
      description: "Crisp 1-sentence plain-English synthesis of the board.",
    },
    spokenOverrideApplied: { type: "string" },
    nodes: {
      type: "array",
      items: {
        type: "object",
        properties: {
          id: { type: "string" },
          label: { type: "string" },
          type: {
            type: "string",
            enum: [
              "START",
              "PROCESS",
              "DECISION",
              "DATABASE",
              "ERROR",
              "END",
              "CONCEPT",
            ],
          },
          bbox: {
            type: "array",
            description:
              "Normalized [x, y, width, height] coordinates in [0, 1] relative to the image (top-left origin).",
            items: { type: "number", minimum: 0, maximum: 1 },
            minItems: 4,
            maxItems: 4,
          },
        },
        required: ["id", "label", "type", "bbox"],
      },
    },
    edges: {
      type: "array",
      items: {
        type: "object",
        properties: {
          from: { type: "string" },
          to: { type: "string" },
          label: { type: "string" },
          condition: {
            type: "string",
            enum: ["always", "true", "false"],
          },
        },
        required: ["from", "to", "label", "condition"],
      },
    },
    diagnostics: {
      type: "array",
      items: {
        type: "object",
        properties: {
          code: { type: "string" },
          severity: {
            type: "string",
            enum: ["ERROR", "WARNING", "INFO"],
          },
          message: { type: "string" },
          nodeIds: {
            type: "array",
            items: { type: "string" },
          },
        },
        required: ["code", "severity", "message", "nodeIds"],
      },
    },
    equations: {
      type: "array",
      items: { type: "string" },
    },
    takeaways: {
      type: "array",
      items: { type: "string" },
    },
    sqlDdl: { type: "string" },
    mermaid: { type: "string" },
    simulation: {
      type: "object",
      nullable: true,
      properties: {
        mode: {
          type: "string",
          enum: [
            "PATHWAY_KNOCKOUT",
            "FORMULA_SLIDERS",
            "FUNNEL_THROUGHPUT",
            "SQL_QUERY",
          ],
        },
        title: { type: "string" },
        controls: {
          type: "array",
          items: {
            type: "object",
            properties: {
              id: { type: "string" },
              label: { type: "string" },
              type: {
                type: "string",
                enum: ["toggle", "slider"],
              },
              min: { type: "number" },
              max: { type: "number" },
              step: { type: "number" },
              defaultBool: { type: "boolean" },
              defaultNum: { type: "number" },
              unit: { type: "string" },
              affectedNodeIds: {
                type: "array",
                items: { type: "string" },
              },
              impactSummary: { type: "string" },
            },
            required: [
              "id",
              "label",
              "type",
              "defaultBool",
              "defaultNum",
              "affectedNodeIds",
              "impactSummary",
            ],
          },
        },
        sampleQuerySql: { type: "string" },
      },
      required: ["mode", "title", "controls", "sampleQuerySql"],
    },
    examPrep: {
      type: "object",
      properties: {
        vivaQuestions: {
          type: "array",
          items: { type: "string" },
        },
        commonTraps: {
          type: "array",
          items: { type: "string" },
        },
        quickRevisionBullets: {
          type: "array",
          items: { type: "string" },
        },
      },
      required: ["vivaQuestions", "commonTraps", "quickRevisionBullets"],
    },
  },
  required: [
    "domain",
    "title",
    "version",
    "summary",
    "spokenOverrideApplied",
    "nodes",
    "edges",
    "diagnostics",
    "equations",
    "takeaways",
    "sqlDdl",
    "mermaid",
    "examPrep",
  ],
};

function jsonWithCors(
  body: unknown,
  status: number,
  extraHeaders?: Record<string, string>,
): Response {
  return Response.json(body, {
    status,
    headers: {
      ...CORS_HEADERS,
      ...extraHeaders,
    },
  });
}

function errorResponse(error: string, status: number): Response {
  return jsonWithCors({ error }, status);
}

function parseBase64Image(
  raw: string,
  explicitMimeType?: string | null,
): { mimeType: string; data: string } | null {
  const trimmed = raw.trim();
  const dataUrlMatch = /^data:(image\/[a-zA-Z0-9.+-]+);base64,([\s\S]+)$/.exec(
    trimmed,
  );

  const safeExplicitMime =
    explicitMimeType && /^image\/[a-zA-Z0-9.+-]+$/i.test(explicitMimeType.trim())
      ? explicitMimeType.trim().toLowerCase()
      : null;

  if (dataUrlMatch) {
    const mimeType = safeExplicitMime ?? dataUrlMatch[1].toLowerCase();
    const data = dataUrlMatch[2].replace(/\s+/g, "");
    return data.length > 0 ? { mimeType, data } : null;
  }

  const normalized = trimmed.replace(/\s+/g, "");
  if (!normalized || !/^[A-Za-z0-9+/=]+$/.test(normalized)) {
    return null;
  }

  return {
    mimeType: safeExplicitMime ?? "image/jpeg",
    data: normalized,
  };
}

function stripJsonCodeFence(text: string): string {
  const trimmed = text.trim();
  const fenceMatch = /^```(?:json)?\s*([\s\S]*?)\s*```$/i.exec(trimmed);
  if (fenceMatch) {
    return fenceMatch[1].trim();
  }
  return trimmed
    .replace(/^```(?:json)?\s*/i, "")
    .replace(/\s*```$/i, "")
    .trim();
}

function extractBalancedJsonObject(text: string): string | null {
  const start = text.indexOf("{");
  if (start === -1) {
    return null;
  }
  let depth = 0;
  let inString = false;
  let escaped = false;
  for (let i = start; i < text.length; i++) {
    const ch = text[i];
    if (inString) {
      if (escaped) {
        escaped = false;
      } else if (ch === "\\") {
        escaped = true;
      } else if (ch === '"') {
        inString = false;
      }
      continue;
    }
    if (ch === '"') {
      inString = true;
    } else if (ch === "{") {
      depth += 1;
    } else if (ch === "}") {
      depth -= 1;
      if (depth === 0) {
        return text.slice(start, i + 1);
      }
    }
  }
  return null;
}

function parseJsonDefensively(rawText: string): unknown {
  const cleaned = stripJsonCodeFence(rawText);
  try {
    return JSON.parse(cleaned);
  } catch (directErr) {
    const extracted = extractBalancedJsonObject(cleaned);
    if (extracted && extracted !== cleaned) {
      return JSON.parse(extracted);
    }
    throw directErr;
  }
}

function buildUniversalPrompt(params: {
  hasImage: boolean;
  spokenOverride: string;
  previousIr?: GraphIR | null;
}): string {
  const { hasImage, spokenOverride, previousIr } = params;
  const trimmedOverride = spokenOverride.trim();
  const nextVersion = previousIr ? previousIr.version + 1 : 1;

  const lines: string[] = [
    "You are the universal BoardCompile IR Compiler Frontend. Respond quickly with crisp, compact values.",
    hasImage
      ? "Analyze the whiteboard image and return ONLY a single valid JSON object matching the GraphIR schema."
      : "Apply the user's edit to previousIr and return ONLY the updated GraphIR JSON object.",
    "",
    "Strict Brevity & Accuracy Rules:",
    '1. "domain": one of "BIOLOGY", "BUSINESS", "SOFTWARE", "DATABASE", "MATH", "PHYSICS", "ENGINEERING", "PROCESS", "GENERAL".',
    '2. "title": short title (<= 6 words).',
    `3. "version": ${nextVersion}.`,
    '4. "summary": MAX 1 concise sentence (<= 22 words).',
    '5. Transcribe EVERY visible label, stage, formula, and arrow accurately. Do NOT invent filler nodes.',
    '6. "nodes": array of { id: "N1".., label: exact board label (<= 5 words), type: "START"|"PROCESS"|"DECISION"|"DATABASE"|"ERROR"|"END"|"CONCEPT", bbox: [x,y,w,h] normalized 0..1 top-left origin }.',
    '7. "edges": array of { from, to, label (concise or ""), condition ("true"|"false" for DECISION, else "always") }. For pure MATH/PHYSICS/ENGINEERING equation or circuit sheets without workflow branches, return "edges": [].',
    '8. "equations": KaTeX LaTeX strings WITHOUT $ delimiters (use \\rightarrow and \\text{...}); [] if none.',
    '9. "takeaways": MAX 3 short factual bullets (<= 14 words each).',
    '10. "sqlDdl": valid SQLite CREATE TABLE DDL ONLY for DATABASE or table-backed SOFTWARE boards, else "".',
    '11. "mermaid": compact valid "flowchart TD" string (or "" if edges is empty).',
    "",
    "Domain Diagnostics (max 3 concise items):",
    '- { code, severity: "ERROR"|"WARNING"|"INFO", message (<= 15 words), nodeIds }.',
    "- NEVER flag valid biological feedback cycles (ATP/ADP, Calvin Cycle with G3P exit, Krebs) or business feedback loops as INFINITE_LOOP.",
    "- BIOLOGY: missing steps/enzymes/locations or unbalanced reactions. BUSINESS: missing fallbacks/bottlenecks. SOFTWARE/DB: dead nodes, unescaped loops, missing branches. MATH/PHYSICS/ENGINEERING: missing steps or sign errors.",
    "",
    'Interactive Simulation ("simulation", omit or null if pure static text with no controllable parameters):',
    '- BIOLOGY/SOFTWARE flow: mode "PATHWAY_KNOCKOUT", 2-3 "toggle" controls (defaultBool=false, defaultNum=0, affectedNodeIds, brief impactSummary).',
    '- MATH/PHYSICS/ENGINEERING: mode "FORMULA_SLIDERS", 2-3 "slider" controls with min, max, step, defaultNum, defaultBool=false, unit (e.g. "kΩ", "nF", "V", "mM"), affectedNodeIds, brief impactSummary.',
    '- BUSINESS: mode "FUNNEL_THROUGHPUT", 2-3 "slider" controls.',
    '- DATABASE/SQL SOFTWARE: mode "SQL_QUERY", INSERT seed + final SELECT check in "sampleQuerySql" matching sqlDdl; otherwise "sampleQuerySql": "".',
    "",
    'Exam Prep ("examPrep"):',
    '- "vivaQuestions": MAX 3 short, sharp questions (<= 14 words each).',
    '- "commonTraps": MAX 3 concise exam traps/diagnostic warnings.',
    '- "quickRevisionBullets": MAX 3 crisp recall bullets.',
  ];

  if (trimmedOverride) {
    lines.push(
      "",
      `User Spoken/Typed Edit Request: ${JSON.stringify(trimmedOverride)}`,
      'Apply every requested addition, removal, rename, rewiring, equation update, or schema change, and summarize what you applied in "spokenOverrideApplied".',
    );
  } else {
    lines.push("", 'Set "spokenOverrideApplied" to "".');
  }

  if (previousIr) {
    lines.push(
      "",
      "Previous GraphIR Revision (preserve existing node IDs and bbox coordinates for unchanged nodes so BoardDiff computes clean structural diffs; increment version):",
      JSON.stringify(previousIr),
    );
  }

  return lines.join("\n");
}

function clampUnit(value: unknown, fallback = 0): number {
  const num = typeof value === "number" && Number.isFinite(value) ? value : fallback;
  return Math.min(1, Math.max(0, Number(num.toFixed(4))));
}

function normalizeBBox(raw: unknown): NormalizedBBox | undefined {
  if (!Array.isArray(raw) || raw.length !== 4) {
    return undefined;
  }
  const x = clampUnit(raw[0], 0.1);
  const y = clampUnit(raw[1], 0.1);
  const w = Math.max(0.02, Math.min(1 - x, clampUnit(raw[2], 0.18)));
  const h = Math.max(0.02, Math.min(1 - y, clampUnit(raw[3], 0.1)));
  return [x, y, w, h];
}

function defaultSimulationModeForDomain(
  domain: string,
  hasSql: boolean,
): SimulationMode {
  if (hasSql) return "SQL_QUERY";
  if (domain === "MATH" || domain === "PHYSICS" || domain === "ENGINEERING") {
    return "FORMULA_SLIDERS";
  }
  if (domain === "BUSINESS") return "FUNNEL_THROUGHPUT";
  return "PATHWAY_KNOCKOUT";
}

function normalizeSimulation(
  rawSim: unknown,
  domain: string,
  hasSql: boolean,
  validNodeIds: Set<string>,
): Record<string, unknown> | null {
  const fallbackMode = defaultSimulationModeForDomain(domain, hasSql);
  if (typeof rawSim !== "object" || rawSim === null) {
    if (hasSql) {
      return {
        mode: "SQL_QUERY",
        title: "SQLite Schema Verification",
        controls: [],
        sampleQuerySql: undefined,
      };
    }
    return null;
  }

  const sim = { ...(rawSim as Record<string, unknown>) };
  const rawMode = typeof sim.mode === "string" ? sim.mode.trim().toUpperCase() : "";
  const validModes = new Set([
    "PATHWAY_KNOCKOUT",
    "FORMULA_SLIDERS",
    "FUNNEL_THROUGHPUT",
    "SQL_QUERY",
  ]);
  const mode = validModes.has(rawMode) ? rawMode : fallbackMode;
  const title =
    typeof sim.title === "string" && sim.title.trim()
      ? sim.title.trim()
      : "Live What-If Sandbox";

  const rawControls = Array.isArray(sim.controls) ? sim.controls : [];
  const controls = rawControls
    .slice(0, 3)
    .map((item, idx) => {
      if (typeof item !== "object" || item === null) return null;
      const ctrl = item as Record<string, unknown>;
      const label = typeof ctrl.label === "string" ? ctrl.label.trim() : "";
      if (!label) return null;

      const id =
        typeof ctrl.id === "string" && ctrl.id.trim()
          ? ctrl.id.trim()
          : `ctrl_${idx + 1}`;
      const ctrlType =
        typeof ctrl.type === "string" &&
        ctrl.type.trim().toLowerCase() === "slider"
          ? "slider"
          : "toggle";

      const affectedNodeIds = Array.isArray(ctrl.affectedNodeIds)
        ? ctrl.affectedNodeIds.filter(
            (nid): nid is string =>
              typeof nid === "string" && validNodeIds.has(nid),
          )
        : [];
      const impactSummary =
        typeof ctrl.impactSummary === "string" && ctrl.impactSummary.trim()
          ? ctrl.impactSummary.trim()
          : `Affects ${label}`;

      if (ctrlType === "toggle") {
        const defaultVal =
          typeof ctrl.defaultValue === "boolean"
            ? ctrl.defaultValue
            : typeof ctrl.defaultBool === "boolean"
              ? ctrl.defaultBool
              : false;
        return {
          id,
          label,
          type: "toggle" as const,
          defaultValue: defaultVal,
          affectedNodeIds,
          impactSummary,
        };
      }

      const rawMin =
        typeof ctrl.min === "number" && Number.isFinite(ctrl.min)
          ? ctrl.min
          : 0;
      const rawMax =
        typeof ctrl.max === "number" && Number.isFinite(ctrl.max)
          ? ctrl.max
          : Math.max(rawMin + 100, 100);
      const min = Math.min(rawMin, rawMax);
      const max = rawMax > rawMin ? rawMax : rawMin + 100;
      const rawStep =
        typeof ctrl.step === "number" && Number.isFinite(ctrl.step) && ctrl.step > 0
          ? ctrl.step
          : Number(((max - min) / 20).toFixed(2)) || 1;
      const rawDefaultNum =
        typeof ctrl.defaultValue === "number" && Number.isFinite(ctrl.defaultValue)
          ? ctrl.defaultValue
          : typeof ctrl.defaultNum === "number" && Number.isFinite(ctrl.defaultNum)
            ? ctrl.defaultNum
            : Number(((min + max) * 0.5).toFixed(2));
      const defaultNum = Math.min(max, Math.max(min, rawDefaultNum));
      const unit = typeof ctrl.unit === "string" ? ctrl.unit.trim() : "";

      return {
        id,
        label,
        type: "slider" as const,
        min,
        max,
        step: rawStep,
        defaultValue: defaultNum,
        unit: unit || undefined,
        affectedNodeIds,
        impactSummary,
      };
    })
    .filter((c): c is NonNullable<typeof c> => c !== null);

  const sampleQuerySql =
    hasSql && typeof sim.sampleQuerySql === "string"
      ? sim.sampleQuerySql.trim()
      : "";

  if (controls.length === 0 && !sampleQuerySql && !hasSql) {
    return null;
  }

  return {
    mode,
    title,
    controls,
    sampleQuerySql: sampleQuerySql || undefined,
  };
}

function normalizeExamPrep(rawExam: unknown): ExamPrepSpec {
  if (typeof rawExam !== "object" || rawExam === null) {
    return {
      vivaQuestions: [],
      commonTraps: [],
      quickRevisionBullets: [],
    };
  }
  const obj = rawExam as Record<string, unknown>;
  const cleanStrings = (arr: unknown, limit: number): string[] =>
    Array.isArray(arr)
      ? arr
          .filter((item): item is string => typeof item === "string")
          .map((s) => s.trim())
          .filter((s) => s.length > 0)
          .slice(0, limit)
      : [];

  return {
    vivaQuestions: cleanStrings(obj.vivaQuestions, 3),
    commonTraps: cleanStrings(obj.commonTraps, 4),
    quickRevisionBullets: cleanStrings(obj.quickRevisionBullets, 3),
  };
}

function normalizeModelOutput(
  rawJson: unknown,
  context: { previousIr?: GraphIR | null; spokenOverride: string },
): unknown {
  if (typeof rawJson !== "object" || rawJson === null) {
    return rawJson;
  }
  const obj = { ...(rawJson as Record<string, unknown>) };
  const prevNodeBBoxMap = new Map<string, NormalizedBBox>();
  if (context.previousIr) {
    for (const prevNode of context.previousIr.nodes) {
      if (prevNode.bbox) {
        prevNodeBBoxMap.set(prevNode.id, prevNode.bbox);
      }
    }
  }

  const validDomains = new Set([
    "BIOLOGY",
    "BUSINESS",
    "SOFTWARE",
    "DATABASE",
    "MATH",
    "PHYSICS",
    "ENGINEERING",
    "PROCESS",
    "GENERAL",
  ]);
  const rawDomainCandidate =
    typeof obj.domain === "string" ? obj.domain.trim().toUpperCase() : "GENERAL";
  const rawDomain = validDomains.has(rawDomainCandidate)
    ? rawDomainCandidate
    : "GENERAL";
  obj.domain = rawDomain;

  obj.title =
    typeof obj.title === "string" && obj.title.trim().length > 0
      ? obj.title.trim()
      : context.previousIr?.title ?? "Untitled Board";

  if (context.previousIr) {
    obj.version = context.previousIr.version + 1;
  } else if (typeof obj.version !== "number" || obj.version < 1) {
    obj.version = 1;
  } else {
    obj.version = Math.round(obj.version);
  }

  if (typeof obj.summary !== "string") {
    obj.summary = "";
  }

  if (context.spokenOverride.trim()) {
    const applied =
      typeof obj.spokenOverrideApplied === "string"
        ? obj.spokenOverrideApplied.trim()
        : "";
    obj.spokenOverrideApplied = applied || context.spokenOverride.trim();
  } else if (typeof obj.spokenOverrideApplied !== "string") {
    obj.spokenOverrideApplied = "";
  }

  const validNodeTypes = new Set([
    "START",
    "PROCESS",
    "DECISION",
    "DATABASE",
    "ERROR",
    "END",
    "CONCEPT",
  ]);
  const validNodeIds = new Set<string>();
  if (Array.isArray(obj.nodes)) {
    obj.nodes = obj.nodes
      .map((item, idx) => {
        if (typeof item !== "object" || item === null) {
          return null;
        }
        const node = { ...(item as Record<string, unknown>) };
        const id =
          typeof node.id === "string" && node.id.trim().length > 0
            ? node.id.trim()
            : `N${idx + 1}`;
        node.id = id;
        node.label =
          typeof node.label === "string" && node.label.trim().length > 0
            ? node.label.trim()
            : id;
        const rawType =
          typeof node.type === "string" ? node.type.trim().toUpperCase() : "PROCESS";
        node.type = validNodeTypes.has(rawType) ? rawType : "PROCESS";
        validNodeIds.add(id);

        const parsedBBox = normalizeBBox(node.bbox);
        if (parsedBBox) {
          node.bbox = parsedBBox;
        } else if (prevNodeBBoxMap.has(id)) {
          node.bbox = prevNodeBBoxMap.get(id);
        } else {
          delete node.bbox;
        }
        return node;
      })
      .filter((n): n is NonNullable<typeof n> => n !== null);
  } else {
    obj.nodes = [];
  }

  if (Array.isArray(obj.edges)) {
    obj.edges = obj.edges
      .map((item) => {
        if (typeof item !== "object" || item === null) {
          return null;
        }
        const edge = { ...(item as Record<string, unknown>) };
        const from = typeof edge.from === "string" ? edge.from.trim() : "";
        const to = typeof edge.to === "string" ? edge.to.trim() : "";
        if (!from || !to) {
          return null;
        }
        edge.from = from;
        edge.to = to;
        edge.label = typeof edge.label === "string" ? edge.label.trim() : "";
        const cond =
          typeof edge.condition === "string"
            ? edge.condition.trim().toLowerCase()
            : "always";
        edge.condition =
          cond === "true" || cond === "false" ? cond : "always";
        return edge;
      })
      .filter((e): e is NonNullable<typeof e> => e !== null);
  } else {
    obj.edges = [];
  }

  if (Array.isArray(obj.diagnostics)) {
    obj.diagnostics = obj.diagnostics
      .map((item) => {
        if (typeof item !== "object" || item === null) {
          return null;
        }
        const diag = { ...(item as Record<string, unknown>) };
        const code =
          typeof diag.code === "string" && diag.code.trim().length > 0
            ? diag.code.trim()
            : "INFO_NOTE";
        const message =
          typeof diag.message === "string" && diag.message.trim().length > 0
            ? diag.message.trim()
            : "";
        if (!message) {
          return null;
        }
        diag.code = code;
        diag.message = message;
        if (typeof diag.severity === "string") {
          const sev = diag.severity.trim().toUpperCase();
          diag.severity =
            sev === "ERROR" || sev === "WARNING" || sev === "INFO"
              ? sev
              : "INFO";
        } else {
          diag.severity = "INFO";
        }
        diag.nodeIds = Array.isArray(diag.nodeIds)
          ? diag.nodeIds.filter((id): id is string => typeof id === "string")
          : [];
        return diag;
      })
      .filter((d): d is NonNullable<typeof d> => d !== null);
  } else {
    obj.diagnostics = [];
  }

  obj.equations = Array.isArray(obj.equations)
    ? obj.equations.filter((eq): eq is string => typeof eq === "string")
    : [];
  obj.takeaways = Array.isArray(obj.takeaways)
    ? obj.takeaways.filter((note): note is string => typeof note === "string")
    : [];

  if (rawDomain !== "DATABASE" && rawDomain !== "SOFTWARE") {
    obj.sqlDdl = "";
  } else if (typeof obj.sqlDdl !== "string") {
    obj.sqlDdl = "";
  }

  const hasSql = typeof obj.sqlDdl === "string" && obj.sqlDdl.trim().length > 0;
  obj.simulation = normalizeSimulation(
    obj.simulation,
    rawDomain,
    hasSql,
    validNodeIds,
  );
  obj.examPrep = normalizeExamPrep(obj.examPrep);

  if (typeof obj.mermaid !== "string") {
    obj.mermaid = "";
  }

  return obj;
}

export async function OPTIONS(): Promise<Response> {
  return new Response(null, {
    status: 204,
    headers: CORS_HEADERS,
  });
}

export async function POST(request: Request): Promise<Response> {
  try {
    const apiKey = process.env.GEMINI_API_KEY?.trim();
    if (!apiKey) {
      return errorResponse(
        "GEMINI_API_KEY is not configured on the server.",
        500,
      );
    }

    let rawBody: unknown;
    try {
      rawBody = await request.json();
    } catch {
      return errorResponse("Request body must be valid JSON.", 400);
    }

    const parsedRequest = CompileRequestSchema.safeParse(rawBody);
    if (!parsedRequest.success) {
      return errorResponse(
        parsedRequest.error.issues.map((issue) => issue.message).join("; "),
        400,
      );
    }

    const rawImage = parsedRequest.data.imageBase64?.trim() ?? "";
    const spokenOverride = parsedRequest.data.spokenOverride?.trim() ?? "";
    const previousIr = parsedRequest.data.previousIr ?? null;

    const hasImage = rawImage.length > 0;
    let parsedImage: { mimeType: string; data: string } | null = null;
    if (hasImage) {
      parsedImage = parseBase64Image(rawImage, parsedRequest.data.mimeType);
      if (!parsedImage) {
        return errorResponse(
          "imageBase64 must be a valid base64 string or image data URL.",
          400,
        );
      }
    }

    const ai = new GoogleGenAI({ apiKey });
    const prompt = buildUniversalPrompt({
      hasImage,
      spokenOverride,
      previousIr,
    });

    const contents = parsedImage
      ? [
          {
            inlineData: {
              mimeType: parsedImage.mimeType,
              data: parsedImage.data,
            },
          },
          { text: prompt },
        ]
      : [{ text: prompt }];

    let cascadeWinner: {
      ir: GraphIR;
      engine: string;
      attempts: number;
      fallbackUsed: boolean;
    } | null = null;
    let lastErrorMessage = "Gemini API request failed across all cascade models.";
    let lastHttpStatus = 503;
    let attemptsExecuted = 0;
    let lastEngineAttempted: string = PRIMARY_MODEL;
    let retriedPrimaryOn503 = false;

    const invokeModelAttempt = async (modelName: string): Promise<GraphIR> => {
      attemptsExecuted += 1;
      lastEngineAttempted = modelName;
      const controller = new AbortController();
      const timeoutId = setTimeout(() => {
        controller.abort(
          new Error(
            `Gemini (${modelName}) timed out after ${PER_ATTEMPT_TIMEOUT_MS}ms.`,
          ),
        );
      }, PER_ATTEMPT_TIMEOUT_MS);

      try {
        const config: GenerateContentConfig = {
          temperature: 0.1,
          responseMimeType: "application/json",
          responseJsonSchema: UNIVERSAL_IR_RESPONSE_JSON_SCHEMA,
          maxOutputTokens: MAX_OUTPUT_TOKENS,
          abortSignal: controller.signal,
        };

        const response = await ai.models.generateContent({
          model: modelName,
          contents,
          config,
        });

        const candidateText = response.text?.trim() ?? "";
        if (!candidateText) {
          throw new Error(`Gemini (${modelName}) returned an empty response.`);
        }

        let parsedJson: unknown;
        try {
          parsedJson = parseJsonDefensively(candidateText);
        } catch (parseErr: unknown) {
          const reason =
            parseErr instanceof Error ? parseErr.message : "Invalid JSON syntax";
          throw new Error(
            `Gemini (${modelName}) returned incomplete or non-JSON output: ${reason}`,
          );
        }

        const normalized = normalizeModelOutput(parsedJson, {
          previousIr,
          spokenOverride,
        });

        const validated = GraphIRSchema.safeParse(normalized);
        if (!validated.success) {
          const detail = validated.error.issues
            .map((issue) => `${issue.path.join(".") || "root"}: ${issue.message}`)
            .join("; ");
          throw new Error(
            `Gemini (${modelName}) output failed GraphIR schema validation: ${detail}`,
          );
        }

        return validated.data;
      } finally {
        clearTimeout(timeoutId);
      }
    };

    for (let idx = 0; idx < MODEL_CASCADE.length; ) {
      const modelName = MODEL_CASCADE[idx];
      try {
        const irData = await invokeModelAttempt(modelName);
        cascadeWinner = {
          ir: irData,
          engine: modelName,
          attempts: attemptsExecuted,
          fallbackUsed: modelName !== PRIMARY_MODEL,
        };
        break;
      } catch (error: unknown) {
        const extractedStatus = extractHttpStatus(error);
        if (extractedStatus !== null) {
          lastHttpStatus = extractedStatus;
        } else if (
          error instanceof Error &&
          error.message.toLowerCase().includes("timed out")
        ) {
          lastHttpStatus = 504;
        } else {
          lastHttpStatus = 502;
        }

        lastErrorMessage =
          error instanceof Error
            ? error.message
            : `Gemini (${modelName}) failed.`;

        if (
          idx === 0 &&
          extractedStatus === 503 &&
          !retriedPrimaryOn503
        ) {
          retriedPrimaryOn503 = true;
          await sleep(FAST_503_RETRY_DELAY_MS);
          continue;
        }

        const canFailOver =
          idx < MODEL_CASCADE.length - 1 && isRetryableError(error);
        if (!canFailOver) {
          break;
        }
        idx += 1;
      }
    }

    if (!cascadeWinner) {
      const normalizedStatus =
        lastHttpStatus === 429 ||
        lastHttpStatus === 502 ||
        lastHttpStatus === 503 ||
        lastHttpStatus === 504
          ? lastHttpStatus
          : 500;
      return jsonWithCors(
        {
          error: lastErrorMessage,
          compilerMeta: {
            engine: lastEngineAttempted,
            attempts: Math.max(1, attemptsExecuted),
            fallbackUsed: attemptsExecuted > 1,
          },
        },
        normalizedStatus,
      );
    }

    const ir = cascadeWinner.ir;
    const structuralDiagnostics = lintGraph(ir);
    const mergedDiagnostics = mergeDiagnostics(
      ir.diagnostics,
      structuralDiagnostics,
      ir,
    );

    const { errorNodeIds, warningNodeIds } =
      extractDiagnosticNodeSets(mergedDiagnostics);

    const compiledMermaid = compileToMermaid(
      { ...ir, diagnostics: mergedDiagnostics },
      {
        direction: "TD",
        bugNodeIds: errorNodeIds,
        warnNodeIds: warningNodeIds,
      },
    );

    // Enrich Exam Trap Alerts with any deterministic ERROR/WARNING findings not already listed
    const baseExamPrep: ExamPrepSpec = ir.examPrep ?? {
      vivaQuestions: [],
      commonTraps: [],
      quickRevisionBullets: [],
    };
    const trapSet = new Set(baseExamPrep.commonTraps.map((t) => t.toLowerCase()));
    const enrichedTraps = [...baseExamPrep.commonTraps];
    for (const diag of mergedDiagnostics) {
      if (diag.severity === "ERROR" || diag.severity === "WARNING") {
        const alertText = `Exam Trap (${diag.code}): ${diag.message}`;
        if (!trapSet.has(alertText.toLowerCase())) {
          trapSet.add(alertText.toLowerCase());
          enrichedTraps.push(alertText);
        }
      }
    }

    const finalIr: GraphIR = {
      domain: ir.domain,
      title: ir.title,
      version: ir.version,
      summary: ir.summary ?? "",
      spokenOverrideApplied: ir.spokenOverrideApplied ?? "",
      nodes: ir.nodes ?? [],
      edges: ir.edges ?? [],
      diagnostics: mergedDiagnostics ?? [],
      equations: ir.equations ?? [],
      takeaways: ir.takeaways ?? [],
      sqlDdl: ir.sqlDdl ?? "",
      mermaid: compiledMermaid ?? "",
      simulation: ir.simulation ?? null,
      examPrep: {
        vivaQuestions: baseExamPrep.vivaQuestions ?? [],
        commonTraps: enrichedTraps.slice(0, 4),
        quickRevisionBullets: baseExamPrep.quickRevisionBullets ?? [],
      },
      compilerMeta: {
        engine: cascadeWinner.engine,
        attempts: cascadeWinner.attempts,
        fallbackUsed: cascadeWinner.fallbackUsed,
      },
    };

    return jsonWithCors(finalIr, 200, {
      "X-BoardCompile-Engine": cascadeWinner.engine,
      "X-BoardCompile-Attempts": String(cascadeWinner.attempts),
    });
  } catch (unhandledError: unknown) {
    const message =
      unhandledError instanceof Error && unhandledError.message.trim()
        ? unhandledError.message
        : "Unexpected server error while compiling board.";
    return errorResponse(message, 500);
  }
}
