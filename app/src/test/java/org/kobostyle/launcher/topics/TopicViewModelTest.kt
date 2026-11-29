package org.kobostyle.launcher.topics

import android.content.Context
import android.os.Looper
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.kobostyle.launcher.data.db.LibraryDatabase
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class TopicViewModelTest {
    private lateinit var db: LibraryDatabase
    private lateinit var model: TopicViewModel
    private val store = ViewModelStore()
    private var calls = 0
    @Before fun setup() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), LibraryDatabase::class.java).build()
        runBlocking { repeat(14) { db.library().index(topicFixture().copy(identity = "book$it", title = "科幻 $it", displayName = "[小說]-科幻 $it-合成作者.epub")) } }
        model = TopicViewModel(TopicRepository(db.library()), { error("No automatic enrichment") }, { calls++; listOf("太空") },
            { _, _ -> calls++; TopicWeb.parse(webFixture().toString()) })
        store.put("topics", model)
    }
    @After fun close() { store.clear(); Shadows.shadowOf(Looper.getMainLooper()).idle(); db.close() }
    private fun settle() {
        val deadline = System.currentTimeMillis() + 10_000
        do { Shadows.shadowOf(Looper.getMainLooper()).idle(); if (!model.state.value.loading && !model.state.value.autoRunning) return; Thread.sleep(10) } while (System.currentTimeMillis() < deadline)
        fail("Topic operation timed out")
    }
    private fun autoModel(ready: () -> Boolean = { true }, response: suspend (String, org.kobostyle.launcher.data.db.Book) -> TopicWebAnswer = { _, _ ->
        calls++; TopicWebAnswer("合成來源支持科幻故事", listOf(TopicSource("合成", "https://example.org/book")), """{"identity":"match","section":"works"}""")
    }) {
        model = TopicViewModel(TopicRepository(db.library()), { error("No automatic file parsing") }, { error("No automatic expansion") },
            { _, _ -> error("No manual service in auto test") }, ready, response)
        store.put("topics", model)
    }
    @Test fun automaticRoundStopsAtEightAndNextVisitReusesCache() {
        autoModel(); model.enter("科幻小說"); settle()
        assertEquals(8, calls); assertEquals(8, model.state.value.counts["works"])
        assertEquals(6, model.state.value.counts["uncertain"])
        model.online(); model.refresh(); settle(); assertEquals(8, calls)
        model.filter(section = "works"); settle(); assertEquals(8, model.state.value.total)
        model.next(1); settle(); assertEquals(6, model.state.value.offset)
        model.enter("科幻小說"); settle(); assertEquals(14, calls)
        model.enter("科幻小說"); settle(); assertEquals(14, calls)
    }
    @Test fun offlineVisitCanStartOnceWhenNetworkArrivesAndDoesNotRepeatOnCallbacks() {
        var online = false
        autoModel({ online }); model.enter("科幻小說"); settle(); assertEquals(0, calls)
        online = true; model.online(); settle(); assertEquals(8, calls)
        repeat(5) { model.online() }; settle(); assertEquals(8, calls)
    }
    @Test fun inconclusiveSearchesContinueWithinEightAndPersistAcrossReplacement() = runBlocking {
        val ids = mutableSetOf<String>()
        val response: suspend (String, org.kobostyle.launcher.data.db.Book) -> TopicWebAnswer = { _, book ->
            calls++; assertTrue(ids.add(book.identity))
            val wire = webFixture()
            if (calls % 2 == 0) wire.getJSONArray("output").getJSONObject(1).getJSONArray("content").getJSONObject(0).remove("annotations")
            else wire.getJSONArray("output").getJSONObject(1).getJSONArray("content").getJSONObject(0)
                .put("text", """{"identity":"match","section":"works","reason":"合成科幻故事"}""")
            TopicWeb.parse(wire.toString())
        }
        autoModel(response = response); model.enter("科幻小說"); settle()
        assertEquals(8, calls); assertEquals(4, model.state.value.counts["works"])
        assertEquals(10, model.state.value.counts["uncertain"])
        assertTrue(model.state.value.autoStatus.contains("4 本來源不足"))
        val shelf = model.state.value.shelf!!
        assertEquals(4, ids.count { TopicWeb.sources(db.library().topicResearch(shelf.id, it)!!.sources).isEmpty() })
        autoModel(response = response); model.enter("科幻小說"); settle(); assertEquals(14, calls)
        model.enter("科幻小說"); settle(); assertEquals(14, calls)
        assertEquals(7, model.state.value.counts["works"]); assertEquals(7, model.state.value.counts["uncertain"])
    }
    @Test fun automaticFailureStopsBatchAndAttemptSurvivesViewModelReplacement() = runBlocking {
        val ids = mutableListOf<String>()
        autoModel(response = { _, book -> calls++; ids += book.identity; throw org.kobostyle.launcher.spirits.GateFailure("http") })
        model.enter("科幻小說"); settle(); assertEquals(1, calls)
        assertTrue(model.state.value.autoStatus.contains("停止"))
        autoModel(response = { _, book -> calls++; ids += book.identity; throw org.kobostyle.launcher.spirits.GateFailure("http") })
        model.enter("科幻小說"); settle()
        assertEquals(2, calls); assertEquals(2, ids.toSet().size)
    }
    @Test fun partialSuccessSurvivesFatalResponseAndLaterVisitsSkipAllAttemptedBooks() = runBlocking {
        val ids = mutableSetOf<String>()
        val shelf = TopicRules.shelf("科幻小說")
        autoModel(response = { _, book ->
            calls++; assertTrue(ids.add(book.identity))
            if (calls == 3) throw org.kobostyle.launcher.spirits.GateFailure("web_format")
            val wire = webFixture()
            if (calls == 2) wire.getJSONArray("output").getJSONObject(1).getJSONArray("content").getJSONObject(0).remove("annotations")
            TopicWeb.parse(wire.toString())
        })
        model.enter(shelf.query); settle()
        assertEquals(3, calls)
        assertTrue(model.state.value.autoStatus.contains("已保存 2 本（1 本來源不足）"))
        assertTrue(model.state.value.autoStatus.contains("web_format"))
        assertEquals(2, ids.count { db.library().topicResearch(shelf.id, it) != null })
        repeat(20) { model.online() }; model.refresh(); settle(); assertEquals(3, calls)
        model.enter(shelf.query); settle(); assertEquals(11, calls)
        model.enter(shelf.query); settle(); assertEquals(14, calls)
        model.enter(shelf.query); settle(); assertEquals(14, calls)
        assertEquals(13, ids.count { db.library().topicResearch(shelf.id, it) != null })
    }
    @Test fun connectionLossCancelsInflightThenReconnectCannotResendUntilNextVisit() = runBlocking {
        var online = true
        val started = CompletableDeferred<Unit>()
        val ids = mutableSetOf<String>()
        var cancelledId = ""
        autoModel({ online }, response = { _, book ->
            calls++; assertTrue(ids.add(book.identity))
            if (calls == 2) { cancelledId = book.identity; started.complete(Unit); awaitCancellation() }
            TopicWeb.parse(webFixture().toString())
        })
        model.enter("科幻小說")
        val deadline = System.currentTimeMillis() + 10_000
        while (!started.isCompleted && System.currentTimeMillis() < deadline) { Shadows.shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(10) }
        assertTrue(started.isCompleted)
        online = false; model.cancel(); settle()
        assertEquals(2, calls)
        assertNull(db.library().topicResearch(TopicRules.shelf("科幻小說").id, cancelledId))
        online = true; repeat(50) { model.online() }; model.refresh(); settle(); assertEquals(2, calls)
        model.enter("科幻小說"); settle(); assertEquals(10, calls)
        model.enter("科幻小說"); settle(); assertEquals(14, calls)
        model.enter("科幻小說"); settle(); assertEquals(14, calls)
    }
    @Test fun entirelyInconclusiveRoundsStillCapAtEightAndOnlyChangedVersionCanAutoRetry() = runBlocking {
        autoModel(response = { _, _ ->
            calls++
            TopicWeb.parse(webFixture().apply {
                getJSONArray("output").getJSONObject(1).getJSONArray("content").getJSONObject(0).remove("annotations")
            }.toString())
        })
        model.enter("科幻小說"); settle(); assertEquals(8, calls)
        assertTrue(model.state.value.autoStatus.contains("8 本來源不足"))
        assertEquals(14, model.state.value.counts["uncertain"])
        model.enter("科幻小說"); settle(); assertEquals(14, calls)
        repeat(10) { model.enter("科幻小說"); settle() }; assertEquals(14, calls)
        val book = db.library().book("book0")!!
        db.library().index(book.copy(lastModified = book.lastModified + 1))
        model.enter("科幻小說"); settle(); assertEquals(15, calls)
        model.enter("科幻小說"); settle(); assertEquals(15, calls)
    }
    @Test fun leavingAutomaticRequestCancelsAndRetainsAttemptWithoutPartialCache() = runBlocking {
        var started = false; var id = ""
        autoModel(response = { _, book -> calls++; id = book.identity; started = true; awaitCancellation() })
        model.enter("科幻小說")
        val deadline = System.currentTimeMillis() + 10000
        while (!started && System.currentTimeMillis() < deadline) { Shadows.shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(10) }
        assertTrue(started); model.enter(); settle()
        assertNull(db.library().topicResearch(TopicRules.shelf("科幻小說").id, id))
        assertFalse(model.state.value.autoRunning)
        assertEquals(-1L, db.library().reserveTopicAttempt(TopicAttempt(TopicRules.shelf("科幻小說").id, id, TopicWeb.version(db.library().book(id)!!))))
    }
    @Test fun offlinePagingFavoritesFiltersAndNavigationNeverCallAi() {
        model.enter(); settle(); assertEquals(0, calls)
        model.enter("科幻小說"); settle(); assertEquals(14, model.state.value.total); assertEquals(6, model.state.value.cards.size)
        model.next(1); settle(); assertEquals(6, model.state.value.offset)
        val id = model.state.value.cards.first().book.identity
        model.correct(id, true); settle(); model.filter(confirmed = true); settle(); assertEquals(1, model.state.value.total)
        model.favorite(); settle(); model.back(); settle(); assertEquals(1, model.state.value.favorites.size)
        assertEquals(0, calls)
    }
    @Test fun savedResearchDoesNotClassifyAndReopenAndPagingReuseCache() = runBlocking {
        model.enter("科幻小說"); settle()
        model.research("book0"); settle(); assertEquals(1, calls); assertNotNull(model.state.value.research)
        assertTrue(db.library().topicDecisions(model.state.value.shelf!!.id).isEmpty())
        model.closeResearch(); model.next(1); settle(); model.research("book0"); settle(); assertEquals(1, calls)
        assertTrue(model.back()); assertNull(model.state.value.research)
        model.back(); settle(); model.enter("科幻小說"); settle(); model.research("book0"); settle(); assertEquals(1, calls)
        // The saved report cannot silently follow a changed local file/version.
        db.library().index(db.library().book("book0")!!.copy(lastModified = 2))
        model.research("book0"); settle(); assertEquals(2, calls)
        model.correct("book0", false); settle(); assertFalse(model.state.value.cards.any { it.book.identity == "book0" })
    }
    @Test fun leavingDuringResearchCancelsAndNeverSavesPartialReport() = runBlocking {
        model.cancel()
        var started = false
        model = TopicViewModel(TopicRepository(db.library()), { 0 to 0 }, { emptyList() }, { _, _ -> started = true; awaitCancellation() })
        store.put("topics", model)
        model.enter("科幻小說"); settle(); model.research("book0")
        val deadline = System.currentTimeMillis() + 10_000
        while (!started && System.currentTimeMillis() < deadline) { Shadows.shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(10) }
        assertTrue(started); model.enter(); settle()
        assertNull(model.state.value.shelf); assertNull(model.state.value.research)
        assertNull(db.library().topicResearch(TopicRules.shelf("科幻小說").id, "book0"))
    }
}
