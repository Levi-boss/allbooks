package app.allbooks

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Обкладинки «Моїх книг»: чистий розбір FB2 coverpage/binary
 * і EPUB OPF manifest (без android.*).
 */
class CoversTest {

    @Test
    fun fb2CoverpagePointsToBinary() {
        val fb2 = """
            <FictionBook><description><title-info>
            <coverpage><image l:href="#cover.jpg"/></coverpage>
            </title-info></description>
            <binary id="other.png" content-type="image/png">AAAA</binary>
            <binary id="cover.jpg" content-type="image/jpeg">aGVsbG8=
            </binary></FictionBook>
        """.trimIndent()
        assertEquals("aGVsbG8=\n", MyBooks.fb2CoverBase64(fb2))
    }

    @Test
    fun fb2WithoutCoverpageFallsBackToCoverId() {
        val fb2 = """
            <FictionBook>
            <binary id="img1" content-type="image/png">AAAA</binary>
            <binary id="MyCover" content-type="image/jpeg">Qk9P</binary>
            </FictionBook>
        """.trimIndent()
        assertEquals("Qk9P", MyBooks.fb2CoverBase64(fb2))
    }

    @Test
    fun fb2WithoutAnyCoverIsNull() {
        val fb2 = """
            <FictionBook>
            <binary id="img1" content-type="image/png">AAAA</binary>
            </FictionBook>
        """.trimIndent()
        assertNull(MyBooks.fb2CoverBase64(fb2))
    }

    @Test
    fun epubCoverImagePropertyWins() {
        val opf = """
            <package><metadata>
            <meta name="cover" content="old-cover"/>
            </metadata><manifest>
            <item id="old-cover" href="old.jpg" media-type="image/jpeg"/>
            <item id="ci" href="images/cover.jpg" media-type="image/jpeg"
                  properties="cover-image"/>
            </manifest></package>
        """.trimIndent()
        assertEquals("images/cover.jpg", MyBooks.epubCoverHref(opf))
    }

    @Test
    fun epubMetaCoverIdResolvesToHref() {
        val opf = """
            <package><metadata>
            <meta content="cover-id" name="cover"/>
            </metadata><manifest>
            <item href="pic.png" id="cover-id" media-type="image/png"/>
            </manifest></package>
        """.trimIndent()
        assertEquals("pic.png", MyBooks.epubCoverHref(opf))
    }

    @Test
    fun epubWithoutCoverIsNull() {
        val opf = """
            <package><manifest>
            <item id="ch1" href="ch1.xhtml" media-type="application/xhtml+xml"/>
            </manifest></package>
        """.trimIndent()
        assertNull(MyBooks.epubCoverHref(opf))
    }

    @Test
    fun epubPathResolvesRelativeToOpf() {
        assertEquals(
            "oebps/images/cover.jpg",
            MyBooks.resolveEpubPath("OEBPS/content.opf", "images/cover.jpg")
        )
        assertEquals(
            "images/cover.jpg",
            MyBooks.resolveEpubPath("OEBPS/content.opf", "../images/cover.jpg")
        )
        assertEquals(
            "cover.jpg",
            MyBooks.resolveEpubPath("content.opf", "cover.jpg")
        )
        assertEquals(
            "oebps/my cover.jpg",
            MyBooks.resolveEpubPath("OEBPS/content.opf", "my%20cover.jpg")
        )
    }
}
