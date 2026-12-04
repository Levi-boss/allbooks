package app.allbooks.opds

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParserException
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream

/** Real Android Xml/Html implementations, without changing the production parser for tests. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28])
class OpdsParserTest {
    private val base = "https://catalog.example/opds/books/index.xml"

    private fun parse(xml: String, baseUrl: String = base): Feed =
        ByteArrayInputStream(xml.trimIndent().toByteArray(Charsets.UTF_8)).use {
            OpdsParser.parse(it, baseUrl)
        }

    @Test
    fun navigationFeedKeepsFeedAndEntryLinksSeparate() {
        val feed = parse(
            """
            <feed xmlns="http://www.w3.org/2005/Atom">
              <title>  Каталог &amp; книги  </title>
              <icon> ../images/logo.png </icon>
              <link rel="next" href="page2.xml" type="application/atom+xml"/>
              <link rel="search" href="/search?q={searchTerms}" type="application/atom+xml"/>
              <entry>
                <id>authors</id><title>Автори</title>
                <link href="../authors" type="application/atom+xml;profile=opds-catalog" title="За автором"/>
                <link rel="next" href="entry-next"/>
                <icon>not-the-feed-icon.png</icon>
              </entry>
            </feed>
            """
        )

        assertEquals("Каталог & книги", feed.title)
        assertEquals("https://catalog.example/opds/images/logo.png", feed.icon)
        assertEquals("https://catalog.example/opds/books/page2.xml", feed.nextUrl)
        assertEquals("https://catalog.example/search?q={searchTerms}", feed.searchUrl)
        val entry = feed.entries.single()
        assertEquals("authors", entry.id)
        assertEquals("Автори", entry.title)
        assertFalse(entry.isBook)
        assertEquals(
            Link("https://catalog.example/opds/authors", "", "application/atom+xml;profile=opds-catalog", "За автором"),
            entry.navigation
        )
        assertEquals(2, entry.links.size)
    }

    @Test
    fun acquisitionFeedParsesNamespacedMetadataAuthorsAndBookLinks() {
        val feed = parse(
            """
            <feed xmlns="http://www.w3.org/2005/Atom"
                  xmlns:dc="http://purl.org/dc/terms/" xmlns:opds="http://opds-spec.org/2010/catalog">
              <title>Новинки</title>
              <entry>
                <id> tag:example.org,2026:42 </id><title> Лісова пісня </title>
                <author><name> Леся Українка </name><uri>../authors/42</uri></author>
                <author><name>Другий автор</name></author>
                <author><uri>/anonymous</uri></author>
                <category term=" Drama "/><category term="Українська література"/>
                <category term=" "/><category label="No term"/>
                <dc:language> uk </dc:language><updated> 2026-12-04T10:00:00Z </updated>
                <link rel="http://opds-spec.org/acquisition/open-access"
                      href="../../download/42.epub" type="application/epub+zip" title="EPUB">
                  <opds:indirectAcquisition type="application/zip"/>
                </link>
                <link rel="http://opds-spec.org/image/thumbnail" href="//images.example/42.jpg" type="image/jpeg"/>
              </entry>
            </feed>
            """
        )

        val entry = feed.entries.single()
        assertEquals("Новинки", feed.title)
        assertEquals("tag:example.org,2026:42", entry.id)
        assertEquals("Лісова пісня", entry.title)
        assertEquals(
            listOf(Author("Леся Українка", "https://catalog.example/opds/authors/42"), Author("Другий автор", "")),
            entry.authors
        )
        assertEquals(listOf("Drama", "Українська література"), entry.categories)
        assertEquals("uk", entry.language)
        assertEquals("2026-12-04T10:00:00Z", entry.updated)
        assertEquals("2026", entry.year)
        assertEquals(
            Link("https://catalog.example/download/42.epub", "http://opds-spec.org/acquisition/open-access",
                "application/epub+zip", "EPUB"),
            entry.links.first()
        )
        assertTrue(entry.isBook)
        assertEquals("https://images.example/42.jpg", entry.thumbnail?.href)
        assertNull(entry.navigation)
        assertNull(feed.nextUrl)
    }

    @Test
    fun htmlSummaryIsDecodedAndFirstNonBlankDescriptionWins() {
        val feed = parse(
            """
            <feed><entry><summary>  </summary>
              <content type="html">&lt;p&gt;First &amp;amp; &lt;b&gt;bold&lt;/b&gt;&lt;/p&gt;</content>
              <summary>Later summary</summary><content>Later content</content>
            </entry><entry>
              <summary type="html"><![CDATA[<p>Summary &amp; text</p>]]></summary>
              <content>Ignored content</content>
            </entry></feed>
            """
        )

        assertEquals(listOf("First & bold", "Summary & text"), feed.entries.map { it.summary })
    }

    @Test
    fun nestedTextAndCdataAreCollectedWithoutLosingFollowingFields() {
        val entry = parse(
            """
            <feed><entry>
              <title> Before <span>nested</span> after <![CDATA[& raw]]></title>
              <summary type="xhtml"><div xmlns="http://www.w3.org/1999/xhtml">One <b>two</b> three</div></summary>
              <id>after-description</id>
            </entry></feed>
            """
        ).entries.single()

        assertEquals("Before nested after & raw", entry.title)
        assertEquals("One two three", entry.summary)
        assertEquals("after-description", entry.id)
    }

    @Test
    fun urlResolutionUsesDocumentUrlForRelativeRootAbsoluteQueryAndFragmentLinks() {
        val hrefs = listOf("../book.epub", "/cover.jpg", "https://cdn.example/book.pdf", "//cdn.example/a",
            "?page=2", "#details")
        val expected = listOf("https://catalog.example/opds/book.epub", "https://catalog.example/cover.jpg",
            "https://cdn.example/book.pdf", "https://cdn.example/a",
            "https://catalog.example/opds/books/?page=2", "$base#details")
        val entry = parse("<feed><entry>${hrefs.joinToString("") { """<link href="$it"/>""" }}</entry></feed>")
            .entries.single()

        assertEquals(expected, entry.links.map { it.href })
    }

    @Test
    fun invalidBaseOrUnsupportedUrlSchemePreservesOriginalHref() {
        val entry = parse(
            """<feed><entry><link href="../book"/><link href="magnet:book"/></entry></feed>""",
            "not a valid base"
        ).entries.single()
        assertEquals(listOf("../book", "magnet:book"), entry.links.map { it.href })
        assertEquals("magnet:book", parse("""<feed><entry><link href="magnet:book"/></entry></feed>""")
            .entries.single().links.single().href)
    }

    @Test
    fun missingOptionalMetadataAndLinkAttributesHaveEmptyDefaults() {
        assertEquals(Feed("", emptyList(), null, null, null), parse("<feed/>"))
        val feed = parse("<feed><icon> </icon><entry><author/><link/></entry><entry/></feed>")
        assertEquals(
            listOf(
                Entry("", "", emptyList(), "", listOf(Link("", "", "", ""))),
                Entry("", "", emptyList(), "", emptyList())
            ),
            feed.entries
        )
        assertNull(feed.icon)
        assertNull(feed.nextUrl)
        assertNull(feed.searchUrl)
    }

    @Test
    fun feedSelectsFirstNonEmptyTitleIconAndFirstMatchingPaginationAndAtomSearch() {
        val feed = parse(
            """
            <feed>
              <title> </title><title>First</title><title>Second</title>
              <icon> </icon><icon>/first.png</icon><icon>/second.png</icon>
              <link rel="next" href="/next-1"/><link rel="next" href="/next-2"/>
              <link rel="search" type="application/opensearchdescription+xml" href="/opensearch"/>
              <link rel="search" type="application/atom+xml" href="/search-1"/>
              <link rel="search" type="application/atom+xml" href="/search-2"/>
            </feed>
            """
        )
        assertEquals("First", feed.title)
        assertEquals("https://catalog.example/first.png", feed.icon)
        assertEquals("https://catalog.example/next-1", feed.nextUrl)
        assertEquals("https://catalog.example/search-1", feed.searchUrl)
        assertNull(parse("""<feed><link rel="search" type="text/html" href="/search"/></feed>""").searchUrl)
    }

    @Test
    fun skippedLinkAndCategorySubtreesDoNotLeakIntoEntryMetadata() {
        val entry = parse(
            """
            <feed><entry><title>Book</title>
              <link href="/book"><title>Not the entry title</title><link href="/not-a-link"/></link>
              <category term="Fiction"><title>Also not the entry title</title></category>
              <author><name>Writer</name><email>ignored@example.org</email><uri>/writer</uri></author>
              <updated>2025</updated>
            </entry></feed>
            """
        ).entries.single()

        assertEquals("Book", entry.title)
        assertEquals(listOf(Link("https://catalog.example/book", "", "", "")), entry.links)
        assertEquals(listOf("Fiction"), entry.categories)
        assertEquals(listOf(Author("Writer", "https://catalog.example/writer")), entry.authors)
        assertEquals("2025", entry.updated)
    }

    @Test
    fun xmlDeclarationControlsInputEncoding() {
        val xml = """<?xml version="1.0" encoding="UTF-16"?><feed><title>Книги</title><entry><title>Їжак</title></entry></feed>"""
        val feed = ByteArrayInputStream(xml.toByteArray(Charsets.UTF_16)).use { OpdsParser.parse(it, base) }
        assertEquals("Книги", feed.title)
        assertEquals("Їжак", feed.entries.single().title)
    }

    @Test
    fun malformedXmlPropagatesParserFailureInsteadOfReturningPartialFeed() {
        listOf(
            "<feed><entry><title>Broken</entry></feed>",
            "<feed><title>&undefined;</title></feed>"
        ).forEach { xml ->
            assertThrows(xml, XmlPullParserException::class.java) { parse(xml) }
        }
    }

    @Test
    fun endOfDocumentInsideTextReturnsMetadataCollectedSoFar() {
        // readText/readEntry deliberately accept END_DOCUMENT rather than requiring closing tags.
        val feed = parse("<feed><title>Catalog</title><entry><id>42</id><title>Truncated")
        assertEquals("Catalog", feed.title)
        assertEquals(Entry("42", "Truncated", emptyList(), "", emptyList()), feed.entries.single())
    }

    @Test
    fun inputFailureIsNotSilentlyConvertedToEmptyFeed() {
        val input = object : InputStream() {
            override fun read(): Int = throw IOException("broken input")
        }
        val error = assertThrows(XmlPullParserException::class.java) { OpdsParser.parse(input, base) }
        assertTrue(error.message.orEmpty().contains("broken input"))
    }
}
