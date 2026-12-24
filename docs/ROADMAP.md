# Forge — Roadmap

Released: v0.1.121 — foundation, branding, Rotate, Merge, Split, Page manager, Extract, Insert, Viewer (basic).

## Owner decisions (2026-11-03)
- Saving edits made in the viewer: **overwrite the original when Android grants write access, after writing a backup copy** to `Downloads/Forge/Backups/`; otherwise save a new copy. Standalone tools still always create new files.
- Viewer scrolling: **continuous vertical by default**; page-by-page swipe is a setting.
- Viewer is the hub: the standalone tools stay, and some of them also open the viewer in a matching mode.

## Round 1 — Previews everywhere + daily-driver viewer
**1A. Visual page picking (shared `PagePicker`)**
- [x] Thumbnail grid component: tap / drag-select, range text field kept in two-way sync with the grid, long-press = full-screen page peek
- [x] Split: tap the gap between pages to cut; colour-coded groups preview the output files
- [x] Extract: tap pages
- [x] Insert: tap the gap to choose the insert position, with a preview of the pages being inserted
- [x] Merge: expand a file to see its pages
- [x] Page manager uses the same component
- [x] Default pins → Merge, Split, Viewer, Page manager (migrate users still on the old defaults)

**1B. Viewer as default PDF app**
- [x] Sharp zoom (tiled hi-res rendering of the visible area)
- [x] Text select + copy, tappable links (external + internal), outline/bookmarks panel
- [x] Remember the last page per document; viewer home with recent PDFs
- [x] Fit-width, landscape two-page, page-by-page setting, dark pages
- [x] Settings → "Make Forge your PDF viewer" guided setup
- [x] Write-back infrastructure: detect a writable URI, back up the original, then overwrite (used in Round 2)

## Round 2 — Edit inside the viewer
- [x] Annotate: highlight, underline, strike, pen, notes (P17) — Round 2A checklist:
  - [x] core model + PDF round-trip (`core/pdf/annot/*`), session undo/redo, hit-test, smoothing, text snapping + tests
  - [x] save path: AnnotSaver (DocumentWriter), PendingStore, render-copy strip, reload in place + tests
  - [x] ViewerMode interface + mode bar (Read · Annotate · Edit · Fill & Sign · Pages · More), Coming-soon sheet
  - [x] Annotate overlay + gestures (draw, text-snap drag, eraser, note, select) + toolbar/palette/colour picker
  - [x] Selected-annotation bar, note editor sheet, unsaved-changes dialog, Save dot + snackbar
  - [x] P17 Available (opens viewer in Annotate), Compose tests, screenshots (light+dark) incl. saved-page render
  - [x] Final: full gradle check + CI green
- [ ] Edit: add text, image, shapes (P16), whiteout (P18), true redaction (P19) — Round 2C checklist:
  - [x] core: edit model + undo/redo + pending store (`core/pdf/edit/EditModel`), field-label fix (tooltip / humanised name)
  - [x] core: `EditIo` writes text / image / shapes / whiteout into the page content stream + render tests
  - [x] core: `Redactor` (content-stream rewrite, images, forms, annotations, verification), `RedactSearch` presets + tests
  - [x] viewer integration: `EditController` / `EditMode` (select, move, resize, duplicate, front), toolbar, option sheets
  - [x] image import (gallery / camera), whiteout colour picker + eyedropper, replace-with-text
  - [x] redact UI: drag marks, text selection, search & review list, apply-confirm, result report, save path
  - [x] P16 / P18 / P19 Available, Compose tests, screenshots (light+dark), render samples
  - [ ] final gradle check (test, assemble, lint, R8) + CI green
