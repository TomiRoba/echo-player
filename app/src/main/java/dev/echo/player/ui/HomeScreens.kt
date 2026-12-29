package dev.echo.player.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.delay
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.echo.player.data.MixStore
import dev.echo.player.data.PlayStat
import dev.echo.player.data.Playlist
import dev.echo.player.data.LocalTracks
import dev.echo.player.data.Track
import dev.echo.player.playback.DownloadEntry

// ---------------------------------------------------------------- Listen (home)

/**
 * The picked look of the wave (see WaveArt.kt): calm at rest, bursting when the music starts, then
 * moving with the sound being heard right now.
 */
@Composable
private fun WavePicture(sounding: Boolean, modifier: Modifier = Modifier) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val art = remember { WaveArt(lite = Scenery.weakPhone(context)) }
    val motion = remember { WaveMotion(sounding) }
    // Frame time, so the picture is redrawn while it moves.
    var now by remember { mutableLongStateOf(0L) }
    val playing by rememberUpdatedState(sounding)

    // The analyzer only works while someone looks at the picture.
    androidx.compose.runtime.DisposableEffect(Unit) {
        dev.echo.player.playback.Levels.watchers.incrementAndGet()
        onDispose { dev.echo.player.playback.Levels.watchers.decrementAndGet() }
    }
    LaunchedEffect(Unit) {
        var last = 0L
        while (true) {
            withFrameNanos { frame ->
                val dt = if (last == 0L) 0f else ((frame - last) / 1_000_000_000f).coerceAtMost(0.1f)
                last = frame
                val levels = dev.echo.player.playback.Levels.now()
                motion.step(dt, playing, levels?.let { l -> { band -> l[band] } })
                now = frame
            }
            // Music needs every frame; at rest it's slow enough for ~30 a second, and the phone
            // can rest in between.
            if (!playing && motion.music == 0f) delay(FRAME_GAP_MS)
        }
    }
    val look = WaveStyle.look
    Canvas(modifier.clipToBounds()) {
        @Suppress("UNUSED_EXPRESSION") now
        with(art) { draw(look, motion, Ink.Accent, Ink.palette.light, Ink.Raised) }
    }
}

private const val FRAME_GAP_MS = 25L // plus the wait for the next screen refresh, ~1/30 s

