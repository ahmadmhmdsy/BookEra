# T23d — Privacy statement, final icon, Arabic name and complete licence list

- blueprint: docs/blueprint/tasks.md#t23
- depends: T23c
- size: M
- loop-safe: no
- status: implementation, automated checks and device checks done (2026-12-27); texts and branding need the user's sign-off; parent T23 stays doing

## Goal
Everything a public v1 needs besides features: one honest privacy statement in both
languages, a final adaptive/monochrome launcher icon, the Arabic app name, and a
complete list of library and font licences in About.

## Requirements (copied verbatim from T23)
- Privacy statement in About (both languages): no data collected, no network access,
  files never copied, and read-aloud uses only on-device voices; the same text in README.
- Final launcher icon (adaptive, monochrome for themed icons) replacing the AI
  Studio-generated image; app name "BookEra" / "بوك إيرا" (confirm Arabic name with the user).
- Complete the list of library and font licences in About.
- Acceptance: `[human] Arabic QA list resolved or deferred with reasons`;
  `[human] Icon looks right on the home screen (light, dark, themed)`.

## Decisions used in this implementation (proposed; user sign-off open)
| Item | Chosen value | Why |
|---|---|---|
| Arabic app name | `عصر الكتاب` (English stays `BookEra`) | Chosen by the user on 2026-12-31. It replaces `بوك إيرا`, which the entries below from 2026-12-27 still show. |
| Launcher icon | Vector redraw of the current open book + gold ribbon on teal, plus a monochrome layer | Keeps the identity already on the home screen while removing the AI-generated bitmap and adding themed-icon support. Needs the user's visual sign-off. |
| Contact | GitHub Issues: https://github.com/ahmadmhmdsy/BookEra/issues | Public, already linked from the README, no personal email published. |
| OpenDyslexic | Replace the bundled Bitstream/CC-BY 2.001 file with the current upstream SIL OFL 1.1 build (`OpenDyslexic-Regular.otf`, upstream GitHub repo) | Resolves the licence T35 flagged; keeps the reading option. |
| Privacy text | Below (EN + AR), used in About, README.md and README.ar.md | Matches the behaviour T23c tested, including the temporary private cache for books opened from another app. |

## Privacy statement (exact text)

English:

> BookEra collects nothing. It has no ads, accounts, analytics or update check, and it does not ask
> Android for internet permission, so it cannot send anything anywhere. Read-aloud uses only voices
> installed on your device.
>
> Your books stay in their own folders. BookEra never keeps a hidden library of copies and never
> uploads them. When you open a book from another app, BookEra may keep a temporary private copy
> while the book is open.
>
> Contact: https://github.com/ahmadmhmdsy/BookEra/issues

Arabic:

> لا يجمع BookEra أي بيانات. لا إعلانات ولا حسابات ولا تحليلات ولا فحص للتحديثات، ولا يطلب إذن الإنترنت
> من أندرويد، فلا يمكنه إرسال أي شيء إلى أي مكان. وتعتمد القراءة الصوتية على الأصوات المثبتة على
> جهازك فقط.
>
> تبقى كتبك في مجلداتها. ولا يحتفظ BookEra بمكتبة مخفية من النسخ ولا يرفعها إلى أي مكان. وعند فتح كتاب من
> تطبيق آخر قد يحتفظ BookEra بنسخة خاصة مؤقتة منه ما دام الكتاب مفتوحًا.
>
> للتواصل: https://github.com/ahmadmhmdsy/BookEra/issues

Note for the user: the blueprint requirement says "files never copied"; the app has always kept a
temporary private cache copy for a book opened from another app (documented in the README since
T34). The text above says so honestly instead of claiming "never copied". If the exact phrase is
required, the behaviour itself would have to change (out of scope here).

## Licence list (implemented)
- About now groups 18 library entries: the original 15 plus Media3 (Apache 2.0), jsoup (MIT) and
  DataStore external protobuf (BSD-3-Clause), the three T35 gaps.
- A bundled-fonts list now shows all 7 fonts (version, copyright line, SIL OFL 1.1): IBM Plex Sans
  Arabic, JetBrains Mono, Literata, Noto Naskh Arabic, OpenDyslexic, Plus Jakarta Sans, Source
  Serif 4.
