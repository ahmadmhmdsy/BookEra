package app.bookera.engines.readium

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.bookera.core.contracts.Locator
import app.bookera.data.debug.SampleDocumentGenerator
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ReadiumPublicationLoaderTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @Test
    fun `opens sample EPUB, maps its TOC, and round trips locators with fragments and text context`() = runTest {
        val file = File(tempFolder.newFolder(), "sample.epub").apply {
            writeBytes(SampleDocumentGenerator.generateEpubBytes())
        }
        val book = ReadiumPublicationLoader(context)
            .open(file.toURI().toString(), "hash-sample", "Fallback", "Author", emptyList(), generation = 1)
            .getOrThrow()
        try {
            assertEquals("BookEra EPUB 3 Sample", book.title)
            assertEquals("BookEra Fixtures", book.author)
            assertEquals("en", book.languageTag)
            assertTrue(book.fonts.isNotEmpty())

            val mapper = ReadiumLocatorMapper(book.publication, "hash-sample")
            val toc = mapper.toc()
            assertEquals(3, toc.size)
            assertEquals(0, toc[0].level)
            assertEquals("Chapter 1: Foundations", toc[0].title)
            assertEquals("OEBPS/chapter1.xhtml", toc[0].locator.href)
            assertEquals("Chapter 2: Arabic Typography", toc[1].title)

            val locator = Locator(
                fileHash = "hash-sample",
                href = "OEBPS/chapter2.xhtml#section-1",
                progression = 0.25,
                totalProgression = 0.5,
                textBefore = "before context",
                highlight = "the selected words",
                textAfter = "after context"
            )
            val readium = mapper.toReadium(locator)
            assertNotNull(readium)
            assertEquals("OEBPS/chapter2.xhtml", readium!!.href.toString())
            assertEquals(listOf("section-1"), readium.locations.fragments)
            assertEquals(0.25, readium.locations.progression ?: -1.0, 0.0001)
            assertEquals(0.5, readium.locations.totalProgression ?: -1.0, 0.0001)
            assertEquals("before context", readium.text.before)
            assertEquals("the selected words", readium.text.highlight)
            assertEquals("after context", readium.text.after)

            val back = mapper.toBookEra(readium)
            assertEquals("hash-sample", back.fileHash)
            assertEquals("OEBPS/chapter2.xhtml#section-1", back.href)
            assertEquals(0.25, back.progression ?: -1.0, 0.0001)
            assertEquals(0.5, back.totalProgression ?: -1.0, 0.0001)
            assertEquals("before context", back.textBefore)
            assertEquals("the selected words", back.highlight)
            assertEquals("after context", back.textAfter)
        } finally {
            book.close()
        }
    }

    @Test
    fun `opens Arabic EPUB with RTL metadata and nested chapter resolution`() = runTest {
        val file = File(tempFolder.newFolder(), "arabic.epub").apply {
            writeBytes(SampleDocumentGenerator.generateArabicEpubBytes())
        }
        val book = ReadiumPublicationLoader(context)
            .open(file.toURI().toString(), "hash-ar", "Fallback", null, emptyList(), generation = 1)
            .getOrThrow()
        try {
            assertEquals("عينة EPUB عربية", book.title)
            assertEquals("ar", book.languageTag)
            assertTrue(book.isFixedLayout.not())
            val toc = ReadiumLocatorMapper(book.publication, "hash-ar").toc()
            assertEquals(3, toc.size)
            assertEquals("الفصل الأول: في آداب القراءة", toc[0].title)
            assertEquals("OEBPS/chapter1.xhtml", toc[0].locator.href)
            assertEquals(0, toc[0].level)
            assertEquals(0, toc[1].level)
            assertEquals("الفصل الثاني: الجداول والملاحظات", toc[1].title)
            assertEquals(1, toc[2].level)
            assertEquals("ملاحظات ختامية", toc[2].title)
            assertEquals("OEBPS/chapter2.xhtml#notes", toc[2].locator.href)
        } finally {
            book.close()
        }
    }
}
