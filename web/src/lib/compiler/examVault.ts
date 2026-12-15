import type { ExamPrepSpec, GraphDomain } from "./schema";

export type ReminderDaysBefore = 3 | 4;

export interface ExamVaultEntry {
  id: string;
  savedAt: string;
  title: string;
  domain: GraphDomain;
  version: number;
  summary: string;
  professorNote: string;
  examDate: string;
  reminderDaysBefore: ReminderDaysBefore;
  examPrep: ExamPrepSpec;
  equations: string[];
  takeaways: string[];
}

const STORAGE_KEY = "boardcompile_exam_vault_v1";
const SERVER_EMPTY_VAULT: ExamVaultEntry[] = [];
const vaultListeners = new Set<() => void>();
let cachedRawVault: string | null = null;
let cachedParsedVault: ExamVaultEntry[] = SERVER_EMPTY_VAULT;

function notifyVaultListeners(): void {
  for (const listener of vaultListeners) {
    listener();
  }
}

export function subscribeExamVault(listener: () => void): () => void {
  vaultListeners.add(listener);
  return () => {
    vaultListeners.delete(listener);
  };
}

export function getServerExamVaultSnapshot(): ExamVaultEntry[] {
  return SERVER_EMPTY_VAULT;
}

/**
 * Returns a YYYY-MM-DD date string N days from today in the user's local timezone.
 */
export function getDefaultExamDateIso(daysAhead = 7): string {
  const date = new Date();
  date.setDate(date.getDate() + daysAhead);
  const year = date.getFullYear();
  const month = String(date.getMonth() + 1).padStart(2, "0");
  const day = String(date.getDate()).padStart(2, "0");
  return `${year}-${month}-${day}`;
}

export function loadExamVault(): ExamVaultEntry[] {
  if (typeof window === "undefined") {
    return SERVER_EMPTY_VAULT;
  }
  try {
    const raw = window.localStorage.getItem(STORAGE_KEY);
    if (!raw) {
      cachedRawVault = null;
      cachedParsedVault = SERVER_EMPTY_VAULT;
      return SERVER_EMPTY_VAULT;
    }
    if (raw === cachedRawVault) {
      return cachedParsedVault;
    }
    const parsed = JSON.parse(raw) as unknown;
    if (!Array.isArray(parsed)) {
      cachedRawVault = raw;
      cachedParsedVault = SERVER_EMPTY_VAULT;
      return SERVER_EMPTY_VAULT;
    }
    const valid = parsed.filter(
      (item): item is ExamVaultEntry =>
        typeof item === "object" &&
        item !== null &&
        typeof (item as ExamVaultEntry).id === "string" &&
        typeof (item as ExamVaultEntry).title === "string",
    );
    cachedRawVault = raw;
    cachedParsedVault = valid;
    return valid;
  } catch {
    return SERVER_EMPTY_VAULT;
  }
}

export function saveToExamVault(
  entry: Omit<ExamVaultEntry, "id" | "savedAt"> & { id?: string },
): ExamVaultEntry[] {
  const existing = loadExamVault();
  const nextItem: ExamVaultEntry = {
    ...entry,
    id:
      entry.id ??
      `${entry.domain.toLowerCase()}-${entry.title.toLowerCase().replace(/[^a-z0-9]+/g, "-").slice(0, 32)}-${Date.now()}`,
    savedAt: new Date().toISOString(),
  };

  const filtered = existing.filter(
    (item) =>
      !(
        item.title.toLowerCase() === nextItem.title.toLowerCase() &&
        item.domain === nextItem.domain
      ),
  );
  const updated = [nextItem, ...filtered].slice(0, 30);

  if (typeof window !== "undefined") {
    try {
      const serialized = JSON.stringify(updated);
      window.localStorage.setItem(STORAGE_KEY, serialized);
      cachedRawVault = serialized;
      cachedParsedVault = updated;
    } catch {
      // Ignore storage quota issues.
    }
  }
  notifyVaultListeners();
  return updated;
}

export function removeFromExamVault(id: string): ExamVaultEntry[] {
  const updated = loadExamVault().filter((item) => item.id !== id);
  if (typeof window !== "undefined") {
    try {
      const serialized = JSON.stringify(updated);
      window.localStorage.setItem(STORAGE_KEY, serialized);
      cachedRawVault = serialized;
      cachedParsedVault = updated;
    } catch {
      // Ignore storage errors.
    }
  }
  notifyVaultListeners();
  return updated;
}

function escapeIcsText(raw: string): string {
  return raw
    .replace(/\\/g, "\\\\")
    .replace(/\r?\n/g, "\\n")
    .replace(/,/g, "\\,")
    .replace(/;/g, "\\;");
}

