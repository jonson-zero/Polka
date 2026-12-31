/*
 * Copyright (c) 2024 Auxio Project
 * Restore.kt is part of Auxio.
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
 
package org.oxycblt.musikr.pipeline

import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import org.oxycblt.musikr.cache.CachedFile
import org.oxycblt.musikr.cache.MutableCache
import org.oxycblt.musikr.covers.Cover
import org.oxycblt.musikr.covers.CoverResult
import org.oxycblt.musikr.covers.MutableCovers
import org.oxycblt.musikr.fs.FS
import org.oxycblt.musikr.fs.FSUpdate
import org.oxycblt.musikr.fs.File

internal class KnownFS(private val known: List<File>) : FS {
    override suspend fun explore(files: Channel<File>): Deferred<Result<Unit>> {
        for (file in known) {
            files.send(file)
        }
        files.close()
        return CompletableDeferred(Result.success(Unit))
    }

    override fun track(): Flow<FSUpdate> = emptyFlow()
}

/** A cache that never writes, so that a run over possibly outdated files cannot damage it. */
internal class ReadOnlyCache(private val inner: MutableCache) : MutableCache {
    override suspend fun read(file: File) = inner.read(file)

    override suspend fun write(cachedFile: CachedFile) {}

    override suspend fun writeAll(cachedFiles: List<CachedFile>) {}

    override suspend fun cleanup(excluding: List<CachedFile>) {}
}

/**
 * Remembers covers that were already found. Songs of an album tend to share one cover, and checking
 * that it still exists can be slow.
 */
internal class MemoizedCovers<T : Cover>(private val inner: MutableCovers<T>) :
    MutableCovers<T> by inner {
    private val found = ConcurrentHashMap<String, CoverResult<T>>()

    override suspend fun obtain(id: String): CoverResult<T> =
        found[id] ?: inner.obtain(id).also { if (it is CoverResult.Hit) found[id] = it }
}

internal fun <T : Cover> MutableCovers<T>.memoized(): MutableCovers<T> = MemoizedCovers(this)
