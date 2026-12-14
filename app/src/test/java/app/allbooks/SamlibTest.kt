package app.allbooks

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Парсер SamLib на фрагментах реальної розмітки (етап 0, docs/samlib). */
class SamlibTest {

    @Test
    fun genreDlList() {
        val html = """
            <DL><DT><li><a href=/b/glawa2><font color=#555555>Белоус Олег</font></a>:
            <a href=/b/glawa2/neobizhajtefizikow.shtml><b>Не будите Зверя!</b></a>&nbsp;
            <small><b>373k</b> &nbsp; Оценка:<b>10.00*6</b> &nbsp; Повесть
            <A HREF=/comment/b/glawa2/neobizhajtefizikow>Комментарии</A> </small><br>
            <DD><font color=#555555><i>Конец XXI века.</i></font></DL>
        """.trimIndent()
        val works = Samlib.parseDlWorks(html, Samlib.genreUrl(1))
        assertEquals(1, works.size)
        assertEquals("Не будите Зверя!", works[0].title)
        assertEquals("Белоус Олег", works[0].author)
        assertEquals(
            "https://samlib.ru/b/glawa2/neobizhajtefizikow.shtml",
            works[0].workUrl
        )
        assertEquals("https://samlib.ru/b/glawa2/", works[0].authorUrl)
        assertTrue(works[0].info.contains("373k"))
        assertEquals("Конец XXI века.", works[0].annotation)
    }

    @Test
    fun authorDlListUsesFallbackAuthor() {
        val html = """
            <DL><DT><li><A HREF=xun12zip.shtml><b>Часть 1. Пересекая границы</b></A>
            &nbsp; <b>805k</b> &nbsp; <small>Оценка:<b>5.79*516</b> &nbsp; Фэнтези
            <A HREF="/comment/p/pankeewa_o_p/xun12zip">Комментарии: 227</A> </small><br>
            <DD><font color="#555555">Исправленный вариант.</font></DL>
        """.trimIndent()
        val works = Samlib.parseDlWorks(
            html, "https://samlib.ru/p/pankeewa_o_p/",
            fallbackAuthor = "Панкеева Оксана Петровна",
            fallbackAuthorUrl = "https://samlib.ru/p/pankeewa_o_p/"
        )
        assertEquals(1, works.size)
        assertEquals("Панкеева Оксана Петровна", works[0].author)
        assertEquals(
            "https://samlib.ru/p/pankeewa_o_p/xun12zip.shtml",
            works[0].workUrl
        )
    }

    @Test
    fun tableListTopAndNew() {
        val html = """
            <td>1</td><td><a href="/k/kulakow_a_i/wladelec.shtml">Владелец заводов</a>
            &nbsp; <small><b>536k</b> &nbsp; Фантастика</small></td>
            <td><a href="/k/kulakow_a_i/indexvote.shtml">Кулаков А.И.</a></td>
            <td>7.3</td><td>550</td></tr>
        """.trimIndent()
        val works = Samlib.parseTableWorks(html, Samlib.TOP_URL)
        assertEquals(1, works.size)
        assertEquals("Владелец заводов", works[0].title)
        assertEquals("Кулаков А.И.", works[0].author)
        assertEquals("https://samlib.ru/k/kulakow_a_i/", works[0].authorUrl)
        assertTrue(works[0].info.contains("7.3"))
        assertTrue(works[0].info.contains("550"))
    }

    @Test
    fun tableListNewHasTime() {
        val html = "<tr><td width=400> <a href=\"/i/ilxja_gruzdow/ilxja-34.shtml\">" +
            "\"Проделки софизма\"</a> &nbsp; <small><b>0k</b> &nbsp; Поэзия</small></td>" +
            "<td width=150><a href=\"/i/ilxja_gruzdow/indexdate.shtml\">Груздов И.</a></td></td>" +
            "<td width=50>17:43</td></tr>"
        val works = Samlib.parseTableWorks(html, Samlib.NEW_URL)
        assertEquals(1, works.size)
        assertTrue(works[0].info.contains("17:43"))
    }

    @Test
    fun workTextBetweenMarkers() {
        val para = "Бывает с людьми всякое. ".repeat(10)
        val html = """
            <html><body>меню
            <!--Section Begins-->
            <div align=justify>
            <br>&emsp; ЧАСТЬ 1
            <br>&emsp; $para
            <br>&emsp; Второй абзац с <i>курсивом</i>.
            <!--Section Ends-->
            <div>комментарии</div></body></html>
        """.trimIndent()
        val text = Samlib.parseWorkText(html, "Название", "Автор")!!
        assertTrue(text.startsWith("Автор\n\nНазвание\n\n"))
        assertTrue(text.contains("ЧАСТЬ 1"))
        assertTrue(text.contains("Второй абзац с курсивом."))
        assertTrue(!text.contains("комментарии"))
        assertTrue(!text.contains("&emsp;"))
    }

