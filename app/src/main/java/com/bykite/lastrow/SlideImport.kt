package com.bykite.lastrow

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.os.Bundle
import android.system.Os
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import kotlin.math.roundToInt

private const val NO_PICKER = "系统选图不可用，请改用本地文件导入"

@Suppress("DEPRECATION")
class ImportActivity : Activity() {
    private var received=false
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("received",received)
        super.onSaveInstanceState(outState)
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) {
            if (savedInstanceState.getBoolean("received")) finish()
            return
        }
        val picker = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("image/png", "image/jpeg"))
            putExtra(Intent.EXTRA_LOCAL_ONLY, true)
        }
        try {
            startActivityForResult(picker, 1)
        } catch (_: RuntimeException) {
            Desk.notice(NO_PICKER)
            finish()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        received=true
        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null || uri.scheme != "content") {
            Desk.notice(if (resultCode == RESULT_CANCELED) "已取消导入" else "无法读取所选图片")
            finish()
            return
        }
        // Keep the temporary document grant alive until the stream is closed.
        SlideImport.load(this, ::finish) { checkNotNull(contentResolver.openInputStream(uri)) }
    }
}

object SlideImport {
    private const val LIMIT = 12 * 1024 * 1024
    private val worker = Executors.newSingleThreadExecutor()
    @Volatile private var generation = 0

    fun open(context: Context) {
        try {
            val intent = Intent(context, ImportActivity::class.java)
            if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        } catch (_: RuntimeException) {
            context.mainExecutor.execute { Desk.notice(NO_PICKER) }
        }
    }

    fun loadDrop(context: Context) {
        load(context) {
            val dir = context.getExternalFilesDir(null) ?: return@load null
            listOf(File(dir, "course.png"), File(dir, "course.jpg"))
                .singleOrNull { it.isFile }?.inputStream()
        }
    }

    internal fun load(context: Context, done: () -> Unit = {}, stream: () -> InputStream?) {
        val ticket = generation
        worker.execute {
            var error = "请检查 PNG 或 JPEG，最大 12 MB、2400 万像素、长边 8192"
            val bitmap = runCatching {
                val input = stream() ?: run {
                    error = "文件夹需恰好有一张 course.png 或 course.jpg"
                    return@runCatching null
                }
                val bytes = input.use { it.readNBytes(LIMIT + 1) }
                require(bytes.size in 1..LIMIT)
                val image = decode(ImageDecoder.createSource(ByteBuffer.wrap(bytes)))
                error = "图片太窄或太长，请先裁剪课件"
                require(Session().markImage(.5,.5,image.width,image.height)!=null)
                error = "未能保存课件，请检查设备剩余空间"
                save(context, image, ticket)
                image
            }.getOrNull()
            context.mainExecutor.execute {
                done()
                if (ticket == generation) {
                    if (bitmap != null) Desk.imported(bitmap) else Desk.notice(error)
                }
            }
        }
    }

    private fun decode(source: ImageDecoder.Source): Bitmap =
        ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            require(info.mimeType == "image/png" || info.mimeType == "image/jpeg")
            val w = info.size.width
            val h = info.size.height
            require(w in 1..8192 && h in 1..8192 && w * h <= 24_000_000)
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
            val scale = 1920.0 / maxOf(w, h)
            if (scale < 1) decoder.setTargetSize(
                (w * scale).roundToInt().coerceAtLeast(1),
                (h * scale).roundToInt().coerceAtLeast(1)
            )
        }

    private fun cache(context: Context) = File(context.noBackupFilesDir, "slide.png")
    fun stamp(context: Context) = cache(context).lastModified()
    private fun pending(context: Context) = File(context.noBackupFilesDir, "slide.tmp")

    private fun save(context: Context, bitmap: Bitmap, ticket: Int) {
        val target = cache(context)
        val temp = pending(context)
        try {
            temp.outputStream().use {
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
                it.fd.sync()
            }
            synchronized(this) {
                if (ticket == generation) Os.rename(temp.path, target.path)
            }
        } finally {
            temp.delete()
        }
    }

    fun restore(context: Context): Bitmap? = runCatching {
        val ticket = generation
        val file = cache(context)
        if (file.isFile) decode(ImageDecoder.createSource(file)).takeIf { generation == ticket } else null
    }.getOrElse {
        context.mainExecutor.execute { Desk.notice("上次的课件无法读取，请重新导入") }
        null
    }

    @Synchronized
    fun clear(context: Context) {
        generation++
        for (file in listOf(cache(context), pending(context))) {
            if (!file.delete() && file.exists()) {
                context.mainExecutor.execute { Desk.notice("未能清除本地课件") }
            }
        }
    }
}
