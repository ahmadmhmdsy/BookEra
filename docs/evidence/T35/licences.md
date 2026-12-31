# Licences in the release build (2026-12-22)

BookEra is GPLv3 or later. This covers all 211 libraries on the release runtime classpath, the desugaring
library and the 7 bundled fonts. The full library list is in [libraries.tsv](libraries.tsv), taken from
each library's published POM. This is a developer's check, not legal advice.

## Libraries: no conflict found

| Licence | Libraries | With GPLv3 |
|---|---|---|
| Apache 2.0 | 206 | Compatible |
| BSD 3-Clause | 4 (three Readium, DataStore's protobuf) | Compatible |
| MIT | 1 (jsoup) | Compatible |
| GPLv2 with Classpath Exception | 1 (`desugar_jdk_libs`) | The exception allows linking with any licence |

PdfiumAndroid's POM says Apache 2.0 for the wrapper. The PDFium inside it has a BSD-style licence of its own.

## Fonts: one to settle

| File | Font | Licence stated in the file |
|---|---|---|
| `ibm_plex_sans_arabic.ttf` | IBM Plex Sans Arabic 1.101 | SIL OFL |
| `jetbrains_mono.ttf` | JetBrains Mono 2.211 | SIL OFL |
| `literata.ttf` | Literata 3.103 | SIL OFL |
| `noto_naskh_arabic.ttf` | Noto Naskh Arabic 2.021 | SIL OFL |
| `plus_jakarta_sans.ttf` | Plus Jakarta Sans 2.071 | SIL OFL |
| `source_serif_4.ttf` | Source Serif 4 4.004 | SIL OFL, reserved name "Source" |
| `opendyslexic.ttf` | OpenDyslexic 2.001 | **Bitstream original, CC BY 3.0 changes** |

- OpenDyslexic 2 mixes two licences, and its compatibility with GPLv3 is not established here. The current
  OpenDyslexic is under the SIL OFL (https://github.com/antijingoist/opendyslexic, `OFL.txt`).
  Options: replace the file with the current version, or remove the font. **User's choice.**
- The OFL does not allow a modified font to keep a reserved name. Whether these files are unmodified copies was
  not checked. Source Serif 4 (331 glyphs) looks reduced. Before release, compare the files with the originals.

## Gaps to close before release

- About lists libraries but no fonts, and leaves out jsoup. A later task already covers completing the list.
- Only the GPLv3 text is bundled. Apache, BSD, MIT and OFL also ask for their text or notices to be included.
