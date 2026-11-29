package org.kobostyle.launcher.topics

import androidx.room.Entity
import androidx.room.ColumnInfo
import org.kobostyle.launcher.data.db.Book
import org.kobostyle.launcher.data.books.BookFilename
import org.kobostyle.launcher.spirits.digest
import java.text.Normalizer
import java.util.Locale

@Entity(tableName = "topic_shelves", primaryKeys = ["id"])
data class TopicShelf(val id: String, val query: String, val favorite: Boolean = false, val aiTerms: String = "")
@Entity(tableName = "topic_decisions", primaryKeys = ["topicId", "bookId"])
data class TopicDecision(val topicId: String, val bookId: String, val included: Boolean,
    @ColumnInfo(defaultValue = "'works'") val section: String = "works")
@Entity(tableName = "topic_metadata", primaryKeys = ["bookId"])
data class TopicMetadata(val bookId: String, val modified: Long, val size: Long, val subjects: String,
    val description: String, val status: String = "ok")
@Entity(tableName = "topic_research", primaryKeys = ["topicId", "bookId"])
data class TopicResearch(val topicId: String, val bookId: String, val version: String, val title: String,
    val answer: String, val sources: String, val checkedAt: Long,
    @ColumnInfo(defaultValue = "''") val assessment: String = "")
@Entity(tableName = "topic_attempts", primaryKeys = ["topicId", "bookId", "version"])
data class TopicAttempt(val topicId: String, val bookId: String, val version: String)

data class TopicRow(val identity: String, val title: String, val author: String, val displayName: String,
    val uri: String, val documentId: String, val mime: String, val lastModified: Long, val size: Long,
    val scanStatus: String, val lastOpenedAt: Long, val subjects: String, val description: String,
    val metadataStatus: String, val researchVersion: String = "", val researchAssessment: String = "", val researchSources: String = "")
data class TopicHit(val id: String, val title: String, val reason: String, val kind: String, val score: Int, val opened: Long,
    val section: String = "uncertain", val facets: List<String> = emptyList())
data class TopicCard(val book: Book, val hit: TopicHit)
data class TopicTerms(val main: List<String>, val related: List<String>)

object TopicRules {
    private val whitespace = Regex("\\s+")
    fun normalize(value: String): String = if (value.isEmpty()) "" else Normalizer.normalize(value, Normalizer.Form.NFKC).lowercase(Locale.ROOT)
        .replace(whitespace, " ").trim()
    val presets = listOf("價值投資", "科幻小說")
    fun query(value: String): String {
        val clean = value.trim()
        require(clean.isNotEmpty() && clean.codePointCount(0, clean.length) <= 80 && clean.none { it.isISOControl() })
        return when (normalize(clean)) {
            "價值投資", "价值投资", "value investing" -> "價值投資"
            "科幻", "科幻小說", "科幻小说", "科學幻想", "科学幻想", "science fiction", "sci-fi" -> "科幻小說"
            else -> clean
        }
    }
    fun shelf(value: String): TopicShelf = query(value).let { TopicShelf(digest(normalize(it)), it) }
    fun terms(query: String): TopicTerms = when (query(query)) {
        "價值投資" -> TopicTerms(listOf("價值投資", "价值投资", "value investing"),
            listOf("安全邊際", "安全边际", "企業估值", "企业估值", "margin of safety", "內在價值", "内在价值"))
        "科幻小說" -> TopicTerms(listOf("科幻", "科學幻想", "科学幻想", "science fiction", "sci-fi"),
            listOf("太空冒險", "太空冒险", "時間旅行", "时间旅行", "星際", "星际", "反烏托邦", "反乌托邦", "賽博龐克", "cyberpunk"))
        else -> TopicTerms(listOf(query(query)), emptyList())
    }
    fun eligible(row: TopicRow): Boolean = row.scanStatus != "unavailable" && row.uri.startsWith("content://") &&
        !(row.uri.startsWith("content://com.android.externalstorage.documents/") &&
            (row.documentId.substringAfter(':').startsWith("Download/KoboStyleAcceptance-20261115/") ||
                row.documentId.substringAfter(':').startsWith("KoboStyleCardTest-20261115/")))

    /** Compile query vocabulary once; normalization/regex compilation per term per row was costly on Leaf2. */
    class Matcher(shelf: TopicShelf) {
        private class Term(val original: String) {
            val needle = normalize(original)
            val boundary = if (needle.all { it.code < 128 }) Regex("(?<![a-z0-9])" + Regex.escape(needle) + "(?![a-z0-9])") else null
            fun matches(text: String) = if (boundary != null) boundary.containsMatchIn(text) else text.contains(needle)
        }
        private val terms = terms(shelf.query)
        private val main = terms.main.map(::Term)
        private val related = terms.related.map(::Term)
        private val ai = shelf.aiTerms.lineSequence().filter { it.isNotBlank() }.take(8).map(::Term).toList()
        private val understanding = TopicUnderstanding(shelf.query)
        private fun match(normalized: String, terms: List<Term>): String? =
            if (normalized.isEmpty()) null else terms.firstOrNull { it.matches(normalized) }?.original
        fun match(row: TopicRow, decision: Boolean?): TopicHit? {
        if (!eligible(row) || decision == false) return null
        val name = BookFilename.parse(row.displayName)
        val title = name.title ?: row.title
        fun hit(reason: String, kind: String, score: Int) = TopicHit(row.identity, title, reason, kind, score, row.lastOpenedAt)
        if (decision == true) return hit("你已確認屬於這個主題", "confirmed", 100).copy(section = "works")
        val subjects = normalize(row.subjects)
        val normalizedTitle = normalize(title)
        val description = normalize(row.description)
        val category = normalize(name.category.orEmpty())
        val subjectTerm = match(subjects, main)
        val titleTerm = match(normalizedTitle, main)
        val categoryTerm = match(category, main)
        val descriptionTerm = match(description, main)
        val combined = "$normalizedTitle $subjects $description"
        val relatedTerm = match(combined, related)
        val aiTerm = match(combined, ai)
        val clue = subjectTerm?.let { "EPUB 主題標示「$it」" }
            ?: titleTerm?.let { "書名提到「$it」" }
            ?: categoryTerm?.let { "檔名分類標示「$it」" }
            ?: descriptionTerm?.let { "簡介提到「$it」" }
            ?: relatedTerm?.let { "延伸線索「$it」" }
            ?: aiTerm?.let { "AI 延伸線索「$it」" }
        val assessment = understanding.assess(normalizedTitle, category, subjects, description, clue,
            subjectTerm != null || categoryTerm != null, descriptionTerm != null) ?: return null
        val authorConflict = !name.author.isNullOrBlank() && row.author.isNotBlank() &&
            normalize(name.author!!) != normalize(row.author)
        if (authorConflict) return hit("待核對身分：檔名作者與書目作者不同；${assessment.reason}", "related", 25)
        return hit(assessment.reason, if (assessment.section == "uncertain") {
            if (aiTerm != null && clue?.startsWith("AI") == true) "ai" else "related"
        } else "direct", when (assessment.section) { "works" -> 90; "context" -> 65; else -> 40 })
            .copy(section = assessment.section, facets = assessment.facets)
        }
    }
    fun match(row: TopicRow, shelf: TopicShelf, decision: Boolean?) = Matcher(shelf).match(row, decision)
}
