# Forge handover

Last updated 2026-12-27, at v0.1.234. Start here in a fresh chat and open the other docs only when a task needs them.

## What it is
Forge is an all-in-one Android toolbox (PDF, image, video, device sensors, utilities) by Naman Bansal, for daily personal use. File-first: open a file, see what you can do with it. Kotlin + Jetpack Compose, package `com.namanbansal.forge`, minSdk 30, compile/target SDK 37, arm64 only.
It ships through GitHub Releases and an in-app updater. Play Store comes last, months away.

## Build and release
- Local check: `./gradlew testDebugUnitTest assembleDebug lintDebug minifyReleaseWithR8`. Needs JDK 17+, the Android SDK, NDK `28.2.13676358`, SDK cmake `3.22.1`, and host `cmake g++ zlib1g-dev` (the unit tests build the native code for the host).
- In a small cloud container add `--no-daemon -Dorg.gradle.workers.max=2` and run one Gradle at a time. If Maven Central returns 429, use a mirror from `~/.gradle/init.d/`; never commit that file.
- CI is `.github/workflows/android.yml`. A PR runs every test plus the slow `EveryToolSmokeTest` (about 28 min).
- **Every push to `main` publishes a signed release**, docs-only pushes included. The tag is `v0.1.N`, N = workflow run number + 100, and the merge commit title becomes the release note. So batch changes and put docs in with the next build.
- Signing uses repository secrets and happens only in CI. The release also attaches `fonts-remote/*.ttf`, which the app downloads on demand from the latest release; keep that step.
- The app checks `forge.nbansal28.com/update/latest.json` first, then the GitHub API. The site can say "unavailable" for a few minutes after a release (GitHub rate limit).

## Where things live
Under `app/src/main/java/com/namanbansal/forge/`:

| Path | What |
|---|---|
| `tools/ToolRegistry.kt` | Every tool, and the `AVAILABLE` set that makes one visible |
| `tools/{pdf,image,video,device,util}` | Tool screens |
| `core/` | Engines and shared file code (`FileActions`, `RecentFiles`, `OutputSaver`, `CrashReporter`) |
| `core/pdf/PdfCompressor.kt`, `PdfImagePass.kt`, `codec/NativePdf.kt` | Compressor and its native bridge |
| `ui/` | Theme, home, search, settings, shared components |
| `update/`, `widget/` | Updater; home-screen widgets |

- `app/src/main/cpp`: qpdf + MozJPEG, built as `libforgepdf.so`. The app falls back to Java code if it cannot load.
- Merged tools keep their old codes. `ToolHost.entry` says which one was opened (e.g. P10 grayscale opens P9 Compress with that option on).
- Docs: `ADDING_A_TOOL.md` (read before building a tool), `QUALITY.md`, `DECISIONS.md`, `ROADMAP.md` (full task list), `mockups-r3/` (approved design), `screenshots/`.
- Website: separate repo `aviato28/nbansal28-site`. It is the live site.
- Branches: `ccr-3c0bfd4d-pvi6u0` (working) and `forge-track-2` (spare). Neither holds unreleased app code.

## Standing rules (from the owner)
- This repo is public. Never commit keystores, `keystore.properties`, `local.properties`, tokens or personal files, and never put a token in the app. Never force-push.
- Work goes PR → green CI → squash-merge → release, without asking each time. Ship bigger chunks as one release, and run the full check locally first: failed-CI emails are a real annoyance.
- Keep token use low. Cheaper models (Sonnet, Haiku) build; Opus only for planning and key decisions.
- "Task list" means write it down, not build it. Big redesigns get one round of mockups first.
- Messages to the owner are short and plain.
- Quality over speed: no crashes, minimal and intuitive UI, small features must not break.
- Design: orange (Ember) only for the primary action, brand mark and hero number, with near-black text on it; selected states are grey or black/white. No tool counts, no unbuilt tools shown.
- Standalone tools always write a new file. The viewer may overwrite only after saving a backup.

## Done
72 of 84 planned tools. The PDF viewer has annotate, edit, sign and page tools. v0.1.234 shipped Round 3: redesign, new compressor, currency for every IndiGo destination with offline rates, widgets, tiles and shortcuts; the APK went from 156 MB to 16.8 MB. 1176 unit tests passed.

## Open
**Needs the owner**
1. A phone test of v0.1.234: Compress first, then background removal, widgets, tiles, currency.
2. 3–5 PDFs they compressed online plus the websites' results, to benchmark against. Share them in chat, not in this repo.

**To build**
1. Chunk C, not started: scan to PDF (P43), OCR (P37), create forms (P26), digital signatures (P28), PDF → text (P33), PDF → Office (P34), Office/HTML → PDF (P35), PDF/A (P36), extract assets (P38), compare (P39), batch (P41), workflows (P42).
2. Website: redesign screenshots, tool list and count, and the new currency sources on the privacy page.
3. Leftovers from Round 3: full redesign of the instruments other than Level, batch PDF compress, page fly-in and spring-tick motion.
4. Docs: the `README.md` intro still describes Phase 0.

## Known bugs and limits
- No open bug reports. Nothing in v0.1.234 had been confirmed on a real phone when this was written: native compressor, widgets, tiles, live currency calls and the minified app are the main risks.
- Background removal needs Google Play services and one online use. Signature fonts also download once; until then a system cursive is used.
- Compressor: no font subsetting; CMYK, fax, JPEG 2000 and colour-key-masked pictures are left as they are. "Fit under a size" stops at 84 dpi and offers Split.
- Grayscale, Flatten and Sanitise also recompress pictures. Sanitise removes everything, with no checklist.
- Two merge/bookmark tests timed out once on a loaded machine and passed on rerun; cause not investigated.
