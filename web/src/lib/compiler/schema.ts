import { z } from "zod";

/**
 * Supported knowledge & diagram domains for universal whiteboard compilation.
 */
export const GraphDomainSchema = z.enum([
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
export type GraphDomain = z.infer<typeof GraphDomainSchema>;

/**
 * Semantic node types recognized across all whiteboard domains.
 */
export const GraphNodeTypeSchema = z.enum([
  "START",
  "PROCESS",
  "DECISION",
  "DATABASE",
  "ERROR",
  "END",
  "CONCEPT",
]);
export type GraphNodeType = z.infer<typeof GraphNodeTypeSchema>;

/**
 * Branching semantics for directed edges.
 */
export const EdgeConditionSchema = z.enum(["always", "true", "false"]);
export type EdgeCondition = z.infer<typeof EdgeConditionSchema>;

/**
 * Severity levels for domain and graph diagnostics.
 */
export const DiagnosticSeveritySchema = z.enum(["ERROR", "WARNING", "INFO"]);
export type DiagnosticSeverity = z.infer<typeof DiagnosticSeveritySchema>;

/**
 * Simulation modes for the live What-If Stress-Test Sandbox.
 */
export const SimulationModeSchema = z.enum([
  "PATHWAY_KNOCKOUT",
  "FORMULA_SLIDERS",
  "FUNNEL_THROUGHPUT",
  "SQL_QUERY",
]);
export type SimulationMode = z.infer<typeof SimulationModeSchema>;

export const SimulationControlTypeSchema = z.enum(["toggle", "slider"]);
export type SimulationControlType = z.infer<typeof SimulationControlTypeSchema>;

export const SimulationControlSchema = z.object({
  id: z.string().min(1),
  label: z.string().min(1),
  type: SimulationControlTypeSchema,
  min: z.number().optional(),
  max: z.number().optional(),
  step: z.number().optional(),
  defaultValue: z.union([z.number(), z.boolean()]),
  unit: z.string().optional(),
  affectedNodeIds: z.array(z.string()).default([]),
  impactSummary: z.string(),
});
export type SimulationControl = z.infer<typeof SimulationControlSchema>;

export const SimulationSpecSchema = z.object({
  mode: SimulationModeSchema,
  title: z.string().min(1),
  controls: z.array(SimulationControlSchema).default([]),
  sampleQuerySql: z.string().optional(),
});
export type SimulationSpec = z.infer<typeof SimulationSpecSchema>;

export const ExamPrepSpecSchema = z.object({
  vivaQuestions: z.array(z.string()).default([]),
  commonTraps: z.array(z.string()).default([]),
  quickRevisionBullets: z.array(z.string()).default([]),
});
export type ExamPrepSpec = z.infer<typeof ExamPrepSpecSchema>;

export const CompilerMetaSchema = z.object({
  engine: z.string().min(1),
  attempts: z.number().int().min(1),
  fallbackUsed: z.boolean(),
});
export type CompilerMeta = z.infer<typeof CompilerMetaSchema>;

/**
 * Normalized bounding box `[x, y, width, height]` in `[0, 1]` whiteboard space
 * (top-left origin) used for AR projection onto the captured photo.
 */
export const NormalizedBBoxSchema = z.tuple([
  z.number().min(0).max(1),
  z.number().min(0).max(1),
  z.number().min(0).max(1),
  z.number().min(0).max(1),
]);
export type NormalizedBBox = z.infer<typeof NormalizedBBoxSchema>;

export const GraphNodeSchema = z.object({
  id: z.string().min(1),
  label: z.string().min(1),
  type: GraphNodeTypeSchema,
  bbox: NormalizedBBoxSchema.optional(),
});
export type GraphNode = z.infer<typeof GraphNodeSchema>;

export const GraphEdgeSchema = z.object({
  from: z.string().min(1),
  to: z.string().min(1),
  label: z.string().default(""),
  condition: EdgeConditionSchema.default("always"),
});
export type GraphEdge = z.infer<typeof GraphEdgeSchema>;

export const GraphDiagnosticSchema = z.object({
  code: z.string().min(1),
  severity: DiagnosticSeveritySchema,
  message: z.string().min(1),
  nodeIds: z.array(z.string()).default([]),
});
export type GraphDiagnostic = z.infer<typeof GraphDiagnosticSchema>;

/**
 * Universal Intermediate Representation shared by the Next.js frontend,
 * `/api/compile` backend, and the native Android Kotlin APK.
 */
export const GraphIRSchema = z.object({
  domain: GraphDomainSchema,
  title: z.string().min(1),
  version: z.number().int().min(1),
  summary: z.string(),
  spokenOverrideApplied: z.string(),
  nodes: z.array(GraphNodeSchema),
  edges: z.array(GraphEdgeSchema),
  diagnostics: z.array(GraphDiagnosticSchema),
  equations: z.array(z.string()),
  takeaways: z.array(z.string()),
  sqlDdl: z.string(),
  mermaid: z.string(),
  simulation: SimulationSpecSchema.nullish(),
  examPrep: ExamPrepSpecSchema.optional(),
  compilerMeta: CompilerMetaSchema.optional(),
});
export type GraphIR = z.infer<typeof GraphIRSchema>;

export const DOMAIN_DISPLAY_LABELS: Record<GraphDomain, string> = {
  BIOLOGY: "Biology",
  BUSINESS: "Business",
  SOFTWARE: "Software",
  DATABASE: "Database",
  MATH: "Math",
  PHYSICS: "Physics",
  ENGINEERING: "Engineering",
  PROCESS: "Process",
  GENERAL: "General",
};

/**
 * Validates and returns a typed `GraphIR`, throwing a ZodError if invalid.
 */
export function parseGraphIR(input: unknown): GraphIR {
  return GraphIRSchema.parse(input);
}

/**
 * Safely validates unknown JSON into a `GraphIR` without throwing.
 */
export function safeParseGraphIR(input: unknown) {
  return GraphIRSchema.safeParse(input);
}
