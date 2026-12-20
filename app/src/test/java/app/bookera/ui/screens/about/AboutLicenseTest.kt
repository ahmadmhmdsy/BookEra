package app.bookera.ui.screens.about

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.bookera.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AboutLicenseTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `gpl license asset contains the full GPLv3 text`() {
        val text = context.assets.open("gpl-3.0.txt")
            .bufferedReader(Charsets.UTF_8)
            .use { it.readText() }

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
            "PdfiumAndroid" to R.string.about_license_apache2,
            "PDFium" to R.string.about_license_bsd3,
            "Readium Kotlin toolkit" to R.string.about_license_bsd3,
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
}
