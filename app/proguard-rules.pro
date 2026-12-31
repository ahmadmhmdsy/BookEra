# BookEra R8 keep rules. Library AARs carry their own consumer rules (Pdfium keeps its JNI
# surface, Media3 and AndroidX keep their reflection entry points). The rules below make the app's
# own native and JavaScript bridges explicit.

# JNI looks up native methods by name. The default Android rules cover this, but keep it next to
# the app's native libraries so it cannot silently disappear when the default file changes.
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}

# PdfiumAndroid's Java API is called from its native layer and from app code. Its AAR ships these
# rules; they are repeated here to document the native-library boundary and survive a dependency
# change.
-keep class io.legere.pdfiumandroid.** { *; }

# Readium's EPUB navigator calls these @JavascriptInterface methods from its WebView. R8 must keep
# the annotations and the methods even though only JavaScript calls them.
-keepattributes JavascriptInterface
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# Keep file and line information so the in-app crash report stays usable after shrinking. The R8
# mapping file in app/build/outputs/mapping/release/ retraces obfuscated class and method names.
-keepattributes SourceFile,LineNumberTable
