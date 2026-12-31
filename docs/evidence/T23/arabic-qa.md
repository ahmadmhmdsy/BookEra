# T23c — Arabic reading-session QA on real Arabic books

Status: **issues fixed or deferred** — QA-01..QA-03 fixed and verified on the emulator;
QA-04..QA-09 deferred with reasons; QA-10 not a defect. The `[human]` review of this list
(T23c acceptance) remains open.
Date: 2026-12-27 (Asia/Baghdad).
Build under test: `e0b22a5` (T23b debug APK, branch `t14-readium`) plus the T23c fixes committed
with this evidence.
Device: `emulator-5554` (Small_Phone, Android 16, 720×1280 px @ 320 dpi = 360×640 dp).
UI: English, light shell theme. During the stress pass the reader theme was Night and reader text
size **maximum** (33 sp) so tashkeel and justification were stressed; both were restored to the
defaults afterwards (Day, 18 sp, Start alignment; system font scale not overridden = 1.0) — see
closing notes.
Books: three real public-domain Arabic editions downloaded for QA and kept **outside git**
(`.dsh/t23c-books/`, pushed to `/sdcard/Download/BookEra-QA/`). They are downloaded
editions, not user-supplied books; a check with the user's own 2–3 books/phone remains
`[human]`.

| Book | Format / route | Source | Size (bytes) | SHA-256 |
|---|---|---|---|---|
| `kalila-wa-dimna.epub` — كليلة ودمنة (ابن المقفع) | EPUB / Readium route | Arabic Wikisource (WSexport) | 394,982 | `17f7f13817bd79c661841fe5d0d51099bd02c40bb2acbc6a08f41e1a1a3ceb58` |
| `tabaia-al-istibdad.epub` — طبائع الاستبداد ومصارع الاستعباد (عبد الرحمن الكواكبي) | EPUB / Readium route | Arabic Wikisource (WSexport) | 272,677 | `54179821c5814f4be064972eb9667fafc43139ef531a4241b000a32b255f3cf7` |
| `pg43007-arabic.epub` — Tribute to Michael Hart / ماجد الحيدر | EPUB / Readium route | Project Gutenberg #43007 (Arabic) | 79,470 | `ffcb882a1985f4fc15b87ba304c83be065312879b010e98e1e74772f44898a95` |
| `pg43007-arabic.txt` — same text, plain text | TXT / own reader route | Project Gutenberg #43007 (Arabic) | 40,940 | `de42bd205cf49a3a7f8a992997692634224e38d29ee728ad0e1979e21252ef7e` |
| `sample.fb2` (bilingual fixture, not a real book) | FB2 / own reader route | existing T23b fixture | 14,430 | `176c711a9fbca2bac3a21a5ea9192b6fded94cf2d7b3133e37b44ed841ebf0f2` |

Evidence names below are in this directory (`docs/evidence/T23/`).

## Coverage of the reading session

- **Kalila wa Dimna** (Readium): opened from the library, title page, TOC, chapter
  «باب مقدمة الكتاب» at maximum text size, RTL justified body; long-press selection on «بيدبا»,
  selection toolbar, green highlight applied and persisted, "Search in book" for «بيدبا»
  (1/86 matches, then 2/86 on a fully vocalised page), hidden chrome (centre tap), settings sheet.
  Evidence: `t23c-kalila-large-1018.png`, `t23c-kalila-selection3-1022.png`,
  `t23c-kalila-highlight-1023.png`, `t23c-kalila-search-1026.png`,
  `t23c-kalila-search-next-1027.png`, `t23c-kalila-aftersettings-1017.png`,
  `t23c-readium-hidden-chrome-before-1073.png`.
- **Tabaia al-Istibdad** (Readium): opened, title page, TOC (العنوان، طبائع الاستبداد…، النص
  الكامل، فاتحة الكتاب، مقدمة), jumped via «النص الكامل» to «فاتحة الكتاب» (46 %) at maximum
  text size, fully vocalised RTL justified body. Evidence: `t23c-tabaia-open-1035.png`,
  `t23c-tabaia-toc-1039.png`, `t23c-tabaia-fulltext-1042.png`.