    @Test
    fun workTextMissingMarkersIsNull() {
        assertNull(Samlib.parseWorkText("<html>нет текста</html>", "T", "A"))
    }

    @Test
    fun authorNameFromTitle() {
        val html = "<title>Самиздат/Панкеева Оксана Петровна. Ксю</title>"
        assertEquals("Панкеева Оксана Петровна", Samlib.parseAuthorName(html))
    }

    @Test
    fun razdelApiLines() {
        val text = "p/pankeewa_o_p/xun121|Панкеева Оксана Петровна|" +
            "Часть 12 том 1|Глава|154|07/04/2012|7.52|51|Анотація.|1333791240|"
        val works = Samlib.parseRazdel(text)
        assertEquals(1, works.size)
        assertEquals("Часть 12 том 1", works[0].title)
        assertEquals(
            "https://samlib.ru/p/pankeewa_o_p/xun121.shtml",
            works[0].workUrl
        )
        assertEquals("https://samlib.ru/p/pankeewa_o_p/", works[0].authorUrl)
        assertTrue(works[0].info.contains("154k"))
        assertEquals("Анотація.", works[0].annotation)
    }

    @Test
    fun workTextWithoutSectionMarkers() {
        val para = "Текст твору без маркерів. ".repeat(10)
        val html = "<html><body>шапка" +
            "<!-- --------- Собственно произведение ------------- -->" +
            "<br>&emsp; $para" +
            "</font></b></noindex><div align=center>підвал</div></body></html>"
        val text = Samlib.parseWorkText(html, "Назва", "Автор")!!
        assertTrue(text.contains("Текст твору без маркерів."))
        assertTrue(!text.contains("підвал"))
        assertTrue(!text.contains("шапка"))
    }

    @Test
    fun authorsEncodeDecode() {
        val list = listOf(
            SamlibAuthor(
                "Панкеева Оксана", "https://samlib.ru/p/pankeewa_o_p/",
                known = setOf("https://samlib.ru/p/pankeewa_o_p/a.shtml"),
                fresh = setOf("https://samlib.ru/p/pankeewa_o_p/b.shtml")
            )
        )
        assertEquals(list, SamlibAuthors.decode(SamlibAuthors.encode(list)))
        assertEquals(emptyList<SamlibAuthor>(), SamlibAuthors.decode(""))
    }

    @Test
    fun urlValidation() {
        assertTrue(Samlib.isSamlibUrl("https://samlib.ru/p/pankeewa_o_p/"))
        assertTrue(!Samlib.isSamlibUrl("https://evil.example/samlib.ru/"))
        assertTrue(!Samlib.isSamlibUrl("javascript:alert(1)"))
    }

    @Test
    fun searchResultsDlAndGeneric() {
        val dl = """
            <DL><DT><li><a href=/p/pankeewa_o_p/>Панкеева Оксана</a>.
            <a href=/p/pankeewa_o_p/kniga.shtml><b>Книга</b></a>
            <small>Фантастика, 100k</small><DD>Аннотация</DL>
        """.trimIndent()
        val fromDl = Samlib.parseSearchResults(dl, Samlib.SEARCH_URL)
        assertEquals(1, fromDl.size)
        assertEquals("Книга", fromDl[0].title)
        assertEquals("Панкеева Оксана", fromDl[0].author)

        val generic = """
            <tr><td>8</td><td><a href=/p/pankeewa_o_p/>Панкеева Оксана</a>,
            <a href=/p/pankeewa_o_p/xun12zip.shtml>Часть 1</a> • 805k
            <br><i>"Форма: Роман" Жанр: Фэнтези [Совпадений: 1]</i></td></tr>
        """.trimIndent()
        val fromGeneric = Samlib.parseSearchResults(generic, Samlib.SEARCH_URL)
        assertEquals(1, fromGeneric.size)
        assertEquals("Часть 1", fromGeneric[0].title)
        assertEquals("Панкеева Оксана", fromGeneric[0].author)
        assertEquals(
            "https://samlib.ru/p/pankeewa_o_p/",
            fromGeneric[0].authorUrl
        )
        assertEquals("805k · Фэнтези", fromGeneric[0].info)
    }

    @Test
    fun searchUrlIsCp1251WithFullParams() {
        // «Панкеева» у windows-1251; самого FIND замало — потрібні всі параметри
        assertEquals(
            "https://samlib.ru/cgi-bin/seek?DIR=" +
                "&FIND=%CF%E0%ED%EA%E5%E5%E2%E0" +
                "&PLACE=index&JANR=0&TYPE=0&PAGE=1",
            Samlib.searchUrl("Панкеева")
        )
    }
}
