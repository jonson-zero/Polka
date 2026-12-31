/*
 * Copyright (c) 2024 Auxio Project
 * AlbumEditionsTest.kt is part of Auxio.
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
 
package org.oxycblt.musikr.graph

import io.mockk.mockk
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.oxycblt.musikr.Music
import org.oxycblt.musikr.fs.Components
import org.oxycblt.musikr.fs.Format
import org.oxycblt.musikr.fs.Path
import org.oxycblt.musikr.fs.Volume
import org.oxycblt.musikr.tag.Date
import org.oxycblt.musikr.tag.Disc
import org.oxycblt.musikr.tag.Name
import org.oxycblt.musikr.tag.Placeholder
import org.oxycblt.musikr.tag.ReleaseType
import org.oxycblt.musikr.tag.ReplayGainAdjustment
import org.oxycblt.musikr.tag.interpret.Naming
import org.oxycblt.musikr.tag.interpret.PreAlbum
import org.oxycblt.musikr.tag.interpret.PreArtist
import org.oxycblt.musikr.tag.interpret.PreArtistsFrom
import org.oxycblt.musikr.tag.interpret.PreGenre
import org.oxycblt.musikr.tag.interpret.PreSong
import org.oxycblt.musikr.util.update

class AlbumEditionsTest {
    private val volume = mockk<Volume.Internal>()

    @Test
    fun editions_sameTracksInTwoFolders_split() {
        val original = folder("Band/(2008) Album", 1..29, year = 2008)
        val reissue = folder("Band/(2013) Album (Reissue)", 1..23, year = 2013, album = "album")
        val graph = graph(reissue + original)

        assertEquals(
            setOf(setOf("Band/(2008) Album"), setOf("Band/(2013) Album (Reissue)")),
            graph.folders(),
        )
        assertEquals(2, graph.albumVertex.map { it.preAlbum.uid }.toSet().size)
        graph.albumVertex.forEach { album ->
            album.songVertices.forEach { assertEquals(album, it.albumVertex) }
        }
        assertEquals(graph.albumVertex.toSet(), graph.artistVertex.single().albumVertices)
    }

    @Test
    fun editions_uids_doNotDependOnOrder() {
        val songs = folder("Band/A", 1..5) + folder("Band/B", 1..9) + folder("Band/C", 1..7)
        fun uids(songs: List<PreSong>) =
            graph(songs).albumVertex.associate {
                it.songVertices.first().preSong.path.directory.name to it.preAlbum.uid
            }

        assertEquals(3, uids(songs).size)
        assertEquals(uids(songs), uids(songs.reversed()))
    }

    @Test
    fun editions_firstEdition_keepsAlbumUid() {
        val only = graph(folder("Band/A", 1..5)).albumVertex.single().preAlbum.uid
        val both = graph(folder("Band/A", 1..5) + folder("Band/B", 1..5)).albumVertex

        assertEquals(only, both.first { it.preAlbum.edition == null }.preAlbum.uid)
        assertNotEquals(only, both.first { it.preAlbum.edition != null }.preAlbum.uid)
    }

    @Test
    fun editions_sameMusicBrainzId_getOwnUids() {
        val id = UUID(1, 2)
        val songs = folder("Band/A", 1..5, id = id) + folder("Band/B", 1..5, id = id)

        assertEquals(2, graph(songs).albumVertex.map { it.preAlbum.uid }.toSet().size)
    }

    @Test
    fun editions_taggedDiscs_stayTogether() {
        val songs = folder("Band/Album/One", 1..8, disc = 1) + folder("Band/Album/Two", 1..10, 2)

        assertEquals(1, graph(songs).albumVertex.size)
    }

    @Test
    fun editions_untaggedDiscFolders_stayTogether() {
        for ((first, second) in
            listOf(
                "Band/Album/CD1" to "Band/Album/CD2",
                "Band/Album/Disc 1. Moon" to "Band/Album/Disc 2. Death",
                "Band/Live CD1 (1991)" to "Band/Live CD2 (1991)",
                "Band/Альбом/[Диск 1]" to "Band/Альбом/[Диск 2]",
            )) {
            assertEquals(
                first,
                1,
                graph(folder(first, 1..8) + folder(second, 1..8)).albumVertex.size,
            )
        }
    }

    @Test
    fun editions_ofSeveralDiscs_split() {
        val songs =
            folder("Band/Old/CD1", 1..8, 1) +
                folder("Band/Old/CD2", 1..8, 2) +
                folder("Band/New/CD1", 1..8, 1) +
                folder("Band/New/CD2", 1..8, 2)

        assertEquals(
            setOf(setOf("Band/Old/CD1", "Band/Old/CD2"), setOf("Band/New/CD1", "Band/New/CD2")),
            graph(songs).folders(),
        )
    }

    @Test
    fun editions_differentTracks_stayTogether() {
        assertEquals(1, graph(folder("A", 1..4) + folder("B", 5..9)).albumVertex.size)
        assertEquals(
            1,
            graph(folder("A", listOf(null)) + folder("B", listOf(null))).albumVertex.size,
        )
    }

    private fun MusicGraph.folders() =
        albumVertex
            .map { album ->
                album.songVertices.map { it.preSong.path.directory.components.unixString }.toSet()
            }
            .toSet()

    private fun graph(songs: List<PreSong>) =
        MusicGraph.builder().apply { songs.forEach(::add) }.build()

    private fun folder(
        path: String,
        tracks: Iterable<Int?>,
        disc: Int? = null,
        year: Int? = null,
        album: String = "Album",
        id: UUID? = null,
    ) = tracks.map { track ->
        val uid = Music.UID.auxio(Music.UID.Item.SONG) { update("$path/$track") }
        val naming = Naming.simple()
        val artists = listOf(PreArtist(null, naming.name("Band", null), "Band"))
        PreSong(
            v363Uid = uid,
            v400Uid = uid,
            v401Uid = uid,
            musicBrainzId = null,
            name = naming.name("Song $track", null),
            rawName = "Song $track",
            track = track,
            disc = disc?.let { Disc(it, null) },
            date = year?.let { Date.from(it) },
            uri = mockk(),
            path = Path(volume, Components.parseUnix("$path/$track.mp3")),
            format = Format.MPEG3,
            size = 1,
            durationMs = 1,
            bitrateKbps = 1,
            sampleRateHz = 1,
            replayGainAdjustment = ReplayGainAdjustment(null, null),
            modifiedMs = 1,
            addedMs = 1,
            cover = null,
            preAlbum =
                PreAlbum(
                    id,
                    naming.name(album, null),
                    album,
                    ReleaseType.Album(null),
                    PreArtistsFrom.Album(artists),
                ),
            preArtists = artists,
            preGenres = listOf(PreGenre(Name.Unknown(Placeholder.GENRE), null)),
        )
    }
}
