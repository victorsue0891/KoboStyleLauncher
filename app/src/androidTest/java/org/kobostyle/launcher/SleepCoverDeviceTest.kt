package org.kobostyle.launcher

import android.graphics.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.kobostyle.launcher.data.cover.SleepCover
import org.kobostyle.launcher.data.db.Book
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class SleepCoverDeviceTest {
    // Manual physical panel check only. Restore immediately afterwards with the restore argument.
    @Test fun physicalPanel() = runBlocking {
        val inst = InstrumentationRegistry.getInstrumentation()
        val step = InstrumentationRegistry.getArguments().getString("sleepPanel")
        org.junit.Assume.assumeTrue(step in setOf("text","restore"))
        val app = inst.targetContext.applicationContext as android.app.Application
        val dao = org.kobostyle.launcher.data.db.LibraryDatabase.get(app).library()
        val current = checkNotNull(dao.lastOpenedBook())
        val cover = SleepCover(app)
        val id = checkNotNull(cover.uri)
        check(cover.enabled)
        if (step == "restore") {
            check(id == cover.update(current))
        } else {
            val memory = androidx.room.Room.inMemoryDatabaseBuilder(app,org.kobostyle.launcher.data.db.LibraryDatabase::class.java).build()
            try {
                val trial = Book("panel","content://org.kobostyle.test.invalid/1","","","文字封面測試","喵館員","fixture",0,0)
                memory.library().index(trial)
                val vm = org.kobostyle.launcher.ui.LibraryViewModel(app,org.kobostyle.launcher.data.books.LibraryRepository(app,memory.library()))
                val until = android.os.SystemClock.elapsedRealtime() + 15_000L
                inst.runOnMainSync { vm.opened(trial) }
                while ((memory.library().lastOpenedBook() == null || !cover.status.contains("書名")) && android.os.SystemClock.elapsedRealtime() < until)
                    kotlinx.coroutines.delay(100)
                check(cover.status.contains("書名") && id == cover.uri)
            } finally { memory.close() }
        }
        check(dao.lastOpenedBook() == current)
        inst.sendStatus(0,android.os.Bundle().apply { putString("stream","\nSLEEP_PANEL step=$step stableUri=true originalHistoryUnchanged=true\n") })
    }

    @Test fun stableImageAndTextFallback() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val id = UUID.randomUUID().toString()
        val cover = SleepCover(context,"test-$id","KoboStyle-Test-$id.png")
        val file = File.createTempFile("synthetic-", ".png",context.cacheDir)
        val book = Book("fixture","content://org.kobostyle.test.invalid/1","","","測試書名","測試作者","fixture",0,0,coverPath=file.absolutePath)
        val resolver = context.contentResolver
        try {
            val src = Bitmap.createBitmap(240,360,Bitmap.Config.ARGB_8888)
            src.eraseColor(Color.RED)
            file.outputStream().use { assertTrue(src.compress(Bitmap.CompressFormat.PNG,100,it)) }
            src.recycle()
            assertNull(cover.update(book))
            cover.enable(true)
            val image = checkNotNull(cover.update(book))
            fun read() = checkNotNull(resolver.openInputStream(image)).use { BitmapFactory.decodeStream(it)!! }
            val first = read()
            assertEquals(1264,first.width)
            assertEquals(1680,first.height)
            assertEquals(Color.WHITE,first.getPixel(0,0))
            val mid = first.getPixel(632,840)
            assertEquals(Color.red(mid),Color.blue(mid))
            assertTrue(Color.green(mid) in 1..254)
            first.recycle()
            val text = book.copy(coverPath=null,displayName="[小說]-文字替代封面-合成作者.epub")
            assertEquals(image,cover.update(text))
            assertTrue(cover.status.contains("書名"))
            val second = read()
            assertTrue((300..1000 step 4).any { x -> (640..1000 step 3).any { y -> second.getPixel(x,y)==Color.BLACK } })
            assertEquals(Color.WHITE,second.getPixel(100,100))
            second.recycle()
            assertEquals(image,cover.update(book))
            val final = read()
            assertEquals(mid,final.getPixel(632,840))
            final.recycle()
            cover.enable(false)
            assertNull(cover.update(text))
        } finally {
            cover.uri?.let { resolver.delete(it,null,null) }
            context.deleteSharedPreferences("test-$id")
            file.delete()
        }
    }
}