- **Tribute to Michael Hart** (Readium EPUB): opened, cover, TOC, English Gutenberg front matter,
  paged to the Arabic prose page (12 %), RTL justified Arabic with tashkeel; checked cover and
  metadata/TOC fallbacks. Evidence: `t23c-tribute-open-1044.png`,
  `t23c-tribute-toc-1045.png`, `t23c-tribute-page1-1046.png`,
  `t23c-tribute-page7-1048.png`.
- **Tribute to Michael Hart** (TXT, own reader): opened by VIEW intent, RTL pagination
  (left `<` = next / right `>` = previous, RTL progress slider), overflow menu, TOC (Arabic
  paragraph entries), jumped to the Arabic chapter «ورحل مايكل هارت.. قديس الكتاب الرقمي!»,
  read aloud from the overflow menu on a real Arabic page, stopped cleanly. Evidence:
  `t23c-tribute-txt-open-1049.png`, `t23c-tribute-txt-toc2-1060.png`,
  `t23c-tribute-txt-arabic-1061.png`, `t23c-tts-arabic-*`.
- **Bilingual FB2 fixture** (own reader): used only to verify TTS language switching between an
  English chapter and an Arabic chapter in one session.
- **Library**: all three real EPUBs were auto-indexed from `Download/BookEra-QA` with extracted
  metadata; Kalila kept its 4 % progress after reading. Evidence:
  `t23c-library-real-1034.png`, `t23c-library-real-1034-100831.xml`.
- **TTS**: Arabic read-aloud and English→Arabic language switch verified (details below).
- **Search**: real-book search verified in Readium (Kalila, Arabic query with tashkeel-insensitive
  matching); own-reader Arabic search had been verified on the fixture in the earlier T23c pass
  (`t23c-arabic-search-091717.png`, `t23c-arabic-search-results-091815.png`,
  `t23c-arabic-search-next-091914.png`).
- **No tashkeel clipping** was observed at maximum text size on any tested Arabic page (Readium
  Kalila/Tabaia/Tribute, own-reader TXT/FB2); vocalised words such as «فأجاب»، «عظيمة»،
  «مقدمة» rendered completely with their marks and diacritics above/below the baseline.
- **Justification / RTL**: Readium renders Arabic paragraphs RTL and justified; own-reader TXT
  and FB2 Arabic pages render RTL aligned (Arabic fixture with the Justify setting verified in
  the earlier pass). No clipped line ends were seen.
- **RTL pagination**: own-reader TXT paged in the right-to-left direction with a mirrored bar
  and slider (see `t23c-tribute-txt-open-1049.png`, `t23c-tts-switch-ar2-1071.png`); Readium
  paged in RTL reading order, and its bottom bar was not mirrored before the fix (QA-01). After
  the fix the Readium bar matches the own reader and was verified on the emulator (below).

## Issues found (recorded before fixes)

