# Draft question to F-Droid

For the user to review and post (https://forum.f-droid.org). Not posted.

**Title:** Is a Maven Central AAR with a prebuilt libpdfium.so acceptable?

> Hello,
>
> I am preparing an offline, GPLv3 ebook reader for Android and would like to submit it to F-Droid. Before I
> build its PDF support, I want to check one dependency.
>
> The app uses `io.legere:pdfiumandroid:2.0.3` from Maven Central (Apache 2.0,
> https://github.com/johngray1965/PdfiumAndroidKt). The AAR contains `libpdfium.so`. The maintainer does not
> compile it, but takes it from https://github.com/bblanchon/pdfium-binaries
> (see https://github.com/johngray1965/PdfiumAndroidKt/issues/39). PDFium itself is free software.
>
> 1. Does the Maven repository rule in the inclusion policy cover this, or must `libpdfium.so` be built from source?
> 2. If it must be built from source, is the MJ PDF recipe (`com.gitlab.mudlej.MjPdfReader`), which builds
>    PDFium from source, the example to follow?
>
> Thank you.

## What is known

- The [inclusion policy](https://f-droid.org/docs/Inclusion_Policy/) accepts freely licensed prebuilt libraries from
  trusted Maven repositories, Maven Central included, "with specific conditions". It does not mention `.so` files in an AAR.
- [MJ PDF's recipe](https://gitlab.com/fdroid/fdroiddata/-/raw/master/metadata/com.gitlab.mudlej.MjPdfReader.yml)
  builds PDFium from source, so that route is proven on F-Droid.
- The maintainer says PDFium now needs Android 8 (API 26) or later. That is BookEra's minimum.

## If the answer is no

| Option | For | Against |
|---|---|---|
| Build PDFium from source for F-Droid | Keeps the same library and code; MJ PDF shows it works | Slow, heavy build recipe to maintain |
| MuPDF | One engine for several formats | AGPL; needs a licence check and a new engine |
| Release on F-Droid later | GitHub release is not affected | F-Droid users wait |

Recommendation: build PDFium from source. The user decides.
