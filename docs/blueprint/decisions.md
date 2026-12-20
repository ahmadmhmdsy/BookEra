# Decisions — BookEra

Last updated: 2026-12-20

| Area | Decision |
| --- | --- |
| Product | Offline, free, no ads, no accounts, no network calls in v1 |
| Network policy | No network calls in v1: read-aloud uses on-device TTS voices only (network-required voices are excluded); no analytics, accounts, ads or in-app update check |
| Update check | Moved from v1 to v1.1 (2026-12-20); v1 releases are downloaded manually from GitHub Releases |
| License | Open source under GPLv3 (enables OpenReadEra's GPL engine later) |
| Distribution | Direct APK only. One release signing key, backed up offline |
| Languages | Arabic and English at launch, full RTL mirroring |
| Android versions | minSdk 26, target the latest stable SDK AI Studio offers |
| Storage access | Tier A: All-files access (MANAGE\_EXTERNAL\_STORAGE) with an explanation screen. Tier B: SAF folder grants and single-file opening if the user declines |
| File identity | Partial fingerprint hash: size + SHA-256 of first 64 KB + last 64 KB. Progress and annotations keyed by hash, never deleted with the book row |
| Positions | One `Locator` model for every format, with text context (about 32 chars before and after) so highlights survive parser changes |
| v1 formats in AI Studio | TXT, CBZ, FB2, DOCX (reader); EPUB and PDF (library metadata and covers only) |
| Later formats | PDF and EPUB rendering, then MOBI/AZW3, DjVu, DOC, RTF, ODT, CHM via OpenReadEra, CBR via a RAR library |
| Reader modes | Day, Night, Sepia, Twilight, Console |
| Highlights | 5 colors, all free, with notes |
| Backup | Manual ZIP export and import. Google Drive sync later |
| Arabic justification | Start-aligned by default for Arabic; space justification optional; kashida is a later experiment |
| Out of scope | Kids mode, billing, Theme Studio, cloud sync |
| Build route | Hybrid: AI Studio built T00–T12 (finished 2026-12-19); local from T21 with DeepSeek Harness (dsh) + emulator, any agent can resume from tasks.md |
| Devices | Local emulator (Small_Phone or Nawa_Phone, Android 36.1, AVDs in D:\Android\avd); real phone before T20 |
| Android cloud backup | Off (`allowBackup=false`): offline product; users back up with BookEra's own ZIP export (T21a, 2026-12-19) |
| App identity | Package and applicationId `app.bookera` (was AI Studio's `com.aistudio.bookera.kqztxm`, changed in T21a) |
