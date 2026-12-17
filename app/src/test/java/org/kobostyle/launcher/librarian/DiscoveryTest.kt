package org.kobostyle.launcher.librarian

import java.time.LocalDate
import org.junit.Test
import org.junit.Assert.*
import org.kobostyle.launcher.topics.TopicRow

class DiscoveryTest {
    private fun row(i: Int, title: String, author: String = "作家$i", subject: String = "", description: String = "") =
        TopicRow("$i", title, author, "[小說]-$title-$author.epub", "content://books/$i", "$i", "application/epub+zip",
            1, 42, "ok", 0, subject, description, "ok")

    @Test fun metadataAndCorrectionsClassifyActualBooksWithoutAllNovelsMatching() {
        val first = row(1,"遠方","合成作者","星際文明，地方研究")
        val second = row(2,"故事","合成作者","地方研究","關於時間旅行的故事")
        val third = row(3,"手記","另一作者")
        val books = listOf(first,second,third).map { Discovery.extract(it)!! }
        val shelves = Discovery.groups(books).associateBy { it.title }
        assertEquals(2, shelves.getValue("科幻小說").books.size)
        assertEquals(2, shelves.getValue("地方研究").books.size)
        assertEquals(3, shelves.getValue("小說").books.size)
        assertEquals(setOf("1","2"), Discovery.search(books,"我想看科幻小說").map { it.id }.toSet())
        assertEquals(books.take(2), Discovery.search(books,"合成作者"))
        assertFalse(Discovery.extract(first,listOf(ShelfCorrection("科幻小說","1",false)))!!.tags.contains("科幻小說"))
        assertTrue(Discovery.extract(third,listOf(ShelfCorrection("人工智慧","3",true)))!!.tags.contains("人工智慧"))
        assertNull(Discovery.extract(first.copy(scanStatus = "unavailable")))
        assertNull(Discovery.extract(first.copy(uri = "file:///private")))
    }
    @Test fun weeklyRotationAndPreferencesRespectHiddenAndSnoozedBooks() {
        val date = LocalDate.of(2026,12,17)
        val day = date.toEpochDay()
        val books = (1..18).map { Discovery.extract(row(it, if (it % 2 == 0) "價值投資$it" else "科幻$it"))!! }
        val groups = Discovery.groups(books)
        val week = Discovery.week(date)
        assertEquals(week,Discovery.week(date.plusDays(3)))
        assertNotEquals(week,Discovery.week(date.plusDays(4)))
        assertNotEquals(Discovery.weekly(books,groups,week)?.title,Discovery.weekly(books,groups,week+1)?.title)
        val taste = Taste(liked=setOf("2"),hidden=setOf("3"),later=mapOf("4" to day+1))
        assertTrue(taste.allows("4",day+1))
        val first = Discovery.pick(books,taste,day,0)
        assertEquals("2",first.first().item.id)
        assertEquals(3,first.map { it.item.work }.distinct().size)
        assertEquals(first, Discovery.pick(books,taste,day,0))
        val seen = first.map { it.item.id }
        val next = Discovery.pick(books,taste.copy(seen=seen),day,1)
        assertTrue(next.none { it.item.id in seen })
        assertTrue((first + next).none { it.item.id in listOf("3","4") })
        assertEquals(1,Discovery.pick(books,taste,day,0,true).size)
        assertEquals(1,Discovery.pick(listOf(books.first(),books.first().copy(id="other")),Taste(),day,0).size)
    }
    @Test fun largeShelfSearchAndPersonalizationIncludeTheTail() {
        val books = (1..15000).map { Discovery.extract(row(it, "故事$it",subject=if (it % 3 == 0) "科幻" else "心理學"))!! }
        assertEquals(5000,Discovery.groups(books).single { it.title == "科幻小說" }.books.size)
        assertEquals("15000",Discovery.search(books,"故事15000").first().id)
        assertEquals("15000",Discovery.pick(books,Taste(liked=setOf("15000")),100,0).first().item.id)
    }
}
