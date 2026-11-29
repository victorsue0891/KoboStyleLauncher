package org.kobostyle.launcher.topics

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.CancellationException
import org.kobostyle.launcher.data.db.LibraryDao
import org.kobostyle.launcher.data.metadata.EpubParser
import java.io.File

/** Reads bounded DB batches; only the requested six books are materialized for display. */
class TopicRepository(val dao: LibraryDao) {
    suspend fun shelf(query: String): TopicShelf {
        val proposed = TopicRules.shelf(query)
        return dao.topicShelf(proposed.id) ?: proposed.also { dao.saveTopic(it) }
    }
    suspend fun search(shelf: TopicShelf, confirmedOnly: Boolean = false, includeRelated: Boolean = true,
        sort: String = "relevance", addQuery: String? = null, excluded: Boolean = false): List<TopicHit> {
        val decisions = dao.topicDecisions(shelf.id).associateBy { it.bookId }
        val matcher = TopicRules.Matcher(shelf)
        val addNeedle = addQuery?.let(TopicRules::normalize)
        val result = mutableListOf<TopicHit>()
        var after = ""
        while (true) {
            currentCoroutineContext().ensureActive()
            val rows = dao.topicRows(after, shelf.id); if (rows.isEmpty()) break
            for (row in rows) {
                currentCoroutineContext().ensureActive()
                if (!TopicRules.eligible(row)) continue
                val hit = when {
                    excluded -> if (decisions[row.identity]?.included == false) TopicHit(row.identity, row.title, "你已排除此書；可恢復自動分類", "excluded", 0, row.lastOpenedAt) else null
                    addQuery != null -> {
                        val text = TopicRules.normalize(row.title + " " + row.author + " " + row.displayName)
                        if (text.contains(checkNotNull(addNeedle))) TopicHit(row.identity, row.title, "書名／作者搜尋；尚未確認屬於此主題", "add", 0, row.lastOpenedAt) else null
                    }
                    else -> {
                        val decision = decisions[row.identity]
                        val local = matcher.match(row, decision?.included)
                        if (decision != null) local?.copy(section = decision.section,
                            reason = "你的分類：${TopicUnderstanding.sections[decision.section] ?: "主題作品"}")
                        else {
                            val assessment = if (row.researchAssessment.isNotBlank() && row.researchVersion == TopicWeb.version(row) &&
                                TopicWeb.sources(row.researchSources).isNotEmpty()) TopicWeb.assessment(row.researchAssessment) else null
                            if (assessment == null) local else {
                                val section = if (assessment.first == "match") assessment.second else "uncertain"
                                TopicHit(row.identity, local?.title ?: row.title,
                                    "網路來源推測：${TopicUnderstanding.sections[section]}；${if (assessment.first == "match") "書名／作者可對上，仍可修正" else "身分或來源有疑義，請核對"}。可查看已保存來源。",
                                    if (section == "uncertain") "related" else "direct", if (section == "works") 85 else 55, row.lastOpenedAt, section)
                            }
                        }
                    }
                }
                if (hit != null && (addQuery != null || excluded ||
                        ((!confirmedOnly || hit.kind == "confirmed") && (includeRelated || hit.kind in setOf("confirmed", "direct"))))) result += hit
            }
            after = rows.last().identity
        }
        return when (sort) {
            "title" -> result.sortedWith(compareBy<TopicHit> { it.title }.thenBy { it.id })
            "opened" -> result.sortedWith(compareByDescending<TopicHit> { it.opened }.thenBy { it.title }.thenBy { it.id })
            else -> result.sortedWith(compareByDescending<TopicHit> { it.score }.thenBy { it.title }.thenBy { it.id })
        }
    }
    suspend fun cards(hits: List<TopicHit>, offset: Int): List<TopicCard> = hits.drop(offset).take(6).mapNotNull { hit ->
        dao.book(hit.id)?.takeIf { it.scanStatus != "unavailable" }?.let { TopicCard(it, hit) }
    }
    suspend fun correct(shelf: TopicShelf, id: String, included: Boolean?, section: String = "works") {
        require(dao.book(id) != null)
        require(section in setOf("works", "context", "uncertain"))
        if (included == null) dao.clearTopicDecision(shelf.id, id) else dao.saveTopicDecision(TopicDecision(shelf.id, id, included, section))
    }
    /** Explicit, cancellable batches; never invoked by startup, paging or AI. No full text is stored. */
    suspend fun enrich(context: Context, progress: (Int, Int) -> Unit): Pair<Int, Int> {
        var done = 0; var errors = 0; var after = ""
        while (done < 20) {
            currentCoroutineContext().ensureActive()
            val rows = dao.topicRows(after); if (rows.isEmpty()) break
            for (row in rows) {
                if (done == 20) break
                if (!TopicRules.eligible(row) || row.mime != "application/epub+zip" || row.metadataStatus.isNotBlank()) continue
                currentCoroutineContext().ensureActive()
                val file = File.createTempFile("topic-", ".epub", context.cacheDir)
                try {
                    require(row.size <= EpubParser.MAX_ARCHIVE)
                    context.contentResolver.openInputStream(Uri.parse(row.uri)).use { input ->
                        requireNotNull(input)
                        file.outputStream().use { output ->
                            val buffer = ByteArray(16384); var bytes = 0L
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val count = input.read(buffer); if (count < 0) break
                                bytes += count; require(bytes <= EpubParser.MAX_ARCHIVE); output.write(buffer, 0, count)
                            }
                        }
                    }
                    val metadata = EpubParser.parse(file, includeCover = false)
                    currentCoroutineContext().ensureActive()
                    dao.saveTopicMetadata(TopicMetadata(row.identity, row.lastModified, row.size, metadata.subjects, metadata.description))
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) {
                    errors++
                    dao.saveTopicMetadata(TopicMetadata(row.identity, row.lastModified, row.size, "", "", "error"))
                } finally { file.delete() }
                done++; progress(done, errors)
            }
            after = rows.last().identity
        }
        return done to errors
    }
}
