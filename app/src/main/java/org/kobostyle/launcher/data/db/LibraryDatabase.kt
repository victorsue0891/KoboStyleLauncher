package org.kobostyle.launcher.data.db

import androidx.room.*
import kotlinx.coroutines.flow.Flow
import org.kobostyle.launcher.topics.*

@Entity(tableName = "books")
data class Book(
    @PrimaryKey val identity: String,
    val uri: String, val sourceUri: String, val documentId: String,
    val title: String, val author: String, val mime: String,
    val lastModified: Long, val size: Long,
    val lastOpenedAt: Long = 0, val coverPath: String? = null,
    val scanStatus: String = "ok", val scanToken: String = "",
    @ColumnInfo(defaultValue = "''") val displayName: String = ""
)
@Entity(tableName = "sources")
data class Source(@PrimaryKey val uri: String, val tree: Boolean, val status: String = "ok")

data class ScannedFile(val documentId: String, val displayName: String, val mime: String,
    val size: Long, val lastModified: Long, val scanStatus: String)

// A completed listing proved the path is gone. Keep its history distinct from a temporary loss of access.
const val MISSING_TOKEN = "missing"

@Entity(tableName = "catalog_changes")
data class CatalogChange(@PrimaryKey val identity: String, val revision: String)
@Entity(tableName = "scan_jobs")
data class ScanJob(@PrimaryKey val source: String, val token: String, val books: Int = 0, val failures: Int = 0)
@Entity(tableName = "scan_nodes", primaryKeys = ["source", "id"], indices = [Index(value = ["source", "done"])])
data class ScanNode(val source: String, val id: String, val uri: String, val name: String, val mime: String,
    val size: Long, val modified: Long, val depth: Int, val done: Boolean = false)

