# Route — BookEra

- Route: hybrid
- AI Studio: T00–T12 (finished 2026-12-19). Also done there beyond plan: PDF page reader
  (PdfRenderer), EPUB via own parser, "Open with" (T15 code), probes for PDFium/Readium/service.
- Switch point: ZIP export of 2026-12-19 (git baseline commit "AI Studio export"). From here on,
  edit only locally.
- Local: dsh (DeepSeek Harness, model deepseek-flash) or any agent/IDE, following AGENTS.md.
  Order: T21 → T22 → T13 → T14 → T15 (verify) → T16 → T17 → T18 → T19 → T20.
- Devices: emulator first (Small_Phone or Nawa_Phone, Android 36.1); real phone before T20.
- dsh version at switch: 0.2.1-alpha.2 (pin it for this project).
