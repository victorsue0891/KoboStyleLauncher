package org.kobostyle.launcher.librarian

import android.content.SharedPreferences
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.json.JSONArray
import org.json.JSONObject
import org.kobostyle.launcher.data.db.Book
import org.kobostyle.launcher.data.db.LibraryDao
import org.kobostyle.launcher.spirits.GateFailure
import org.kobostyle.launcher.spirits.SpiritDialogs
import java.time.LocalDate

enum class DeskPage { TODAY, ALL, GROUP, BLIND, SEARCH }
data class DeskCard(val book: Book, val suggestion: Suggestion)
data class DeskState(val page: DeskPage = DeskPage.TODAY, val cards: List<DeskCard> = emptyList(),
    val groups: List<ShelfGroup> = emptyList(), val weekly: ShelfGroup? = null, val ai: Boolean = false,
    val title: String = "", val total: Int = 0, val offset: Int = 0, val count: Int = 0,
    val connected: Boolean = false, val loading: Boolean = true, val note: String = "", val liked: Set<String> = emptySet())

class DiscoveryMemory(private val prefs: SharedPreferences) {
    private fun array(key: String) = runCatching { JSONArray(prefs.getString(key, "[]")) }.getOrDefault(JSONArray())
    fun read(day: Long): Taste {
        val later = runCatching { JSONObject(prefs.getString("later","{}").orEmpty()) }.getOrDefault(JSONObject())
        val recent = array("seen")
        return Taste(prefs.getStringSet("liked", emptySet()).orEmpty(), prefs.getStringSet("hidden", emptySet()).orEmpty(),
            later.keys().asSequence().associateWith { later.optLong(it) }.filterValues { it > day },
            List(recent.length()) { recent.optString(it) })
    }
    fun feedback(id: String, kind: String, day: Long) {
        val t = read(day)
        val later = t.later.toMutableMap().apply { remove(id); if (kind == "later") put(id, day + 14) }
        prefs.edit().putStringSet("liked", if (kind == "like") t.liked + id else t.liked - id)
            .putStringSet("hidden", if (kind == "hide") t.hidden + id else t.hidden - id)
            .putString("later", JSONObject(later).toString()).apply()
    }
    fun reset() { prefs.edit().remove("liked").remove("hidden").remove("later").remove("seen").remove("daily_picks").apply() }
    fun daily(day: Long, books: List<DiscoveryBook>, taste: Taste): List<Suggestion> {
        if (prefs.getLong("day", Long.MIN_VALUE) != day) return emptyList()
        val array = array("daily_picks")
        return (0 until array.length()).mapNotNull { i ->
            val item = array.optJSONObject(i) ?: return@mapNotNull null
            val id = item.optString("id")
            val b = books.find { it.id == id && taste.allows(id, day) } ?: return@mapNotNull null
            Suggestion(b, item.optString("label"), item.optString("reason"))
        }
    }
    fun remember(day: Long, picks: List<Suggestion>, blind: Boolean) {
        val ids = picks.map { it.item.id }
        val recent = (read(day).seen.filterNot { it in ids } + ids).takeLast(36)
        val edit = prefs.edit().putString("seen", JSONArray(recent).toString())
        if (!blind) edit.putLong("day",day).putString("daily_picks",JSONArray(picks.map {
            JSONObject().put("id",it.item.id).put("label",it.label).put("reason",it.reason)
        }).toString())
        edit.apply()
    }
}

