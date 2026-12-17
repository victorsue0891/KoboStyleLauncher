package org.kobostyle.launcher.data.cover

import android.content.ContentValues
import android.content.Context
import android.graphics.*
import android.net.Uri
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.kobostyle.launcher.data.books.BookFilename
import org.kobostyle.launcher.data.db.Book
import org.kobostyle.launcher.data.metadata.EpubParser
import java.io.File

/** BOOX's local image picker watches Pictures. Keep a stable MediaStore item across books. */
class SleepCover(private val context: Context, private val prefsName: String = "sleep_cover",
    private val fileName: String = "KoboStyle-Reading.png") {
    private val prefs = context.getSharedPreferences(prefsName,Context.MODE_PRIVATE)
    private val resolver = context.contentResolver
    val enabled get() = prefs.getBoolean("enabled",false)
    val uri get() = prefs.getString("uri",null)?.let(Uri::parse)
    val status get() = prefs.getString("status",null).orEmpty()
    fun enable(on: Boolean) { prefs.edit().putBoolean("enabled",on).apply() }

    // Re-read the selected book only. The regular thumbnail cache is small and may be evicted.
    private suspend fun load(book: Book): Bitmap? {
        val cache = CoverCache(context)
        val source = Uri.parse(book.uri)
        val original = try {
            require(source.scheme == "content")
            if (book.mime == "application/epub+zip" && book.size <= EpubParser.MAX_ARCHIVE) {
                val temp = File.createTempFile("sleep-", ".epub",context.cacheDir)
                try {
                    checkNotNull(resolver.openInputStream(source)).use { input ->
                        temp.outputStream().use { out ->
                            val buffer = ByteArray(65536)
                            var count = 0L
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val n = input.read(buffer)
                                if (n <= 0) break
                                count += n
                                require(count <= EpubParser.MAX_ARCHIVE)
                                out.write(buffer,0,n)
                            }
                        }
                    }
                    EpubParser.parse(temp).cover?.let { cache.epub(it,WIDTH*2,HEIGHT*2) }
                } finally { temp.delete() }
            } else if (book.mime == "application/pdf" && book.size <= 256L*1024*1024) cache.pdf(source,WIDTH,HEIGHT)
            else null
        } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
        return original ?: book.coverPath?.let { BitmapFactory.decodeFile(it) }
    }

    suspend fun update(book: Book): Uri? = withContext(Dispatchers.IO) {
        lock.withLock {
            if (!enabled) return@withLock null
            try {
                val input = load(book)
                val image = try { render(book,input) } finally { input?.recycle() }
                val output = try {
                    val temp = File.createTempFile("reading-", ".png",context.cacheDir)
                    try {
                        temp.outputStream().use { check(image.compress(Bitmap.CompressFormat.PNG,100,it)) }
                        ensureActive()
                        if (!enabled) return@withLock null
                        publish(temp)
                    } finally { temp.delete() }
                } finally { image.recycle() }
                val type = if (input == null) "書名與作者" else "書籍封面"
                prefs.edit().putString("status","已更新 · $type").apply()
                output
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                prefs.edit().putString("status","更新失敗，請確認儲存空間並重試。").apply()
                null
            }
        }
    }

    private fun publish(temp: File): Uri {
        val existing = uri?.takeIf { id ->
            resolver.query(id, arrayOf(MediaStore.Images.Media.DISPLAY_NAME,MediaStore.Images.Media.OWNER_PACKAGE_NAME),
                null,null,null)?.use { it.moveToFirst() && it.getString(0) == prefs.getString("name",null) &&
                it.getString(1) == context.packageName } == true
        }
        val target = existing ?: checkNotNull(resolver.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
            ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME,fileName)
                put(MediaStore.Images.Media.MIME_TYPE,"image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH,"Pictures/")
                put(MediaStore.Images.Media.IS_PENDING,1)
            }))
        try {
            checkNotNull(resolver.openOutputStream(target,"wt")).use { out ->
                temp.inputStream().use { it.copyTo(out) }
            }
            if (existing == null) {
                check(resolver.update(target,ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING,0) },null,null) == 1)
                val name = resolver.query(target,arrayOf(MediaStore.Images.Media.DISPLAY_NAME),null,null,null)?.use {
                    check(it.moveToFirst()); it.getString(0)
                }
                checkNotNull(name)
                check(prefs.edit().putString("uri",target.toString()).putString("name",name).commit())
            }
            return target
        } catch (ex: Exception) {
            if (existing == null) runCatching { resolver.delete(target,null,null) }
            throw ex
        }
    }

    val name get() = prefs.getString("name",fileName).orEmpty()

    companion object {
        const val WIDTH = 1264
        const val HEIGHT = 1680
        private val lock = Mutex()

        fun render(book: Book, cover: Bitmap?): Bitmap {
            val image = Bitmap.createBitmap(WIDTH,HEIGHT,Bitmap.Config.ARGB_8888)
            val canvas = Canvas(image)
            canvas.drawColor(Color.WHITE)
            if (cover != null) {
                val rect = RectF(0f,0f,cover.width.toFloat(),cover.height.toFloat())
                val dest = RectF(0f,0f,WIDTH.toFloat(),HEIGHT.toFloat())
                val matrix = Matrix().apply { setRectToRect(rect,dest,Matrix.ScaleToFit.CENTER) }
                val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
                    colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
                }
                canvas.drawBitmap(cover,matrix,paint)
            } else {
                val parts = BookFilename.parse(book.displayName)
                val title = parts.title ?: book.title.ifBlank { book.displayName.substringBeforeLast('.').ifBlank { "閱讀中" } }
                val author = parts.author ?: book.author
                fun lines(value: String, size: Float, max: Int, bold: Boolean): StaticLayout {
                    val text = value.take(300).replace(Regex("\\s+")," ").trim()
                    val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = Color.BLACK; textSize = size
                        typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                    }
                    return StaticLayout.Builder.obtain(text,0,text.length,paint,WIDTH-240)
                        .setAlignment(Layout.Alignment.ALIGN_CENTER).setMaxLines(max)
                        .setEllipsize(TextUtils.TruncateAt.END).setIncludePad(true).build()
                }
                val pen = Paint().apply { color = Color.BLACK; style = Paint.Style.STROKE; strokeWidth = 4f }
                canvas.drawRect(54f,54f,WIDTH-54f,HEIGHT-54f,pen)
                val heading = lines(title,if (title.length > 32) 78f else 96f,7,true)
                val by = lines(author,52f,3,false)
                val total = heading.height + if (author.isBlank()) 0 else by.height + 112
                canvas.translate(120f,(HEIGHT-total)/2f)
                heading.draw(canvas)
                if (author.isNotBlank()) {
                    canvas.translate(0f,heading.height+56f)
                    canvas.drawLine(410f,0f,614f,0f,pen)
                    canvas.translate(0f,56f)
                    by.draw(canvas)
                }
            }
            return image
        }
    }
}