| ID | Area | Observation | Evidence | Disposition |
|---|---|---|---|---|
| **QA-01** | Readium RTL paging bar | In the Readium route the bottom bar keeps Previous on the physical left and Next on the physical right while only flipping the chevrons, and the progress slider stays LTR (0 % at left). On Arabic books this shows the wrong controls for RTL reading (e.g. left `>` = previous, right `<` = next, slider starts on the left) — the opposite of the own reader's RTL bar (left `<` = next, right `>` = previous, slider 0 % at right). | Before: `t23c-kalila-large-1018.png`, `t23c-tabaia-fulltext-1042.png`, `t23c-tribute-page7-1048.png`; own-reader contrast `t23c-tribute-txt-open-1049.png`, `t23c-tribute-txt-arabic-1061.png`. After: `t23c-fix-readium-bar-1082.png`, `t23c-fix-readium-next-1083.png`, `t23c-fix-readium-prev-1084.png`, `t23c-fix-readium-ui-1042.xml` | **Fixed — verified** — the Readium bar mirrors the own reader: physical left button is Next, physical right button is Previous, tags stay positional, and the slider runs in RTL layout direction (thumb at right for 4 %). Tapping left advanced the page and tapping right returned to it; the UI dump reports left = "Next", right = "Previous". Details in "Fix verification" below. |
| **QA-02** | Readium hidden-chrome status bar | While the Readium top bar is hidden, the area behind the status bar is the cream reader background (`tokens.background`), but the status-bar icons are still light/white (they were set for the teal `topBarContainer`), so the clock/5G icons are nearly invisible on cream (≈1.2:1 contrast, below WCAG AA). The nav-bar handle is dark and fine. | Before: `t23c-readium-hidden-chrome-before-1073.png` (clock/5G faint white on cream) vs `t23c-kalila-large-1018.png` (white on teal, fine). After: `t23c-fix-readium-hidden-chrome-1086.png`, `t23c-fix-readium-chrome-shown-1087.png`, `t23c-fix-library-after-1092.png` | **Fixed — verified** — icon appearance now follows the surface behind the status bar: light on the teal top bar, dark on the cream reader background when chrome is hidden (also used while loading/error), with the previous default restored when the reader leaves composition. Hidden chrome shows dark time/5G/battery on cream; showing chrome returns white icons on teal; the library is back to white icons on teal. |
| **QA-03** | Contents sheet tabs | "Quotes & notes" is hard-clipped to "Quotes &" at 360 dp in the shared contents sheet (seen in both the own reader and the Readium route); the English label gets an equal one-third tab width and has no ellipsis, so the third tab reads as a different word and loses "notes". Arabic UI is unaffected (الاقتباسات is short), but the sheet is shared. | Before: `t23c-tribute-txt-toc-1059.png`, `t23c-tts-switch-toc3b-1068.png` (own reader); `t23c-kalila-toc-1008b.png`, `t23c-tabaia-toc-1039.png` (Readium). After: `t23c-fix-contents-tabs-1090.png`, `t23c-fix-contents-quotes-tab-1091.png`, `t23c-fix-own-reader-tabs-1093.png`, `t23c-fix-own-reader-tabs-1093.xml` | **Fixed — verified** — the shared sheet now uses a scrollable primary tab row with 8 dp edge padding, so tabs size to their labels. At 360 dp all three labels ("Contents", "Bookmarks", "Quotes & notes") are readable in both routes; the Quotes & notes tab switches correctly and keeps its existing click tags/behaviour. |
| **QA-04** | Read aloud in Readium | The Readium route has no read-aloud entry: its selection toolbar shows highlight swatches, Note, Copy, Share, Dictionary and "Search in book", but no "Read aloud", and the overflow menu has no read-aloud item. Only the own reader supports TTS. | `t23c-kalila-selection3-1022.png`, `t23c-kalila-actions-1025.png` | **Deferred** — known T17 scope: T17 explicitly keeps read-aloud in the own reader and its "Do not touch" list excludes T14/Readium reader code; wiring a Readium locator/selection to speech units is a separate feature, not an Arabic-QA defect. Tracked as the known T17 limitation; `[human]` Arabic voice/listen remains open. |
| **QA-05** | Tribute EPUB cover | The Gutenberg cover page (`OEBPS/wrap0000.xhtml`: SVG `height="100%"` inside `.x-ebookmaker-cover { height:100% }`) renders taller than the viewport at maximum reader text size; the bottom of the cover, including the "Project Gutenberg" wordmark, is cut off by the bottom bar. Body text is unaffected; the cover can be paged past. | `t23c-tribute-open-1044.png` | **Deferred** — the cover is fixed-height SVG/CSS from the Gutenberg source, not Arabic text; "fit cover to viewport" is a general T14/cover-rendering enhancement. Recorded for a follow-up; not blocking Arabic reading. |
| **QA-06** | Readium chapter fallback | When the EPUB's TOC has no entry for the current resource, Readium's top-bar subtitle and bottom-bar title show the raw internal resource name: `9015258011806416036_43007-0-0.txt` on the Arabic prose page and `wrap0000` on the cover. (The Tribute EPUB TOC lists only the English "THE FULL PROJECT GUTENBERG™ LICENSE" entry, so there is nothing for the Arabic body.) | `t23c-tribute-page7-1048.png`, `t23c-tribute-open-1044.png`, `t23c-tribute-toc-1045.png` | **Deferred** — metadata/TOC fallback quality (resource name → book title) rather than an Arabic-reading rendering defect; would need a general fallback policy/refresh in the Readium view model. Note for the T14 follow-up. |
| **QA-07** | Tribute TXT structure | The plain-text Gutenberg file has no metadata or structure: the library title is the first line of the file, the reader header shows the filename `pg43007-arabic`, every paragraph/line becomes a separate "chapter" in the TOC (the Arabic article shows "Page 1 of 72 in chapter" and ~72 TOC rows), and the article starts after the English Gutenberg front matter. Pagination itself is correct RTL and the Arabic chapter can be reached from the TOC. | `t23c-tribute-txt-open-1049.png`, `t23c-tribute-txt-toc-1059.png`, `t23c-tribute-txt-toc2-1060.png`, `t23c-tribute-txt-arabic-1061.png`, `t23c-tribute-txt-ch2-1055.png` | **Deferred** — TXT has no chapters or metadata; splitting/heuristics and title cleanup are general TXT-engine improvements, not Arabic-specific and out of T23c's scope. The RTL paging bar, TOC jump and rendering work. |
| **QA-08** | Text selection toolbar | Long-press (~1.3 s) on «بيدبا» selected the word, but the floating toolbar took ~1.7 s to appear and its action row runs past the right edge in English UI; "Search in book" required swiping the action row left. This is the shared T27 selection pattern, works in RTL text and is not Arabic-specific. | `t23c-kalila-selection3-1022.png`, `t23c-kalila-actions-1025.png` | **Deferred / by design** — intentionally horizontally scrollable action row (T27); the delay is Android's text-selection toolbar timing plus the emulator's slow UI, not a functional failure. No change. |
| **QA-09** | Own-reader bar translucency | The own-reader bottom bar is translucent; with large text, page lines visibly show through behind the chapter title, percentage and slider (the Readium bar has the same style; less obvious there). | `t23c-tribute-txt-arabic-1061.png` | **Deferred** — pre-existing shared bar styling already noted in T23b; not an Arabic-specific issue. A future readability polish (increase surface opacity) can be evaluated for both bars together. |
| **QA-10** | Chrome label alignment | In the English UI, chrome labels for Arabic content (top-bar book/chapter titles, TOC rows, contents-sheet heading, search field) stay start-aligned to the left because the shell is LTR; only the book text and progress slider mirror. Top-bar titles and TOC entries are readable and the RTL reading direction is unaffected. | `t23c-kalila-large-1018.png`, `t23c-tabaia-fulltext-1042.png`, `t23c-tribute-page7-1048.png`, `t23c-tribute-txt-toc2-1060.png` | **Not a defect** — expected for an English-language shell; in Arabic UI the shell direction flips. Recorded so it is not mistaken for an RTL bug. |

