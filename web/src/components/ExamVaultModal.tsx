"use client";

import { CalendarPlus, Flag, Trash2, X } from "lucide-react";
import {
  buildExamReminderIcs,
  type ExamVaultEntry,
} from "@/lib/compiler/examVault";
import { DOMAIN_DISPLAY_LABELS } from "@/lib/compiler/schema";

interface ExamVaultModalProps {
  open: boolean;
  entries: ExamVaultEntry[];
  onClose: () => void;
  onRemoveEntry: (id: string) => void;
}

function downloadIcsFile(filename: string, content: string): void {
  const blob = new Blob([content], { type: "text/calendar;charset=utf-8" });
  const url = URL.createObjectURL(blob);
  const link = document.createElement("a");
  link.href = url;
  link.download = filename;
  document.body.appendChild(link);
  link.click();
  link.remove();
  URL.revokeObjectURL(url);
}

export function ExamVaultModal({
  open,
  entries,
  onClose,
  onRemoveEntry,
}: ExamVaultModalProps) {
  if (!open) {
    return null;
  }

  return (
    <div
      role="dialog"
      aria-modal="true"
      aria-label="Saved Exam Vault"
      className="fixed inset-0 z-50 bg-[#0F172A]/40 backdrop-blur-[1px] flex items-end sm:items-center justify-center p-3"
    >
      <div className="w-full max-w-[400px] max-h-[82dvh] rounded-3xl border border-[#E2E8F0] bg-[#FFFFFF] shadow-xl flex flex-col overflow-hidden">
        <div className="flex items-center justify-between px-4 py-3 border-b border-[#E2E8F0]">
          <div className="flex items-center gap-2">
            <Flag className="h-4 w-4 text-[#DC2626]" aria-hidden="true" />
            <h2 className="text-sm font-semibold text-[#0F172A]">
              Exam Vault ({entries.length})
            </h2>
          </div>
          <button
            type="button"
            onClick={onClose}
            aria-label="Close Exam Vault"
            className="rounded-lg p-1 text-[#64748B] hover:text-[#0F172A] hover:bg-[#F6F7FB] cursor-pointer"
          >
            <X className="h-4 w-4" aria-hidden="true" />
          </button>
        </div>

        <div className="flex-1 overflow-y-auto p-3 space-y-2.5 no-scrollbar">
          {entries.length === 0 ? (
            <div className="rounded-2xl border border-[#E2E8F0] bg-[#F6F7FB] p-5 text-center space-y-1.5">
              <p className="text-xs font-semibold text-[#0F172A]">
                No Flagged Boards Saved Yet
              </p>
              <p className="text-[11px] text-[#64748B] leading-relaxed">
                Tap <strong>Flag for Exam</strong> on any compiled board to store
                professor notes, viva questions, exam trap alerts, and calendar
                reminders.
              </p>
            </div>
          ) : (
            entries.map((entry) => {
              const slug =
                entry.title
                  .toLowerCase()
                  .replace(/[^a-z0-9]+/g, "-")
                  .replace(/^-|-$/g, "") || "exam-board";
              return (
                <article
                  key={entry.id}
                  className="rounded-2xl border border-[#E2E8F0] bg-[#F6F7FB] p-3 space-y-2"
                >
                  <div className="flex items-start justify-between gap-2">
                    <div className="min-w-0">
                      <div className="flex items-center gap-1.5 flex-wrap">
                        <span className="rounded-full bg-[#0F766E]/10 border border-[#0F766E]/25 px-2 py-0.5 text-[10px] font-semibold text-[#0F766E]">
                          {DOMAIN_DISPLAY_LABELS[entry.domain]}
                        </span>
                        <span className="text-[10px] font-mono text-[#64748B]">
                          Exam: {entry.examDate} (-P{entry.reminderDaysBefore}D)
                        </span>
                      </div>
                      <h3 className="mt-1 text-xs font-semibold text-[#0F172A] truncate">
                        {entry.title}
                      </h3>
                    </div>

                    <button
                      type="button"
                      onClick={() => onRemoveEntry(entry.id)}
                      aria-label={`Remove ${entry.title} from Exam Vault`}
                      className="rounded-lg p-1 text-[#64748B] hover:text-[#DC2626] cursor-pointer"
                    >
                      <Trash2 className="h-3.5 w-3.5" aria-hidden="true" />
                    </button>
                  </div>

                  {entry.professorNote && (
                    <p className="rounded-xl border border-[#D97706]/25 bg-[#FFFBEB] px-2.5 py-1.5 text-[11px] text-[#92400E]">
                      <span className="font-semibold">Note: </span>
                      {entry.professorNote}
                    </p>
                  )}

                  {entry.examPrep.vivaQuestions.length > 0 && (
                    <div className="text-[11px] text-[#475569] space-y-0.5">
                      <p className="font-semibold text-[#0F172A]">
                        Top Viva Question:
                      </p>
                      <p>• {entry.examPrep.vivaQuestions[0]}</p>
                    </div>
                  )}

                  <div className="flex items-center justify-end">
                    <button
                      type="button"
                      onClick={() => {
                        const ics = buildExamReminderIcs({
                          title: entry.title,
                          domain: entry.domain,
                          summary: entry.summary,
                          professorNote: entry.professorNote,
                          examDate: entry.examDate,
                          reminderDaysBefore: entry.reminderDaysBefore,
                          examPrep: entry.examPrep,
                        });
                        downloadIcsFile(`${slug}-exam-reminder.ics`, ics);
                      }}
                      className="inline-flex items-center gap-1 rounded-xl bg-[#1B2A4A] px-2.5 py-1.5 text-[10px] font-semibold text-white hover:bg-[#1B2A4A]/95 cursor-pointer"
                    >
                      <CalendarPlus className="h-3 w-3 text-[#14B8A6]" aria-hidden="true" />
                      <span>Export Reminder (.ics)</span>
                    </button>
                  </div>
                </article>
              );
            })
          )}
        </div>
      </div>
    </div>
  );
}
