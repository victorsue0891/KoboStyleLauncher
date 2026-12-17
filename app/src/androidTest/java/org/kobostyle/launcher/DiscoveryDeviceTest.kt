package org.kobostyle.launcher

import android.os.Bundle
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.kobostyle.launcher.data.db.LibraryDatabase
import org.kobostyle.launcher.librarian.*
import org.kobostyle.launcher.spirits.SpiritDatabase
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class DiscoveryDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app get() = instrumentation.targetContext
    @Test fun realCatalogOfflineRecommendationsAndSearch() = runBlocking {
        val dao = LibraryDatabase.get(app).library()
        val count = dao.count()
        val grants = app.contentResolver.persistedUriPermissions.map { it.uri }.toSet()
        val before = dao.lastOpenedBook()
        val ledger = SpiritDatabase.get(app).dao().latestUsage()
        val start = SystemClock.elapsedRealtime()
        val books = Discovery.load(dao)
        assertTrue(books.size > 6)
        val groups = Discovery.groups(books)
        val today = LocalDate.now()
        val weekly = checkNotNull(Discovery.weekly(books,groups,Discovery.week(today)))
        val ready = SystemClock.elapsedRealtime()
        val picks = Discovery.pick(books,Taste(),today.toEpochDay(),0)
        val next = Discovery.pick(books,Taste(seen=picks.map { it.item.id }),today.toEpochDay(),1)
        val blind = Discovery.pick(books,Taste(),today.toEpochDay(),2,true)
        assertEquals(6,(picks+next).distinctBy { it.item.id }.size)
        assertEquals(1,blind.size)
        val ids = books.map { it.id }.toSet()
        assertTrue(weekly.books.all { it.id in ids })
        val sci = Discovery.search(books,"我想看科幻小說")
        val value = Discovery.search(books,"我想看價值投資")
        assertTrue(sci.isNotEmpty() && value.isNotEmpty())
        val finished = SystemClock.elapsedRealtime()
        assertTrue((sci+value).all { it.id in ids })
        for (s in picks+next+blind) {
            val book = checkNotNull(dao.book(s.item.id))
            app.contentResolver.openFileDescriptor(android.net.Uri.parse(book.uri),"r").use { assertNotNull(it) }
        }
        assertTrue(before == dao.lastOpenedBook())
        assertEquals(count,dao.count())
        assertTrue(grants == app.contentResolver.persistedUriPermissions.map { it.uri }.toSet())
        assertTrue(ledger == SpiritDatabase.get(app).dao().latestUsage())
        instrumentation.sendStatus(0,Bundle().apply {
            putString("stream","\nDISCOVERY total=$count eligible=" + books.size + " groups=" + groups.size +
                " indexAndGroupsMs=" + (ready-start) + " picksAndSearchMs=" + (finished-ready) +
                " sci=" + sci.size + " value=" + value.size + " readable=7 ledgerUnchanged=true grantsUnchanged=true\n")
        })
    }
}
