package org.kobostyle.launcher.topics

import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.kobostyle.launcher.data.db.LibraryDatabase
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class TopicMigrationTest {
    @get:Rule val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), LibraryDatabase::class.java)
    @Test fun v4ToV5KeepsOldResearchAndCorrectionsWithoutAutoPromotion() {
        val name = InstrumentationRegistry.getInstrumentation().targetContext.getDatabasePath("topic-v5-${java.util.UUID.randomUUID()}").absolutePath
        helper.createDatabase(name, 4).apply {
            execSQL("INSERT INTO topic_decisions VALUES('topic','book',1)")
            execSQL("INSERT INTO topic_decisions VALUES('topic','excluded',0)")
            execSQL("INSERT INTO topic_research VALUES('topic','book','version','原書','舊回答','[]',123)")
            close()
        }
        helper.runMigrationsAndValidate(name, 5, true, LibraryDatabase.MIGRATION_4_5).use { db ->
            db.query("SELECT included,section FROM topic_decisions WHERE bookId='book'").use {
                assertTrue(it.moveToFirst()); assertEquals(1, it.getInt(0)); assertEquals("works", it.getString(1))
            }
            db.query("SELECT answer,assessment FROM topic_research").use {
                assertTrue(it.moveToFirst()); assertEquals("舊回答", it.getString(0)); assertEquals("", it.getString(1))
            }
            db.query("SELECT * FROM topic_attempts").use { assertEquals(0, it.count) }
        }
    }
    @Test fun v3ToV4RetainsBooksSourcesAndScanCheckpoint() {
        val name = InstrumentationRegistry.getInstrumentation().targetContext.getDatabasePath("topic-migration-${java.util.UUID.randomUUID()}").absolutePath
        helper.createDatabase(name, 3).apply {
            execSQL("INSERT INTO books VALUES('id','content://fake/book','source','doc','原書','作者','application/pdf',10,20,12345,NULL,'ok','token','[小說]-原書-作者.pdf')")
            execSQL("INSERT INTO sources VALUES('source',1,'ok')")
            execSQL("INSERT INTO scan_jobs VALUES('source','resume',7,1)")
            close()
        }
        helper.runMigrationsAndValidate(name, 4, true, LibraryDatabase.MIGRATION_3_4).use { db ->
            db.query("SELECT title,lastOpenedAt,uri FROM books").use { assertTrue(it.moveToFirst()); assertEquals("原書", it.getString(0)); assertEquals(12345L, it.getLong(1)); assertEquals("content://fake/book", it.getString(2)) }
            db.query("SELECT books,token FROM scan_jobs").use { assertTrue(it.moveToFirst()); assertEquals(7, it.getInt(0)); assertEquals("resume", it.getString(1)) }
            for (table in listOf("topic_shelves", "topic_decisions", "topic_metadata", "topic_research")) db.query("SELECT * FROM $table").use { assertEquals(0, it.count) }
            db.query("SELECT * FROM sources").use { assertEquals(1, it.count) }
        }
    }
}