- The licence texts T35 said were missing are bundled under `assets/licenses/`: Apache 2.0,
  BSD 3-Clause, MIT, SIL OFL 1.1 (with the font notices) and GPLv2 + Classpath Exception. Each
  opens in the shared in-app text dialog (`about_license_dialog`); the GPLv3 card keeps its own
  dialog and tags.
- The "All libraries" button opens `third-party-libraries.txt`: the full 212-row runtime classpath
  list from `docs/evidence/T35/libraries.tsv` (206 Apache-2.0 variants, 4 BSD-3-Clause, 1 MIT,
  1 GPLv2 + Classpath Exception).
- OpenDyslexic was replaced with the upstream SIL OFL 1.1 `OpenDyslexic-Regular.otf` (175,872
  bytes, version 0.990). `ReadiumFonts` now carries per-font media types so the OTF is served as
  `MediaType.OTF`; the Compose font and paginator resolve `R.font.opendyslexic` unchanged.

## Launcher icon (implemented)
- `ic_launcher_foreground.xml` is a 108 dp vector redraw of the open cream book with a centred gold
  bookmark ribbon, page lines, page-block thickness and a soft shadow on the existing teal
  `#036459`. The artwork is scaled to sit inside the adaptive safe area.
- `ic_launcher_monochrome.xml` is a single-colour silhouette; the ribbon sits in the centre gap
  between the page blocks so themed icons keep the bookmark readable. Both adaptive XMLs now
  declare `<monochrome>`.
- Legacy `mipmap-*dpi/ic_launcher.png` and `ic_launcher_round.png` were regenerated from the same
  art (48/72/96/144/192 px; round variants masked). The two AI Studio JPGs were removed.
- Previews: `docs/evidence/T23/t23d-icon-sheet.png`, `t23d-icon-adaptive-circle.png`,
  `t23d-icon-monochrome.png`.

## Implementation log (2026-12-27)
- Privacy wording, contact, fonts and licence list updated in About (EN + AR), `README.md` and
  `README.ar.md`; Arabic app name and About title set to `بوك إيرا`.
- Tests added: 7 in `AboutLicenseTest` (licence assets, full 212-row list, fonts, Readium OTF
  bridge, Arabic resources) and 2 Compose tests in `ReaderErrorHandlingTest` (privacy contact,
  fonts, all five licence dialogs, full library dialog).
- Focused runs: `AboutLicenseTest` 7/7 PASS; `*AboutScreen*` 5/5 PASS.
- Full verify PASS before commit (2026-12-27): 314 tests, 0 failures, 0 errors, 1 allowlisted skip;
  lint 0 errors, 102 warnings. An earlier run failed lint on `LocalContext.getString` in the
  document fallback; it now uses `LocalResources`.

## Verification (2026-12-27)
- Full verify: `docs/evidence/T23/t23d-verify-20261227-114752.txt` — VERIFY: PASSED.
- Device checks on `emulator-5554`:
  - About shows the new privacy statement, the underlined GitHub Issues contact, 18 grouped
    libraries (Media3, jsoup and DataStore external protobuf included), all 7 bundled fonts and the
    GPLv2 + Classpath Exception row.
  - All five licence dialogs (Apache 2.0, BSD 3-Clause, MIT, SIL OFL 1.1, GPLv2 + Classpath
    Exception) and the all-libraries dialog open and show full text; the library list was scrolled
    to its last row (`com.android.tools:desugar_jdk_libs:2.1.5`, GPLv2 + Classpath Exception).
  - Arabic per-app locale: drawer header `بوك إيرا`, About title `حول بوك إيرا`, Arabic privacy
    and contact render right-to-left.
  - The new adaptive icon is on the home screen and in the launcher app drawer. The final APK
    (after the lint fix) was reinstalled and About + Apache dialog re-checked; no FATAL/ANR in
    logcat.
  - Emulator restored: library foreground, per-app locale cleared, `hide_error_dialogs` null.
