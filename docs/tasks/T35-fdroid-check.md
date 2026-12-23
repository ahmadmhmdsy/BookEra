# T35 — F-Droid feasibility check

- blueprint: docs/blueprint/tasks.md#t35
- depends: T32
- size: S
- loop-safe: no

## Goal
Know before T13 whether F-Droid can accept the PDF library, and what the build needs.

## Requirements
- Draft a question to F-Droid about PdfiumAndroid 2.0.3, whose `libpdfium.so` comes prebuilt from bblanchon/pdfium-binaries. The user reviews and posts it.
- List every runtime dependency and bundled font with its licence and check GPLv3 compatibility.
- Build the unsigned release APK twice on Linux and compare; list the differences.
- If the library is refused, compare building PDFium from source, MuPDF (licence check first) and a later F-Droid release; the user chooses.
- If there is no answer by the end of T22b, T13 goes ahead behind `DocumentEngine` and F-Droid stays at risk.

## Results (2026-12-22)
- [auto] Licences: `docs/evidence/T35/licences.md`, `libraries.tsv`. Every library is usable with GPLv3. One font is open: the bundled OpenDyslexic 2.001 has unclear terms. The user chooses: replace it with the current OFL version, or remove it.
- [auto] Build comparison: PASS, the two APKs are identical — `docs/evidence/T35/build-comparison.md`
- [auto] verify: PASS — `docs/evidence/T35/verify-20261222-145935.txt`
- [human] Open: review and post `docs/evidence/T35/fdroid-question.md`, then record the answer or the chosen fallback in decisions.md
