package app.bookera.engines.readium

import app.bookera.core.contracts.Locator
import app.bookera.core.contracts.TocEntry
import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.publication.Locator as ReadiumLocator
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.util.Url
import org.readium.r2.shared.util.mediatype.MediaType

/**
 * Converts positions between Readium and BookEra. The BookEra href keeps the fragment Readium
 * stores in locations.fragments (`chapter.xhtml#section`), and the ~32-character text context
 * survives both ways.
 */
internal class ReadiumLocatorMapper(
    private val publication: Publication,
    private val fileHash: String
) {

    fun toBookEra(locator: ReadiumLocator): Locator = toBookEraLocator(locator, fileHash)

    fun toReadium(locator: Locator, fallbackHref: Url? = null): ReadiumLocator? {
        val raw = locator.href?.takeIf { it.isNotBlank() }
        val url = raw?.let { Url(it) } ?: fallbackHref ?: return null
        val fragment = url.fragment
        val baseHref = url.removeFragment()
        val mediaType = publication.linkWithHref(baseHref)?.mediaType
            ?: publication.readingOrder.firstOrNull()?.mediaType
            ?: MediaType.XHTML
        val fragments = buildList {
            if (!fragment.isNullOrEmpty()) add(fragment)
        }
        return ReadiumLocator(
            href = baseHref,
            mediaType = mediaType,
            title = null,
            locations = ReadiumLocator.Locations(
                fragments = fragments,
                progression = locator.progression.takeIf { it > 0.0 }?.coerceIn(0.0, 1.0),
                totalProgression = locator.totalProgression.takeIf { it > 0.0 }?.coerceIn(0.0, 1.0)
            ),
            text = ReadiumLocator.Text(
                before = locator.textBefore,
                highlight = locator.highlight,
                after = locator.textAfter
            )
        )
    }

    fun toc(): List<TocEntry> = convertToc(publication.tableOfContents, level = 0)

    private fun convertToc(links: List<Link>, level: Int): List<TocEntry> {
        val result = mutableListOf<TocEntry>()
        for (link in links) {
            val readiumLocator = publication.locatorFromLink(link)
            if (readiumLocator != null) {
                val title = link.title?.trim()?.takeIf { it.isNotEmpty() }
                    ?: readiumLocator.title?.takeIf { it.isNotBlank() }
                    ?: link.href.toString()
                result.add(
                    TocEntry(
                        title = title,
                        locator = toBookEra(readiumLocator),
                        level = level
                    )
                )
            }
            if (link.children.isNotEmpty()) {
                result.addAll(convertToc(link.children, level + 1))
            }
        }
        return result
    }

    companion object {
        /**
         * Maps a Readium locator without needing the publication. The first fragment joins the
         * href (`chapter.xhtml#section`); position and text context are kept as Readium reports
         * them. Useful for selection drafts before the navigator is involved.
         */
        fun toBookEraLocator(locator: ReadiumLocator, fileHash: String): Locator {
            val fragment = locator.locations.fragments.firstOrNull()
            val href = buildString {
                append(locator.href.toString())
                if (!fragment.isNullOrEmpty()) {
                    append('#')
                    append(fragment)
                }
            }
            return Locator(
                fileHash = fileHash,
                href = href,
                page = null,
                charOffset = null,
                progression = (locator.locations.progression ?: 0.0).coerceIn(0.0, 1.0),
                totalProgression = (locator.locations.totalProgression ?: 0.0).coerceIn(0.0, 1.0),
                textBefore = locator.text.before,
                highlight = locator.text.highlight,
                textAfter = locator.text.after
            )
        }
    }
}
