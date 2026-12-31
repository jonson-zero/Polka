/*
 * Copyright (c) 2026 Auxio Project
 * MutableDBCacheFilesTest.kt is part of Auxio.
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
 
package org.oxycblt.musikr.cache.db

import android.net.Uri
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.oxycblt.musikr.cache.Audio
import org.oxycblt.musikr.cache.CacheResult
import org.oxycblt.musikr.cache.CachedFile
import org.oxycblt.musikr.fs.AddedMs
import org.oxycblt.musikr.fs.Components
import org.oxycblt.musikr.fs.File
import org.oxycblt.musikr.fs.Path
import org.oxycblt.musikr.fs.Volume
import org.oxycblt.musikr.fs.path.VolumeManager
import org.oxycblt.musikr.metadata.Properties
import org.oxycblt.musikr.tag.parse.ParsedTags
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MutableDBCacheFilesTest {
    private val rows = LinkedHashMap<Uri, CachedFileData>()
    private val readDao =
        mockk<CacheReadDao> { coEvery { selectAllSongs() } answers { rows.values.toList() } }
    private val writeDao =
        mockk<CacheWriteDao>(relaxed = true) {
            coEvery { updateSongs(any()) } answers
                {
                    firstArg<List<CachedFileData>>().forEach { rows[it.uri] = it }
                }
        }
    private val volume = mockk<Volume.Internal>()
    private val volumeManager =
        mockk<VolumeManager> {
            every { getInternalVolume() } returns volume
            every { getVolumes() } returns listOf(volume)
        }

    private fun cache() = MutableDBCache.from(DBCache.from(readDao, volumeManager), writeDao)

    private val file =
        File(
            Uri.parse("content://a/1"),
            Path(volume, Components.parseUnix("Music/Band/a.mp3")),
            object : AddedMs {
                override suspend fun resolve() = 3L
            },
            2L,
            "audio/mpeg",
            10L,
            null,
        )
    private val cached =
        CachedFile(
            file,
            Audio(
                Properties("audio/mpeg", 1L, 2, 3),
                ParsedTags(durationMs = 1L, name = "A"),
                null,
            ),
            3L,
        )

    @Test
    fun files_roundTrip() = runTest {
        val cache = cache()
        cache.writeAll(listOf(cached))
        val restored = cache.files()!!.single()
        assertEquals(file, restored.copy(addedMs = file.addedMs))
        assertEquals(cached.audio, (cache.read(restored) as CacheResult.Hit).file.audio)
    }

    @Test
    fun files_oldRow_isFilledInByCleanup() = runTest {
        val cache = cache()
        cache.writeAll(listOf(cached))
        rows.replaceAll { _, row ->
            row.copy(volume = null, path = null, size = null, fileMimeType = null)
        }
        assertNull(cache.files())
        cache.cleanup(listOf(cached))
        assertEquals(file.path, cache.files()!!.single().path)
    }
}