No other Arabic-specific defects were found: no tashkeel clipping at maximum text size, no
justification or line-end clipping, no broken RTL pagination in the own reader, no reverse
search snippets or tashkeel-search failures in Readium, no highlight corruption, and TTS selected
an Arabic voice and switched languages correctly (below).

## Fix verification (after the code changes)

The TTS session below was recorded on the `e0b22a5` build before these edits. The fixes touch
only the Readium bottom bar, the Readium status-bar appearance and the shared contents-sheet
tabs; speech code is unchanged, and no TTS session was active at closing.

| Issue | Change | Verification after rebuild + reinstall |
|---|---|---|
| QA-01 | `ReadiumBottomBar` mirrors the own reader when the book is RTL: the physical left button is Next with an `AutoMirrored` left chevron and "Next" description, the physical right button is Previous with "Previous"; positional tags are kept; the slider is wrapped in `LocalLayoutDirection = Rtl` when the book is RTL. | At 4 % the bar shows left `<` / right `>` and the slider thumb at the right (`t23c-fix-readium-bar-1082.png`); tapping the left button advanced to the next page (`t23c-fix-readium-next-1083.png`), tapping the right button returned to the earlier page (`t23c-fix-readium-prev-1084.png`); the UI dump reports the left button as "Next" and the right as "Previous" (`t23c-fix-readium-ui-1042.xml`). Before: `t23c-tabaia-fulltext-1042.png`. |
| QA-02 | Status-bar icon appearance follows the surface behind it: light icons while the teal top bar is shown, dark icons on the cream reader background when chrome is hidden (also while loading/error); the previous theme default is restored when the reader leaves composition. | Chrome hidden: dark time/5G/battery/shield on cream (`t23c-fix-readium-hidden-chrome-1086.png`, vs before `t23c-readium-hidden-chrome-before-1073.png`); chrome shown: white icons on teal (`t23c-fix-readium-chrome-shown-1087.png`); back in the library: white icons again (`t23c-fix-library-after-1092.png`). |
| QA-03 | Shared contents sheet uses `PrimaryScrollableTabRow` with 8 dp edge padding, so each tab is sized to its label. | Readium sheet shows all three labels at 360 dp (`t23c-fix-contents-tabs-1090.png`) and the Quotes & notes tab opens the existing highlight (`t23c-fix-contents-quotes-tab-1091.png`); the own-reader sheet shows the full label too (`t23c-fix-own-reader-tabs-1093.png`, UI text bounds `[438,764][633,804]` in `t23c-fix-own-reader-tabs-1093.xml`). Before: `t23c-kalila-toc-1008b.png`, `t23c-tabaia-toc-1039.png`, `t23c-tribute-txt-toc-1059.png`, `t23c-tts-switch-toc3b-1068.png`. The existing `ReflowAnnotationsAndSearchTest` still clicks the tab and passes. |

