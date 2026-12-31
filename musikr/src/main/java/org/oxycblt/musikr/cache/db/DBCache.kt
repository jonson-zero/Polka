/*
 * Copyright (c) 2025 Auxio Project
 * DBCache.kt is part of Auxio.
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

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.oxycblt.musikr.cache.Audio
import org.oxycblt.musikr.cache.Cache
import org.oxycblt.musikr.cache.CacheResult
import org.oxycblt.musikr.cache.CachedFile
import org.oxycblt.musikr.cache.MutableCache
import org.oxycblt.musikr.fs.AddedMs
import org.oxycblt.musikr.fs.Components
import org.oxycblt.musikr.fs.File
import org.oxycblt.musikr.fs.Path
import org.oxycblt.musikr.fs.Volume
import org.oxycblt.musikr.fs.path.VolumeManager
import org.oxycblt.musikr.metadata.Properties
import org.oxycblt.musikr.tag.parse.ParsedTags

/**
 * An immutable [Cache] backed by an internal Room database.
 *
 * Create an instance with [from].
 */
class DBCache
private constructor(
    private val readDao: CacheReadDao,
    private val volumeManager: VolumeManager?,
) : Cache {
    private var mapping: Map<Uri, CachedFileData>? = null
    private val mappingLock = Mutex()

    private suspend fun mapping() = mappingLock.withLock {
        mapping ?: readDao.selectAllSongs().associateBy { it.uri }.also { mapping = it }
    }

    internal suspend fun invalidate() = mappingLock.withLock { mapping = null }

    internal suspend fun isFileOutdated(file: File): Boolean {
        val row = mapping()[file.uri] ?: return false
        return row.volume != file.path.volume.toKey() ||
            row.path != file.path.components.unixString ||
            row.size != file.size ||
            row.fileMimeType != file.mimeType
    }

    override suspend fun files(): List<File>? {
        val volumeManager = volumeManager ?: return null
        val rows = mapping().values.filter { it.mimeType != null }
        val volumes =
            (volumeManager.getVolumes() + volumeManager.getInternalVolume()).associateBy {
                it.toKey()
            }
        val files = ArrayList<File>(rows.size)
        for (row in rows) {
            // A row from an older version makes the list incomplete.
            val key = row.volume ?: return null
            val path = row.path ?: return null
            // Volumes can be missing if an SD card was removed, no reason to give up over that.
            val volume = volumes[key] ?: volumeFromKey(key) ?: continue
            files.add(
                File(
                    uri = row.uri,
                    path = Path(volume, Components.parseUnix(path)),
                    addedMs = CachedAddedMs(row.addedMs),
                    modifiedMs = row.modifiedMs,
                    mimeType = row.fileMimeType ?: return null,
                    size = row.size ?: return null,
                    parent = null,
                ),
            )
        }
        return files
    }

    private class CachedAddedMs(private val addedMs: Long) : AddedMs {
        override suspend fun resolve() = addedMs
    }

    override suspend fun read(file: File): CacheResult {
        val dbSong = mapping()[file.uri] ?: return CacheResult.Miss(file)
        if (dbSong.modifiedMs != file.modifiedMs) {
            return CacheResult.Stale(file, dbSong.addedMs)
        }
        val song =
            CachedFile(
                file,
                dbSong.mimeType?.let {
                    Audio(
                        Properties(
                            dbSong.mimeType,
                            dbSong.durationMs!!,
                            dbSong.bitrateKbps!!,
                            dbSong.sampleRateHz!!,
                        ),
                        ParsedTags(
                            musicBrainzId = dbSong.musicBrainzId,
                            name = dbSong.name,
                            sortName = dbSong.sortName,
                            durationMs = dbSong.durationMs,
                            track = dbSong.track,
                            disc = dbSong.disc,
                            subtitle = dbSong.subtitle,
                            date = dbSong.date,
                            albumMusicBrainzId = dbSong.albumMusicBrainzId,
                            albumName = dbSong.albumName,
                            albumSortName = dbSong.albumSortName,
                            releaseTypes = dbSong.releaseTypes!!,
                            artistMusicBrainzIds = dbSong.artistMusicBrainzIds!!,
                            artistNames = dbSong.artistNames!!,
                            artistSortNames = dbSong.artistSortNames!!,
                            albumArtistMusicBrainzIds = dbSong.albumArtistMusicBrainzIds!!,
                            albumArtistNames = dbSong.albumArtistNames!!,
                            albumArtistSortNames = dbSong.albumArtistSortNames!!,
                            genreNames = dbSong.genreNames!!,
                            replayGainTrackAdjustment = dbSong.replayGainTrackAdjustment,
                            replayGainAlbumAdjustment = dbSong.replayGainAlbumAdjustment,
                        ),
                        coverId = dbSong.coverId,
                    )
                },
                addedMs = dbSong.addedMs,
            )
        return CacheResult.Hit(song)
    }

    companion object {
        /**
         * Create a new instance of [DBCache] from the given [context].
         *
         * This instance should be a singleton, since it implicitly holds a Room database. As a
         * result, you should only create EITHER a [DBCache] or a [MutableDBCache].
         *
         * @param context The context to use to create the Room database.
         * @return A new instance of [DBCache].
         */
        fun from(context: Context) = from(CacheDatabase.from(context), VolumeManager.from(context))

        internal fun from(db: CacheDatabase, volumeManager: VolumeManager) =
            DBCache(db.readDao(), volumeManager)

        internal fun from(readDao: CacheReadDao, volumeManager: VolumeManager? = null) =
            DBCache(readDao, volumeManager)
    }
}

