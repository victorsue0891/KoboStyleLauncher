package org.kobostyle.launcher

import android.app.Application
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import android.widget.Button
import android.widget.TextView
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.kobostyle.launcher.data.books.LibraryRepository
import org.kobostyle.launcher.data.db.*
import org.kobostyle.launcher.librarian.*
import org.kobostyle.launcher.spirits.*
import org.kobostyle.launcher.testing.AcceptanceActivity
import org.kobostyle.launcher.topics.*
import java.io.File
import java.util.UUID

/** Explicit device acceptance; no live AI and no changes to original book records or grants. */
@RunWith(AndroidJUnit4::class)
class TopicDeviceAcceptanceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app get() = instrumentation.targetContext.applicationContext as Application
    private fun report(value: String) = instrumentation.sendStatus(0, Bundle().apply { putString("stream", "\n$value\n") })
    private fun book(i: Int) = Book("topic-fake-%02d".format(i), "content://synthetic/$i", "synthetic", "fake-$i",
        if (i < 14) "科幻合成書 %02d".format(i) else "無關合成書 $i", "合成作者", "application/pdf", 1, 100,
        displayName = if (i < 14) "[小說]-科幻合成書 %02d-合成作者.pdf".format(i) else "[小說]-無關合成書$i-合成作者.pdf")
    private fun all(v: View): List<View> = listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else emptyList()
    private fun await(label: String, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 30_000
        while (!condition() && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(100)
        assertTrue(label, condition())
    }
    private fun shot(name: String) {
        SystemClock.sleep(400)
        val image = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
        File(app.getExternalFilesDir(null), "topic-$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        image.recycle()
    }

    @Test fun realCatalogSearchAndBoundedMetadataPreserveBooksAndGrants() = runBlocking {
        val dao = LibraryDatabase.get(app).library(); val repository = TopicRepository(dao)
        val count = dao.count(); assertTrue(count > 0)
        val grants = app.contentResolver.persistedUriPermissions.map { it.uri.toString() to it.isReadPermission }
        val settings = app.getSharedPreferences("librarian_ai", 0).all.toMap()
        val ledger = SpiritDatabase.get(app).dao().latestUsage()
        val times = mutableListOf<Long>(); var pages = 0; var read = 0
        for (topic in TopicRules.presets) {
            val shelf = TopicRules.shelf(topic)
            val start = SystemClock.elapsedRealtime(); val hits = repository.search(shelf); times += SystemClock.elapsedRealtime() - start
            for (offset in 0 until minOf(hits.size, 30) step 6) {
                val cards = repository.cards(hits, offset); assertTrue(cards.size <= 6); pages++
                assertTrue(cards.all { card -> hits.any { it.id == card.book.identity } })
                if (offset == 0) for (card in cards) {
                    if (runCatching { app.contentResolver.openFileDescriptor(Uri.parse(card.book.uri), "r")?.use { true } == true }.getOrDefault(false)) read++
                }
            }
            report("TOPIC_REAL topic=$topic hits=${hits.size} searchMs=${times.last()} pagesChecked=$pages")
        }
        assertTrue(repository.search(TopicRules.shelf("__synthetic_missing_topic_20261129__")).isEmpty())
        val before = SystemClock.elapsedRealtime()
        val enriched = if (InstrumentationRegistry.getArguments().getString("skipEnrichment") == "true") 0 to 0 else repository.enrich(app) { _, _ -> }
        assertTrue(enriched.first in 0..20); assertTrue(enriched.second <= enriched.first)
        assertEquals(count, dao.count()); assertEquals(settings, app.getSharedPreferences("librarian_ai", 0).all)
        assertEquals(ledger, SpiritDatabase.get(app).dao().latestUsage())
        assertEquals(grants, app.contentResolver.persistedUriPermissions.map { it.uri.toString() to it.isReadPermission })
        report("TOPIC_REAL indexed=$count readableSamples=$read metadataAttempted=${enriched.first} metadataErrors=${enriched.second} metadataMs=${SystemClock.elapsedRealtime()-before} grants=${grants.size} originalCountAndAiAndGrants=PASS liveCalls=0")
    }

    @Test fun nativeCorrectionsCacheAndUnavailableStatePersist() = runBlocking {
        val name = "topic-acceptance-${UUID.randomUUID()}.db"
        var db = Room.databaseBuilder(app, LibraryDatabase::class.java, name).build()
        try {
            val shelf = TopicRules.shelf("科幻小說").copy(favorite = true)
            repeat(20) { db.library().index(book(it)) }; db.library().saveTopic(shelf)
            var repo = TopicRepository(db.library())
            repo.correct(shelf, book(0).identity, false); repo.correct(shelf, book(15).identity, true)
            val report = TopicResearch(shelf.id, book(15).identity, TopicWeb.version(book(15)), "合成書", "測試用研究，不是真實查證", "[]", 1)
            db.library().saveTopicResearch(report)
            db.close(); db = Room.databaseBuilder(app, LibraryDatabase::class.java, name).build(); repo = TopicRepository(db.library())
            assertEquals(shelf, db.library().favoriteTopics().single()); assertEquals(report, db.library().topicResearch(shelf.id, book(15).identity))
            assertEquals(14, repo.search(shelf).size); assertEquals(book(15).identity, repo.search(shelf, confirmedOnly = true).single().id)
            db.library().bookStatus(book(15).identity, "unavailable")
            assertTrue(repo.search(shelf, confirmedOnly = true).isEmpty())
            db.library().bookStatus(book(15).identity, "ok")
            assertEquals(1, repo.search(shelf, confirmedOnly = true).size)
            repo.correct(shelf, book(0).identity, null); assertEquals(15, repo.search(shelf).size)
            assertEquals(0L, db.library().book(book(0).identity)!!.lastOpenedAt)
            report("TOPIC_NATIVE persistence=PASS favorite=PASS correctionReset=PASS cachedResearch=PASS unavailableRecovery=PASS liveCalls=0")
        } finally { db.close(); app.deleteDatabase(name) }
    }

    @Test fun isolatedUiPagingResearchCacheRotationAndLargeText() {
        val library = Room.inMemoryDatabaseBuilder(app, LibraryDatabase::class.java).build()
        val spiritDb = Room.inMemoryDatabaseBuilder(app, SpiritDatabase::class.java).setDriver(BundledSQLiteDriver()).addCallback(SpiritDatabase.SEARCH).build()
        var networkCalls = 0
        val settings = SpiritSettings(app.getSharedPreferences("topic-ui-${UUID.randomUUID()}", 0))
        val runtime = SpiritRuntime(app, spiritDb, CuratorTransport { _, _ -> networkCalls++; error("No live API") }, settings)
        val repo = LibraryRepository(app, library.library())
        runBlocking {
            repeat(20) { library.library().index(book(it)) }
            val shelf = TopicRules.shelf("科幻小說"); library.library().saveTopic(shelf)
            library.library().saveTopicResearch(TopicResearch(shelf.id, book(6).identity, TopicWeb.version(book(6)), book(6).title,
                "這是合成驗收用的已保存研究。用來驗證離線重看、來源按鈕與人工分類，不是真實網路查證。",
                TopicWeb.encode(listOf(TopicSource("合成示範來源（非書介）", "https://example.org/book"))), 1795737600000))
            library.library().saveTopicResearch(TopicResearch(shelf.id, book(7).identity, TopicWeb.version(book(7)), book(7).title,
                "合成驗收：搜尋完成，但來源不足，保留待確認。", "[]", 1795737600001,
                """{"identity":"uncertain","section":"uncertain"}"""))
        }
        AcceptanceActivity.repository = repo; AcceptanceActivity.spiritTestRuntime = runtime
        AcceptanceActivity.librarianFactory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST") override fun <T : ViewModel> create(modelClass: Class<T>): T {
                val prefs = AiPreferences(app.getSharedPreferences("topic-fake-ai", 0))
                val vault = object : KeyVault {
                    override fun exists() = false
                    override fun read(): String? = error("No real key in offline tests")
                    override fun save(value: String) = Unit
                    override fun delete() = Unit
                }
                return LibrarianViewModel(repo, prefs, vault, CuratorService(prefs, vault, CuratorTransport { _, _ -> networkCalls++; error("No live API") }, { false })) { false } as T
            }
        }
        AcceptanceActivity.testFontScale = 1.3f
        val scenario = ActivityScenario.launch(AcceptanceActivity::class.java)
        fun visible(text: String): Boolean {
            var found = false
            instrumentation.runOnMainSync { found = WindowInspector.getGlobalWindowViews().flatMap(::all).filterIsInstance<TextView>().any { it.isShown && it.text.toString() == text } }
            return found
        }
        fun press(text: String) {
            var clicked = false
            await("Control $text") {
                if (!clicked) instrumentation.runOnMainSync {
                    WindowInspector.getGlobalWindowViews().flatMap(::all).filterIsInstance<TextView>().sortedByDescending { it.isClickable }
                        .firstOrNull { it.text.toString() == text && it.isShown && it.isEnabled }?.let { view ->
                            if (view.isClickable) clicked = view.performClick()
                            else {
                                var parent = view.parent
                                while (parent is View && parent !is android.widget.ListView) parent = parent.parent
                                if (parent is android.widget.ListView) {
                                    val position = parent.getPositionForView(view)
                                    if (position >= 0) clicked = parent.performItemClick(view, position, parent.getItemIdAtPosition(position))
                                }
                            }
                        }
                }
                clicked
            }
            instrumentation.waitForIdleSync()
        }
        fun settled(text: String) = await(text) { visible(text) && !visible("停止／取消") }
        try {
            press("喵館員"); settled("今日選書")
            press("全部書架 ›"); settled("墨喵的書架")
            press("科幻小說   14 本"); settled("14 本  ·  第 1 / 3 頁  ·  依書目線索推薦")
            press("下一頁"); settled("14 本  ·  第 2 / 3 頁  ·  依書目線索推薦")
            shot("automatic-shelf")
            press("返回"); settled("墨喵的書架"); press("返回"); settled("今日選書")
            press("進階選書"); press("主題書架"); settled("收藏書架"); shot("home")
            press("科幻小說"); settled("14 本 · 第 1 / 3 頁"); shot("shelf-large-text")
            press("待確認 14"); settled("14 本 · 第 1 / 3 頁")
            scenario.recreate(); settled("✓ 待確認 14")
            press("全部線索 14"); settled("14 本 · 第 1 / 3 頁")
            press("下一頁"); settled("14 本 · 第 2 / 3 頁")
            scenario.recreate(); settled("14 本 · 第 2 / 3 頁")
            press("收藏書架"); settled("取消收藏")
            press("科幻合成書 07"); press("網路研究／查看已保存的來源")
            settled("確認加入主題")
            assertTrue(visible("合成驗收：搜尋完成，但來源不足，保留待確認。"))
            instrumentation.runOnMainSync {
                val labels = WindowInspector.getGlobalWindowViews().flatMap(::all).filterIsInstance<TextView>().filter { it.isShown }.map { it.text.toString() }
                assertTrue(labels.any { it.startsWith("來源不足 · 保留待確認") })
                assertFalse(labels.any { it.startsWith("來源 1：") })
            }
            shot("insufficient-evidence"); press("收起研究結果")
            press("科幻合成書 06"); press("網路研究／查看已保存的來源")
            settled("確認加入主題"); shot("cached-research")
            press("確認加入主題"); settled("確認加入主題"); press("收起研究結果")
            press("整理書架"); press("只看我確認的"); settled("1 本 · 第 1 / 1 頁")
            scenario.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
            settled("1 本 · 第 1 / 1 頁"); SystemClock.sleep(600); shot("landscape")
            scenario.onActivity { a ->
                assertTrue(a.acceptsKeyForTest(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_PAGE_DOWN)))
                assertTrue(all(a.findViewById(android.R.id.content)).filterIsInstance<Button>().filter { it.isShown }.all { it.height >= 48 * a.resources.displayMetrics.density })
            }
            assertEquals(0, networkCalls)
            report("TOPIC_UI paging=PASS cachedResearchOffline=PASS insufficientEvidenceUi=PASS manualConfirmation=PASS recreation=PASS landscapeFont1.3=PASS standardPageKey=PASS liveCalls=0")
        } catch (e: Throwable) { shot("failure"); throw e } finally {
            scenario.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
            scenario.finishInApp(); AcceptanceActivity.repository = null; AcceptanceActivity.spiritTestRuntime = null
            AcceptanceActivity.librarianFactory = null; AcceptanceActivity.testFontScale = 1f
            spiritDb.close(); library.close()
        }
    }
}
