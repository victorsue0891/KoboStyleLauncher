package org.kobostyle.launcher

import android.os.Bundle
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.kobostyle.launcher.data.books.BookFilename
import org.kobostyle.launcher.data.db.LibraryDatabase
import org.kobostyle.launcher.spirits.*
import java.security.MessageDigest

@RunWith(AndroidJUnit4::class)
class RescanSearchDeviceTest {
    /** Optional real-library verification. Only opaque digests are supplied; never log books or URIs. */
    @Test fun addedBooksReachBothSearchPaths() = runBlocking {
        val args = InstrumentationRegistry.getArguments().getString("verifyDocumentHashes")
        assumeTrue(!args.isNullOrBlank())
        val expected = checkNotNull(args).split(',').toSet()
        check(expected.size in 1..100 && expected.all { it.matches(Regex("[0-9a-f]{64}")) })
        val inst = InstrumentationRegistry.getInstrumentation()
        val app = inst.targetContext
        val library = LibraryDatabase.get(app).library()
        val spirits = SpiritDatabase.get(app).dao()
        val index = PagedCatalog(library, spirits)
        val ledger = spirits.latestUsage()
        check(library.changes().isEmpty())
        val sha = MessageDigest.getInstance("SHA-256")
        val hex = "0123456789abcdef"
        val files = library.sources().filter { it.tree }.flatMap { library.scannedFiles(it.uri) }.filter { row ->
            val hash = buildString {
                sha.digest(row.documentId.toByteArray()).forEach {
                    append(hex[(it.toInt() ushr 4) and 15]); append(hex[it.toInt() and 15])
                }
            }
            hash in expected
        }
        assertEquals(expected.size, files.size)
        val started = SystemClock.elapsedRealtime()
        var count = 0
        for (file in files) {
            val title = BookFilename.parse(file.displayName).title ?: file.displayName
            val fromFile = index.page(CatalogFilter(title))
            val book = checkNotNull(fromFile.books.find { it.documentId == file.documentId }) { "Filename lookup failed at $count" }
            val fromMetadata = index.page(CatalogFilter(book.title))
            check(fromMetadata.books.any { it.identity == book.identity }) { "Displayed title lookup failed at $count" }
            count++
        }
        check(ledger == spirits.latestUsage())
        inst.sendStatus(0,Bundle().apply {
            putString("stream","\nRESCAN_SEARCH added=$count filename=$count displayedTitle=$count elapsedMs=" +
                (SystemClock.elapsedRealtime()-started) + " liveCalls=0\n")
        })
    }
}