Regression check: full `scripts/verify.ps1` — contracts, assembleDebug, unit tests (307 tests,
0 failures, 0 errors, 1 allowlisted known skip) and lintDebug (0 errors, 107 warnings) all passed;
`t23c-verify-20261227-105323.txt` ends with `VERIFY: PASSED`. No new automated test was added for
the Readium bar or the status-bar icons: the bar is private to the Readium screen and its
behaviour is tied to the Readium navigator, so those two fixes are covered by the device evidence
above. The contents-sheet change is covered by the existing Compose test and the device checks.

## Read aloud on real Arabic text and TTS language switching

### Real Arabic book — Tribute TXT, own reader

- Page: Arabic chapter «ورحل مايكل هارت.. قديس الكتاب الرقمي!» (3 %, page 1 of 72); started
  "Read aloud" from the overflow menu.
- TTS logcat: `currentLocale = ar`, `onIsValidVoiceName(ar-xa-x-arz-local): SUCCESS`,
  `Synthesis request for locale ara- and name ar-xa-x-arz-local`,
  `TTS dispatch: ar-xa-x-arz-seanet-embedded` (two synthesis requests observed). Audio focus
  `USAGE_MEDIA / CONTENT_TYPE_SPEECH` requested by `app.bookera`; foreground service
  `SpeechMediaSessionService` started.
- Media session: `state=PLAYING(3)`, active session for `app.bookera`, metadata
  `pg43007-arabic, ورحل مايكل هارت.. قدّيس الكتاب الرقمي!`; foreground service
  `isForeground=true foregroundId=4301 types=0x00000002` with the media notification.
