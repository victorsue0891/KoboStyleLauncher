package org.kobostyle.launcher.topics

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.kobostyle.launcher.spirits.GateFailure
import org.kobostyle.launcher.spirits.SpiritDialogs
import org.kobostyle.launcher.data.db.Book

data class TopicState(val shelf: TopicShelf? = null, val favorites: List<TopicShelf> = emptyList(),
    val cards: List<TopicCard> = emptyList(), val total: Int = 0, val offset: Int = 0,
    val confirmed: Boolean = false, val related: Boolean = true, val sort: String = "relevance",
    val addQuery: String? = null, val excluded: Boolean = false, val loading: Boolean = false, val message: String = "",
    val research: TopicResearch? = null, val section: String = "all", val counts: Map<String, Int> = emptyMap(),
    val autoRunning: Boolean = false, val autoStatus: String = "")

class TopicViewModel(val repository: TopicRepository,
    private val enrich: suspend ((Int, Int) -> Unit) -> Pair<Int, Int>,
    private val expand: suspend (String) -> List<String>,
    private val research: suspend (String, Book) -> TopicWebAnswer,
    private val autoReady: () -> Boolean = { false },
    private val automaticResearch: suspend (String, Book) -> TopicWebAnswer = { _, _ -> throw GateFailure("disabled") }) : ViewModel() {
    private val mutable = MutableStateFlow(TopicState()); val state = mutable.asStateFlow()
    private var hits = emptyList<TopicHit>()
    private var candidates = emptyList<TopicHit>()
    private var autoJob: Job? = null
    private var autoRoundStarted = false
    private var work: Job? = null
    private var generation = 0
    private fun task(block: suspend () -> Unit) {
        if (work?.isActive == true || autoJob?.isActive == true) return
        val version = generation
        mutable.value = state.value.copy(loading = true, message = "")
        work = viewModelScope.launch {
            try { withContext(Dispatchers.IO) { block() } }
            catch (e: CancellationException) { throw e }
            catch (e: GateFailure) { if (generation == version) mutable.value = state.value.copy(message = SpiritDialogs.failure(e.reason)) }
            catch (_: Exception) { if (generation == version) mutable.value = state.value.copy(message = "暫時無法完成，已保存的書架與分類修正仍保留。請手動重試。") }
            finally { if (generation == version) { mutable.value = state.value.copy(loading = false); online() } }
        }
    }
    fun enter(query: String? = null, offset: Int = 0, confirmed: Boolean = false, related: Boolean = true, sort: String = "relevance", section: String = "all") {
        cancel()
        autoRoundStarted = false
        if (query == null) {
            hits = emptyList(); mutable.value = TopicState()
            task { val favorites = repository.dao.favoriteTopics(); currentCoroutineContext().ensureActive(); mutable.value = state.value.copy(favorites = favorites) }
        } else {
            val shelf = TopicRules.shelf(query)
            mutable.value = TopicState(shelf = shelf, offset = offset.coerceAtLeast(0), confirmed = confirmed, related = related, sort = sort,
                section = section.takeIf { it in TopicUnderstanding.sections } ?: "all")
            refresh()
        }
    }
    fun refresh() = task {
        val shelf = state.value.shelf ?: return@task
        val saved = repository.shelf(shelf.query)
        mutable.value = state.value.copy(shelf = saved)
        search()
    }
    private suspend fun search() {
        val state = state.value; val shelf = state.shelf ?: return
        val result = repository.search(shelf, state.confirmed, state.related, state.sort, state.addQuery, state.excluded)
        currentCoroutineContext().ensureActive(); candidates = result
        hits = if (state.section == "all" || state.addQuery != null || state.excluded) result else result.filter { it.section == state.section }
        val offset = state.offset.coerceIn(0, ((hits.size - 1).coerceAtLeast(0) / 6) * 6)
        val cards = repository.cards(hits, offset)
        currentCoroutineContext().ensureActive()
        mutable.value = this.state.value.copy(cards = cards, total = hits.size, offset = offset,
            counts = result.groupingBy { it.section }.eachCount() + ("all" to result.size))
    }
    fun next(direction: Int) {
        if (state.value.loading || state.value.shelf == null) return
        val offset = (state.value.offset + direction * 6).coerceIn(0, ((hits.size - 1).coerceAtLeast(0) / 6) * 6)
        if (offset == state.value.offset) return
        task { val cards = repository.cards(hits, offset); currentCoroutineContext().ensureActive(); mutable.value = state.value.copy(cards = cards, offset = offset) }
    }
    fun filter(confirmed: Boolean = state.value.confirmed, related: Boolean = state.value.related, sort: String = state.value.sort, section: String = state.value.section) {
        if (state.value.loading || state.value.autoRunning) return
        require(section in TopicUnderstanding.sections)
        mutable.value = state.value.copy(confirmed = confirmed, related = related, sort = sort, section = section, offset = 0)
        task { search() }
    }
    fun add(query: String) {
        if (state.value.loading) return
        TopicRules.query(query)
        mutable.value = state.value.copy(addQuery = query, excluded = false, offset = 0)
        task { search() }
    }
    fun excluded() {
        if (state.value.loading) return
        mutable.value = state.value.copy(excluded = true, addQuery = null, offset = 0)
        task { search() }
    }
    fun back(): Boolean {
        if (state.value.research != null) { cancel(); closeResearch(); return true }
        if (state.value.addQuery != null || state.value.excluded) {
            cancel(); mutable.value = state.value.copy(addQuery = null, excluded = false, offset = 0); task { search() }; return true
        }
        if (state.value.shelf != null) { enter(); return true }
        return false
    }
    fun favorite() = task {
        val shelf = state.value.shelf ?: return@task
        val updated = shelf.copy(favorite = !shelf.favorite)
        repository.dao.saveTopic(updated); currentCoroutineContext().ensureActive(); mutable.value = state.value.copy(shelf = updated)
    }
    fun correct(id: String, included: Boolean?, section: String = "works") = task {
        val shelf = state.value.shelf ?: return@task
        repository.correct(shelf, id, included, section); search()
        mutable.value = state.value.copy(message = "已記住你的分類；可從書籍選單恢復自動分類。")
    }
    fun enrich() = task {
        val result = enrich { count, errors -> mutable.value = state.value.copy(message = "整理 EPUB 書目：$count / 20 · 未能讀取 $errors 本") }
        search()
        mutable.value = state.value.copy(message = if (result.first == 0) "目前沒有待補充的 EPUB。書籍本身可能沒有主題或簡介。" else "已處理 ${result.first} 本 EPUB，${result.second} 本未能讀取。可再次按「補充 EPUB 書目」繼續下一批。")
    }
    fun expand() = task {
        val shelf = state.value.shelf ?: return@task
        val terms = expand(shelf.query); currentCoroutineContext().ensureActive()
        val updated = shelf.copy(aiTerms = terms.joinToString("\n"))
        repository.dao.saveTopic(updated)
        mutable.value = state.value.copy(shelf = updated, offset = 0, related = true)
        search()
        mutable.value = state.value.copy(message = if (terms.isEmpty()) "AI 沒有提供可用的延伸詞，保留本機搜尋結果。" else "已保存 AI 延伸詞；由本機書目比對，可能相關的書仍需你確認。")
    }
    fun clearAi() = task {
        val updated = state.value.shelf?.copy(aiTerms = "") ?: return@task
        repository.dao.saveTopic(updated); mutable.value = state.value.copy(shelf = updated, offset = 0); search()
    }
    fun research(id: String, refresh: Boolean = false) = task {
        val shelf = state.value.shelf ?: return@task
        val book = repository.dao.book(id) ?: throw GateFailure("missing")
        val version = TopicWeb.version(book)
        val saved = repository.dao.topicResearch(shelf.id, id)?.takeIf { it.version == version }
        if (saved != null && !refresh) {
            mutable.value = state.value.copy(research = saved, message = "顯示已保存的研究結果，沒有新增 API 呼叫。")
        } else {
            val answer = research(shelf.query, book)
            currentCoroutineContext().ensureActive()
            if (TopicWeb.version(repository.dao.book(id) ?: throw GateFailure("missing")) != version) throw GateFailure("missing")
            val report = TopicResearch(shelf.id, id, version, book.title, answer.text, TopicWeb.encode(answer.sources), System.currentTimeMillis(), answer.assessment)
            repository.dao.saveTopicResearch(report)
            mutable.value = state.value.copy(research = report, message = if (answer.sources.isEmpty())
                "已保存來源不足的查詢紀錄，不會自動重送。可保留待確認或自行分類。"
                else "已保存來源。網路資料可能有同名書或錯誤，請確認後再加入主題。")
        }
    }
    fun closeResearch() { mutable.value = state.value.copy(research = null) }
    /** Once per visit; an offline visit may start later when a validated network becomes available. */
    fun online() {
        val shelf = state.value.shelf ?: return
        if (state.value.loading || autoRoundStarted || state.value.addQuery != null || state.value.excluded || !autoReady()) return
        autoRoundStarted = true
        val version = generation
        val queue = candidates.filter { it.section == "uncertain" && it.kind != "confirmed" }.toList()
        autoJob = viewModelScope.launch {
            var completed = 0
            var insufficient = 0
            mutable.value = state.value.copy(autoRunning = true, autoStatus = "自動查證待確認書目：0 / 8；可隨時停止")
            try {
                withContext(Dispatchers.IO) {
                    for (candidate in queue) {
                        ensureActive()
                        if (completed == 8 || !autoReady()) break
                        val book = repository.dao.book(candidate.id)?.takeIf { it.scanStatus != "unavailable" } ?: continue
                        val stamp = TopicWeb.version(book)
                        if (repository.dao.topicResearch(shelf.id, book.identity)?.version == stamp) continue
                        // Persist before sending: cancellation, process death and uncertain billing never auto-retry this version.
                        if (repository.dao.reserveTopicAttempt(TopicAttempt(shelf.id, book.identity, stamp)) == -1L) continue
                        val answer = automaticResearch(shelf.query, book)
                        ensureActive()
                        if (TopicWeb.version(repository.dao.book(book.identity) ?: throw GateFailure("missing")) != stamp) throw GateFailure("missing")
                        repository.dao.saveTopicResearch(TopicResearch(shelf.id, book.identity, stamp, book.title, answer.text,
                            TopicWeb.encode(answer.sources), System.currentTimeMillis(), answer.assessment))
                        completed++
                        if (answer.sources.isEmpty()) insufficient++
                        mutable.value = state.value.copy(autoStatus = "已處理 $completed / 8；其中 $insufficient 本來源不足，保留待確認")
                    }
                    search()
                }
                mutable.value = state.value.copy(autoStatus = "本輪處理 $completed 本：${completed - insufficient} 本有來源，$insufficient 本來源不足。已有快取或曾嘗試的版本不重送；再次進入可整理下一輪。")
            } catch (e: CancellationException) { throw e }
            catch (e: GateFailure) { if (generation == version) {
                withContext(Dispatchers.IO) { search() }
                mutable.value = state.value.copy(autoStatus = "已保存 $completed 本（$insufficient 本來源不足）。自動研究已停止：" + SpiritDialogs.failure(e.reason))
            } }
            catch (_: Exception) { if (generation == version) {
                withContext(Dispatchers.IO) { search() }
                mutable.value = state.value.copy(autoStatus = "自動研究已停止，未自動重試。已保存結果仍保留；可逐本查看來源或手動重查。")
            } }
            finally { if (generation == version) mutable.value = state.value.copy(autoRunning = false) }
        }
    }
    fun cancel() {
        generation++; work?.cancel(); work = null; autoJob?.cancel(); autoJob = null; autoRoundStarted = true
        mutable.value = state.value.copy(loading = false, autoRunning = false,
            autoStatus = if (state.value.autoRunning) "自動研究已停止；已送出請求可能計費，不會自動重試。" else state.value.autoStatus)
    }
    fun stopAndRefresh() { cancel(); if (state.value.shelf != null) refresh() }
    override fun onCleared() { cancel() }
}
