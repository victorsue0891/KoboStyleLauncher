package org.kobostyle.launcher.topics

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.kobostyle.launcher.data.db.*
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class TopicRepositoryTest {
    private lateinit var db: LibraryDatabase
    private lateinit var repo: TopicRepository
    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    @Before fun setup() { db = Room.inMemoryDatabaseBuilder(context, LibraryDatabase::class.java).build(); repo = TopicRepository(db.library()) }
    @After fun close() { db.close() }
    private fun book(id: Int, title: String, author: String = "合成作者") = Book("%06d".format(id), "content://fixtures/$id", "source", "$id", title, author, "application/epub+zip", 1, 100,
        displayName = "[小說]-$title-$author.epub")
    @Test fun cachedEvidenceIsVersionBoundAndUserPlacementAlwaysWins() = runBlocking {
        val book = book(1, "看不出主題的書"); db.library().index(book)
        val shelf = repo.shelf("科幻小說")
        val report = TopicResearch(shelf.id, book.identity, TopicWeb.version(book), book.title, "有來源的合成推測",
            TopicWeb.encode(listOf(TopicSource("合成", "https://example.org/book"))), 1, """{"identity":"match","section":"context"}""")
        db.library().saveTopicResearch(report)
        assertEquals("context", repo.search(shelf).single().section)
        repo.correct(shelf, book.identity, true, "works")
        assertEquals("works", repo.search(shelf).single().section)
        repo.correct(shelf, book.identity, true, "uncertain")
        assertEquals("uncertain", repo.search(shelf, confirmedOnly = true).single().section)
        repo.correct(shelf, book.identity, false); assertTrue(repo.search(shelf).isEmpty())
        repo.correct(shelf, book.identity, null)
        db.library().saveTopicResearch(report.copy(assessment = """{"identity":"mismatch","section":"works"}"""))
        assertEquals("uncertain", repo.search(shelf).single().section)
        db.library().index(book.copy(lastModified = 2)); assertTrue(repo.search(shelf).isEmpty())
    }
    @Test fun wholeCatalogNotLimitedToRecommendationCandidatesAndSixAtATime() = runBlocking {
        db.withTransaction { repeat(20000) { db.library().index(book(it, if (it >= 19980) "科幻故事 $it" else "無關資料 $it")) } }
        val shelf = repo.shelf("科幻小說")
        val before = System.nanoTime()
        val hits = repo.search(shelf)
        println("TOPIC_HOST_20000 search_ms=" + (System.nanoTime() - before) / 1_000_000)
        assertEquals(20, hits.size)
        assertEquals(6, repo.cards(hits, 0).size); assertEquals(6, repo.cards(hits, 6).size); assertEquals(2, repo.cards(hits, 18).size)
        assertTrue(hits.all { it.id.toInt() >= 19980 })
        assertEquals(20000, db.library().count())
    }
    @Test fun titlelessSubjectsAndRelatedEvidenceNeverTurnIntoCertainFacts() = runBlocking {
        db.library().index(book(1, "看不出主題的書"))
        db.library().index(book(2, "安全邊際筆記"))
        db.library().index(book(3, "一般理財", "價值投資作者"))
        db.library().saveTopicMetadata(TopicMetadata("000001", 1, 100, "价值投资", ""))
        val shelf = repo.shelf("價值投資")
        val hits = repo.search(shelf)
        assertEquals(listOf("000001", "000002"), hits.map { it.id })
        assertEquals("direct", hits[0].kind); assertEquals("related", hits[1].kind)
        assertEquals(listOf("000001"), repo.search(shelf, includeRelated = false).map { it.id })
        assertTrue(repo.search(repo.shelf("量子園藝")).isEmpty())
    }
    @Test fun manualExclusionWinsAiAndMetadataAndResetRevealsBookAgain() = runBlocking {
        val book = book(1, "科幻故事"); db.library().index(book)
        val shelf = repo.shelf("科幻")
        assertEquals(shelf.id, repo.shelf("Science Fiction").id)
        repo.correct(shelf, book.identity, false)
        assertTrue(repo.search(shelf.copy(aiTerms = "故事")).isEmpty())
        assertEquals(1, repo.search(shelf, excluded = true).size)
        repo.correct(shelf, book.identity, null)
        assertEquals(1, repo.search(shelf).size)
        repo.correct(shelf, book.identity, true)
        assertEquals("confirmed", repo.search(shelf, confirmedOnly = true).single().kind)
        assertEquals(0L, db.library().book(book.identity)!!.lastOpenedAt)
        assertEquals(book.title, db.library().book(book.identity)!!.title)
    }
    @Test fun favoriteCorrectionsSurviveCloseAndReopenAndNewImportsAppear() = runBlocking {
        db.close()
        val name = "topic-${java.util.UUID.randomUUID()}.db"
        db = Room.databaseBuilder(context, LibraryDatabase::class.java, name).build(); repo = TopicRepository(db.library())
        val shelf = repo.shelf("自己的書架").copy(favorite = true)
        db.library().saveTopic(shelf); db.library().index(book(1, "特殊書")); repo.correct(shelf, "000001", true)
        db.close()
        db = Room.databaseBuilder(context, LibraryDatabase::class.java, name).build(); repo = TopicRepository(db.library())
        assertEquals(shelf, db.library().favoriteTopics().single())
        assertEquals("000001", repo.search(repo.shelf("自己的書架")).single().id)
        db.library().index(book(2, "自己的書架案例"))
        assertEquals(2, repo.search(shelf).size)
        db.library().saveTopic(shelf.copy(favorite = false))
        assertTrue(db.library().favoriteTopics().isEmpty())
        assertEquals(1, db.library().topicDecisions(shelf.id).size)
    }
    @Test fun staleMetadataMissingFilesAndFixturesAreNotOffered() = runBlocking {
        db.library().index(book(1, "未命名"))
        db.library().saveTopicMetadata(TopicMetadata("000001", 0, 100, "科幻", ""))
        db.library().index(book(2, "科幻小說").copy(scanStatus = "unavailable"))
        db.library().index(book(3, "科幻小說").copy(uri = "content://com.android.externalstorage.documents/document/test", documentId = "primary:Download/KoboStyleAcceptance-20261115/valid/x.epub"))
        val shelf = repo.shelf("科幻小說")
        repo.correct(shelf, "000002", true)
        assertTrue(repo.search(shelf).isEmpty())
        db.library().saveTopicMetadata(TopicMetadata("000001", 1, 100, "科幻", ""))
        assertEquals("000001", repo.search(shelf).single().id)
    }
    @Test fun literalSqlCharactersAndAuthorSearchStayLocalAndDoNotExpand() = runBlocking {
        db.library().index(book(1, "普通書", "合成作者甲"))
        val shelf = repo.shelf("%' OR 1=1 --")
        assertTrue(repo.search(shelf).isEmpty())
        assertEquals(1, repo.search(shelf, addQuery = "作者甲").size)
        assertTrue(repo.search(shelf, confirmedOnly = true).isEmpty())
    }
    @Test fun compiledMatchingRetainsUnicodeNormalizationAndEnglishWordBoundaries() = runBlocking {
        db.library().index(book(1, "ＳＣＩＥＮＣＥ　ＦＩＣＴＩＯＮ"))
        db.library().index(book(2, "Science Fictional"))
        db.library().index(book(3, "科學幻想故事"))
        db.library().index(book(4, "一般書", "Science Fiction"))
        val shelf = repo.shelf("Science Fiction")
        assertEquals(setOf("000001", "000003"), repo.search(shelf).map { it.id }.toSet())
        assertEquals(setOf("000001", "000003"), repo.search(shelf.copy(aiTerms = "FICTION")).map { it.id }.toSet())
    }
}
