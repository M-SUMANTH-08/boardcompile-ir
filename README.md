# BoardCompile IR — Physical-to-Executable Whiteboard Compiler

Dual-prototype submission (Next.js Web App + Native Kotlin Android App) that lowers handwritten whiteboards and notebook diagrams into a typed, linted, and executable **Graph IR**.

- **Live Web Compiler:** https://boardcompile-ir.vercel.app
- **Android APK Download:** Grab `BoardCompileIR.apk` from the **Releases** section on the right sidebar.

## Repository Structure
- `/web` — Next.js App Router frontend, `/api/compile` multi-model compiler route, Spatial AR overlay, What-If stress-test sandbox, and Exam Flag dossier exporter.
- `/android` — Native Kotlin + Jetpack Compose Material 3 app with CameraX (1x/2x/3x zoom + tap-to-focus), on-device Google ML Kit offline OCR, deterministic GraphLinter, native SQLite DDL verifier, and 1-tap Exam Flag OS notifications.