- UI: mini-player with pause, previous/next sentence, speed 1.00×, sleep timer, stop, an **AR**
  language chip and a 1/140 sentence counter; the current Arabic sentence was highlighted on the
  page.
- Stop: mini-player and media session disappeared; the foreground service no longer appeared in
  `dumpsys activity services`; page was at 3/72 (4 %) after playback, consistent with speech
  progress; reader stayed foreground.
- Evidence: `t23c-tts-arabic-start-1063.png`, `t23c-tts-arabic-logcat-1063.txt`,
  `t23c-tts-arabic-media-session-1063.txt`, `t23c-tts-arabic-services-1063.txt`,
  `t23c-tts-arabic-stopped-1064.png`,
  `t23c-tts-arabic-media-session-after-stop-1064.txt`.

### Language switching — bilingual FB2 fixture, own reader

- Started read-aloud on Chapter 1 (English): mini-player chip **EN**, 1/5 sentences; logcat
  `currentLocale = en-US`, voice `en-us-x-tpf-local`, synthesis request `eng-USA`; media
  session PLAYING with metadata `Bilingual FictionBook Sample, Chapter 1: English Section`.
- Tapped the next-sentence control repeatedly through the English section and footnote, crossing
  into Chapter 2 (Arabic): logcat shows `currentLocale = ar`,
  `onIsValidVoiceName(ar-xa-x-arz-local): SUCCESS`, synthesis request `ara-` and dispatch
  `ar-xa-x-arz-seanet-embedded`; the mini-player chip changed to **AR**, 3/3, with Arabic
  chapter text and the RTL bar restored. No engine/voice error appeared.
- Stop removed the mini-player and media session (`app.bookera` absent from `dumpsys
  media_session` and no `SpeechMediaSessionService` in `dumpsys activity services`).
- Evidence: `t23c-tts-en-start-1069.png`, `t23c-tts-en-media-session-1069.txt`,
  `t23c-tts-switch-ar2-1071.png`, `t23c-tts-language-switch-logcat.txt` (contains the en-US →
  ar sequence), `t23c-tts-switch-media-session-1070.txt`,
  `t23c-tts-switch-stopped-1072.png`,
  `t23c-tts-switch-media-session-after-stop-1072.txt`.
- Limitation: the emulator cannot be listened to, so voice quality and pronunciation are not
  judged here. The automatic evidence proves locale/voice selection and synthesis; the
  `[human]` listening check (T17) still needs the user's Arabic voice.

## Environment notes for this pass

- Only "Wait" was chosen on the unrelated `app.rafiqsham` ANR dialogs. To keep those dialogs from
  interrupting capture, `settings put global hide_error_dialogs 1` was set temporarily; it was
  removed at closing with `settings delete global hide_error_dialogs` (now `null`). See
  `t23c-env-restore.txt`.
- Reader settings were restored to defaults after the stress pass: text size 18 sp, theme Day,
  Start alignment (Arabic alignment had been Justify for the justification check), font Literata,
  line spacing 1.45x; the system `font_scale` has no override (default 1.0). Evidence of the
  restored state: `t23c-fix-reader-day-1095.png`, `t23c-fix-alignment-restored-1094.png`,
  `t23c-env-restore.txt`; the closing library screenshot is `t23c-final-library-1096.png`.
- TTS was stopped after the language-switch check and was not restarted: at closing no
  `app.bookera` media session and no `SpeechMediaSessionService` were present
  (`t23c-env-restore.txt`). The emulator was left with the library in the foreground.
- The downloaded QA books stay in `.dsh/t23c-books/` (untracked) and on the emulator under
  `/sdcard/Download/BookEra-QA/`; they are not committed.
- T23c's `[human]` checks still open: the user's review of this issue list (including the
  deferred items), confirmation of the session with the user's own 2–3 Arabic books on the real
  phone, and the Arabic TTS voice listening check (T17). T23d's product decisions (Arabic app
  name, launcher icon, contact address) are also still with the user.