function formatIcsDateCompact(isoDate: string): string {
  const clean = isoDate.replace(/[^0-9]/g, "");
  if (clean.length === 8) {
    return clean;
  }
  return getDefaultExamDateIso(7).replace(/-/g, "");
}

function nextCalendarDayCompact(isoDate: string): string {
  const match = /^(\d{4})-(\d{2})-(\d{2})$/.exec(isoDate.trim());
  const d = match
    ? new Date(Number(match[1]), Number(match[2]) - 1, Number(match[3]))
    : new Date();
  d.setDate(d.getDate() + 1);
  const y = d.getFullYear();
  const m = String(d.getMonth() + 1).padStart(2, "0");
  const day = String(d.getDate()).padStart(2, "0");
  return `${y}${m}${day}`;
}

function formatUtcTimestampCompact(date: Date): string {
  const y = date.getUTCFullYear();
  const m = String(date.getUTCMonth() + 1).padStart(2, "0");
  const d = String(date.getUTCDate()).padStart(2, "0");
  const hh = String(date.getUTCHours()).padStart(2, "0");
  const mm = String(date.getUTCMinutes()).padStart(2, "0");
  const ss = String(date.getUTCSeconds()).padStart(2, "0");
  return `${y}${m}${d}T${hh}${mm}${ss}Z`;
}

function foldIcsLine(line: string): string {
  if (line.length <= 72) {
    return line;
  }
  const parts: string[] = [];
  let idx = 0;
  while (idx < line.length) {
    const chunkLen = idx === 0 ? 72 : 71;
    const chunk = line.slice(idx, idx + chunkLen);
    parts.push(idx === 0 ? chunk : ` ${chunk}`);
    idx += chunkLen;
  }
  return parts.join("\r\n");
}

/**
 * Generates an RFC 5545 `.ics` calendar reminder containing a `-P3D` or `-P4D`
 * `VALARM` trigger alongside the professor note, viva questions, and exam traps.
 */
export function buildExamReminderIcs(params: {
  title: string;
  domain: GraphDomain;
  summary: string;
  professorNote: string;
  examDate: string;
  reminderDaysBefore: ReminderDaysBefore;
  examPrep: ExamPrepSpec;
}): string {
  const {
    title,
    domain,
    summary,
    professorNote,
    examDate,
    reminderDaysBefore,
    examPrep,
  } = params;

  const dtStart = formatIcsDateCompact(examDate);
  const dtEnd = nextCalendarDayCompact(examDate);
  const dtStamp = formatUtcTimestampCompact(new Date());
  const uid = `boardcompile-${dtStart}-${Date.now()}@boardcompile.ir`;

  const descParts: string[] = [];
  if (professorNote.trim()) {
    descParts.push(`Professor Note: ${professorNote.trim()}`);
  }
  if (summary.trim()) {
    descParts.push(`Summary: ${summary.trim()}`);
  }
  if (examPrep.quickRevisionBullets.length > 0) {
    descParts.push(
      `Quick Revision:\n${examPrep.quickRevisionBullets.map((b) => `- ${b}`).join("\n")}`,
    );
  }
  if (examPrep.commonTraps.length > 0) {
    descParts.push(
      `Exam Trap Alerts:\n${examPrep.commonTraps.map((t) => `! ${t}`).join("\n")}`,
    );
  }
  if (examPrep.vivaQuestions.length > 0) {
    descParts.push(
      `Viva Questions:\n${examPrep.vivaQuestions.map((q, i) => `${i + 1}. ${q}`).join("\n")}`,
    );
  }

  const alarmTrigger = `-P${reminderDaysBefore}D`;
  const rawLines = [
    "BEGIN:VCALENDAR",
    "VERSION:2.0",
    "PRODID:-//BoardCompile IR//Exam Vault//EN",
    "CALSCALE:GREGORIAN",
    "METHOD:PUBLISH",
    "BEGIN:VEVENT",
    `UID:${uid}`,
    `DTSTAMP:${dtStamp}`,
    `DTSTART;VALUE=DATE:${dtStart}`,
    `DTEND;VALUE=DATE:${dtEnd}`,
    `SUMMARY:${escapeIcsText(`[Exam Recall · ${domain}] ${title}`)}`,
    `DESCRIPTION:${escapeIcsText(descParts.join("\n\n"))}`,
    "STATUS:CONFIRMED",
    "BEGIN:VALARM",
    "ACTION:DISPLAY",
    `DESCRIPTION:${escapeIcsText(`Exam in ${reminderDaysBefore} days: ${title}`)}`,
    `TRIGGER:${alarmTrigger}`,
    "END:VALARM",
    "END:VEVENT",
    "END:VCALENDAR",
  ];

  return `${rawLines.map(foldIcsLine).join("\r\n")}\r\n`;
}