@Composable
fun ListenScreen(
    player: PlayerUiState,
    favorites: List<Track>,
    stats: Map<String, PlayStat>,
    onStartWave: () -> Unit,
    onTogglePlay: () -> Unit,
    onPlay: (List<Track>, Int) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenProfile: () -> Unit,
    showWaveHint: Boolean = true,
    /** "Your mixes" under the wave card; none while there is no store (or too little history). */
    mixes: MixStore? = null,
    onOpenMix: (Int) -> Unit = {},
) {
    val recent = remember(stats) {
        stats.values.sortedByDescending { it.lastPlayed }.filter { it.plays > 0 }.take(12).map { it.track }
    }
    // A track's wave isn't "My wave": the card offers to start that.
    val myWave = player.waveActive && player.waveFrom == null
    val wavePlaying = myWave && player.isPlaying

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(bottom = LocalBottomInset.current),
    ) {
        LargeTitle(S.listen, trailing = {
            // You, then the settings: the two ways out of "Listen", side by side at the top.
            ProfileButton(onOpenProfile)
            SettingsButton(onOpenSettings)
        })
        UpdateNotice()

        Column(
            Modifier
                .padding(horizontal = ScreenPadding)
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(Ink.Raised)
                .border(0.75.dp, Ink.Hairline, RoundedCornerShape(24.dp)),
        ) {
            WavePicture(
                sounding = player.isPlaying,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(200.dp),
            )
            Column(Modifier.padding(start = 24.dp, end = 24.dp, bottom = 24.dp)) {
                Text(S.myWave, style = MaterialTheme.typography.headlineSmall, color = Ink.Text)
                // How the wave works, for the first few launches; after that it's known.
                if (showWaveHint) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        S.waveHint,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Ink.TextSecondary,
                    )
                }
                Spacer(Modifier.height(20.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val label = when {
                        player.waveLoading -> S.picking
                        wavePlaying -> S.pause
                        myWave -> S.resume
                        else -> S.listen
                    }
                    CapsuleButton(
                        text = label,
                        icon = if (wavePlaying) AppIcons.Pause else AppIcons.Play,
                        primary = true,
                        enabled = !player.waveLoading,
                        live = true,
                        onClick = { if (myWave) onTogglePlay() else onStartWave() },
                    )
                    if (player.waveLoading) {
                        Spacer(Modifier.width(16.dp))
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = Ink.TextSecondary)
                    } else if (myWave) {
                        Spacer(Modifier.width(8.dp))
                        CapsuleButton(S.again, null, primary = false, onClick = onStartWave)
                    }
                }
            }
        }

        if (mixes != null) MixesRow(mixes, onOpenMix)

        if (recent.isNotEmpty()) {
            SectionTitle(S.recently)
            LazyRow(
                contentPadding = PaddingValues(horizontal = ScreenPadding),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                itemsIndexed(recent, key = { _, t -> t.id }) { i, track ->
                    Column(
                        Modifier
                            .width(136.dp)
                            .tappable { onPlay(recent, i) },
                    ) {
                        Artwork(track.thumbnail, 136.dp, corner = 12.dp)
                        Spacer(Modifier.height(8.dp))
                        Text(track.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = Ink.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(track.artist, style = MaterialTheme.typography.bodySmall, color = Ink.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }

        Spacer(Modifier.height(24.dp))
    }
}

@Composable
fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleLarge,
        color = Ink.Text,
        modifier = Modifier.padding(start = ScreenPadding, top = 32.dp, bottom = 12.dp),
    )
}

// ---------------------------------------------------------------- Mine

/** Up to four covers in a 2×2 grid, one cover alone, or a quiet glyph when empty. */
@Composable
fun PlaylistCover(playlist: Playlist, size: Dp, modifier: Modifier = Modifier) {
    val covers = playlist.tracks.mapNotNull { it.thumbnail }.distinct()
    val shape = RoundedCornerShape(if (size > 120.dp) 16.dp else 12.dp)
    Box(
        modifier
            .size(size)
            .clip(shape)
            .background(Ink.Surface)
            .border(0.75.dp, Ink.Hairline, shape),
        contentAlignment = Alignment.Center,
    ) {
        when {
            covers.size >= 4 -> Column {
                for (row in 0..1) Row {
                    for (col in 0..1) Artwork(covers[row * 2 + col], size / 2, corner = 0.dp)
                }
            }
            covers.isNotEmpty() -> Artwork(covers.first(), size, corner = 0.dp)
            else -> Icon(AppIcons.Note, null, Modifier.size(size / 3), tint = Ink.TextMuted)
        }
    }
}

@Composable
fun CollectionScreen(
    player: PlayerUiState,
    favorites: List<Track>,
    playlists: List<Playlist>,
    downloads: Map<String, DownloadEntry>,
    actions: TrackActions,
    playlistActions: PlaylistActions,
    onPlay: (List<Track>, Int, Boolean) -> Unit,
    onDownloadAll: (List<Track>) -> Unit,
    onMoveFavorite: (Int, Int) -> Unit,
    /** The open playlist, kept by the caller so a finished import can open its playlist. */
    openId: String?,
    onOpenChange: (String?) -> Unit,
    /** Music files on this phone; null until Echo may look for them. */
    files: List<Track>? = null,
    onLookForFiles: () -> Unit = {},
) {
    val open = playlists.firstOrNull { it.id == openId }

    AnimatedContent(
        targetState = open?.id,
        transitionSpec = {
            if (targetState != null) {
                (slideInHorizontally(Motion.smooth()) { it } + fadeIn(Motion.quick())) togetherWith
                    (slideOutHorizontally(Motion.smooth()) { -it / 4 } + fadeOut(Motion.quick()))
            } else {
                (slideInHorizontally(Motion.smooth()) { -it / 4 } + fadeIn(Motion.quick())) togetherWith
                    (slideOutHorizontally(Motion.smooth()) { it } + fadeOut(Motion.quick()))
            }
        },
        label = "mine",
    ) { id ->
        val playlist = playlists.firstOrNull { it.id == id }
        if (playlist != null) {
            androidx.activity.compose.BackHandler {
                dev.echo.player.Journal.log("назад: закрываю плейлист")
                onOpenChange(null)
            }
            PlaylistScreen(
                playlist = playlist,
                player = player,
                favorites = favorites,
                downloads = downloads,
                actions = actions,
                playlistActions = playlistActions,
                onBack = { onOpenChange(null) },
                onPlay = onPlay,
                onDownloadAll = onDownloadAll,
            )
        } else {
            MineOverview(
                player = player,
                favorites = favorites,
                playlists = playlists,
                downloads = downloads,
                actions = actions,
                onCreatePlaylist = playlistActions.create,
                onOpen = onOpenChange,
                onPlay = onPlay,
                onDownloadAll = onDownloadAll,
                onMoveFavorite = onMoveFavorite,
                files = files,
                onLookForFiles = onLookForFiles,
            )
        }
    }
}

@Composable
private fun MineOverview(
    player: PlayerUiState,
    favorites: List<Track>,
    playlists: List<Playlist>,
    downloads: Map<String, DownloadEntry>,
    actions: TrackActions,
    onCreatePlaylist: () -> Unit,
    onOpen: (String) -> Unit,
    onPlay: (List<Track>, Int, Boolean) -> Unit,
    onDownloadAll: (List<Track>) -> Unit,
    onMoveFavorite: (Int, Int) -> Unit,
    files: List<Track>?,
    onLookForFiles: () -> Unit,
) {
    val favoriteIds = remember(favorites) { favorites.map { it.id }.toSet() }

    Column(Modifier.fillMaxSize()) {
        LargeTitle(S.navMine)
        SwipeSections(listOf(S.playlists, S.favorites, S.downloaded)) { t ->
            when (t) {
                0 -> LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    contentPadding = PaddingValues(start = ScreenPadding, end = ScreenPadding, top = 12.dp, bottom = LocalBottomInset.current + 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    item(key = "new") {
                        Column(Modifier.tappable(onClick = onCreatePlaylist)) {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(1f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .border(0.75.dp, Ink.SurfaceHighest, RoundedCornerShape(12.dp)),
                                contentAlignment = Alignment.Center,
                            ) { Icon(AppIcons.Add, null, Modifier.size(32.dp), tint = Ink.TextSecondary) }
                            Spacer(Modifier.height(8.dp))
                            Text(S.newPlaylist, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = Ink.Text)
                            Text(" ", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    items(playlists, key = { it.id }) { playlist ->
                        Column(
                            Modifier
                                .animateItem()
                                .tappable { onOpen(playlist.id) },
                        ) {
                            BoxWithConstraints { PlaylistCover(playlist, maxWidth) }
                            Spacer(Modifier.height(8.dp))
                            Text(playlist.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = Ink.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(tracksCount(playlist.tracks.size), style = MaterialTheme.typography.bodySmall, color = Ink.TextSecondary)
                        }
                    }
                    if (playlists.isEmpty()) {
                        item(span = { GridItemSpan(2) }) {
                            Text(
                                S.playlistsHint,
                                style = MaterialTheme.typography.bodyMedium,
                                color = Ink.TextMuted,
                            )
                        }
                    }
                }

                2 -> SavedSection(player, favoriteIds, downloads, files, actions, onPlay, onLookForFiles)

                else -> {
                    // Favorites can be put in order by hand: hold a row and drag it.
                    val list = androidx.compose.foundation.lazy.rememberLazyListState()
                    val (order, reorder, reorderable) = rememberTrackOrder(
                        tracks = favorites,
                        list = list,
                        enabled = true,
                        onMove = onMoveFavorite,
                    )
                    val tracks = order
                    val playable = order
                    if (tracks.isEmpty()) {
                        EmptyNote(S.favoritesHint)
                    } else {
                        LazyColumn(
                            Modifier.fillMaxSize().then(reorderable),
                            state = list,
                            contentPadding = PaddingValues(bottom = LocalBottomInset.current + 16.dp),
                        ) {
                            item(key = "actions") {
                                Row(
                                    Modifier.padding(start = ScreenPadding, end = ScreenPadding, top = 8.dp, bottom = 12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    CapsuleButton(S.listen, AppIcons.Play, primary = true, enabled = playable.isNotEmpty()) { onPlay(playable, 0, false) }
                                    CapsuleButton(S.shuffle, AppIcons.Shuffle, primary = false, enabled = playable.isNotEmpty()) { onPlay(playable, 0, true) }
                                    if (favorites.any { !LocalTracks.isLocal(it.id) && downloads[it.id]?.completed != true }) {
                                        Box(
                                            Modifier
                                                .size(44.dp)
                                                .clip(RoundedCornerShape(50))
                                                .background(Ink.SurfaceHigh)
                                                .tappable { onDownloadAll(favorites) },
                                            contentAlignment = Alignment.Center,
                                        ) { Icon(AppIcons.Download, S.downloadAll, Modifier.size(18.dp), tint = Ink.Text) }
                                    }
                                }
                            }
                            itemsIndexed(tracks, key = { _, tr -> tr.id }) { _, track ->
                                TrackRow(
                                    track = track,
                                    current = track.id == player.current?.mediaId,
                                    playing = player.isPlaying,
                                    favorite = track.id in favoriteIds,
                                    download = downloads[track.id],
                                    actions = actions,
                                    modifier = reorderItem(reorder, track.id),
                                    onClick = {
                                        val index = playable.indexOfFirst { it.id == track.id }
                                        if (index >= 0) onPlay(playable, index, false) else onPlay(listOf(track), 0, false)
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * What plays without the internet: tracks downloaded in Echo, then the music files that were on the
 * phone already. Any of them can go to favorites or a playlist from its menu.
 */
@Composable
private fun SavedSection(
    player: PlayerUiState,
    favoriteIds: Set<String>,
    downloads: Map<String, DownloadEntry>,
    files: List<Track>?,
    actions: TrackActions,
    onPlay: (List<Track>, Int, Boolean) -> Unit,
    onLookForFiles: () -> Unit,
) {
    val downloaded = remember(downloads) { downloads.values.map { it.track } }
    // One queue of everything here: after the last download come the files.
    val playable = remember(downloads, files) { downloads.values.filter { it.completed }.map { it.track } + files.orEmpty() }
    val play = { track: Track ->
        val index = playable.indexOfFirst { it.id == track.id }
        if (index >= 0) onPlay(playable, index, false) else onPlay(listOf(track), 0, false)
    }
    // Files may have come or gone while Echo was away; asked again each time this opens.
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        onLookForFiles()
        onPauseOrDispose { }
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = LocalBottomInset.current + 16.dp),
    ) {
        if (playable.isNotEmpty()) item(key = "actions") {
            Row(
                Modifier.padding(start = ScreenPadding, end = ScreenPadding, top = 8.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CapsuleButton(S.listen, AppIcons.Play, primary = true) { onPlay(playable, 0, false) }
                CapsuleButton(S.shuffle, AppIcons.Shuffle, primary = false) { onPlay(playable, 0, true) }
            }
        }
        if (downloaded.isEmpty()) item(key = "hint") {
            Text(
                S.downloadsHint,
                style = MaterialTheme.typography.bodyMedium,
                color = Ink.TextMuted,
                modifier = Modifier.padding(horizontal = ScreenPadding, vertical = 12.dp),
            )
        }
        items(downloaded, key = { it.id }) { track ->
            TrackRow(
                track = track,
                current = track.id == player.current?.mediaId,
                playing = player.isPlaying,
                favorite = track.id in favoriteIds,
                download = downloads[track.id],
                actions = actions,
                onClick = { play(track) },
            )
        }
        item(key = "files") { FilesHeader(files, onLookForFiles) }
        items(files.orEmpty(), key = { it.id }) { track ->
            TrackRow(
                track = track,
                current = track.id == player.current?.mediaId,
                playing = player.isPlaying,
                favorite = track.id in favoriteIds,
                download = null,
                actions = actions,
                onClick = { play(track) },
            )
        }
    }
}

/** "On this phone", and until Echo may look: what it is for and the button that asks. */
@Composable
private fun FilesHeader(files: List<Track>?, onLookForFiles: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var denied by remember { mutableStateOf(false) }
    val ask = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) { yes ->
        denied = !yes
        if (yes) onLookForFiles()
    }
    Column(Modifier.fillMaxWidth().padding(start = ScreenPadding, end = ScreenPadding, top = 20.dp, bottom = 8.dp)) {
        Text(S.deviceMusic, style = MaterialTheme.typography.titleMedium, color = Ink.Text)
        val note = when {
            files == null && denied -> S.deviceMusicDenied
            files == null -> S.deviceMusicHint
            files.isEmpty() -> S.deviceMusicNone
            else -> null
        }
        if (note != null) {
            Spacer(Modifier.height(6.dp))
            Text(note, style = MaterialTheme.typography.bodyMedium, color = Ink.TextMuted)
        }
        if (files == null) {
            Spacer(Modifier.height(12.dp))
            CapsuleButton(if (denied) S.settings else S.deviceMusicFind, AppIcons.Note, primary = false) {
                // Refused for good, Android no longer asks: only its own settings can turn it on.
                if (denied) runCatching {
                    context.startActivity(
                        android.content.Intent(
                            android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            android.net.Uri.fromParts("package", context.packageName, null),
                        ),
                    )
                } else {
                    ask.launch(dev.echo.player.playback.LocalMusic.PERMISSION)
                }
            }
        }
    }
}

/** What can be done with playlists. */
class PlaylistActions(
    val create: () -> Unit,
    val rename: (Playlist) -> Unit,
    val delete: (Playlist) -> Unit,
    val removeTrack: (Playlist, Track) -> Unit,
    val move: (Playlist, from: Int, to: Int) -> Unit,
)

@Composable
private fun PlaylistScreen(
    playlist: Playlist,
    player: PlayerUiState,
    favorites: List<Track>,
    downloads: Map<String, DownloadEntry>,
    actions: TrackActions,
    playlistActions: PlaylistActions,
    onBack: () -> Unit,
    onPlay: (List<Track>, Int, Boolean) -> Unit,
    onDownloadAll: (List<Track>) -> Unit,
) {
    val favoriteIds = remember(favorites) { favorites.map { it.id }.toSet() }
    var menu by remember { mutableStateOf(false) }
    // Hold a track and drag it to put the playlist in order.
    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    val (order, reorder, reorderable) = rememberTrackOrder(
        tracks = playlist.tracks,
        list = list,
        enabled = true,
        onMove = { from, to -> playlistActions.move(playlist, from, to) },
    )

    LazyColumn(
        Modifier.fillMaxSize().then(reorderable),
        state = list,
        contentPadding = PaddingValues(bottom = LocalBottomInset.current + 16.dp),
    ) {
        item(key = "header") {
            Column {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        Modifier
                            .tappable(onClick = onBack)
                            .padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(AppIcons.Back, null, tint = Ink.Text)
                        Text(S.navMine, style = MaterialTheme.typography.bodyLarge, color = Ink.Text)
                    }
                    Spacer(Modifier.weight(1f))
                    Box {
                        Box(Modifier.size(44.dp).tappable { menu = true }, contentAlignment = Alignment.Center) {
                            Icon(AppIcons.MoreHorizontal, S.playlistMenu, tint = Ink.Text)
                        }
                        DropdownMenu(
                            expanded = menu,
                            onDismissRequest = { menu = false },
                            shape = RoundedCornerShape(14.dp),
                            containerColor = Ink.SurfaceHigh,
                        ) {
                            DropdownMenuItem(text = { Text(S.rename, color = Ink.Text) }, onClick = { menu = false; playlistActions.rename(playlist) })
                            DropdownMenuItem(text = { Text(S.downloadAll, color = Ink.Text) }, onClick = { menu = false; onDownloadAll(playlist.tracks) })
                            DropdownMenuItem(text = { Text(S.deletePlaylist, color = Ink.Error) }, onClick = { menu = false; playlistActions.delete(playlist) })
                        }
                    }
                }
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    PlaylistCover(playlist, 216.dp)
                    Spacer(Modifier.height(16.dp))
                    Text(playlist.name, style = MaterialTheme.typography.headlineSmall, color = Ink.Text, modifier = Modifier.padding(horizontal = 32.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        if (playlist.tracks.isEmpty()) S.empty
                        else "${tracksCount(playlist.tracks.size)} · ${formatTotal(playlist.tracks.sumOf { it.durationSec })}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Ink.TextSecondary,
                    )
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CapsuleButton(S.listen, AppIcons.Play, primary = true, enabled = playlist.tracks.isNotEmpty()) { onPlay(playlist.tracks, 0, false) }
                        CapsuleButton(S.shuffle, AppIcons.Shuffle, primary = false, enabled = playlist.tracks.isNotEmpty()) { onPlay(playlist.tracks, 0, true) }
                    }
                    Spacer(Modifier.height(16.dp))
                }
            }
        }
        if (playlist.tracks.isEmpty()) {
            item(key = "empty") {
                Text(
                    S.playlistEmptyHint,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Ink.TextMuted,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 40.dp, vertical = 24.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
        }
        itemsIndexed(order, key = { _, t -> t.id }) { i, track ->
            TrackRow(
                track = track,
                current = track.id == player.current?.mediaId,
                playing = player.isPlaying,
                favorite = track.id in favoriteIds,
                download = downloads[track.id],
                actions = actions,
                modifier = reorderItem(reorder, track.id),
                extraMenu = { close ->
                    DropdownMenuItem(
                        text = { Text(S.removeFromPlaylist, color = Ink.Error) },
                        leadingIcon = { Icon(AppIcons.Close, null, Modifier.size(18.dp), tint = Ink.Error) },
                        onClick = { close(); playlistActions.removeTrack(playlist, track) },
                    )
                },
                onClick = { onPlay(order, i, false) },
            )
        }
    }
}

// ---------------------------------------------------------------- Sheets and dialogs

/**
 * Picks a playlist for [track], or starts a new one with it. A glass sheet at the bottom rather
 * than a centered card: the list can be long, and the thumb is already down there.
 */
@Composable
fun PlaylistPicker(
    track: Track,
    playlists: List<Playlist>,
    onPick: (Playlist) -> Unit,
    onCreate: () -> Unit,
    onDismiss: () -> Unit,
) {
    EchoDialog(title = S.addToPlaylist, subtitle = track.title, onDismiss = onDismiss, sheet = true) {
        PickerRow(onClick = onCreate) {
            Box(
                Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)).border(0.75.dp, Ink.TextMuted.copy(alpha = 0.5f), RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center,
            ) { Icon(AppIcons.Add, null, tint = Ink.Text) }
            Text(S.newPlaylist, color = Ink.Text, modifier = Modifier.padding(start = 12.dp))
        }
        // Takes what height the sheet has left, and scrolls past that.
        LazyColumn(Modifier.weight(1f, fill = false)) {
            items(playlists, key = { it.id }) { playlist ->
                val has = playlist.tracks.any { it.id == track.id }
                PickerRow(onClick = { onPick(playlist) }) {
                    PlaylistCover(playlist, 48.dp)
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(playlist.name, color = Ink.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            if (has) S.alreadyHere else tracksCount(playlist.tracks.size),
                            style = MaterialTheme.typography.bodySmall,
                            color = Ink.TextMuted,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PickerRow(onClick: () -> Unit, content: @Composable () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .tappable(pressed = 0.98f, onClick = onClick)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}

@Composable
fun NameDialog(
    title: String,
    initial: String,
    confirm: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
    /** Under the field: another way to the same end, like importing a playlist by link. */
    extra: (@Composable () -> Unit)? = null,
) {
    var name by remember { mutableStateOf(initial) }
    val submit = { if (name.isNotBlank()) onConfirm(name) }
    EchoDialog(
        title = title,
        onDismiss = onDismiss,
        buttons = {
            CancelButton(onDismiss)
            CapsuleButton(confirm, null, primary = true, enabled = name.isNotBlank(), onClick = submit)
        },
    ) {
        DialogField(value = name, onValueChange = { name = it }, placeholder = S.playlistName, onSubmit = submit)
        if (extra != null) {
            Spacer(Modifier.height(8.dp))
            extra()
        }
    }
}

/** Asks before something that can't be taken back; [danger] makes the confirming capsule red. */
@Composable
fun ConfirmDialog(
    title: String,
    text: String,
    confirm: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    danger: Boolean = false,
) {
    EchoDialog(
        title = title,
        onDismiss = onDismiss,
        buttons = {
            CancelButton(onDismiss)
            CapsuleButton(confirm, null, primary = true, danger = danger, onClick = onConfirm)
        },
    ) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = Ink.TextSecondary)
    }
}