@Dao
abstract class LibraryDao {
    @Query("SELECT b.identity,b.title,b.author,b.displayName,b.uri,b.documentId,b.mime,b.lastModified,b.size,b.scanStatus,b.lastOpenedAt, COALESCE(m.subjects,'') AS subjects,COALESCE(m.description,'') AS description,COALESCE(m.status,'') AS metadataStatus,COALESCE(r.version,'') AS researchVersion,COALESCE(r.assessment,'') AS researchAssessment,COALESCE(r.sources,'') AS researchSources FROM books b LEFT JOIN topic_metadata m ON b.identity=m.bookId AND b.lastModified=m.modified AND b.size=m.size LEFT JOIN topic_research r ON r.bookId=b.identity AND r.topicId=:topicId WHERE b.identity > :after ORDER BY b.identity LIMIT 250")
    abstract suspend fun topicRows(after: String, topicId: String = ""): List<TopicRow>
    @Insert(onConflict = OnConflictStrategy.IGNORE) abstract suspend fun reserveTopicAttempt(attempt: TopicAttempt): Long
    @Query("SELECT * FROM topic_shelves WHERE id=:id") abstract suspend fun topicShelf(id: String): TopicShelf?
    @Query("SELECT EXISTS(SELECT 1 FROM books) OR EXISTS(SELECT 1 FROM topic_metadata) OR EXISTS(SELECT 1 FROM topic_decisions)")
    abstract fun observeDiscoveryChanges(): Flow<Boolean>
    @Query("SELECT s.query, d.bookId, d.included FROM topic_decisions d JOIN topic_shelves s ON d.topicId=s.id")
    abstract suspend fun discoveryDecisions(): List<org.kobostyle.launcher.librarian.ShelfCorrection>
    @Query("SELECT * FROM topic_shelves WHERE favorite=1 ORDER BY query,id") abstract suspend fun favoriteTopics(): List<TopicShelf>
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun saveTopic(shelf: TopicShelf)
    @Query("SELECT * FROM topic_decisions WHERE topicId=:id") abstract suspend fun topicDecisions(id: String): List<TopicDecision>
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun saveTopicDecision(decision: TopicDecision)
    @Query("DELETE FROM topic_decisions WHERE topicId=:topic AND bookId=:book") abstract suspend fun clearTopicDecision(topic: String, book: String)
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun saveTopicMetadata(metadata: TopicMetadata)
    @Query("SELECT * FROM topic_research WHERE topicId=:topic AND bookId=:book") abstract suspend fun topicResearch(topic: String, book: String): TopicResearch?
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun saveTopicResearch(research: TopicResearch)
    @Query("SELECT * FROM books WHERE identity > :after AND scanToken != '$MISSING_TOKEN' ORDER BY identity LIMIT 50") abstract suspend fun page(after: String): List<Book>
    @Query("SELECT * FROM catalog_changes ORDER BY identity LIMIT 50") abstract suspend fun changes(): List<CatalogChange>
    @Query("DELETE FROM catalog_changes WHERE identity = :id AND revision = :revision") abstract suspend fun ack(id: String, revision: String)
    @Transaction open suspend fun acknowledge(changes: List<CatalogChange>) { changes.forEach { ack(it.identity, it.revision) } }
    @Query("SELECT COUNT(*) FROM books") abstract suspend fun count(): Int
    // The paged catalog stores the parsed filename title/author. The tile can display a
    // different embedded title. Search the original fields too, without loading Book objects.
    @Query("""SELECT identity FROM books WHERE scanToken != '$MISSING_TOKEN' AND displayName != ''
        AND (instr(lower(title),lower(:term)) > 0 OR instr(lower(author),lower(:term)) > 0
             OR instr(lower(displayName),lower(:term)) > 0)""")
    abstract suspend fun matchingBookIds(term: String): List<String>
    @Query("SELECT COUNT(*) FROM catalog_changes") abstract fun observeChanges(): Flow<Int>
    @Query("SELECT * FROM scan_jobs WHERE source = :source") abstract suspend fun scanJob(source: String): ScanJob?
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun saveJob(job: ScanJob)
    @Insert(onConflict = OnConflictStrategy.IGNORE) abstract suspend fun enqueue(node: ScanNode)
    @Query("SELECT * FROM scan_nodes WHERE source = :source AND done = 0 ORDER BY depth,id LIMIT 1") abstract suspend fun nextNode(source: String): ScanNode?
    @Query("SELECT COUNT(*) FROM scan_nodes WHERE source = :source") abstract suspend fun nodeCount(source: String): Int
    @Query("UPDATE scan_nodes SET done = 1 WHERE source = :source AND id = :id") abstract suspend fun done(source: String, id: String)
    @Query("DELETE FROM scan_nodes WHERE source = :source") abstract suspend fun clearNodes(source: String)
    @Query("DELETE FROM scan_jobs WHERE source = :source") abstract suspend fun clearJob(source: String)
    @Transaction open suspend fun startScan(job: ScanJob, root: ScanNode) { clearNodes(job.source); saveJob(job); enqueue(root) }
    @Transaction open suspend fun finishNode(node: ScanNode, job: ScanJob, book: Book?) {
        if (book != null) index(book)
        done(node.source, node.id); saveJob(job)
    }
    @Transaction open suspend fun completeScan(source: String, token: String) {
        markMissing(source, token); clearNodes(source); clearJob(source)
    }
    @Query("SELECT * FROM books WHERE scanToken != '$MISSING_TOKEN' ORDER BY lastOpenedAt DESC, title COLLATE NOCASE ASC")
    abstract fun observeBooks(): Flow<List<Book>>
    @Query("SELECT * FROM sources") abstract fun observeSources(): Flow<List<Source>>
    @Query("SELECT * FROM sources") abstract suspend fun sources(): List<Source>
    @Query("SELECT * FROM books WHERE lastOpenedAt > 0 ORDER BY lastOpenedAt DESC, identity LIMIT 1")
    abstract suspend fun lastOpenedBook(): Book?
    @Query("SELECT * FROM books WHERE identity = :id") abstract suspend fun book(id: String): Book?
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun saveSource(source: Source)
    @Insert(onConflict = OnConflictStrategy.REPLACE) protected abstract suspend fun insert(book: Book)
    @Transaction open suspend fun index(book: Book) {
        // A rescan must never erase an open event written while indexing.
        insert(book.copy(lastOpenedAt = book(book.identity)?.lastOpenedAt ?: 0))
    }
    @Query("UPDATE books SET lastOpenedAt = :time WHERE identity = :id") abstract suspend fun opened(id: String, time: Long)
    @Query("UPDATE books SET scanStatus = :status WHERE sourceUri = :source") abstract suspend fun sourceStatus(source: String, status: String)
    @Query("UPDATE books SET scanStatus = :status WHERE identity = :id") abstract suspend fun bookStatus(id: String, status: String)
    @Query("UPDATE books SET scanStatus = 'unavailable', scanToken = '$MISSING_TOKEN' WHERE sourceUri = :source AND scanToken != :token AND scanToken != '$MISSING_TOKEN'")
    abstract suspend fun markMissing(source: String, token: String)
    @Query("SELECT documentId, displayName, mime, size, lastModified, scanStatus FROM books WHERE sourceUri = :source AND scanToken != '$MISSING_TOKEN'")
    abstract suspend fun scannedFiles(source: String): List<ScannedFile>
    @Query("SELECT EXISTS(SELECT 1 FROM books WHERE sourceUri = :source AND scanToken != '')")
    abstract suspend fun hasScannedFiles(source: String): Boolean
    @Query("UPDATE books SET scanStatus = 'unavailable', scanToken = '$MISSING_TOKEN' WHERE sourceUri = :source AND documentId IN (:ids)")
    protected abstract suspend fun markMissingFiles(source: String, ids: List<String>)
    @Transaction open suspend fun finishFolder(source: String, missing: Set<String>) {
        missing.chunked(500).forEach { markMissingFiles(source, it) }
        clearNodes(source)
        clearJob(source)
    }
}
@Database(entities = [Book::class, Source::class, CatalogChange::class, ScanJob::class, ScanNode::class, TopicShelf::class, TopicDecision::class, TopicMetadata::class, TopicResearch::class, TopicAttempt::class], version = 5, exportSchema = true)
abstract class LibraryDatabase : RoomDatabase() {
    abstract fun library(): LibraryDao
    companion object {
        val MIGRATION_4_5 = object : androidx.room.migration.Migration(4, 5) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE topic_decisions ADD COLUMN section TEXT NOT NULL DEFAULT 'works'")
                db.execSQL("ALTER TABLE topic_research ADD COLUMN assessment TEXT NOT NULL DEFAULT ''")
                db.execSQL("CREATE TABLE IF NOT EXISTS topic_attempts (topicId TEXT NOT NULL, bookId TEXT NOT NULL, version TEXT NOT NULL, PRIMARY KEY(topicId,bookId,version))")
            }
        }
        val MIGRATION_3_4 = object : androidx.room.migration.Migration(3, 4) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS topic_shelves (id TEXT NOT NULL, query TEXT NOT NULL, favorite INTEGER NOT NULL, aiTerms TEXT NOT NULL, PRIMARY KEY(id))")
                db.execSQL("CREATE TABLE IF NOT EXISTS topic_decisions (topicId TEXT NOT NULL, bookId TEXT NOT NULL, included INTEGER NOT NULL, PRIMARY KEY(topicId,bookId))")
                db.execSQL("CREATE TABLE IF NOT EXISTS topic_metadata (bookId TEXT NOT NULL, modified INTEGER NOT NULL, size INTEGER NOT NULL, subjects TEXT NOT NULL, description TEXT NOT NULL, status TEXT NOT NULL, PRIMARY KEY(bookId))")
                db.execSQL("CREATE TABLE IF NOT EXISTS topic_research (topicId TEXT NOT NULL, bookId TEXT NOT NULL, version TEXT NOT NULL, title TEXT NOT NULL, answer TEXT NOT NULL, sources TEXT NOT NULL, checkedAt INTEGER NOT NULL, PRIMARY KEY(topicId,bookId))")
            }
        }
        private fun tracking(db: androidx.sqlite.db.SupportSQLiteDatabase) {
            for (event in listOf("INSERT", "UPDATE", "DELETE")) {
                val row = if (event == "DELETE") "old" else "new"
                db.execSQL("CREATE TRIGGER IF NOT EXISTS books_change_${event.lowercase()} AFTER $event ON books BEGIN INSERT OR REPLACE INTO catalog_changes(identity,revision) VALUES($row.identity,lower(hex(randomblob(16)))); END")
            }
        }
        val TRACKING = object : Callback() { override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) { tracking(db) } }
        val MIGRATION_2_3 = object : androidx.room.migration.Migration(2, 3) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS catalog_changes (identity TEXT NOT NULL PRIMARY KEY, revision TEXT NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS scan_jobs (source TEXT NOT NULL PRIMARY KEY, token TEXT NOT NULL, books INTEGER NOT NULL, failures INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS scan_nodes (source TEXT NOT NULL, id TEXT NOT NULL, uri TEXT NOT NULL, name TEXT NOT NULL, mime TEXT NOT NULL, size INTEGER NOT NULL, modified INTEGER NOT NULL, depth INTEGER NOT NULL, done INTEGER NOT NULL, PRIMARY KEY(source,id))")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_scan_nodes_source_done ON scan_nodes(source,done)")
                db.execSQL("INSERT INTO catalog_changes SELECT identity,lower(hex(randomblob(16))) FROM books")
                tracking(db)
            }
        }
        val MIGRATION_1_2 = object : androidx.room.migration.Migration(1, 2) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE books ADD COLUMN displayName TEXT NOT NULL DEFAULT ''")
            }
        }
        @Volatile private var instance: LibraryDatabase? = null
        fun get(context: android.content.Context): LibraryDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, LibraryDatabase::class.java, "library.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5).addCallback(TRACKING).build().also { instance = it }
        }
    }
}
