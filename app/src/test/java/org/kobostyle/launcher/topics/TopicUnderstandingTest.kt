package org.kobostyle.launcher.topics

import org.junit.Assert.*
import org.junit.Test

class TopicUnderstandingTest {
    private val shelf = TopicRules.shelf("科幻小說")
    private fun row(title: String, description: String = "", subjects: String = "", category: String = "小說", author: String = "合成作者") =
        TopicRow("id", title, author, "[$category]-$title-合成作者.epub", "content://test/book", "book", "application/epub+zip",
            1, 100, "ok", 0, subjects, description, "ok")
    private fun hit(row: TopicRow) = TopicRules.match(row, shelf, null)
    @Test fun titleAloneIsUncertainAndAuthorReputationCannotClassify() {
        assertEquals("uncertain", hit(row("科幻之旅"))!!.section)
        assertNull(hit(row("遊記", author = "知名科幻作家")))
        assertEquals("context", hit(row("科幻大會紀錄"))!!.section)
        assertEquals("context", hit(row("科幻文學研究"))!!.section)
    }
    @Test fun UnlabelledStoryCanUsePremiseAndConsequenceFromDescription() {
        val answer = hit(row("未命名的明日", "小說主角利用時間旅行改變記憶，故事探討人類的自由。"))!!
        assertEquals("works", answer.section); assertTrue(answer.facets.contains("時間與記憶"))
        assertTrue(answer.reason.contains("EPUB 簡介"))
        assertEquals("context", hit(row("人工智慧入門教材", "介紹人工智慧與社會倫理。", category = "科普"))!!.section)
        assertNull(hit(row("機器人使用指南", "機器人組裝與維修。")))
        assertEquals("works", hit(row("星際研究站", "故事主角在星際殖民地探討文明的生存。"))!!.section)
    }
    @Test fun conflictingIdentityNegationAndFantasyStayUncertain() {
        assertEquals("uncertain", hit(row("無名", "這不是科幻小說。", "科幻"))!!.section)
        assertEquals("uncertain", hit(row("無名", "主角透過時間旅行改變人類命運。", "奇幻"))!!.section)
        assertEquals("uncertain", hit(row("無名", subjects = "科幻", author = "另一位作者"))!!.section)
        assertEquals("works", hit(row("無名", subjects = "科幻"))!!.section)
    }
    @Test fun ManualDecisionsStillWinAndEnglishBoundariesArePreserved() {
        assertNull(TopicRules.match(row("科幻小說", subjects = "科幻"), shelf, false))
        assertEquals("confirmed", TopicRules.match(row("無線索"), shelf, true)!!.kind)
        assertNull(hit(row("無線索", "A story of roboticism and humanity.")))
        val investing = TopicRules.match(row("長期投資筆記", "企業估值與安全邊際的方法"), TopicRules.shelf("價值投資"), null)
        assertEquals("works", investing!!.section)
    }
}
