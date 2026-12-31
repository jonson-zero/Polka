/*
 * Copyright (c) 2026 Auxio Project
 * LiteActivity.kt is part of Auxio.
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

import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Rect
import android.media.audiofx.AudioEffect
import android.os.Bundle
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.graphics.Insets
import androidx.core.graphics.drawable.toDrawable
import androidx.core.view.WindowCompat
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.oxycblt.auxio.Auxio
import org.oxycblt.auxio.AuxioService
import org.oxycblt.auxio.BuildConfig
import org.oxycblt.auxio.IntegerTable
import org.oxycblt.auxio.R
import org.oxycblt.auxio.home.HomeSettings
import org.oxycblt.auxio.home.tabs.Tab
import org.oxycblt.auxio.image.ImageSettings
import org.oxycblt.auxio.image.mainCover
import org.oxycblt.auxio.list.ListSettings
import org.oxycblt.auxio.list.sort.Sort
import org.oxycblt.auxio.music.IndexingState
import org.oxycblt.auxio.music.MusicRepository
import org.oxycblt.auxio.music.MusicType
import org.oxycblt.auxio.music.resolve
import org.oxycblt.auxio.music.resolveNames
import org.oxycblt.auxio.music.smart.SmartPlaylists
import org.oxycblt.auxio.playback.ActionMode
import org.oxycblt.auxio.playback.PlaySong
import org.oxycblt.auxio.playback.PlaybackSettings
import org.oxycblt.auxio.playback.formatDurationMs
import org.oxycblt.auxio.playback.state.DeferredPlayback
import org.oxycblt.auxio.playback.state.PlaybackCommand
import org.oxycblt.auxio.playback.state.PlaybackStateManager
import org.oxycblt.auxio.playback.state.Progression
import org.oxycblt.auxio.playback.state.QueueChange
import org.oxycblt.auxio.playback.state.RepeatMode
import org.oxycblt.auxio.playback.state.ShuffleMode
import org.oxycblt.auxio.rating.RatingsRepository
import org.oxycblt.auxio.search.SearchEngine
import org.oxycblt.auxio.ui.AppIcon
import org.oxycblt.auxio.ui.UISettings
import org.oxycblt.auxio.ui.UISettingsImpl
import org.oxycblt.auxio.util.isNight
import org.oxycblt.auxio.util.showToast
import org.oxycblt.auxio.util.systemBarInsetsCompat
import org.oxycblt.musikr.Album
import org.oxycblt.musikr.Artist
import org.oxycblt.musikr.Genre
import org.oxycblt.musikr.IndexingProgress
import org.oxycblt.musikr.Library
import org.oxycblt.musikr.Music
import org.oxycblt.musikr.MusicParent
import org.oxycblt.musikr.Playlist
import org.oxycblt.musikr.Song
import org.oxycblt.musikr.covers.Cover

internal class AlbumItem(
    val album: Album,
    val title: String,
    val subtitle: String,
    val cover: Cover?,
)

private class TabPage(val type: MusicType, val list: RecyclerView, val label: TextView)

@AndroidEntryPoint
class LiteActivity :
    ComponentActivity(),
    MusicRepository.UpdateListener,
    MusicRepository.IndexingListener,
    PlaybackStateManager.Listener {
    @Inject lateinit var musicRepository: MusicRepository
    @Inject lateinit var playbackManager: PlaybackStateManager
    @Inject lateinit var commandFactory: PlaybackCommand.Factory
    @Inject lateinit var listSettings: ListSettings
    @Inject lateinit var homeSettings: HomeSettings
    @Inject lateinit var searchEngine: SearchEngine
    @Inject lateinit var ratingsRepository: RatingsRepository
    @Inject lateinit var smartPlaylists: SmartPlaylists
    @Inject lateinit var uiSettings: UISettings
    @Inject lateinit var imageSettings: ImageSettings
    @Inject lateinit var playbackSettings: PlaybackSettings

    private lateinit var covers: LiteCovers
    private lateinit var ratings: LiteRatings
    private lateinit var dialogs: LiteDialogs
    private lateinit var rowFactory: LiteRowFactory

    private lateinit var parentList: LiteRowList
    private lateinit var pages: List<TabPage>

    private lateinit var shuffleButton: View
    private lateinit var createButton: View
    private var tab = MusicType.ALBUMS
    private var settings: LiteSettingsView? = null
    private var insets = Insets.NONE
    private lateinit var root: FrameLayout
    private lateinit var style: List<Any>
    private var parent: MusicParent? = null
    private var parentJob: Job? = null
    private var rowsJob: Job? = null
    private var restoredParent: String? = null

    private lateinit var songList: RecyclerView
    private lateinit var emptyText: TextView
    private lateinit var emptyPage: View
    private lateinit var locationsButton: View
    private lateinit var retryButton: View
    private lateinit var playlistFiles: LitePlaylistFiles
    private var wasIndexing = false
    private val updateIndexing = Runnable { updateIndexing() }
    private lateinit var topBar: View
    private lateinit var albumPage: View
    private lateinit var search: LiteSearchView
    private lateinit var bar: PlaybackBar
    private val albumAdapter = AlbumAdapter()
    private val songAdapter = SongAdapter()
    private var tileSize = 0
    private var updateJob: Job? = null
    private var restoredAlbum: String? = null

    private lateinit var content: View
    private lateinit var player: LitePlayerView
    private lateinit var queue: LiteQueueView
    private var isSettingsShown = false
    private var isSearchShown = false
    private var isParentShown = false
    private var isAlbumShown = false
    private var isPlayerShown = false
    private var isQueueShown = false
    private var isResumed = false

    private val goBack =
        object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() =
                when {
                    isQueueShown -> showQueue(false)
                    isPlayerShown -> showPlayer(false)
                    isSettingsShown -> showSettings(false)
                    isAlbumShown -> showAlbum(null)
                    isParentShown -> showParent(null)
                    else -> showSearch(false)
                }
        }

    private val ratingsFolderLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            uri?.let(ratingsRepository::useFolder)
        }

    private val equalizerLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {}

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        // Hilt only injects in onCreate, which runs later.
        val night =
            when (UISettingsImpl(newBase).theme) {
                AppCompatDelegate.MODE_NIGHT_YES -> Configuration.UI_MODE_NIGHT_YES
                AppCompatDelegate.MODE_NIGHT_NO -> Configuration.UI_MODE_NIGHT_NO
                else -> return
            }
        applyOverrideConfiguration(
            Configuration().apply {
                uiMode = night
                // Zero keeps the font scale of the system.
                fontScale = 0f
            },
        )
    }

    private fun setUpStyle() {
        style = readStyle()
        LiteStyle.load(this, uiSettings)
        setTheme(if (isNight) R.style.Theme_Polka_Lite else R.style.Theme_Polka_Lite_Light)
        theme.applyStyle(LiteStyle.accentStyle(uiSettings), true)
        window.setBackgroundDrawable(LiteStyle.background.toDrawable())
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !isNight
            isAppearanceLightNavigationBars = !isNight
        }
    }

    private fun readStyle(): List<Any> =
        listOf(
            uiSettings.theme,
            uiSettings.useBlackTheme,
            uiSettings.accent,
            uiSettings.roundMode,
            imageSettings.forceSquareCovers,
            homeSettings.homeTabs.toList(),
            homeSettings.shouldHideCollaborators,
            homeSettings.albumTiles,
            homeSettings.albumTileColumns,
            homeSettings.albumTileSpacing,
            homeSettings.albumTileCaptions,
            playbackSettings.barAction,
        )

    private fun updateStyle() {
        if (readStyle() != style) recreate()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setUpStyle()
        WindowCompat.setDecorFitsSystemWindows(window, false)

        val config = resources.configuration
        val columns =
            (homeSettings.albumTileColumns * config.screenWidthDp /
                    config.smallestScreenWidthDp.coerceAtLeast(1))
                .coerceAtLeast(homeSettings.albumTileColumns)
        tileSize = resources.displayMetrics.widthPixels / columns
        covers =
            LiteCovers(
                applicationContext,
                lifecycleScope,
                tileSize,
                imageSettings.forceSquareCovers,
            )
        ratings = LiteRatings(this, ratingsRepository)
        playlistFiles =
            LitePlaylistFiles(this, musicRepository, savedInstanceState) { songs, name ->
                dialogs.createPlaylist(songs, name.orEmpty())
            }
        val playerListener = PlayerListener()
        dialogs =
            LiteDialogs(
                this,
                lifecycleScope,
                musicRepository,
                playbackManager,
                ratingsRepository,
                smartPlaylists,
                listSettings,
                playlistFiles,
                playerListener,
            )
        rowFactory = LiteRowFactory(this, listSettings, RowListener())

        parentList = LiteRowList(this, covers, ratings)
        parentList.setBackgroundColor(LiteStyle.background)
        parentList.setShown(false)
        parentList.onSongsMoved = { songs ->
            (parent as? Playlist)?.let { playlist ->
                lifecycleScope.launch(Dispatchers.IO + NonCancellable) {
                    musicRepository.rewritePlaylist(playlist, songs)
                }
            }
        }

        pages =
            homeSettings.homeTabs.filterIsInstance<Tab.Visible>().map { tab ->
                val list =
                    if (tab.type == MusicType.ALBUMS && homeSettings.albumTiles) {
                        createTileList(columns)
                    } else {
                        LiteRowList(this, covers, ratings)
                    }
                TabPage(tab.type, list, createTabLabel(tab.type))
            }
        songList =
            RecyclerView(this).apply {
                layoutManager = LinearLayoutManager(context)
                adapter = songAdapter
                setHasFixedSize(true)
                itemAnimator = null
                clipToPadding = false
                addScrollbar()
                setShown(false)
                // The default pool of 5 views is too small for a whole screen of songs.
                recycledViewPool.setMaxRecycledViews(TYPE_SONG, SONG_POOL_SIZE)
            }
        emptyPage = createEmptyPage()
        bar = PlaybackBar(this)

        topBar = createTopBar()
        val albums =
            FrameLayout(this).apply {
                pages.forEach { addView(it.list, MATCH, MATCH) }
                addView(emptyPage, MATCH, MATCH)
            }
        albumPage =
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                addView(topBar, MATCH, WRAP)
                if (pages.size > 1) addView(createTabs(), MATCH, dp(44))
                addView(albums, LinearLayout.LayoutParams(MATCH, 0, 1f))
            }
        search =
            LiteSearchView(
                this,
                lifecycleScope,
                musicRepository,
                searchEngine,
                covers,
                ratings,
                rowFactory,
            ) {
                showSearch(false)
            }

        val lists =
            FrameLayout(this).apply {
                addView(albumPage, MATCH, MATCH)
                addView(search, MATCH, MATCH)
                addView(parentList, MATCH, MATCH)
                addView(songList, MATCH, MATCH)
            }
        val main =
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                addView(lists, LinearLayout.LayoutParams(MATCH, 0, 1f))
                addView(bar, MATCH, WRAP)
            }
        content = main
        player = LitePlayerView(this, playbackManager, covers, ratings, playerListener)
        queue = LiteQueueView(this, playbackManager, covers) { showQueue(false) }
        root =
            FrameLayout(this).apply {
                addView(main, MATCH, MATCH)
                addView(player, MATCH, MATCH)
                addView(queue, MATCH, MATCH)
            }
        root.setOnApplyWindowInsetsListener { _, insets ->
            val bars = insets.systemBarInsetsCompat
            main.updatePadding(left = bars.left, right = bars.right, bottom = bars.bottom)
            player.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            queue.setInsets(bars.left, bars.top, bars.right, bars.bottom)
            this.insets = Insets.of(bars.left, bars.top, bars.right, bars.bottom)
            settings?.setInsets(bars.left, bars.top, bars.right, bars.bottom)
            topBar.updatePadding(top = bars.top)
            search.setTopInset(bars.top)
            songList.updatePadding(top = bars.top)
            parentList.updatePadding(top = bars.top)
            insets
        }
        setContentView(root)

        restoredAlbum = savedInstanceState?.getString(KEY_ALBUM)
        restoredParent = savedInstanceState?.getString(KEY_PARENT)
        val startTab = savedInstanceState?.getString(KEY_TAB) ?: homeSettings.startTab.name
        showTab((pages.find { it.type.name == startTab } ?: pages.first()).type)
        savedInstanceState
            ?.getInt(KEY_SETTINGS, -1)
            ?.takeIf { it >= 0 }
            ?.let {
                showSettings(true)
                settings?.position = it
            }
        val restoredQuery = savedInstanceState?.getString(KEY_SEARCH)
        search.setShown(restoredQuery != null)
        isSearchShown = restoredQuery != null
        search.query = restoredQuery ?: ""
        showQueue(savedInstanceState?.getBoolean(KEY_QUEUE) == true)
        showPlayer(savedInstanceState?.getBoolean(KEY_PLAYER) == true)
        onBackPressedDispatcher.addCallback(this, goBack)
        musicRepository.addUpdateListener(this)
        musicRepository.addIndexingListener(this)
        if (savedInstanceState != null) {
            // The same intent is delivered again after the activity is recreated.
            intent?.action = Intent.ACTION_MAIN
        }
        playbackManager.addListener(this)
        updateQueue()
        createSongRows()
        lifecycleScope.launch { ratingsRepository.ratings.collect { updateRatings() } }
        lifecycleScope.launch {
            smartPlaylists.playlists
                .map { it?.keys }
                .distinctUntilChanged()
                .collect {
                    rowList(MusicType.PLAYLISTS)?.refresh()
                    search.list.refresh()
                }
        }
        if (savedInstanceState == null) ratingsRepository.refresh()
    }

    private fun createSongRows() {
        var remaining = SONG_POOL_SIZE
        Looper.myQueue().addIdleHandler {
            if (!isDestroyed) {
                songList.recycledViewPool.putRecycledView(
                    songAdapter.createViewHolder(songList, TYPE_SONG),
                )
            }
            --remaining > 0 && !isDestroyed
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        val opened = songAdapter.item.takeIf { isAlbumShown }
        outState.putString(KEY_ALBUM, opened?.album?.uid?.toString() ?: restoredAlbum)
        val openedParent = parent.takeIf { isParentShown }
        outState.putString(KEY_PARENT, openedParent?.uid?.toString() ?: restoredParent)
        outState.putString(KEY_TAB, tab.name)
        if (isSettingsShown) outState.putInt(KEY_SETTINGS, settings?.position ?: 0)
        if (isSearchShown) outState.putString(KEY_SEARCH, search.query)
        playlistFiles.save(outState)
        outState.putBoolean(KEY_PLAYER, isPlayerShown)
        outState.putBoolean(KEY_QUEUE, isQueueShown)
    }

    override fun onResume() {
        super.onResume()
        isResumed = true
        updateActive()
        settings?.refresh()
        updateStyle()

        startService(
            Intent(this, AuxioService::class.java)
                .setAction(AuxioService.ACTION_START)
                .putExtra(AuxioService.INTENT_KEY_START_ID, IntegerTable.START_ID_ACTIVITY),
        )
        if (!handleIntent()) {
            playbackManager.playDeferred(DeferredPlayback.RestoreState(false))
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Handled in onResume, which always follows.
        setIntent(intent)
    }

    private fun handleIntent(): Boolean {
        val intent = intent ?: return false
        val playback =
            when (intent.action) {
                Intent.ACTION_VIEW -> DeferredPlayback.Open(intent.data ?: return false)
                Auxio.INTENT_KEY_SHORTCUT_SHUFFLE -> DeferredPlayback.ShuffleAll
                else -> return false
            }
        // This can run again while the library is still loading. Restoring the last queue then
        // would
        // replace the requested playback.
        if (intent.getBooleanExtra(KEY_INTENT_USED, false)) return true
        intent.putExtra(KEY_INTENT_USED, true)
        playbackManager.playDeferred(playback)
        return true
    }

    override fun onPause() {
        super.onPause()
        isResumed = false
        updateActive()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) AppIcon.applyChosen(this)
    }

    override fun onDestroy() {
        super.onDestroy()
        musicRepository.removeUpdateListener(this)
        musicRepository.removeIndexingListener(this)
        root.removeCallbacks(updateIndexing)
        playbackManager.removeListener(this)
        covers.release()
    }

    override fun onMusicChanges(changes: MusicRepository.Changes) {
        if (changes.deviceLibrary) updateAlbums(isSorted = false)
        if (changes.deviceLibrary || changes.userLibrary) updateRows()
    }

    private fun updateRows(sorted: MusicType? = null) {
        val library = musicRepository.library
        val types = pages.map { it.type }.filter { it != MusicType.ALBUMS }
        rowsJob?.cancel()
        rowsJob = lifecycleScope.launch {
            val rows =
                withContext(Dispatchers.Default) {
                    types.associateWith {
                        if (library == null) listOf() else createRows(it, library)
                    }
                }
            for ((type, typeRows) in rows) {
                rowList(type)?.show(typeRows, keepPosition = type != sorted)
            }
            updateEmptyText()
            if (sorted != null) return@launch
            if (isSearchShown) search.search()
            val opened = if (isParentShown) parent?.uid?.toString() else restoredParent
            parent = null
            if (opened != null && library != null) {
                restoredParent = null
                val uid = Music.UID.fromString(opened)
                val found = uid?.let(musicRepository::find) as? MusicParent
                if (isParentShown && found != null) refreshParent(found) else showParent(found)
            }
            covers.prepare(
                rows[MusicType.ARTISTS].orEmpty().mapNotNull { (it as? LiteRow.Item)?.cover },
                resources.displayMetrics.run { (LiteRowList.ROW_COVER_SIZE_DP * density).toInt() },
            )
        }
    }

    private fun createRows(type: MusicType, library: Library): List<LiteRow> {
        val sort = sortOf(type)
        return when (type) {
            MusicType.SONGS -> sort.songs(library.songs).map { rowFactory.song(it) }
            MusicType.ALBUMS -> sort.albums(library.albums).map { rowFactory.album(it) }
            MusicType.ARTISTS -> {
                val hideCollaborators = homeSettings.shouldHideCollaborators
                sort
                    .artists(library.artists)
                    .filter { !hideCollaborators || it.explicitAlbums.isNotEmpty() }
                    .map(rowFactory::artist)
            }
            MusicType.GENRES -> sort.genres(library.genres).map(rowFactory::genre)
            MusicType.PLAYLISTS -> sort.playlists(library.playlists).map(rowFactory::playlist)
        }
    }

    private fun rowList(type: MusicType) = pages.find { it.type == type }?.list as? LiteRowList

    private fun createEmptyPage(): View {
        fun button(name: Int, onClick: () -> Unit) =
            text(16f, LiteStyle.accent).apply {
                setText(name)
                gravity = Gravity.CENTER
                setPadding(dp(24), dp(14), dp(24), dp(14))
                addTouchFeedback()
                setOnClickListener { onClick() }
            }
        emptyText =
            TextView(this).apply {
                setTextColor(LiteStyle.textDim)
                textSize = 16f
                gravity = Gravity.CENTER
            }
        locationsButton = button(R.string.set_locations) { openDialog(SettingsDialog.LOCATIONS) }
        retryButton = button(R.string.lbl_retry) { musicRepository.requestIndex(true) }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(32), 0, dp(32), 0)
            addView(emptyText, MATCH, WRAP)
            addView(locationsButton, WRAP, WRAP)
            addView(retryButton, WRAP, WRAP)
        }
    }

    // Called on background threads for every loaded song.
    override fun onIndexingStateChanged() {
        root.removeCallbacks(updateIndexing)
        root.postDelayed(updateIndexing, INDEXING_INTERVAL_MS)
    }

    private fun updateIndexing() {
        val state = musicRepository.indexingState
        if (state is IndexingState.Completed) {
            val hasMusic = musicRepository.library?.songs?.isNotEmpty() == true
            if (wasIndexing && state.error != null && hasMusic) {
                showToast(R.string.err_index_failed)
            }
        }
        wasIndexing = state is IndexingState.Indexing
        updateEmptyText()
    }

    private fun updateEmptyText() {
        val library = musicRepository.library
        val state = musicRepository.indexingState
        val error = (state as? IndexingState.Completed)?.error
        val hasMusic = library != null && library.songs.isNotEmpty()
        val isLoading = !hasMusic && (state is IndexingState.Indexing || state == null)
        emptyPage.isVisible =
            library == null ||
                when (tab) {
                    MusicType.SONGS -> library.songs.isEmpty()
                    MusicType.ALBUMS -> library.albums.isEmpty()
                    MusicType.ARTISTS -> library.artists.isEmpty()
                    MusicType.GENRES -> library.genres.isEmpty()
                    MusicType.PLAYLISTS -> library.playlists.isEmpty()
                }
        locationsButton.isVisible = !hasMusic && !isLoading
        retryButton.isVisible = !hasMusic && error != null
        emptyText.text =
            when {
                isLoading -> {
                    val progress = (state as? IndexingState.Indexing)?.progress
                    if (progress is IndexingProgress.Songs && progress.explored > 0) {
                        getString(R.string.lng_indexing) +
                            "\n${progress.loaded} / ${progress.explored}"
                    } else {
                        getString(R.string.lng_indexing)
                    }
                }
                !hasMusic && error != null ->
                    getString(R.string.err_index_failed) + "\n${error.localizedMessage.orEmpty()}"
                !hasMusic -> getString(R.string.lng_choose_music)
                else ->
                    getString(
                        when (tab) {
                            MusicType.SONGS -> R.string.lng_empty_songs
                            MusicType.ALBUMS -> R.string.lng_empty_albums
                            MusicType.ARTISTS -> R.string.lng_empty_artists
                            MusicType.GENRES -> R.string.lng_empty_genres
                            MusicType.PLAYLISTS -> R.string.lng_empty_playlists
                        },
                    )
            }
    }

    private fun updateRatings() {
        songAdapter.notifyDataSetChanged()
        rowList(MusicType.SONGS)?.refresh()
        parentList.refresh()
        search.list.refresh()
        player.updateRating()
    }

    private fun updateAlbums(isSorted: Boolean) {
        val library = musicRepository.library
        val sort = listSettings.albumSort

        updateJob?.cancel()
        updateJob = lifecycleScope.launch {
            val items =
                withContext(Dispatchers.Default) {
                    sort.albums(library?.albums ?: listOf()).map(::createItem)
                }
            albumAdapter.items = items
            albumAdapter.notifyDataSetChanged()
            rowList(MusicType.ALBUMS)
                ?.show(items.map { rowFactory.album(it.album) }, keepPosition = !isSorted)
            updateEmptyText()
            if (isSorted) {
                pages.find { it.type == MusicType.ALBUMS }?.list?.scrollToPosition(0)
            }
            val opened = songAdapter.item
            songAdapter.item = null
            if (isAlbumShown && opened != null) {
                showAlbum(items.find { it.album.uid == opened.album.uid })
            } else if (restoredAlbum != null && items.isNotEmpty()) {
                showAlbum(items.find { it.album.uid.toString() == restoredAlbum })
                restoredAlbum = null
            }
            covers.prepare(items.mapNotNull { it.cover }, tileSize)
        }
    }

    private fun createItem(album: Album) =
        AlbumItem(
            album,
            album.name.resolve(this),
            album.artists.resolveNames(this),
            album.mainCover,
        )

    private fun prepareAlbum(item: AlbumItem) {
        if (songAdapter.item?.album !== item.album) {
            songAdapter.show(item)
        }
        songList.scrollToPosition(0)
    }

    private fun showAlbum(item: AlbumItem?) {
        if (item != null) {
            prepareAlbum(item)
        }
        songList.setShown(item != null)
        isAlbumShown = item != null
        updateActive()
    }

    private fun prepareParent(parent: MusicParent) {
        if (this.parent === parent) {
            parentList.scrollToPosition(0)
            return
        }
        this.parent = parent
        parentJob?.cancel()
        parentList.show(listOf())
        parentJob = lifecycleScope.launch {
            parentList.show(withContext(Dispatchers.Default) { rowFactory.page(parent) })
        }
    }

    private fun refreshParent(parent: MusicParent) {
        this.parent = parent
        parentJob?.cancel()
        parentJob = lifecycleScope.launch {
            parentList.show(
                withContext(Dispatchers.Default) { rowFactory.page(parent) },
                keepPosition = true,
            )
        }
    }

    private fun showParent(parent: MusicParent?) {
        if (parent != null) {
            prepareParent(parent)
        }
        parentList.setShown(parent != null)
        isParentShown = parent != null
        updateActive()
    }

    private fun showTab(tab: MusicType) {
        this.tab = tab
        for (page in pages) {
            page.list.setShown(page.type == tab)
            page.label.setTextColor(
                if (page.type == tab) LiteStyle.accent else LiteStyle.textDim,
            )
            page.label.isSelected = page.type == tab
            if (page.type == tab) {
                // The label has no size before the first layout.
                page.label.post {
                    val margin = page.label.dp(72)
                    page.label.requestRectangleOnScreen(
                        Rect(-margin, 0, page.label.width + margin, page.label.height),
                    )
                }
            }
        }
        shuffleButton.isVisible = tab == MusicType.ALBUMS || tab == MusicType.SONGS
        createButton.isVisible = tab == MusicType.PLAYLISTS
        updateEmptyText()
    }

    private fun createTileList(columns: Int) =
        RecyclerView(this).apply {
            layoutManager =
                GridLayoutManager(context, columns).apply {
                    isUsingSpansToEstimateScrollbarDimensions = true
                }
            adapter = albumAdapter
            setHasFixedSize(true)
            setItemViewCacheSize(columns * 4)
            itemAnimator = null
            clipToPadding = false
            addScrollbar()
        }

    private fun createTabLabel(type: MusicType) =
        text(15f, LiteStyle.textDim).apply {
            setText(type.nameRes)
            gravity = Gravity.CENTER
            addTouchFeedback()
            setOnClickListener { showTab(type) }
        }

    private fun createTabs(): View {
        val labels = LinearLayout(this)
        val isScrolling = pages.size > 3
        for (page in pages) {
            if (isScrolling) {
                page.label.setPadding(labels.dp(12), 0, labels.dp(12), 0)
                labels.addView(page.label, WRAP, MATCH)
            } else {
                labels.addView(page.label, LinearLayout.LayoutParams(0, MATCH, 1f))
            }
        }
        if (!isScrolling) return labels
        return HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = true
            addView(labels, WRAP, MATCH)
        }
    }

    private fun showSettings(isShown: Boolean) {
        val view =
            settings
                ?: LiteSettingsView(this, createSettings(), SettingsListener()).also {
                    it.setInsets(insets.left, insets.top, insets.right, insets.bottom)
                    root.addView(it, MATCH, MATCH)
                    settings = it
                }
        view.setShown(isShown)
        isSettingsShown = isShown
        updateActive()
    }

    private fun openDialog(dialog: SettingsDialog) =
        startActivity(SettingsDialogActivity.intent(this, dialog))

    private fun createSettings(): List<LiteSetting> {
        fun toggle(title: Int, key: Int, default: Boolean, summary: Int? = null) =
            LiteSetting.Toggle(title, key, default, summary)
        fun choice(title: Int, key: Int, entries: Int, values: Int, default: Int) =
            LiteSetting.Choice(
                title,
                key,
                resources.getStringArray(entries).toList(),
                resources.getIntArray(values).toList(),
                resources.getInteger(default),
            )
        fun dialog(title: Int, dialog: SettingsDialog, summary: () -> String = { "" }) =
            LiteSetting.Action(title, summary) { openDialog(dialog) }
        return listOf(
            LiteSetting.Section(R.string.set_ui),
            choice(
                R.string.set_theme,
                R.string.set_key_theme,
                R.array.entries_theme,
                R.array.values_theme,
                R.integer.theme_auto,
            ),
            toggle(
                R.string.set_black_mode,
                R.string.set_key_black_theme,
                false,
            ),
            dialog(R.string.set_accent, SettingsDialog.ACCENT) {
                getString(uiSettings.accent.name)
            },
            dialog(R.string.set_lib_tabs, SettingsDialog.TABS) {
                homeSettings.homeTabs.filterIsInstance<Tab.Visible>().joinToString {
                    getString(it.type.nameRes)
                }
            },
            LiteSetting.Choice(
                R.string.set_start_tab,
                R.string.set_key_start_tab,
                pages.map { getString(it.type.nameRes) },
                pages.map { it.type.intCode },
                MusicType.ALBUMS.intCode,
            ),
            toggle(
                R.string.set_round_mode,
                R.string.set_key_round_mode,
                true,
            ),
            toggle(
                R.string.set_square_covers,
                R.string.set_key_square_covers,
                false,
            ),
            LiteSetting.Choice(
                R.string.set_app_icon,
                R.string.set_key_app_icon,
                AppIcon.entries.map { getString(it.nameRes) },
                AppIcon.entries.map { it.id },
                AppIcon.SHELF.id,
            ),
            LiteSetting.Section(R.string.lbl_albums),
            toggle(
                R.string.set_album_tiles,
                R.string.set_key_album_tiles,
                true,
            ),
            choice(
                R.string.set_album_tile_columns,
                R.string.set_key_album_tile_columns,
                R.array.entries_album_tile_columns,
                R.array.values_album_tile_columns,
                R.integer.album_tile_columns_default,
            ),
            choice(
                R.string.set_album_tile_spacing,
                R.string.set_key_album_tile_spacing,
                R.array.entries_album_tile_spacing,
                R.array.values_album_tile_spacing,
                R.integer.album_tile_spacing_medium,
            ),
            toggle(
                R.string.set_album_tile_captions,
                R.string.set_key_album_tile_captions,
                true,
            ),
            LiteSetting.Section(R.string.set_playback),
            choice(
                R.string.set_play_in_list_with,
                R.string.set_key_play_in_list_with,
                R.array.entries_play_in_list_with,
                R.array.values_play_in_list_with,
                R.integer.play_song_from_all,
            ),
            choice(
                R.string.set_play_in_parent_with,
                R.string.set_key_play_in_parent_with,
                R.array.entries_play_in_parent_with,
                R.array.values_play_in_parent_with,
                R.integer.play_song_none,
            ),
            choice(
                R.string.set_bar_action,
                R.string.set_key_bar_action,
                R.array.entries_bar_action,
                R.array.values_bar_action,
                R.integer.action_mode_next,
            ),
            toggle(
                R.string.set_keep_shuffle,
                R.string.set_key_keep_shuffle,
                true,
            ),
            toggle(
                R.string.set_rewind_prev,
                R.string.set_key_rewind_prev,
                true,
            ),
            toggle(
                R.string.set_repeat_pause,
                R.string.set_key_repeat_pause,
                false,
            ),
            toggle(
                R.string.set_remember_pause,
                R.string.set_key_remember_pause,
                true,
            ),
            toggle(
                R.string.set_headset_autoplay,
                R.string.set_key_headset_autoplay,
                false,
            ),
            toggle(
                R.string.set_block_kde_connect_play,
                R.string.set_key_block_kde_connect_play,
                true,
            ),
            toggle(
                R.string.set_task_exit,
                R.string.set_key_task_exit,
                false,
            ),
            LiteSetting.Section(R.string.set_audio),
            choice(
                R.string.set_replay_gain_mode,
                R.string.set_key_replay_gain,
                R.array.entries_replay_gain,
                R.array.values_replay_gain,
                R.integer.replay_gain_dynamic,
            ),
            dialog(R.string.set_pre_amp, SettingsDialog.PRE_AMP),
            choice(
                R.string.set_audio_decoder,
                R.string.set_key_audio_decoder,
                R.array.entries_audio_decoder,
                R.array.values_audio_decoder,
                R.integer.audio_decoder_android,
            ),
            LiteSetting.Section(R.string.set_library),
            dialog(R.string.set_locations, SettingsDialog.LOCATIONS),
            LiteSetting.Action(
                R.string.set_reindex,
                { "" },
                { reloadMusic(withCache = true) },
            ),
            LiteSetting.Action(
                R.string.set_rescan,
                { getString(R.string.set_rescan_desc) },
                { reloadMusic(withCache = false) },
            ),
            toggle(
                R.string.set_observing,
                R.string.set_key_observing,
                false,
                R.string.set_observing_desc,
            ),
            LiteSetting.Action(
                R.string.set_ratings_folder,
                { "" },
                ::chooseRatingsFolder,
            ),
            dialog(R.string.set_separators, SettingsDialog.SEPARATORS),
            toggle(
                R.string.set_intelligent_sorting,
                R.string.set_key_auto_sort_names,
                true,
            ),
            toggle(
                R.string.set_hide_collaborators,
                R.string.set_key_hide_collaborators,
                false,
            ),
            choice(
                R.string.set_cover_mode,
                R.string.set_key_cover_mode,
                R.array.entries_cover_mode,
                R.array.values_cover_mode,
                R.integer.cover_mode_balanced,
            ),
            LiteSetting.Section(R.string.lbl_about),
            LiteSetting.Action(
                R.string.info_app_name,
                { getString(R.string.lng_about_polka, BuildConfig.VERSION_NAME) },
                {},
            ),
        )
    }

    private fun reloadMusic(withCache: Boolean) {
        musicRepository.requestIndex(withCache)
        showToast(R.string.lng_indexing)
    }

    private fun chooseRatingsFolder() {
        try {
            ratingsFolderLauncher.launch(null)
        } catch (_: ActivityNotFoundException) {
            showToast(R.string.err_no_app)
        }
    }

    private inner class SettingsListener : LiteSettingsView.Listener {
        override fun onCloseSettings() = showSettings(false)

        override fun onSettingChanged(key: Int) {
            // Covers are only stored while music is loaded.
            if (key == R.string.set_key_cover_mode) musicRepository.requestIndex(true)
            updateStyle()
        }
    }

    private fun showSearch(isShown: Boolean) {
        search.setShown(isShown)
        isSearchShown = isShown
        updateActive()
        if (isShown) {
            search.showKeyboard()
        } else {
            search.hideKeyboard()
            search.query = ""
        }
    }

    private fun createTopBar() =
        LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            val searchIcon = ImageView(context)
            searchIcon.scaleType = ImageView.ScaleType.CENTER
            searchIcon.setImageResource(R.drawable.ic_search_24)
            searchIcon.imageTintList = ColorStateList.valueOf(LiteStyle.text)
            val searchText = context.text(17f, LiteStyle.textDim)
            searchText.setText(R.string.lng_search_library)
            val searchButton =
                LinearLayout(context).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(searchIcon, dp(56), dp(56))
                    addView(searchText, LinearLayout.LayoutParams(0, WRAP, 1f))
                    contentDescription = context.getString(R.string.lbl_search)
                    addTouchFeedback()
                    setOnClickListener { showSearch(true) }
                }
            val sort = context.iconButton(R.string.lbl_sort)
            sort.setImageResource(R.drawable.ic_sort_24)
            sort.setOnClickListener { chooseSort() }
            val shuffle = context.iconButton(R.string.lbl_shuffle)
            shuffle.setImageResource(R.drawable.ic_shuffle_off_24)
            shuffle.setOnClickListener {
                dialogs.showShuffleMenu(
                    onSongs = { playShuffled { commandFactory.all(ShuffleMode.ON) } },
                    onAlbums = { playShuffled { commandFactory.shuffledAlbums() } },
                )
            }
            addView(searchButton, LinearLayout.LayoutParams(0, WRAP, 1f))
            addView(sort, dp(56), dp(56))
            addView(shuffle, dp(56), dp(56))
            val create = context.iconButton(R.string.lbl_new_playlist)
            create.setImageResource(R.drawable.ic_add_24)
            create.setOnClickListener { dialogs.addPlaylist() }
            addView(create, dp(56), dp(56))
            val settings = context.iconButton(R.string.set_root_title)
            settings.setImageResource(R.drawable.ic_config_24)
            settings.setOnClickListener { showSettings(true) }
            addView(settings, dp(56), dp(56))

            shuffleButton = shuffle
            createButton = create
        }

    private fun chooseSort() {
        val type = tab
        chooseSort(sortOf(type), SORT_MODES.getValue(type)) { setSort(type, it) }
    }

    private fun sortSongs(parent: MusicParent) {
        when (parent) {
            is Album ->
                chooseSort(
                    listSettings.albumSongSort,
                    listOf(Sort.Mode.ByDisc, Sort.Mode.ByTrack),
                ) {
                    listSettings.albumSongSort = it
                    songAdapter.item?.let(songAdapter::show)
                }
            is Artist ->
                chooseSort(listSettings.artistSongSort, SONG_SORT_MODES - Sort.Mode.ByArtist) {
                    listSettings.artistSongSort = it
                    this.parent?.let(::refreshParent)
                }
            is Genre ->
                chooseSort(listSettings.genreSongSort, SONG_SORT_MODES) {
                    listSettings.genreSongSort = it
                    this.parent?.let(::refreshParent)
                }
            is Playlist ->
                chooseSort(null, SONG_SORT_MODES) {
                    lifecycleScope.launch(Dispatchers.IO + NonCancellable) {
                        musicRepository.rewritePlaylist(parent, it.songs(parent.songs))
                    }
                }
        }
    }

    private fun chooseSort(current: Sort?, modes: List<Sort.Mode>, onChosen: (Sort) -> Unit) {
        val names = modes.map { mode ->
            val name = getString(mode.stringRes)
            when {
                mode != current?.mode || mode is Sort.Mode.Random -> name
                current.direction == Sort.Direction.ASCENDING -> "$name  ↑"
                else -> "$name  ↓"
            }
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.lbl_sort_mode)
            .setSingleChoiceItems(
                names.toTypedArray(),
                modes.indexOf(current?.mode),
            ) { dialog, which ->
                val mode = modes[which]
                val direction =
                    when {
                        mode == current?.mode && current.direction == Sort.Direction.ASCENDING ->
                            Sort.Direction.DESCENDING
                        mode == current?.mode -> Sort.Direction.ASCENDING
                        mode is Sort.Mode.ByName ||
                            mode is Sort.Mode.ByArtist ||
                            mode is Sort.Mode.ByDisc ||
                            mode is Sort.Mode.ByTrack ||
                            mode is Sort.Mode.ByAlbum -> Sort.Direction.ASCENDING
                        else -> Sort.Direction.DESCENDING
                    }
                onChosen(Sort(mode, direction))
                dialog.dismiss()
            }
            .setNegativeButton(R.string.lbl_cancel, null)
            .show()
    }

    private fun sortOf(type: MusicType) =
        when (type) {
            MusicType.SONGS -> listSettings.songSort
            MusicType.ALBUMS -> listSettings.albumSort
            MusicType.ARTISTS -> listSettings.artistSort
            MusicType.GENRES -> listSettings.genreSort
            MusicType.PLAYLISTS -> listSettings.playlistSort
        }

    private fun setSort(type: MusicType, sort: Sort) {
        when (type) {
            MusicType.SONGS -> listSettings.songSort = sort
            MusicType.ALBUMS -> listSettings.albumSort = sort
            MusicType.ARTISTS -> listSettings.artistSort = sort
            MusicType.GENRES -> listSettings.genreSort = sort
            MusicType.PLAYLISTS -> listSettings.playlistSort = sort
        }
        if (type == MusicType.ALBUMS) updateAlbums(isSorted = true) else updateRows(type)
    }

    private fun playShuffled(command: () -> PlaybackCommand?) {
        lifecycleScope.launch { play(withContext(Dispatchers.Default) { command() }) }
    }

    private inner class RowListener : LiteRowFactory.Listener {
        override fun isSmart(playlist: Playlist) =
            smartPlaylists.playlists.value?.containsKey(playlist.uid) == true

        override fun onPrepareAlbum(album: Album) = prepareAlbum(createItem(album))

        override fun onOpenAlbum(album: Album) {
            if (isSearchShown) search.hideKeyboard()
            showAlbum(createItem(album))
        }

        override fun onPrepareParent(parent: MusicParent) = prepareParent(parent)

        override fun onOpenParent(parent: MusicParent) {
            if (isSearchShown) search.hideKeyboard()
            showParent(parent)
        }

        override fun onPlaySong(song: Song, parent: MusicParent?) {
            if (isSearchShown) search.hideKeyboard()
            playSong(song, parent)
        }

        override fun onPlayParent(parent: MusicParent, shuffle: ShuffleMode) =
            play(
                when (parent) {
                    is Artist -> commandFactory.artist(parent, shuffle)
                    is Genre -> commandFactory.genre(parent, shuffle)
                    is Playlist -> commandFactory.playlist(parent, shuffle)
                    else -> null
                },
            )

        override fun onParentMenu(parent: MusicParent) = dialogs.showParentMenu(parent)

        override fun onSongMenu(song: Song, parent: MusicParent?) =
            dialogs.showSongMenu(song, parent)
    }

    private fun showPlayer(isShown: Boolean) {
        if (isShown && isSearchShown) search.hideKeyboard()
        player.setShown(isShown)
        isPlayerShown = isShown
        updateActive()
    }

    private fun showQueue(isShown: Boolean) {
        queue.setShown(isShown)
        isQueueShown = isShown
        updateActive()
    }

    private fun updateActive() {
        player.isActive = isResumed && isPlayerShown && !isQueueShown
        queue.isActive = isResumed && isQueueShown
        content.isInvisible = isPlayerShown || isQueueShown || isSettingsShown
        albumPage.isInvisible = isSearchShown || isParentShown || isAlbumShown
        search.isInvisible = isSearchShown && (isParentShown || isAlbumShown)
        parentList.isInvisible = isParentShown && isAlbumShown
        player.isInvisible = isPlayerShown && isQueueShown
        goBack.isEnabled =
            isQueueShown ||
                isPlayerShown ||
                isSettingsShown ||
                isAlbumShown ||
                isParentShown ||
                isSearchShown
    }

    /**
     * Views that are only moved off-screen stay drawn, so showing them again takes a single frame.
     */
    private fun ViewGroup.setShown(isShown: Boolean) {
        translationX = if (isShown) 0f else HIDDEN_OFFSET
        importantForAccessibility =
            if (isShown) View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
            else View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        descendantFocusability =
            if (isShown) ViewGroup.FOCUS_BEFORE_DESCENDANTS else ViewGroup.FOCUS_BLOCK_DESCENDANTS
    }

    private fun showAlbumOf(song: Song) {
        val item = albumAdapter.items.find { it.album.uid == song.album.uid } ?: return
        if (isSearchShown) search.hideKeyboard()
        showAlbum(item)
        showPlayer(false)
    }

    private inner class PlayerListener : LitePlayerView.Listener, LiteDialogs.Listener {
        override fun onClosePlayer() = showPlayer(false)

        override fun onOpenQueue() = showQueue(true)

        override fun onOpenAlbum(song: Song) = showAlbumOf(song)

        override fun onOpenArtist(song: Song) {
            val artists = song.artists
            if (artists.size == 1) {
                openArtist(artists.first())
                return
            }
            AlertDialog.Builder(this@LiteActivity)
                .setTitle(R.string.lbl_artists)
                .setItems(
                    artists.map { it.name.resolve(this@LiteActivity) }.toTypedArray(),
                ) { _, which ->
                    openArtist(artists[which])
                }
                .show()
        }

        private fun openArtist(artist: Artist) {
            if (isSearchShown) search.hideKeyboard()
            showAlbum(null)
            showParent(artist)
            showPlayer(false)
        }

        override fun onRate(song: Song) = dialogs.rate(song)

        override fun onShuffleMenu() = dialogs.showQueueShuffleMenu()

        override fun onSongMenu(song: Song) = dialogs.showSongMenu(song, isPlayer = true)

        override fun onSortSongs(parent: MusicParent) = sortSongs(parent)

        override fun onOpenEqualizer() {
            val intent =
                Intent(AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL)
                    .putExtra(
                        AudioEffect.EXTRA_AUDIO_SESSION,
                        playbackManager.currentAudioSessionId,
                    )
                    .putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC)
            try {
                // Equalizer apps can only see who opened them if they are started for a result.
                equalizerLauncher.launch(intent)
            } catch (_: ActivityNotFoundException) {
                showToast(R.string.err_no_app)
            }
        }
    }

    override fun onIndexMoved(index: Int) {
        queue.setIndex(index)
        updatePlayback()
    }

    override fun onQueueChanged(queue: List<Song>, index: Int, change: QueueChange) {
        this.queue.change(queue, index, change.instructions)
        updatePlayback()
    }

    override fun onQueueReordered(queue: List<Song>, index: Int, isShuffled: Boolean) =
        updateQueue()

    override fun onNewPlayback(
        parent: MusicParent?,
        queue: List<Song>,
        index: Int,
        isShuffled: Boolean,
    ) = updateQueue()

    override fun onProgressionChanged(progression: Progression) {
        bar.setPlaying(progression.isPlaying)
        player.updateProgression()
    }

    override fun onRepeatModeChanged(repeatMode: RepeatMode) {
        player.updateRepeatMode()
        bar.updateAction()
    }

    override fun onSessionEnded() {
        showQueue(false)
        showPlayer(false)
        updateQueue()
    }

    private fun updateQueue() {
        queue.replace(playbackManager.queue, playbackManager.index)
        updatePlayback()
    }

    private fun updatePlayback() {
        val song = playbackManager.currentSong
        bar.setSong(song)
        bar.setPlaying(playbackManager.progression.isPlaying)
        songAdapter.setCurrent(song)
        bar.updateAction()
        rowList(MusicType.SONGS)?.setCurrent(song)
        parentList.setCurrent(song)
        search.list.setCurrent(song)
        player.update()
    }

    private fun playSong(song: Song, parent: MusicParent?) {
        val shuffle = ShuffleMode.IMPLICIT
        val with =
            if (parent == null) playbackSettings.playInListWith
            else playbackSettings.inParentPlaybackMode
        lifecycleScope.launch {
            val command =
                withContext(Dispatchers.Default) {
                    when (with) {
                        null ->
                            when (parent) {
                                is Artist -> commandFactory.songFromArtist(song, parent, shuffle)
                                is Genre -> commandFactory.songFromGenre(song, parent, shuffle)
                                is Playlist ->
                                    commandFactory.songFromPlaylist(song, parent, shuffle)
                                else -> null
                            }
                        is PlaySong.FromAll -> commandFactory.songFromAll(song, shuffle)
                        is PlaySong.FromAlbum -> null
                        is PlaySong.FromArtist -> {
                            val artist = parent as? Artist ?: song.artists.first()
                            commandFactory.songFromArtist(song, artist, shuffle)
                        }
                        is PlaySong.FromGenre -> {
                            val genre = parent as? Genre ?: song.genres.firstOrNull()
                            genre?.let { commandFactory.songFromGenre(song, it, shuffle) }
                        }
                        is PlaySong.FromPlaylist ->
                            commandFactory.songFromPlaylist(song, with.which, shuffle)
                        is PlaySong.ByItself -> commandFactory.song(song, shuffle)
                    } ?: commandFactory.songFromAlbum(song, shuffle)
                }
            play(command)
            if (playbackManager.currentSong != null) showPlayer(true)
        }
    }

    private fun play(command: PlaybackCommand?) {
        // Playing an empty playlist would clear the current queue.
        if (command == null || command.queue.isEmpty()) return
        playbackManager.play(command)
    }

    private inner class TileHolder(val view: AlbumTileView) : RecyclerView.ViewHolder(view) {
        var item: AlbumItem? = null
        var job: Job? = null

        init {
            view.layoutParams = RecyclerView.LayoutParams(MATCH, WRAP)
            view.setOnClickListener { item?.let(::showAlbum) }
            view.setOnLongClickListener {
                item?.let { dialogs.showParentMenu(it.album) }
                true
            }
            view.onTouched = {
                val list = view.parent as? RecyclerView
                if (list?.scrollState == RecyclerView.SCROLL_STATE_IDLE) {
                    item?.let(::prepareAlbum)
                }
            }
        }

        fun bind(item: AlbumItem) {
            this.item = item
            job?.cancel()
            val cached = item.cover?.let { covers.cached(it, tileSize) }
            view.bind(item.title, item.subtitle, cached)
            if (cached == null && item.cover != null) {
                job = covers.load(item.cover, tileSize, view::setCover)
            }
        }
    }

    private inner class AlbumAdapter : RecyclerView.Adapter<TileHolder>() {
        var items = listOf<AlbumItem>()

        override fun getItemCount() = items.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            TileHolder(
                AlbumTileView(
                    parent.context,
                    homeSettings.albumTileSpacing,
                    homeSettings.albumTileCaptions,
                ),
            )

        override fun onBindViewHolder(holder: TileHolder, position: Int) =
            holder.bind(items[position])
    }

    private inner class SongHolder(val view: SongRowView) : RecyclerView.ViewHolder(view) {
        private val coverSize = view.dp(LiteRowList.ROW_COVER_SIZE_DP)
        private var job: Job? = null
        var song: Song? = null

        init {
            view.layoutParams = RecyclerView.LayoutParams(MATCH, WRAP)
            view.setOnClickListener {
                song?.let { playSong(it, it.album) }
            }
            view.setOnLongClickListener {
                song?.let(dialogs::showSongMenu)
                true
            }
        }

        fun bind(song: Song, isCurrent: Boolean) {
            this.song = song
            job?.cancel()
            val cover = song.mainCover
            val cached = cover?.let { covers.cached(it, coverSize) }
            view.bind(
                song.track?.toString() ?: "",
                song.name.resolve(view.context),
                "${ratings.text(song)}   ${song.durationMs.formatDurationMs(false)}",
                cached ?: cover?.let { covers.cached(it, tileSize) },
                isCurrent,
            )
            if (cached == null && cover != null) {
                job = covers.load(cover, coverSize, view::setCover)
            }
        }
    }

    private inner class HeaderHolder(view: LinearLayout) : RecyclerView.ViewHolder(view) {
        private val cover = LiteCoverView(view.context)
        private val title = view.context.text(20f, LiteStyle.text)
        private val subtitle = view.context.text(14f, LiteStyle.textDim)
        private val size = view.dp(132)
        private var job: Job? = null

        init {
            val space = view.dp(16)
            view.layoutParams = RecyclerView.LayoutParams(MATCH, WRAP)
            view.setPadding(space, space, space, space)
            view.gravity = Gravity.CENTER_VERTICAL
            title.maxLines = 3
            val buttons =
                LinearLayout(view.context).apply {
                    addView(button(R.string.lbl_play, ShuffleMode.OFF))
                    addView(button(R.string.lbl_shuffle, ShuffleMode.ON))
                }
            val info =
                LinearLayout(view.context).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(title)
                    addView(subtitle)
                    addView(buttons)
                }
            view.addView(cover, size, size)
            view.addView(
                info,
                LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = space },
            )
        }

        private fun button(name: Int, mode: ShuffleMode) =
            itemView.context.text(14f, LiteStyle.accent).apply {
                setText(name)
                setPadding(0, dp(14), dp(20), dp(14))
                addTouchFeedback()
                setOnClickListener {
                    songAdapter.item?.let { play(commandFactory.album(it.album, mode)) }
                }
            }

        fun bind(item: AlbumItem) {
            title.text = item.title
            subtitle.text = item.subtitle
            job?.cancel()
            val cached = item.cover?.let { covers.cached(it, tileSize) }
            cover.setCover(cached)
            if (cached == null && item.cover != null) {
                job = covers.load(item.cover, tileSize, cover::setCover)
            }
        }
    }

    private inner class SongAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        var item: AlbumItem? = null
        private var songs = listOf<Song>()
        private var current: Song? = null

        fun show(item: AlbumItem) {
            this.item = item
            songs = listSettings.albumSongSort.songs(item.album.songs)
            notifyDataSetChanged()
        }

        fun setCurrent(song: Song?) {
            if (song == current) return
            val old = songs.indexOf(current)
            current = song
            val new = songs.indexOf(song)
            if (old >= 0) notifyItemChanged(old + 1)
            if (new >= 0) notifyItemChanged(new + 1)
        }

        override fun getItemCount() = if (songs.isEmpty()) 0 else songs.size + 1

        override fun getItemViewType(position: Int) = if (position == 0) TYPE_HEADER else TYPE_SONG

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            if (viewType == TYPE_HEADER) {
                HeaderHolder(LinearLayout(parent.context))
            } else {
                SongHolder(SongRowView(parent.context, parent.dp(LiteRowList.ROW_COVER_SIZE_DP)))
            }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            when (holder) {
                is HeaderHolder -> item?.let(holder::bind)
                is SongHolder -> {
                    val song = songs[position - 1]
                    holder.bind(song, song == current)
                }
            }
        }
    }

    private inner class PlaybackBar(context: Context) : LinearLayout(context) {
        private val coverSize = dp(48)
        private val cover = LiteCoverView(context)
        private val title = context.text(15f, LiteStyle.text)
        private val artist = context.text(13f, LiteStyle.textDim)
        private val playPause = context.iconButton(R.string.desc_play_pause)
        private val actionMode = playbackSettings.barAction
        private val action =
            context.iconButton(
                when (actionMode) {
                    ActionMode.NEXT -> R.string.desc_skip_next
                    ActionMode.REPEAT -> R.string.desc_change_repeat
                    ActionMode.SHUFFLE -> R.string.desc_shuffle
                },
            )
        private var song: Song? = null
        private var job: Job? = null

        init {
            val space = dp(8)
            setPadding(space, space, space, space)
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(LiteStyle.bar)
            val info =
                LinearLayout(context).apply {
                    orientation = VERTICAL
                    addView(title)
                    addView(artist)
                }
            addView(cover, coverSize, coverSize)
            addView(info, LayoutParams(0, WRAP, 1f).apply { marginStart = space })
            addView(playPause, coverSize, coverSize)
            addView(action, coverSize, coverSize)

            playPause.setOnClickListener {
                playbackManager.playing(!playbackManager.progression.isPlaying)
            }
            action.setOnClickListener {
                when (actionMode) {
                    ActionMode.NEXT -> playbackManager.next()
                    ActionMode.REPEAT ->
                        playbackManager.repeatMode(playbackManager.repeatMode.increment())
                    ActionMode.SHUFFLE -> playbackManager.shuffled(!playbackManager.isShuffled)
                }
            }
            if (actionMode == ActionMode.NEXT) {
                action.setOnLongClickListener {
                    playbackManager.nextAlbum()
                    true
                }
            }
            updateAction()
            setOnClickListener { showPlayer(true) }
        }

        fun updateAction() {
            val isOn =
                when (actionMode) {
                    ActionMode.NEXT -> false
                    ActionMode.REPEAT -> playbackManager.repeatMode != RepeatMode.NONE
                    ActionMode.SHUFFLE -> playbackManager.isShuffled
                }
            action.setImageResource(
                when (actionMode) {
                    ActionMode.NEXT -> R.drawable.ic_skip_next_24
                    ActionMode.REPEAT -> playbackManager.repeatMode.icon
                    ActionMode.SHUFFLE ->
                        if (isOn) R.drawable.ic_shuffle_on_24 else R.drawable.ic_shuffle_off_24
                },
            )
            action.imageTintList =
                ColorStateList.valueOf(if (isOn) LiteStyle.accent else LiteStyle.text)
        }

        fun setPlaying(isPlaying: Boolean) =
            playPause.setImageResource(
                if (isPlaying) R.drawable.ic_pause_24 else R.drawable.ic_play_24,
            )

        fun setSong(song: Song?) {
            isVisible = song != null
            if (song == null || song == this.song) return
            val isSameCover = song.mainCover != null && song.mainCover == this.song?.mainCover
            this.song = song
            title.text = song.name.resolve(context)
            artist.text = song.artists.resolveNames(context)
            if (isSameCover) return
            job?.cancel()
            val songCover = song.mainCover
            cover.setCover(songCover?.let { covers.cached(it, coverSize) })
            if (songCover != null) {
                job = covers.load(songCover, coverSize, cover::setCover)
            }
        }
    }

    private companion object {

        const val TYPE_HEADER = 0
        const val TYPE_SONG = 1
        const val SONG_POOL_SIZE = 24
        const val HIDDEN_OFFSET = 100_000f
        const val KEY_SEARCH = "search"
        private val PARENT_SORT_MODES =
            listOf(Sort.Mode.ByName, Sort.Mode.ByDuration, Sort.Mode.ByCount)
        private val SONG_SORT_MODES =
            listOf(
                Sort.Mode.ByName,
                Sort.Mode.ByArtist,
                Sort.Mode.ByAlbum,
                Sort.Mode.ByDate,
                Sort.Mode.ByDuration,
            )
        val SORT_MODES =
            mapOf(
                MusicType.SONGS to
                    listOf(
                        Sort.Mode.ByName,
                        Sort.Mode.ByArtist,
                        Sort.Mode.ByAlbum,
                        Sort.Mode.ByDate,
                        Sort.Mode.ByDuration,
                        Sort.Mode.ByDateAdded,
                    ),
                MusicType.ALBUMS to
                    listOf(
                        Sort.Mode.ByName,
                        Sort.Mode.ByArtist,
                        Sort.Mode.ByDate,
                        Sort.Mode.ByDuration,
                        Sort.Mode.ByCount,
                        Sort.Mode.ByDateAdded,
                        Sort.Mode.Random,
                    ),
                MusicType.ARTISTS to PARENT_SORT_MODES,
                MusicType.GENRES to PARENT_SORT_MODES,
                MusicType.PLAYLISTS to PARENT_SORT_MODES,
            )
        const val KEY_ALBUM = "album"
        const val KEY_PARENT = "parent"
        const val KEY_TAB = "tab"
        const val KEY_SETTINGS = "settings"
        const val KEY_INTENT_USED = BuildConfig.APPLICATION_ID + ".key.INTENT_USED"
        const val INDEXING_INTERVAL_MS = 100L
        const val KEY_PLAYER = "player"
        const val KEY_QUEUE = "queue"
    }
}