/**
 * A mutable [Cache] backed by an internal Room database.
 *
 * Create an instance with [from].
 */
class MutableDBCache
private constructor(private val inner: DBCache, private val writeDao: CacheWriteDao) :
    MutableCache {
    override suspend fun read(file: File) = inner.read(file)

    override suspend fun files() = inner.files()

    override suspend fun write(cachedFile: CachedFile) {
        writeDao.updateSong(cachedFile.toDbData())
    }

    override suspend fun writeAll(cachedFiles: List<CachedFile>) {
        for (chunk in cachedFiles.chunked(BATCH_SIZE)) {
            writeDao.updateSongs(chunk.map { it.toDbData() })
        }
    }

    override suspend fun cleanup(excluding: List<CachedFile>) {
        // Cache hits are never written again, so bring their file information up to date here.
        writeAll(excluding.filter { inner.isFileOutdated(it.file) })
        writeDao.deleteExcludingUris(excluding.mapTo(mutableSetOf()) { it.file.uri.toString() })
        inner.invalidate()
    }

    companion object {
        /**
         * Create a new instance of [MutableDBCache] from the given [context].
         *
         * This instance should be a singleton, since it implicitly holds a Room database. As a
         * result, you should only create EITHER a [DBCache] or a [MutableDBCache].
         *
         * @param context The context to use to create the Room database.
         * @return A new instance of [MutableDBCache].
         */
        fun from(context: Context): MutableDBCache {
            val db = CacheDatabase.from(context)
            return MutableDBCache(DBCache.from(db, VolumeManager.from(context)), db.writeDao())
        }

        internal fun from(inner: DBCache, writeDao: CacheWriteDao) = MutableDBCache(inner, writeDao)

        private const val BATCH_SIZE = 500
    }
}

private fun CachedFile.toDbData() =
    CachedFileData(
        uri = file.uri,
        modifiedMs = file.modifiedMs,
        addedMs = addedMs,
        mimeType = audio?.properties?.mimeType,
        durationMs = audio?.properties?.durationMs,
        bitrateKbps = audio?.properties?.bitrateKbps,
        sampleRateHz = audio?.properties?.sampleRateHz,
        musicBrainzId = audio?.tags?.musicBrainzId,
        name = audio?.tags?.name,
        sortName = audio?.tags?.sortName,
        track = audio?.tags?.track,
        disc = audio?.tags?.disc,
        subtitle = audio?.tags?.subtitle,
        date = audio?.tags?.date,
        albumMusicBrainzId = audio?.tags?.albumMusicBrainzId,
        albumName = audio?.tags?.albumName,
        albumSortName = audio?.tags?.albumSortName,
        releaseTypes = audio?.tags?.releaseTypes,
        artistMusicBrainzIds = audio?.tags?.artistMusicBrainzIds,
        artistNames = audio?.tags?.artistNames,
        artistSortNames = audio?.tags?.artistSortNames,
        albumArtistMusicBrainzIds = audio?.tags?.albumArtistMusicBrainzIds,
        albumArtistNames = audio?.tags?.albumArtistNames,
        albumArtistSortNames = audio?.tags?.albumArtistSortNames,
        genreNames = audio?.tags?.genreNames,
        replayGainTrackAdjustment = audio?.tags?.replayGainTrackAdjustment,
        replayGainAlbumAdjustment = audio?.tags?.replayGainAlbumAdjustment,
        coverId = audio?.coverId,
        volume = file.path.volume.toKey(),
        path = file.path.components.unixString,
        size = file.size,
        fileMimeType = file.mimeType,
    )

private const val KEY_INTERNAL = "internal"
private const val KEY_EXTERNAL = "external:"
private const val KEY_THIRD_PARTY = "uri:"

private fun Volume.toKey() =
    when (this) {
        is Volume.Internal -> KEY_INTERNAL
        is Volume.External -> KEY_EXTERNAL + id
        is Volume.ThirdParty -> KEY_THIRD_PARTY + uri
    }

/** Third-party volumes are not listed by the system, so they are rebuilt from the key alone. */
private fun volumeFromKey(key: String) =
    if (key.startsWith(KEY_THIRD_PARTY)) {
        Volume.ThirdParty(Uri.parse(key.substring(KEY_THIRD_PARTY.length)))
    } else {
        null
    }
