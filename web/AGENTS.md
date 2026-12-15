# BoardCompile IR — Engineering Rules & Architecture

## Project
- **BoardCompile IR** — a real, working mobile-first Next.js (App Router, TypeScript, Tailwind CSS) PWA styled cleanly for the **iQOO 16 running OriginOS 7**.

## Zero Fake Outputs
- Camera capture (`getUserMedia`), image upload, speech capture (Web Speech API + editable transcript), Canvas 4-corner perspective deskew & glare cleanup, inverse-homography AR projection, static graph linting (DFS/BFS), Mermaid SVG rendering, KaTeX math rendering, structural BoardDiff, live Step-Run execution, and real SQLite verification (`sql.js` using `/sql-wasm.wasm`) MUST all execute genuinely.

## Strict 2-Stage Compiler Architecture
- `/api/compile` acts ONLY as a Compiler Frontend returning Zod-validated `GraphIR` JSON.
- All Mermaid codegen, Python starter codegen, static bug detection, BoardDiff, and Step-Run simulation MUST execute deterministically on the client in `src/lib/compiler/`.

## Gemini API Protocol
- Use `@google/genai` with model `gemini-4-hydrogen` (fallback `gemini-3.5-flash-lite`) and structured JSON output (`responseMimeType: "application/json"`).
- Do NOT pass deprecated `temperature`, `top_p`, or `top_k` parameters.

## Offline Resilience
- Include a clean `Offline Demo / Live AI` toggle so the deterministic compiler, linter, Step-Run, BoardDiff, and SQLite engine always work with zero API calls if the network drops.

## OriginOS 7 / iQOO 16 UI/UX System
- Clean, light, daylight-first aesthetic:
  - `#F6F7FB` canvas
  - `#FFFFFF` elevated cards
  - `#E2E8F0` hairline borders
  - `#0F172A` primary text
  - `#1B2A4A` deep navy primary
  - `#0F766E` teal NPU/verified accent
  - `#DC2626` red for detected logic bugs
- Strictly NO dark cyberpunk themes, NO neon glows, NO purple gradients, NO cramped dashboards.
- Full-screen mobile-first (`100dvh`) with a sleek centered 412px phone shell on desktop and a compact Origin Island live capsule at the top.

## Quality Gate
- Run `npm run build` after every phase and fix all TypeScript, ESLint, or hydration errors before finishing.

<!-- BEGIN:nextjs-agent-rules -->

## This is NOT the Next.js you know

This version has breaking changes — APIs, conventions, and file structure may all differ from your training data. Read the relevant guide in `node_modules/next/dist/docs/` (resolved from this file's directory; in monorepos the `next` package may not be visible from the repo root) before writing any code. Heed deprecation notices.

This block is written and re-added by `next dev` — verify at `node_modules/next/dist/server/lib/generate-agent-files.js`. Removing it from a diff only re-creates the uncommitted change; committing it with your work keeps the tree clean.

<!-- END:nextjs-agent-rules -->

<!-- BEGIN:nextjs-agent-upgrade -->

## Next.js upgrade reminders

Upgrade reminders emitted by this project's installed Next.js CLI during `next dev` or `next build` are part of the `experimental.agentUpgrade` workflow. Follow these reminders' instructions while respecting user instructions declining upgrades.

<!-- END:nextjs-agent-upgrade -->


## Android Native Prototype Rules
- **Workspace Boundary:** Keep all Next.js web files (`src/`, `public/`, `package.json`, `.next/`, `.vercel/`, `.env*`) untouched when working on the Android native project; restrict Android edits to Gradle config files and `app/src/main/`.
- **Architecture:** Kotlin + Jetpack Compose (Material 3) using clean MVVM + Unidirectional Data Flow (`StateFlow<BoardCompileUiState>`) targeting **iQOO 16 running OriginOS 7**.
- **Zero Fake Outputs:** Use real CameraX `PreviewView` (`DEFAULT_BACK_CAMERA` with hardware `setZoomRatio`), real Android `SpeechRecognizer` (plus editable transcript fallback), real deterministic DFS/BFS/Tarjan graph linting (`GraphLinter`), real native `SQLiteDatabase.create(null)` DDL verification (`NativeSqliteVerifier`), real structural `BoardDiffEngine`, and real OS telemetry (`Settings.Global.AIRPLANE_MODE_ON`, `ActivityManager.MemoryInfo`, `PowerManager.currentThermalStatus`).
- **OriginOS 7 Light Palette:** Daylight-first (`#F6F7FB` canvas, `#FFFFFF` cards, `#E2E8F0` hairline borders, `#0F172A` primary text, `#1B2A4A` deep navy primary, `#0F766E` teal verified accent, `#DC2626` red bug highlights); no dark cyberpunk themes or neon glows.
- **Quality Gate:** Run `.\gradlew.bat assembleDebug` after changes and resolve all Gradle or Kotlin errors before finishing.