class DiscoveryViewModel(private val dao: LibraryDao, private val memory: DiscoveryMemory,
    private val curator: WeeklyCurator, private val canRead: suspend (Book) -> Boolean,
    private val now: () -> LocalDate = { LocalDate.now() }) : ViewModel() {
    private val mutable = MutableStateFlow(DeskState())
    val state = mutable.asStateFlow()
    private var index: List<DiscoveryBook>? = null
    private var results = emptyList<DiscoveryBook>()
    private var parent = DeskPage.TODAY
    private var work: Job? = null
    private var weeklyWork: Job? = null
    private var findWork: Job? = null
    private var enrichedQuery: String? = null
    private var round = 0
    private var loadedDay = Long.MIN_VALUE
    private var dirty = true
    private var active = false
    init {
        viewModelScope.launch {
            dao.observeDiscoveryChanges().drop(1).collect { dirty = true }
        }
    }
    fun invalidate() { dirty = true }
    fun leave() {
        active = false
        work?.cancel(); weeklyWork?.cancel(); findWork?.cancel()
        if (state.value.loading) dirty = true
    }
    private fun runTask(block: suspend () -> Unit) {
        work?.cancel()
        mutable.value = state.value.copy(loading = true, note = "")
        work = viewModelScope.launch {
            try { block() }
            catch (e: CancellationException) { throw e }
            catch (e: GateFailure) { mutable.value = state.value.copy(note = SpiritDialogs.failure(e.reason)) }
            catch (_: Exception) { mutable.value = state.value.copy(note = "暫時無法整理，請重試。") }
            finally { if (isActive) mutable.value = state.value.copy(loading = false) }
        }
    }
    fun enter(reset: Boolean = false) {
        active = true
        if (reset) { enrichedQuery = null; findWork?.cancel() }
        val day = now()
        if (!reset && work?.isActive == true) return
        if (!reset && !dirty && loadedDay == day.toEpochDay() && index != null) { online(); return }
        val previous = state.value
        runTask {
            if (dirty || index == null) {
                dirty = false
                try { index = withContext(Dispatchers.IO) { Discovery.load(dao) } }
                catch (e: Exception) { dirty = true; throw e }
            }
            val books = index.orEmpty()
            val groups = withContext(Dispatchers.Default) { Discovery.groups(books) }
            val week = Discovery.week(day)
            val plan = curator.saved(week, groups)
            loadedDay = day.toEpochDay()
            val weekly = withContext(Dispatchers.Default) { Discovery.weekly(books, groups, week, plan) }
            mutable.value = DeskState(connected = curator.connected(), groups = groups, count = books.size, weekly = weekly, ai = plan != null)
            when {
                !reset && previous.page == DeskPage.ALL -> mutable.value = state.value.copy(page = DeskPage.ALL)
                !reset && previous.page == DeskPage.SEARCH -> {
                    enrichedQuery = null
                    showResults(previous.title, withContext(Dispatchers.Default) { Discovery.search(books, previous.title) }, true, previous.offset)
                }
                !reset && previous.page == DeskPage.GROUP -> {
                    val group = (groups + listOfNotNull(state.value.weekly)).find { it.title == previous.title }
                    if (group != null) showResults(group.title, group.books, false, previous.offset) else suggestions(false, false)
                }
                else -> suggestions(false, false)
            }
            if (state.value.page == DeskPage.SEARCH) enrichSearch() else online()
        }
    }
    fun online() {
        if (!active) return
        val connected = curator.connected()
        if (state.value.connected != connected) mutable.value = state.value.copy(connected = connected)
        if (state.value.page == DeskPage.SEARCH) {
            if (connected && !state.value.loading) enrichSearch()
            return
        }
        if (!connected || state.value.page != DeskPage.TODAY || state.value.groups.isEmpty() || state.value.ai || weeklyWork?.isActive == true) return
        val week = Discovery.week(now())
        val groups = state.value.groups
        weeklyWork = viewModelScope.launch {
            try {
                val plan = withContext(Dispatchers.IO) { curator.curate(week, groups) } ?: return@launch
                val books = index.orEmpty()
                val weekly = withContext(Dispatchers.Default) { Discovery.weekly(books,groups,week,plan) }
                if (active && week == Discovery.week(now()) && groups === state.value.groups)
                    mutable.value = state.value.copy(weekly = weekly, ai = true)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (state.value.page != DeskPage.TODAY) return@launch
                val message = if (e is GateFailure) SpiritDialogs.failure(e.reason) else "這週先用本機書展。"
                mutable.value = state.value.copy(note = "AI 策展未完成。$message")
            }
        }
    }
    private suspend fun suggestions(blind: Boolean, replace: Boolean) {
        val day = now().toEpochDay()
        val books = index.orEmpty()
        val taste = memory.read(day)
        val saved = if (blind || replace) emptyList() else memory.daily(day, books, taste)
        val seed = if (replace || blind) ++round else round
        val cards = withContext(Dispatchers.IO) {
            val found = mutableListOf<DeskCard>()
            val skipped = mutableSetOf<String>()
            for (attempt in 0..5) {
                ensureActive()
                val picks = if (attempt == 0 && saved.size == minOf(3,books.size)) saved else
                    Discovery.pick(books, taste, day, seed + attempt, blind, found.map { it.suggestion }, skipped)
                for (pick in picks) {
                    ensureActive()
                    if (found.any { it.suggestion.label == pick.label || it.suggestion.item.work == pick.item.work }) continue
                    skipped += pick.item.id
                    val book = dao.book(pick.item.id)?.takeUnless { it.scanStatus == "unavailable" } ?: continue
                    if (try { canRead(book) } catch (e: CancellationException) { throw e } catch (_: Exception) { false }) {
                        found += DeskCard(book, pick)
                    }
                    if (found.size == if (blind) 1 else 3) break
                }
                if (picks.isEmpty() || found.size == if (blind) 1 else 3) break
            }
            found.sortedBy { Discovery.labels.indexOf(it.suggestion.label) }
        }
        memory.remember(day, cards.map { it.suggestion }, blind)
        mutable.value = state.value.copy(page = if (blind) DeskPage.BLIND else DeskPage.TODAY, cards = cards,
            liked = taste.liked, offset = 0, title = "", total = 0)
    }
    fun shuffle(blind: Boolean) = runTask { suggestions(blind, true) }
    fun feedback(id: String, kind: String) {
        val page = state.value.page
        memory.feedback(id, kind, now().toEpochDay())
        mutable.value = state.value.copy(liked = memory.read(now().toEpochDay()).liked)
        if (kind in listOf("later","hide") && page in listOf(DeskPage.TODAY,DeskPage.BLIND)) runTask { suggestions(page == DeskPage.BLIND, true) }
    }
    fun resetTaste() { memory.reset(); shuffle(false) }
    fun all() { mutable.value = state.value.copy(page = DeskPage.ALL, cards = emptyList(), note = "", offset = 0) }
    fun group(group: ShelfGroup) {
        parent = state.value.page
        runTask { showResults(group.title,group.books,false,0) }
    }
    fun search(query: String) {
        if (!active || index == null) return
        findWork?.cancel()
        enrichedQuery = null
        if (state.value.page != DeskPage.SEARCH) parent = if (state.value.page == DeskPage.ALL) DeskPage.ALL else DeskPage.TODAY
        runTask {
            val found = withContext(Dispatchers.Default) { Discovery.search(index.orEmpty(),query) }
            showResults(query,found,true,0)
            enrichSearch()
        }
    }
    private fun enrichSearch() {
        val query = state.value.title
        if (query.isEmpty() || query == enrichedQuery || state.value.offset != 0 || findWork?.isActive == true) return
        val beganOnline = curator.connected()
        findWork = viewModelScope.launch {
            try {
                weeklyWork?.join()
                ensureActive()
                if (state.value.page != DeskPage.SEARCH || state.value.title != query) return@launch
                val terms = withContext(Dispatchers.IO) { curator.find(query, beganOnline) }
                if (terms == null) {
                    if (!beganOnline && curator.connected()) {
                        findWork = null
                        enrichSearch()
                    }
                    return@launch
                }
                enrichedQuery = query
                val found = withContext(Dispatchers.Default) { Discovery.search(index.orEmpty(),query,terms) }
                if (state.value.page == DeskPage.SEARCH && state.value.title == query && state.value.offset == 0) {
                    showResults(query,found,true,0)
                    mutable.value = state.value.copy(note = "AI 延伸詞：" + terms.joinToString("、").ifBlank { "沒有額外線索" })
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                enrichedQuery = query
                val msg = if (e is GateFailure) SpiritDialogs.failure(e.reason) else "AI 找書暫時無法使用。"
                mutable.value = state.value.copy(note = "$msg 保留本機結果。")
            }
        }
    }
    private suspend fun showResults(title: String, items: List<DiscoveryBook>, search: Boolean, offset: Int) {
        val start = offset.coerceIn(0, maxOf(0,(items.size-1)/6*6))
        val cards = withContext(Dispatchers.IO) {
            items.drop(start).take(6).mapNotNull { item ->
                dao.book(item.id)?.takeUnless { it.scanStatus == "unavailable" }?.let {
                    DeskCard(it, Suggestion(item, "", item.tags.take(2).joinToString(" · ")))
                }
            }
        }
        results = items
        mutable.value = state.value.copy(page = if (search) DeskPage.SEARCH else DeskPage.GROUP,
            title = title, cards = cards, total = items.size, offset = start, liked = memory.read(now().toEpochDay()).liked)
    }
    fun next(direction: Int) {
        val s = state.value
        if (!s.loading && s.page in listOf(DeskPage.GROUP, DeskPage.SEARCH) && s.offset + direction * 6 in results.indices)
            runTask { findWork?.cancel(); showResults(s.title, results, s.page == DeskPage.SEARCH, s.offset + direction * 6) }
    }
    fun back(): Boolean {
        val s = state.value
        if (s.page == DeskPage.TODAY) return false
        work?.cancel(); findWork?.cancel()
        if (s.page in listOf(DeskPage.GROUP,DeskPage.SEARCH) && parent == DeskPage.ALL) {
            all(); mutable.value = state.value.copy(loading = false)
        } else runTask { suggestions(false,false); online() }
        return true
    }
}
