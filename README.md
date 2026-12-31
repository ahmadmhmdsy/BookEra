<div align="center">

<img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher.png" width="96" alt="BookEra app icon">

# BookEra: free offline ebook reader for Android

**Read EPUB, PDF, FB2, DOCX, TXT and CBZ in Arabic and English.<br>
Open source, no ads, no accounts, no internet permission.**

[![Android checks](https://github.com/ahmadmhmdsy/BookEra/actions/workflows/android.yml/badge.svg)](https://github.com/ahmadmhmdsy/BookEra/actions/workflows/android.yml)
[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](LICENSE)
![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)

**English** · [العربية](README.ar.md)

</div>

BookEra (عصر الكتاب in Arabic) is an ebook and document reader for Android, built for people who
read in Arabic, English, or both. Your books stay on your device, and the app cannot go online.

<p align="center">
  <img src="docs/images/library.png" width="190" alt="BookEra library on Android with Arabic and English book covers">
  <img src="docs/images/arabic-highlights.png" width="190" alt="Arabic book page with yellow and green highlights">
  <img src="docs/images/night-mode.png" width="190" alt="English book in night mode">
  <img src="docs/images/reading-settings.png" width="190" alt="Reader settings with five reading modes and fonts">
</p>

## Download

APK files are published on the [Releases page](https://github.com/ahmadmhmdsy/BookEra/releases).
The first one, 1.0.0-rc1, is a test version and is marked **Pre-release**; the page is empty until it
is out. To be told about new versions, choose **Watch → Custom → Releases** at the top of this page.
You can also [build the app yourself](#build-from-source).

## Features

- **Library:** finds the books on your device, with covers, collections, sorting, search and
  duplicate detection. You choose between full storage access and only the folders you pick.
- **Comfortable reading:** day, night, sepia, twilight and console modes; adjustable font, size and
  weight; your own fonts; pages or continuous scroll.
- **Highlights and notes:** five colours, notes and bookmarks, in PDFs too.
- **Search inside a book:** in Arabic it ignores tashkeel and treats forms such as أ, إ and ا as
  the same letter.
- **Read aloud:** offline text to speech with the voices on your device, switching between Arabic
  and English, with a sleep timer.
- **Real Arabic support:** a fully mirrored interface, right-to-left page turning and fonts made
  for Arabic text.
- **Backup:** your progress, highlights, notes, collections and settings in one ZIP file.

## Supported formats

| Format | Status |
|---|---|
| TXT, FB2, DOCX | Supported |
| EPUB | Supported, including complex and fixed layouts |
| PDF | Pages, table of contents, passwords, text selection, highlights and search |
| CBZ comics | Supported |
| MOBI, AZW3, DjVu, DOC, RTF, ODT, CHM, CBR | Planned after version 1.0 |

## Privacy

BookEra collects nothing. It has no ads, accounts, analytics or update check, and it does not ask
Android for internet permission, so it cannot send anything anywhere. Read-aloud uses only voices
installed on your device.

Your books stay in their own folders. BookEra never keeps a hidden library of copies and never
uploads them. When you open a book from another app, BookEra may keep a temporary private copy
while the book is open.

Contact: [GitHub Issues](https://github.com/ahmadmhmdsy/BookEra/issues).

## Questions

**Is BookEra free?** Yes. It is free software under the GPLv3, with no ads and nothing to buy.

**Does it work without internet?** Yes, always.

**Which Android versions does it support?** Android 8.0 and later.

**Is it related to ReadEra?** No. BookEra is inspired by ReadEra and is an open-source alternative
to it, with its own code, name and design.

**Will it be on F-Droid?** That is the plan, after version 1.0 on GitHub.

## Build from source

You need Android Studio, which includes the Android SDK and Java.

```
git clone https://github.com/ahmadmhmdsy/BookEra.git
cd BookEra
./gradlew assembleDebug
```

On Windows use `.\gradlew.bat`. The APK is written to `app/build/outputs/apk/debug/`. The app is
written in Kotlin with Jetpack Compose and Material 3.

## Contributing

Bug reports, ideas and translations are welcome: [open an issue](https://github.com/ahmadmhmdsy/BookEra/issues/new/choose).
To work on the code, start with [CONTRIBUTING.md](CONTRIBUTING.md).

## License

BookEra is free software under the [GNU General Public License v3.0](LICENSE).
