package app.allbooks

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

/**
 * Регресія 0.4.7: старі TXT, збережені як ".plain" (до виправлення
 * text/plain → txt), мусять не лише вважатися підтримуваними, а й
 * реально розбиратися читалкою та потрапляти в «Мої книги».
 *
 * Раніше `supports(".plain")` був true, а `load()` не мав гілки для
 * цього розширення — книга не відкривалася, і тест перевіряв лише
 * прапорець. Тут перевіряється весь ланцюг «розширення → парсер → текст».
 */
class LegacyPlainFilesTest {

    @Test
    fun plainFilesAreParsedAsTxt() {
        val parse = Reader.parserFor("Книга - Автор.plain")
        assertNotNull("legacy .plain must have a parser", parse)

        val book = parse!!.invoke(
            ByteArrayInputStream("Перший абзац.\n\nДругий абзац.".toByteArray(Charsets.UTF_8))
        )
        assertEquals(2, book.blocks.size)
        assertEquals("Перший абзац.", (book.blocks[0] as Block.Para).text)
        assertEquals("Другий абзац.", (book.blocks[1] as Block.Para).text)
    }

    @Test
    fun plainIsSupportedAndListedInMyBooks() {
        assertTrue(Reader.supports("Book - Author.plain"))
        assertTrue(Reader.supports("BOOK - AUTHOR.PLAIN"))
        // Без цього файл не з'являється в «Моїх книгах».
        assertTrue(MyBooks.isBookFile("Book - Author.plain"))
        assertTrue(MyBooks.isBookFile("BOOK.PLAIN"))
    }

    @Test
    fun everySupportedExtensionHasAParser() {
        val formats = listOf(
            "a.fb2", "a.fb2.zip", "a.epub", "a.txt", "a.plain",
            "A.FB2", "A.EPUB", "A.TXT", "A.PLAIN"
        )
        for (name in formats) {
            assertTrue("$name must be supported", Reader.supports(name))
            assertNotNull("$name must have a parser", Reader.parserFor(name))
        }
    }

    @Test
    fun unsupportedFormatsHaveNoParser() {
        val formats = listOf("a.pdf", "a.mobi", "a.djvu", "a.rtf", "a.zip", "noext")
        for (name in formats) {
            assertNull("$name must not have a built-in parser", Reader.parserFor(name))
            assertTrue("$name must not be supported", !Reader.supports(name))
        }
    }
}
