package org.kobostyle.launcher.librarian

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Looper
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.*
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.kobostyle.launcher.data.db.LibraryDatabase
import org.kobostyle.launcher.spirits.*
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DiscoveryNetworkTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var db: SpiritDatabase
    private lateinit var books: LibraryDatabase
    private lateinit var vm: DiscoveryViewModel
    private lateinit var curator: WeeklyCurator
    private lateinit var settings: SpiritSettings
    private lateinit var memory: DiscoveryMemory
    private val vault = FakeVault()
    private val requests = CopyOnWriteArrayList<String>()
    @Volatile private var online = false
    private val day = LocalDate.of(2026,12,17)
    private val plan = """{"title":"時間的價值","themes":["科幻小說","價值投資"]}"""
    @Before fun setup() {
        db = Room.inMemoryDatabaseBuilder(context, SpiritDatabase::class.java).setDriver(BundledSQLiteDriver()).addCallback(SpiritDatabase.SEARCH).build()
        books = Room.inMemoryDatabaseBuilder(context, LibraryDatabase::class.java).allowMainThreadQueries().build()
        runBlocking {
            repeat(8) {
                val topic = if (it < 4) "科幻小說" else "價值投資"
                books.library().index(sampleBook(it).copy(displayName = "[小說]-$topic$it-合成作者.epub"))
            }
        }
        val prefs = context.getSharedPreferences(java.util.UUID.randomUUID().toString(),0)
        memory = DiscoveryMemory(prefs)
        settings = SpiritSettings(context.getSharedPreferences(java.util.UUID.randomUUID().toString(),0)).apply {
            enabled = true
            savePrice("gpt-4.1-mini", Price(400_000,1_600_000,day.toString()))
        }
        val transport = CuratorTransport { _, body ->
            requests.add(body)
            val result = if ("weekly_exhibition" in body) plan else """{"terms":["科幻小說"]}"""
            WireResponse(200,envelope(result).toString())
        }
        curator = WeeklyCurator(prefs,settings,OpenAiGateway(db,settings,transport,{day}),{AiConfig(true)},vault) { online }
        vm = DiscoveryViewModel(books.library(),memory,curator,{ it.identity != sampleBook(0).identity },{ day })
    }
    @After fun cleanup() {
        vm.leave()
        vm.viewModelScope.cancel()
        shadowOf(Looper.getMainLooper()).idle()
        books.close()
        db.close()
    }
    private fun waitFor(predicate: (DeskState) -> Boolean) {
        val until = System.currentTimeMillis() + 15000
        do {
            shadowOf(Looper.getMainLooper()).idle()
            if (!vm.state.value.loading && predicate(vm.state.value)) return
            Thread.sleep(10)
        } while (System.currentTimeMillis() < until)
        val state = vm.state.value
        fail("Unexpected page=" + state.page + " count=" + state.total + " online=" + state.connected + " AI=" + state.ai + " note=" + state.note)
    }
    @Test fun validationRequiredEvenOnAnInternetCapableNetwork() {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val network = checkNotNull(manager.activeNetwork)
        val caps = checkNotNull(manager.getNetworkCapabilities(network))
        shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        shadowOf(caps).removeCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        shadowOf(manager).setNetworkCapabilities(network,caps)
        assertFalse(manager.hasValidatedInternet())
        shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        shadowOf(manager).setNetworkCapabilities(network,caps)
        assertTrue(manager.hasValidatedInternet())
    }
    @Test fun offlineThenValidatedReconnectionAutomaticallyCuratesAndExpandsOnlyOnce() {
        settings.weeklyCuration = true
        settings.autoFind = true
        vm.enter()
        waitFor { it.cards.size == 3 && it.weekly != null }
        assertTrue(vm.state.value.cards.none { it.book.identity == sampleBook(0).identity })
        assertEquals(0,vault.reads)
        online = true
        repeat(20) { vm.online() }
        waitFor { it.ai && it.connected }
        assertEquals("時間的價值",vm.state.value.weekly!!.title)
        assertEquals(8,vm.state.value.weekly!!.books.distinctBy { it.id }.size)
        assertEquals(1,requests.size)
        val input = JSONObject(JSONObject(requests.first()).getString("input"))
        assertEquals(setOf("科幻小說","價值投資"),input.keys().asSequence().toSet())
        assertEquals(4,input.getInt("科幻小說"))
        online = false
        vm.online()
        vm.search("星艦探險")
        waitFor { !it.connected && it.page == DeskPage.SEARCH && it.total == 0 }
        assertEquals(1,requests.size)
        online = true
        repeat(20) { vm.online() }
        waitFor { it.total == 4 && it.note.contains("AI 延伸詞") }
        assertTrue(vm.state.value.cards.all { "科幻小說" in it.suggestion.item.tags })
        vm.search("星艦探險")
        waitFor { it.total == 4 }
        vm.leave()
        vm.enter(true)
        waitFor { it.ai && it.page == DeskPage.TODAY }
        assertEquals(2,requests.size)
        assertEquals(2,vault.reads)
        assertTrue(requests.none { "合成作者" in it || "private" in it || "content://" in it })
    }
    @Test fun defaultsStopBudgetAndDuplicateProtection() = runBlocking {
        val week = Discovery.week(day)
        val groups = Discovery.groups(Discovery.load(books.library()))
        online = true
        assertNull(curator.curate(week,groups))
        assertNull(curator.find("星艦探險"))
        settings.autoFind = true
        settings.weeklyCuration = true
        settings.stopped = true
        assertNull(curator.curate(week,groups))
        assertNull(curator.find("星艦探險"))
        settings.stopped = false
        settings.saveBudget(Budget(5,5,5))
        try { curator.curate(week,groups); fail() } catch (e: GateFailure) { assertEquals("budget",e.reason) }
        assertEquals(0,vault.reads)
        settings.saveBudget(Budget())
        assertNotNull(curator.curate(week,groups))
        assertNotNull(curator.find("星艦探險"))
        val fresh = context.getSharedPreferences("empty",0)
        val afterRestart = WeeklyCurator(fresh,settings,OpenAiGateway(db,settings,CuratorTransport { _,_ -> error("duplicate") },{day}),{AiConfig(true)},vault) { true }
        assertNull(afterRestart.curate(week,groups))
        assertNull(afterRestart.find("星艦探險"))
        assertEquals(2,vault.reads)
        assertTrue(runCatching { WeeklyCurator.validate(JSONObject(plan),setOf("科幻小說")) }.isFailure)
    }
    @Test fun leavingAnOfflineSearchDoesNotSendItOnReconnect() {
        settings.autoFind = true
        vm.enter()
        waitFor { it.cards.isNotEmpty() }
        vm.search("科幻小說")
        waitFor { it.page == DeskPage.SEARCH && it.total == 4 }
        vm.back()
        waitFor { it.page == DeskPage.TODAY }
        online = true
        repeat(10) { vm.online() }
        vm.leave()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(0,vault.reads)
        assertTrue(requests.isEmpty())
    }
    @Test fun failedResponseKeepsLocalBooksAndDoesNotRetryEvenAfterReentry() = runBlocking {
        settings.autoFind = true
        online = true
        val failing = WeeklyCurator(context.getSharedPreferences("failure",0),settings,
            OpenAiGateway(db,settings,CuratorTransport { _,body -> requests.add(body); WireResponse(503,"") },{day}),
            { AiConfig(true) },vault) { online }
        try { failing.find("科幻小說"); fail() } catch (e: GateFailure) { assertEquals("http",e.reason) }
        assertNull(failing.find("科幻小說"))
        assertEquals(1,requests.size)
        assertEquals(4,Discovery.search(Discovery.load(books.library()),"科幻小說").size)
    }
    @Test fun feedbackPersistsAcrossVisitsAndSnoozeExpires() {
        val epoch = day.toEpochDay()
        vm.enter()
        waitFor { it.cards.size == 3 }
        val ids = vm.state.value.cards.map { it.book.identity }
        vm.feedback(ids[0],"like")
        vm.feedback(ids[1],"later")
        waitFor { it.cards.none { card -> card.book.identity == ids[1] } }
        assertTrue(ids[0] in memory.read(epoch).liked)
        assertFalse(memory.read(epoch+13).allows(ids[1],epoch+13))
        assertTrue(memory.read(epoch+14).allows(ids[1],epoch+14))
        vm.resetTaste()
        waitFor { it.liked.isEmpty() }
        assertTrue(memory.read(epoch).later.isEmpty())
    }
}
