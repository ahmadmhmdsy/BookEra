package app.bookera.ui.screens.about

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.bookera.R
import app.bookera.engines.readium.ReadiumFonts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.readium.r2.shared.util.mediatype.MediaType
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AboutLicenseTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun assetText(path: String): String = context.assets.open(path)
        .bufferedReader(Charsets.UTF_8)
        .use { it.readText() }

    @Test
    fun `gpl license asset contains the full GPLv3 text`() {
        val text = assetText("gpl-3.0.txt")

        assertTrue(text.contains("GNU GENERAL PUBLIC LICENSE"))
        assertTrue(text.contains("Version 3, 29 June 2007"))
        assertTrue(text.contains("TERMS AND CONDITIONS"))
        assertTrue("expected the full license text, got ${text.length} chars", text.length > 30_000)
    }

    @Test
    fun `aboutLibraries covers every shipped dependency group and its license`() {
        val requiredLicenses = mapOf(
            "Kotlin Standard Library" to R.string.about_license_apache2,
            "Kotlinx Coroutines" to R.string.about_license_apache2,
            "Kotlinx Serialization" to R.string.about_license_apache2,
            "Jetpack Compose & Material 3" to R.string.about_license_apache2,
            "AndroidX Core KTX" to R.string.about_license_apache2,
            "AndroidX Activity & AppCompat" to R.string.about_license_apache2,
            "AndroidX Lifecycle & Navigation" to R.string.about_license_apache2,
            "AndroidX Room" to R.string.about_license_apache2,
            "AndroidX DataStore" to R.string.about_license_apache2,
            "AndroidX Paging 3" to R.string.about_license_apache2,
            "Coil Compose" to R.string.about_license_apache2,
            "AndroidX Media3" to R.string.about_license_apache2,
            "PdfiumAndroid" to R.string.about_license_apache2,
            "PDFium" to R.string.about_license_bsd3,
            "Readium Kotlin toolkit" to R.string.about_license_bsd3,
            "jsoup" to R.string.about_license_mit,
            "DataStore external protobuf" to R.string.about_license_bsd3,
            "Desugar JDK Libraries" to R.string.about_license_gpl2_classpath
        )

        val entriesByName = aboutLibraries.associateBy { it.name }
        assertEquals(
            "duplicate library names in the About list",
            aboutLibraries.size,
            entriesByName.size
        )
        requiredLicenses.forEach { (name, expectedLicense) ->
            val entry = entriesByName[name]
            assertTrue("About library list is missing '$name'", entry != null)
            assertEquals("wrong license for '$name'", expectedLicense, entry!!.licenseRes)
            assertTrue("'$name' needs a coordinate", entry.coordinate.isNotBlank())
        }
    }

    @Test
    fun `aboutFonts covers every bundled font with its version, copyright and license`() {
        val required = mapOf(
            "IBM Plex Sans Arabic" to ("1.101" to "Copyright 2019 IBM Corp."),
            "JetBrains Mono" to ("2.211" to "JetBrains Mono Project Authors"),
            "Literata" to ("3.103" to "Literata Project Authors"),
            "Noto Naskh Arabic" to ("2.021" to "Noto Project Authors"),
            "OpenDyslexic" to ("0.990 (upstream SIL OFL build)" to "Abbie Gonzalez"),
            "Plus Jakarta Sans" to ("2.071" to "Plus Jakarta Sans Project Authors"),
            "Source Serif 4" to ("4.004" to "Adobe Systems Incorporated")
        )

        assertEquals("duplicate font names", aboutFonts.size, aboutFonts.map { it.name }.toSet().size)
        assertEquals(required.size, aboutFonts.size)
        required.forEach { (name, expected) ->
            val font = aboutFonts.singleOrNull { it.name == name }
            assertTrue("About font list is missing '$name'", font != null)
            assertEquals("wrong version for '$name'", expected.first, font!!.version)
            assertTrue(
                "'$name' should carry its copyright notice",
                font.copyright.contains(expected.second)
            )
            assertEquals(R.string.about_license_ofl1_1, font.licenseRes)
        }
    }

    @Test
    fun `every linked third-party license text is bundled and readable`() {
        val requiredTexts = mapOf(
            "licenses/apache-2.0.txt" to listOf("Apache License", "Version 2.0, January 2004"),
            "licenses/bsd-3-clause.txt" to listOf(
                "Redistribution and use in source and binary forms",
                "Neither the name of the copyright holder"
            ),
            "licenses/mit.txt" to listOf("MIT License", "Permission is hereby granted"),
            "licenses/ofl-1.1.txt" to listOf(
                "SIL OPEN FONT LICENSE",
                "Version 1.1 - 26 February 2007",
                "IBM Plex Sans Arabic",
                "JetBrains Mono",
                "Literata",
                "Noto Naskh Arabic",
                "OpenDyslexic",
                "Plus Jakarta Sans",
                "Source Serif 4"
            ),
            "licenses/gpl-2.0-classpath.txt" to listOf(
                "GNU GENERAL PUBLIC LICENSE",
                "Version 2, June 1991",
                "Classpath Exception"
            )
        )

        requiredTexts.forEach { (path, expectedSnippets) ->
            val text = assetText(path)
            expectedSnippets.forEach { snippet ->
                assertTrue("'$path' should contain '$snippet'", text.contains(snippet))
            }
        }
    }

    @Test
    fun `the full third-party library list is bundled with one row per runtime coordinate`() {
        val rows = assetText("third-party-libraries.txt").lineSequence()
            .map { it.trim() }
            .filter { it.contains(" — ") && !it.startsWith("BookEra") }
            .toList()

        assertEquals("expected the full runtime classpath list", 212, rows.size)
        assertEquals(
            "coordinates in the full library list should be unique",
            rows.size,
            rows.map { it.substringBefore(" — ") }.toSet().size
        )
        val required = listOf(
            "androidx.media3:media3-exoplayer:1.11.0 — ",
            "androidx.datastore:datastore-preferences-external-protobuf:1.1.7 — ",
            "org.jsoup:jsoup:1.23.2 — ",
            "org.readium.kotlin-toolkit:readium-shared:3.4.0 — ",
            "com.android.tools:desugar_jdk_libs:2.1.5 — "
        )
        required.forEach { prefix ->
            assertTrue("full library list is missing '$prefix'", rows.any { it.startsWith(prefix) })
        }
    }

    @Test
    fun `bundled fonts including OpenDyslexic OTF can be read by the Readium font bridge`() {
        val entries = ReadiumFonts.entries(context, emptyList())
        assertEquals(7, entries.size)
        entries.forEach { entry ->
            assertTrue(
                "${entry.relativePath} should expose its font bytes",
                entry.readBytes()?.isNotEmpty() == true
            )
        }
        val dyslexic = entries.single { it.relativePath.endsWith("opendyslexic.otf") }
        assertEquals("bookera-fonts/opendyslexic.otf", dyslexic.relativePath)
        assertEquals(MediaType.OTF, dyslexic.mediaType)
    }

    @Test
    @Config(sdk = [36], qualifiers = "ar")
    fun `Arabic resources use the Arabic app name and localized privacy contact`() {
        assertEquals("عصر الكتاب", context.getString(R.string.app_name))
        assertEquals("حول عصر الكتاب", context.getString(R.string.about_title))
        val contact = context.getString(
            R.string.about_privacy_contact,
            context.getString(R.string.about_privacy_contact_url)
        )
        assertEquals("للتواصل: https://github.com/ahmadmhmdsy/BookEra/issues", contact)
        assertTrue(
            context.getString(R.string.about_pledge_body).contains("لا يجمع تطبيق عصر الكتاب أي بيانات")
        )
    }
}