- Not directly device-verified, left for the user's sign-off: the launcher label under an Arabic
  system locale (the launcher shows "BookEra" with system en-US; `cmd locale set-device-locale ar`
  did not change the system locale, so the Arabic name was verified inside the app and by the
  resources test), and the icon under light/dark/themed launcher settings (monochrome preview is
  in the evidence).

## Evidence (docs/evidence/T23, all `t23d-*`)
- `t23d-verify-20261227-114752.txt` — full verify PASS.
- `t23d-assets.txt` — SHA-256 of the font, icon and licence assets; OpenDyslexic source, version
  0.990 and SIL OFL 1.1; legacy mipmap dimensions; 212 library rows.
- `t23d-icon-sheet.png`, `t23d-icon-adaptive-circle.png`, `t23d-icon-monochrome.png`,
  `t23d-icon-1024.png` — icon previews (square/round legacy sizes, adaptive circle, monochrome).
- `t23d-about-contact-114142.*`, `t23d-about-libraries-114215.*`,
  `t23d-about-libs-card-114256.*`, `t23d-about-libs-mid-114320.*`,
  `t23d-about-libs-bottom-114338.*`, `t23d-about-license-gpl2-114530.*`,
  `t23d-about-view-all-114608.*` — About sections, fonts, licence row and "View all libraries".
- `t23d-dialog-apache-114403.png`, `t23d-dialog-bsd-114429.png`,
  `t23d-dialog-mit-114449.png`, `t23d-dialog-ofl-114508.png`,
  `t23d-dialog-gpl2-114548.png` — the five licence dialogs.
- `t23d-dialog-all-libraries-114626.*`, `t23d-dialog-all-libraries-bottom-114658.*` — list top
  and bottom rows.
- `t23d-arabic-library-114737.png`, `t23d-arabic-drawer-114802.*`,
  `t23d-arabic-drawer-bottom-114818.*`, `t23d-arabic-about-114838.*` — Arabic locale.
- `t23d-home-114858.*`, `t23d-app-drawer2-114934.png` — launcher home screen and app drawer with
  the new icon.
- `t23d-final-library-115129.png`, `t23d-final-about-115156.*`,
  `t23d-final-licenses-115225.xml`, `t23d-final-apache-115245.*`,
  `t23d-restored-library-115309.png` — final APK sanity and emulator restore.

## Files touched
- `app/src/main/java/app/bookera/ui/screens/about/AboutScreen.kt`
- `app/src/main/res/values/strings.xml`, `app/src/main/res/values-ar/strings.xml`
- `app/src/main/assets/licenses/` (new) and `app/src/main/assets/third-party-libraries.txt`
- `app/src/main/res/drawable/ic_launcher_foreground.xml`, new monochrome vector, `mipmap-anydpi-v26/`
- `app/src/main/res/mipmap-*dpi/ic_launcher*.png`, `app/src/main/res/font/opendyslexic.otf`
- `README.md`, `README.ar.md`
- `app/src/main/java/app/bookera/engines/readium/ReadiumFonts.kt` (OTF media type)
- `app/src/test/java/app/bookera/ui/screens/about/AboutLicenseTest.kt`,
  `app/src/test/java/app/bookera/ui/reader/ReaderErrorHandlingTest.kt`

## Do not touch
- `core/contracts/`
- Reader/speech behaviour
- Signing keys, `local.properties`, `.env`

## Acceptance
- [auto] `.\scripts\verify.ps1` exits 0
- [device] About shows the privacy statement, the full library and font lists, and opens the
  licence-text and all-libraries dialogs; library/reader UI dump still labels every icon
- [device] Launcher shows the new adaptive icon; the Arabic locale shows `بوك إيرا`
- [human] Approve the English and Arabic privacy wording, the Arabic name and the icon on the home
  screen (light, dark, themed)

## Notes for the agent
- T35 remains `doing` for the user's F-Droid question; this task resolves only the parts of its
  licence list that belong to T23d (list completeness, fonts, missing texts, OpenDyslexic).
- Upstream OpenDyslexic (2026-12-27) is at https://forge.hackers.town/antijingoist/opendyslexic and
  https://github.com/antijingoist/opendyslexic; the GitHub `compiled/OpenDyslexic-Regular.otf` used
  here carries SIL OFL 1.1 in its name table.
