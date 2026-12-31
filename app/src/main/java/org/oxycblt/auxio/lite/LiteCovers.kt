/*
 * Copyright (c) 2026 Auxio Project
 * LiteCovers.kt is part of Auxio.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
 
package org.oxycblt.auxio.lite

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.Process
import android.util.LruCache
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.oxycblt.musikr.covers.Cover

class LiteCovers(
    context: Context,
    private val scope: CoroutineScope,
    val tileSize: Int,
    private val isCropped: Boolean,
) {
    private val dir = File(context.cacheDir, "lite_covers")
    private val dispatcher = Dispatchers.IO.limitedParallelism(3)
    private val preparer =
        Executors.newSingleThreadExecutor { task ->
                Thread {
                    Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                    task.run()
                }
            }
            .asCoroutineDispatcher()
    private val memory =
        object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 1024 / 5).toInt()) {
            override fun sizeOf(key: String, value: Bitmap) = value.byteCount / 1024
        }

    fun release() = preparer.close()

    fun cached(cover: Cover, size: Int): Bitmap? = memory.get(key(cover, size))

    fun load(cover: Cover, size: Int, onLoaded: (Bitmap) -> Unit): Job = scope.launch {
        val bitmap =
            withContext(dispatcher) {
                cached(cover, size)
                    ?: (read(cover, size) ?: create(cover, size))?.also {
                        memory.put(key(cover, size), it)
                    }
            }
        if (bitmap != null) onLoaded(bitmap)
    }

    suspend fun prepare(covers: List<Cover>, size: Int) =
        withContext(preparer) {
            for (cover in covers) {
                if (!file(cover, size).exists()) {
                    create(cover, size)
                }
                yield()
            }
        }

    private fun key(cover: Cover, size: Int) = "${cover.id}@$size"

    private fun file(cover: Cover, size: Int) =
        File(
            dir,
            "${UUID.nameUUIDFromBytes(cover.id.toByteArray())}_$size${if (isCropped) "" else "_full"}",
        )

    private fun read(cover: Cover, size: Int): Bitmap? {
        val file = file(cover, size)
        if (!file.exists()) return null
        return BitmapFactory.decodeFile(file.path)?.apply { prepareToDraw() }
    }

    private suspend fun create(cover: Cover, size: Int): Bitmap? {
        try {
            // Scaling down the stored tile is much faster than decoding the original.
            val tile = file(cover, tileSize).takeIf { size < tileSize && it.exists() }
            val data = tile?.readBytes() ?: cover.open()?.use { it.readBytes() } ?: return null
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(data, 0, data.size, options)
            val original =
                if (isCropped) min(options.outWidth, options.outHeight)
                else max(options.outWidth, options.outHeight)
            if (original <= 0) return null
            options.inJustDecodeBounds = false
            options.inSampleSize = 1
            while (original / (options.inSampleSize * 2) >= size) {
                options.inSampleSize *= 2
            }
            val source = BitmapFactory.decodeByteArray(data, 0, data.size, options) ?: return null

            val width: Int
            val height: Int
            val target: Rect
            if (isCropped) {
                width = min(source.width, source.height)
                height = width
                target = Rect(0, 0, size, size)
            } else {
                width = source.width
                height = source.height
                val scale = size.toFloat() / max(width, height)
                val x = ((size - width * scale) / 2).toInt()
                val y = ((size - height * scale) / 2).toInt()
                target = Rect(x, y, size - x, size - y)
            }
            val left = (source.width - width) / 2
            val top = (source.height - height) / 2
            val result = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            Canvas(result)
                .drawBitmap(
                    source,
                    Rect(left, top, left + width, top + height),
                    target,
                    Paint(Paint.FILTER_BITMAP_FLAG),
                )
            source.recycle()
            // Large covers are only shown one at a time, so they are not worth the space.
            if (size <= tileSize) write(result, file(cover, size))
            result.prepareToDraw()
            return result
        } catch (_: IOException) {
            return null
        }
    }

    private fun write(bitmap: Bitmap, file: File) {
        dir.mkdirs()
        // The same cover may be written twice at once, so never expose an incomplete file.
        val temp = File.createTempFile("cover", null, dir)
        temp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        if (!temp.renameTo(file)) temp.delete()
    }
}
