package org.kobostyle.launcher

import android.net.ConnectivityManager
import android.os.Bundle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.kobostyle.launcher.data.db.LibraryDatabase
import org.kobostyle.launcher.librarian.*
import org.kobostyle.launcher.spirits.*
import java.time.LocalDate

/** Explicit, scoped paid test. Never launched by the normal suite. Real ledger and isolated toggles. */
@RunWith(AndroidJUnit4::class)
class DiscoveryLiveTest {
    @Test fun approvedTwoCalls() = runBlocking {
        val inst = InstrumentationRegistry.getInstrumentation()
        val app = inst.targetContext
        assumeTrue(InstrumentationRegistry.getArguments().getString("approvedDiscovery") == "20261218")
        check(LocalDate.now() == LocalDate.of(2026,12,18))
        fun report(message: String) = inst.sendStatus(0,Bundle().apply { putString("stream","\nDISCOVERY_LIVE $message\n") })
        val prefs = AiPreferences(app.getSharedPreferences("librarian_ai",0))
        val vault = AndroidKeyVault(app)
        val normal = SpiritSettings(app.getSharedPreferences("spirits_v4",0))
        val network = app.getSystemService(ConnectivityManager::class.java)
        val model = prefs.config().model
        check(model == "gpt-4.1-mini" && prefs.config().enabled && vault.exists()) { "Check device AI configuration" }
        check(normal.enabled && !normal.stopped && network.hasValidatedInternet()) { "AI stopped or offline" }
        val price = checkNotNull(normal.price(model)) { "No saved price" }
        val db = SpiritDatabase.get(app)
        val name = "approved_discovery_test"
        val settings = SpiritSettings(app.getSharedPreferences(name,0))
        try {
            settings.enabled = true
            settings.weeklyCuration = true
            settings.autoFind = true
            settings.savePrice(model,price)
            val budget = normal.budget()
            settings.saveBudget(budget.copy(single=minOf(budget.single,20000L)))
            val transport = OpenAiTransport()
            val sent = mutableSetOf<String>()
            val gateway = OpenAiGateway(db,settings,CuratorTransport { key,body ->
                check(normal.enabled && !normal.stopped && normal.price(model) == price && normal.budget() == budget)
                val schema = JSONObject(body).getJSONObject("text").getJSONObject("format").getString("name")
                check(schema in setOf("weekly_exhibition","topic_terms_v1") && sent.add(schema))
                val result = transport.post(key,body)
                report("schema=$schema http=" + result.code)
                result
            })
            val curator = WeeklyCurator(app.getSharedPreferences("discovery_v5",0),settings,gateway,prefs::config,vault) {
                network.hasValidatedInternet() && normal.enabled && !normal.stopped
            }
            val books = Discovery.load(LibraryDatabase.get(app).library())
            val groups = Discovery.groups(books)
            val week = Discovery.week(LocalDate.now())
            val before = db.dao().latestUsage().map { it.requestId }.toSet()
            val plan = checkNotNull(curator.curate(week,groups)) { "Exhibition unavailable" }
            val weekly = checkNotNull(Discovery.weekly(books,groups,week,plan))
            check(weekly.books.isNotEmpty() && plan == curator.saved(week,groups))
            report("exhibitionThemes=" + plan.themes.size + " matched=" + weekly.books.size)
            val terms = checkNotNull(curator.find("星艦探險")) { "Expansion unavailable" }
            val matches = Discovery.search(books,"星艦探險",terms)
            check(terms == curator.find("星艦探險"))
            report("terms=" + terms.size + " matches=" + matches.size + " requests=" + sent.size)
            val entries = db.dao().latestUsage().filter { it.requestId !in before }
            check(entries.size == sent.size && entries.all { it.reservedMicros <= 20000L && it.status == "SUCCESS" })
            entries.forEach { report(it.action + " estimatedMicros=" + it.reservedMicros + " usageMicros=" + it.chargedMicros) }
        } finally { app.deleteSharedPreferences(name) }
    }
}