- [x] Fill & Sign: fill forms (P25), sign with a saved signature library (P27) — Round 2B checklist:
  - [x] core: form detection (all field kinds, XFA-only), FillIo writer (values + appearances, flatten, FreeText, Stamp / flattened signature), FillSession undo/redo + pending store + tests
  - [x] signature library, image processing (crop, threshold), placement math, OFL fonts + licences + tests
  - [x] viewer integration: FillSignMode overlay/input/toolbar, field sheets, next/previous field, Add text
  - [x] sign UI: library, draw pad, type, import preview, placement handles
  - [x] save options sheet, permissions guard (save a copy), pending survives process death
  - [x] P25 + P27 Available, Compose tests, screenshots (light+dark)
  - [x] final gradle check (test, assemble, lint, R8) + CI green

## Round 2D — Edit existing content (P15, Acrobat-style)
- [x] Paragraph detection from PageText (lines → blocks; font, size, colour, alignment)
- [x] In-place text editing: remove the old glyphs (Redactor engine), write the new text re-wrapped in the block box
- [x] Font handling: reuse the embedded font when its subset has every glyph, else the closest bundled OFL font (sans/serif/mono) + notice
- [x] Existing images: select, move, resize, replace, delete (content-stream matrix edits)
- [x] Existing vector paths: select + delete
- [x] Tests (re-extract text, pixel-probe renders), screenshots, full gradle gate + CI green

## Round 2E — Save & share everywhere (owner feedback 2026-11-07)
Problem: Forge is now the default PDF viewer, and many PDFs arrive from other apps (Amazon, bank apps, email) as temporary files that aren't saved on the phone. There's no share or save button in the viewer.

**Viewer**
- [x] Share button in the viewer top bar (shares the current file with its real name; with unsaved edits, ask "Share with your changes / original")
- [x] "Save to phone": one tap → Downloads/Forge; "Save as…" → system picker (choose folder + rename)
- [x] Detect temporary files (opened from another app's private storage or a link) and show a slim banner: "Not saved on your phone · Save"
- [x] Print (Android print service; also "Save as PDF" via print)
- [x] Open with… another app
- [x] File info sheet: name, size, pages, where it came from, where it's saved, PDF title/author/producer, encrypted yes/no
- [x] Overflow menu groups these; Share + Save stay visible as icons

**Edits on temporary files**
- [x] When an edit can't overwrite the original, the save sheet asks where to save (Downloads/Forge default, or Save as…) instead of saving silently

**Everywhere else**
- [x] Share-to-Forge sheet (files sent from other apps) also offers "Save to phone"
- [x] Files tab and Recent rows: Share, Save as…, Open with, Rename, Remove from list, Delete file (with confirm)
- [x] Tool result screens: consistent Share / Save as / Open with / Open in viewer
- [x] Page manager / viewer page selection: "Share selected pages" (as PDF) and "Share page as image"
- [x] Recents: offer "Keep a copy" for temporary PDFs so they still open later (app storage, size cap, setting)

**Quality**
- [x] Tests for temp-file detection, save/rename/dedupe, share intents (grant flags), print adapter, file-info parsing; screenshots of viewer bar, banner, save sheet, file info, Files row menu

## Round 2F — Edit-existing coverage (owner feedback 2026-11-11: "some patches it doesn't recognise")
Investigation: ContentScan marks text uneditable for Type 3, vertical, invisible (OCR layer), outlined, rotated, and **no-Unicode-mapping** glyphs; TextBlocks splits paragraphs on any font-family/colour/size change; text in form widgets and annotations isn't page content, so it's never scanned.
- [x] No-Unicode glyphs (common in bank/invoice PDFs): recover text from the embedded font's cmap / glyph names (AGL); if still unknown, allow "Replace text" (remove the exact glyphs, type the new text) instead of locking the block
- [x] Mixed-style paragraphs: merge bold/italic/colour runs into one block, keeping per-run styles on rewrite where the text is unchanged
- [x] Slightly rotated text (scanner skew, <~2°): treat as upright and keep the rotation on rewrite
- [x] Text in form fields / FreeText annotations: show the outline too; tapping routes to Fill & Sign / the annotation editor
- [x] "Why can't I edit this?": tapping an uneditable area shows the specific reason (Type 3 / outlines / scanned → OCR later)
- [x] Debug overlay (Settings → Developer): tints editable vs locked glyphs, to diagnose owner-supplied PDFs
- [ ] Regression fixtures from owner-supplied sample PDFs (non-sensitive) — generated stand-ins for every case are in `CoverageFixtures`; swap in the owner's real samples when they arrive

## Chunk B — Remaining PDF tools
- [x] P9 Compress (presets, size estimate, before/after, never grows)
- [x] P10 Grayscale (+ first-page preview)
- [x] P20 Watermark (text/image, live preview)
- [x] P21 Page numbers / headers / footers / Bates (live preview)
- [x] P29 Protect (AES-256, strength meter)
- [x] P30 Unlock
- [x] P31 PDF to images (PNG/JPG/WebP, ZIP)
- [x] P32 Images to PDF (reorder, EXIF, HEIC)
- [x] P7 Crop / trim (box, auto-detect)
- [x] P8 N-up / booklet (preview)
- [x] P11 Flatten
- [x] P12 Repair
- [x] P13 Sanitise (checklist)
- [x] P14 Optimise (object streams + compression; honest label)
- [x] P22 Bookmarks editor (+ auto from headings)
- [x] P23 Metadata (Info + XMP)
- [x] P24 Hyperlinks
- [x] Shared: grid + viewer More menu + share-in for every tool (driven by the registry), encrypted input prompt, output keeps protection (except Unlock)
- [x] Unit tests per tool + end-to-end runs (`ChunkBEndToEndTest`), screenshots light + dark (`ChunkBScreenshotTest`)
- [x] Final gradle gate (test, assemble, lint, R8) passed locally (CI runs on the PR)

## Chunk D — Device tools & utilities (track 2)
- [x] Deps (CameraX, ML Kit barcode bundled, ZXing core), manifest permissions, shared device toolkit (permission gate, sensor interface, lifecycle sensors)
- [x] D1 Spirit level · D2 Ruler · D3 Protractor · D4 Compass · D5 Sound meter
- [x] D6 Flashlight (+ Quick Settings tile) · D7 Magnifier · D8 QR / barcode scanner · D9 Light meter · D10 Vibration meter
- [x] U1 Unit converter · U2 Currency · U3 Calculator · U4 Percent / tip / split · U5 Date calculator · U6 Timezone / world clock
- [x] U7 Timers (foreground service) · U8 Randomiser · U9 Tally · U10 Loan / EMI (+CSV) · U11 BMI / BMR · U12 QR generator
- [x] Unit tests for pure logic, Robolectric smoke tests per screen, screenshots (light + dark)
- [ ] Final gradle gate (test, assemble, lint, R8) + CI green

## Chunk E — Image tools & zip (track 2)
- [x] Shared image core: loader (EXIF, sampled decode), codecs, Pictures/Forge saver, batch results, image ViewModel base
- [x] I1 Resize / crop (+ batch resize)
- [x] I2 Compress (split preview, target size, batch)
- [x] I3 Convert (HEIC, WebP, AVIF, PNG, JPG, ICO, SVG; batch)
- [x] I4 Background remover (ML Kit subject / selfie fallback, refine brush)
- [x] I5 Strip EXIF / location (lossless JPEG, PNG, WebP; batch)
- [x] I6 Colour picker / palette
- [x] I7 Upscale (Lanczos "Enhance")
- [x] I9 Collage
- [x] I10 Text overlay / meme
- [x] I11 Image <-> Base64
- [x] I12 Annotate / blur (+ face detection)
- [x] F1 Zip / unzip (+ open .zip via share)
- [x] Unit tests, Compose smoke tests, screenshots (light + dark)
- [ ] Final gradle gate (test, assemble, lint, R8) + CI green

## Chunk F — Video tools (track 2)
- [x] Deps (Media3 Transformer / ExoPlayer / UI / Effect), OutputSaver media targets (Movies/Forge, Music/Forge), share-in for video/* and audio/*
- [x] Job core: foreground service + job runner, notification state machine (progress, Cancel), survives leaving the app
- [x] Transformer wrapper (trim, compress, convert, speed, mute, audio) behind an interface; encoder-capability query
- [x] V9 Mute
- [x] V1 Trim / cut (preview, frame-thumbnail timeline, handles, remove-middle mode)
- [x] V2 Compress (presets, target size, estimate, HEVC option)
- [x] V3 Convert (MP4 H.264/HEVC, WebM if encoder exists, remux)
- [x] V5 Extract audio (M4A remux/encode, WAV decode)
- [x] V8 Speed (0.25x-4x, pitch-corrected or muted)
- [x] V4 Video to GIF (own LZW + median cut + dithering, preview, size estimate)
- [x] Unit tests, Compose smoke tests, screenshots (light + dark)
- [x] Final gradle gate (test, assemble, lint, R8)

## Next build: CI hardening (owner-approved)
- [x] Run EveryToolSmokeTest only on PRs, not on the main release build.
- [x] Cache the Robolectric android-all jars in CI (actions/cache on ~/.m2 robolectric), so a download blip cannot fail a release.

# Round 3: Redesign ("fewer, deeper, file-first") — owner-approved 2026-12-23
Order: R3-0 mockups (done) → build R3-1 … R3-5, each screen matching docs/mockups-r3. Builds start when the owner says go.

## R3-0 Mockups (one round, light + dark): approved 2026-12-23, see docs/mockups-r3/Forge-R3-Mockups.pdf
- [x] Home (file-first): "Open a file", real-thumbnail Recent, instruments row, Browse all
- [x] File action sheet for PDF / photo / video / several files
- [x] Search with plain words + inline answers ("100 usd in inr", "15% of 2400")
- [x] PDF viewer as the hub (Read / Annotate / Edit / Sign / Pages / More)
- [x] Merged tools: Compress & clean, Pages, Password, Stamp, Document info
- [x] Compress: one-tap best result, target-size chips, before/after compare
- [x] Simplified result screen
- [x] Currency stack with keypad
- [x] One instrument redesigned (Level) as a physical object
- [x] Settings (4 sections), first-run "Make Forge your PDF app?"
- [x] Widgets, Quick Settings tiles, app-icon shortcuts
- [x] Colour restraint, icon and type rules, light mode (#F6F5F3), empty states, motion notes

Design decisions from sign-off (defaults taken, owner can still change):
- Orange buttons use near-black text; selected chips/toggles/tabs are grey or black/white, never orange
- Home: Open a file, Recent, 4 instruments (long-press to swap which 4), Browse all; no pinned strip or category grid
- Impossible target size: show the smallest readable size and offer Split; never ruin text to force-fit
- Currency picker group named "Popular from India" (IndiGo routes checked at build time)
- Mockup sizes are illustrative; the R3-5 benchmark decides the real numbers

## R3-1 Cleanup and size cut
- [x] Hide everything not built (Workflows, Linearise label, viewer coming-soon); remove tool counts
- [x] Developer toggle behind 7 taps on the version; byline only on splash, About and site
- [x] Files screen folded into Recent (search + filters); Undo toasts instead of confirmations
- [x] Real first-page/thumbnail previews in Recent, viewer and Merge
- [x] Orange only for the primary action, brand mark and hero number; monochrome list icons; 3 surface levels; 2 type sizes + display
- [x] APK under 40 MB: 156 MB → 15 MB (release, arm64-only; signature fonts downloaded on demand; Play-services ML Kit; bundled selfie model dropped)
- [x] Currency: open.er-api.com (main) + fawazahmed0 currency-api (backup) + ECB fallback; IndiGo-destination currency test; INR-first picker with search and recents; per-rate source/date; offline full set; licences

## R3-2 File-first + share sheet + smart search
- [x] Open/share/pick any file → only the actions that fit it; Browse all becomes secondary
- [x] Share-sheet entry straight into file actions
- [x] Search synonyms ("make smaller", "join", "shrink video"), inline answers, acts on most recent file

## R3-3 Fewer, deeper tools (72 → ~35 on the surface)
- [ ] Compress & clean (Compress, Optimise, Repair, Flatten, Sanitise, Grayscale)
  - Done: old entry points route to the single P9 tool (`ToolHost.entry` says which one was asked for). The merged screen belongs to the compressor rebuild.
- [x] Pages in the viewer (Rotate, Extract, Insert, Split, Page manager, N-up) (viewer "Pages" opens the page grid, with Split, Insert, Rotate and Print layout beside it)
- [x] Password (Protect + Unlock); Stamp (Watermark + Page numbers/Bates); Document info (Bookmarks, Links, Metadata)
- [x] Image details (Base64, Strip EXIF, Colour picker); Zip as an action on any selection
- [x] All PDF tools reachable as actions on the open document; search still deep-links every old tool name

## R3-4 Delight layer
- [ ] Instruments full-screen, one-handed, big readout, haptics, hold-to-freeze
  - Done: Level (mockup 09: hold, haptics, press-and-hold to zero); tap-to-hold on Sound, Light and Vibration; Compass keeps its heading lock. Not done: a full redesign of the other instruments.
- [x] Widgets (Scan, Torch, Level, Currency, Recent PDF); Quick Settings tiles (Scan QR, Magnifier); app-icon shortcuts
- [ ] Motion (spring tick, count-down numbers, page fly-in), predictive back, edge-to-edge, haptics, tablet/foldable two-pane
  - Done: screen transitions, count-down on the result number, predictive back, edge-to-edge, key haptics, two-pane Home on wide screens. Not done: page fly-in, spring tick.
- [ ] Smart nudges (one at a time); batch everywhere; first-run single question
  - Done: one-at-a-time tips on Home, the first-run question, batch on photos (compress, resize, convert, strip) from a multi-selection. Not done: batch PDF compress.

## R3-5 Compressor rebuild (owner: online sites beat Forge)
Why it is weak today (PdfImagePass / PdfCompressor):
- JPEGs already at or below the target dpi are never re-encoded at a lower quality (most scans and phone photos), so presets often do nothing
- Lossless (Flate/PNG) photos and screenshots are only touched when downsampled (reencodeLossless off)
- Images with /Mask, soft masks themselves, inline images and images with unknown placement are skipped
- No object streams / xref streams (PDFBox 2 limit), no font de-duplication or subsetting, no removal of PieceInfo / page thumbnails / private app data
- Android's baseline JPEG encoder; fixed quality per preset

Plan:
- [x] Default = one tap "Compress": best size that keeps text crisp (adaptive per image: re-encode every photo, downsample to ~150 dpi placed size, perceptual quality target instead of a fixed number); never larger than the input
- [x] Simple choices only: "Smaller" / "Balanced" / "Sharper", plus target-size chips (200 KB, 1 MB, 2 MB, 5 MB, custom) that search quality and dpi to fit; Advanced folded away
- [x] Before/after compare (zoomed page side by side) and "Try stronger" in one tap
- [x] Re-encode JPEGs below target dpi when it saves >10%; re-encode lossless photos; handle soft masks, inline images and form/annotation images
- [x] Engine: qpdf (Apache-2.0) via NDK for object streams, recompressed Flate and real linearisation (also fixes P14); MozJPEG for 10–15% smaller JPEGs
- [x] Remove PieceInfo, page thumbnails, duplicate fonts and dead objects; keep text, links, forms and bookmarks intact
- [ ] Benchmark corpus: scans, phone-photo PDFs, text reports, design/Adobe exports, slides, plus the owner's own files with their online-site results; target = match or beat the online size within 10% at equal visual quality, checked in CI (corpus and size/quality checks done; owner sample files and their online-site results still needed, drop them in `docs/compress-samples/`)
