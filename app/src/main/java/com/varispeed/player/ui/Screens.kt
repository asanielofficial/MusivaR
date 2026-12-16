package com.varispeed.player.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.runtime.key
import androidx.compose.ui.platform.LocalDensity
import com.varispeed.player.data.RuleList
import com.varispeed.player.data.ruleListSongs
import com.varispeed.player.data.ruleSummary
import com.varispeed.player.data.SmartKind
import com.varispeed.player.data.splitArtists
import com.varispeed.player.data.smartList
import com.varispeed.player.data.TIDY_KINDS
import com.varispeed.player.data.incompleteAlbumSongs
import com.varispeed.player.data.similarTo
import com.varispeed.player.data.matchesAll
import com.varispeed.player.data.normalizeForSearch
import com.varispeed.player.data.queryTokens
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import com.varispeed.player.app
import com.varispeed.player.data.PlaylistEntity
import com.varispeed.player.data.Song
import com.varispeed.player.tags.TagEdit
import com.varispeed.player.data.StatsEntity
import kotlinx.coroutines.launch

enum class Kind { Album, Artist, Genre, Folder, Playlist, Smart }

data class Detail(val kind: Kind, val key: String, val title: String)

class SongActions(
    val playNext: (Song) -> Unit,
    val enqueue: (Song) -> Unit,
    val addToPlaylist: (Song) -> Unit,
    val editTags: (Song) -> Unit,
    val batchTags: (List<Song>) -> Unit,
    val matchOnline: (List<Song>) -> Unit = {},
    val fileOp: (FileOp) -> Unit = {},
)

private data class Group(
    val key: String, val title: String, val subtitle: String, val art: Song?,
    val songs: List<Song> = emptyList(),
    /** What the list is sorted and lettered by (albums: album artist, then album). */
    val sortKey: String = title.lowercase(),
) {
    val searchKey: String = normalizeForSearch("$title $subtitle")
}

/** The tabs to show: [order] (comma-separated tab numbers) without the [hidden] ones, and without Search in offline mode. Never empty. */
internal fun visibleTabs(order: String, hidden: String, offline: Boolean): List<Int> {
    val all = (0..6).toList()
    val first = order.split(',').mapNotNull { it.trim().toIntOrNull() }.filter { it in all }.distinct()
    val ordered = first + all.filter { it !in first }
    val off = hidden.split(',').mapNotNull { it.trim().toIntOrNull() }.toSet()
    return ordered.filter { it !in off && !(offline && it == 6) }.ifEmpty { listOf(0) }
}

private data class NavItem(val label: String, val icon: ImageVector)

private val NAV = listOf(
    NavItem("Songs", Icons.Filled.MusicNote),
    NavItem("Albums", Icons.Filled.Album),
    NavItem("Artists", Icons.Filled.Person),
    NavItem("Genres", Icons.Filled.Category),
    NavItem("Folders", Icons.Filled.Folder),
    NavItem("Playlists", Icons.AutoMirrored.Filled.QueueMusic),
    NavItem("Search", Icons.Filled.Language),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppRoot(vm: LibraryViewModel, ui: PlayerUi, hasPermission: Boolean, onRequestPermission: () -> Unit) {
    val ctx = LocalContext.current
    val player = ctx.app.player
    val tracker = ctx.app.tracker
    val queueStore = ctx.app.queueStore
    val themeStore = ctx.app.themeStore
    val luna = LocalLuna.current

    val localSongs by vm.songs.collectAsState()
    val loading by vm.loading.collectAsState()
    val stats by vm.stats.collectAsState()
    val favoriteKeys = LocalContext.current.app.favorites.keys
    val playlists by vm.playlists.collectAsState()

    val settings = ctx.app.settings
    val offline = settings.offlineMode
    // Which tabs show and in what order (Settings → Appearance → Tabs). `tab` below is always the tab's own number (0 Songs … 6 Search).
    val shown = visibleTabs(settings.tabOrder, settings.tabHidden, offline)
    val nav = shown.map { NAV[it] }
    // Saved online songs are part of the library; in the folder tree they sit under a virtual "Online music" folder, one subfolder per artist.
    val folderRoot = remember(localSongs) { commonRoot(localSongs) }
    val onlineTracks = ctx.app.onlineLibrary.tracks.toList()
    val songs = remember(localSongs, onlineTracks, offline, folderRoot) {
        if (offline) localSongs
        else {
            val extra = onlineTracks.filter { it.localPath == null }.map { t ->
                val s = t.toSong()
                s.copy(folder = "$folderRoot/Online music/" + s.artist.ifBlank { "Unknown artist" }.replace('/', '-'))
            }
            if (extra.isEmpty()) localSongs else localSongs + extra
        }
    }
    LaunchedEffect(songs) {
        ctx.app.queues.setSongs(songs)
        // Wait for the device's own songs: saved queues are mostly files, and restoring against a list that only holds
        // saved online songs would load a cut-down queue (and then save that over the real one).
        if (localSongs.isNotEmpty() && settings.resumeQueue) queueStore.restore(songs)
    }
    val currentSongs by rememberUpdatedState(songs)
    LaunchedEffect(Unit) {
        // A library with no files of its own (online songs only) never gets past the check above, so try again shortly.
        kotlinx.coroutines.delay(4000)
        if (settings.resumeQueue && currentSongs.isNotEmpty()) queueStore.restore(currentSongs)
    }

    var tab by rememberSaveable { mutableIntStateOf(settings.startTab.let { if (it in shown) it else shown.first() }) }
    LaunchedEffect(shown) { if (tab !in shown) tab = shown.first() }
    var stack by remember { mutableStateOf(listOf<Detail>()) }
    var showPlayer by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showStats by remember { mutableStateOf(false) }
    var showDownloads by remember { mutableStateOf(false) }
    var pickFor by remember { mutableStateOf<Song?>(null) }
    var fileOpReq by remember { mutableStateOf<FileOp?>(null) }
    var editing by remember { mutableStateOf<Song?>(null) }
    var batch by remember { mutableStateOf<List<Song>?>(null) }
    var matchSongs by remember { mutableStateOf<List<Song>?>(null) }
    var showArtistRank by remember { mutableStateOf(false) }
    val downloads = ctx.app.downloads
    // A saved download or a link shared into the app.
    LaunchedEffect(downloads.libraryVersion) { if (downloads.libraryVersion > 0) vm.refresh() }
    LaunchedEffect(downloads.pendingUrl, offline) { if (downloads.pendingUrl != null && !offline) showDownloads = true }
    // One search box per tab; each keeps its text when you switch tabs.
    var albumQuery by rememberSaveable { mutableStateOf("") }
    var artistQuery by rememberSaveable { mutableStateOf("") }
    var genreQuery by rememberSaveable { mutableStateOf("") }
    var folderQuery by rememberSaveable { mutableStateOf("") }
    var playlistQuery by rememberSaveable { mutableStateOf("") }
    var folderCur by rememberSaveable { mutableStateOf("") }
    // With the keyboard open, hide the player/tab bar so the list gets the room and nothing floats over the keys.
    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0

    val toast: (String) -> Unit = { Toast.makeText(ctx, it, Toast.LENGTH_LONG).show() }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) vm.exportBackup(uri, toast)
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importBackup(uri, toast)
    }

    val playList: (List<Song>, Int) -> Unit = { list, index ->
        if (list.isNotEmpty()) ctx.app.startPlayback(list.map { it.toMediaItem() }, index)
    }
    ctx.app.pendingStart?.let { ps ->
        AlertDialog(
            onDismissRequest = { ctx.app.pendingStart = null },
            title = { Text("A queue is already playing") },
            text = { Text("Start this in a new queue (the current one stays in your queues), or replace the current queue?") },
            confirmButton = { AppButton(onClick = { ctx.app.pendingStart = null; ctx.app.beginPlayback(ps.items, ps.index, fresh = true) }, tonal = true) { Text("New queue") } },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppButton(onClick = { ctx.app.pendingStart = null }) { Text("Cancel") }
                    AppButton(onClick = { ctx.app.pendingStart = null; ctx.app.beginPlayback(ps.items, ps.index, fresh = false) }) { Text("Replace") }
                }
            },
        )
    }
    // A widget button: open Now Playing, or start shuffle all / the daily mix / favorites once the library is loaded.
    val launch = ctx.app.pendingLaunch
    LaunchedEffect(launch, songs) {
        when (launch) {
            null -> {}
            "now" -> { if (player.mediaItemCount > 0) showPlayer = true; ctx.app.pendingLaunch = null }
            else -> if (songs.isNotEmpty()) {
                val list = when (launch) {
                    "shuffle" -> songs.filter { !it.isOnline }
                    "daily" -> smartList(SmartKind.DailyMix, songs, stats, favoriteKeys)
                    "favorites" -> songs.filter { it.statsKey in favoriteKeys }
                    else -> emptyList()
                }
                if (list.isNotEmpty()) {
                    player.shuffleModeEnabled = launch != "daily"
                    playList(list, if (launch == "daily") 0 else (0 until list.size).random())
                } else android.widget.Toast.makeText(ctx, if (launch == "favorites") "No favorites yet" else "Nothing to play", android.widget.Toast.LENGTH_SHORT).show()
                ctx.app.pendingLaunch = null
            }
        }
    }
    val locate = ctx.app.pendingLocate
    LaunchedEffect(locate) {
        if (locate != null) {
            tab = 4; stack = emptyList(); showPlayer = false
            folderCur = if (locate.startsWith(folderRoot)) locate else folderRoot
            ctx.app.pendingLocate = null
        }
    }
    val actions = remember {
        SongActions(
            playNext = { s ->
                if (player.mediaItemCount == 0) playList(listOf(s), 0)
                else com.varispeed.player.playback.QueueOps.insert(ctx.app.player, listOf(s.toMediaItem()), true)
            },
            enqueue = { s ->
                if (player.mediaItemCount == 0) playList(listOf(s), 0)
                else com.varispeed.player.playback.QueueOps.insert(ctx.app.player, listOf(s.toMediaItem()), false)
            },
            addToPlaylist = { pickFor = it },
            editTags = { editing = it },
            batchTags = { batch = it },
            matchOnline = { matchSongs = it },
            fileOp = { fileOpReq = it },
        )
    }

    // Lowest priority: in the folder tree, Back goes up one folder.
    BackHandler(enabled = tab == 4 && stack.isEmpty() && folderCur.length > folderRoot.length) {
        folderCur = folderCur.substringBeforeLast('/', folderRoot)
    }
    BackHandler(enabled = stack.isNotEmpty()) { stack = stack.dropLast(1) }
    BackHandler(enabled = showPlayer) { showPlayer = false }
    BackHandler(enabled = showStats) { showStats = false }
    BackHandler(enabled = showSettings) { showSettings = false }
    BackHandler(enabled = editing != null) { editing = null }

    Box(Modifier.fillMaxSize()) {
        AppBackground {
            Scaffold(
                containerColor = Color.Transparent,
                contentColor = MaterialTheme.colorScheme.onBackground,
                topBar = {
                    TopAppBar(
                        title = { Text("MusivaR", style = titleTextStyle()) },
                        actions = {
                            if (!offline) TitleIconButton(onClick = { showDownloads = true }) { Icon(Icons.Filled.Download, "Download music") }
                            TitleIconButton(onClick = { showSettings = true }) { Icon(Icons.Filled.Settings, "Settings") }
                        },
                        colors = if (luna.enabled) {
                            TopAppBarDefaults.topAppBarColors(
                                containerColor = Color.Transparent, scrolledContainerColor = Color.Transparent,
                                titleContentColor = luna.titleText, actionIconContentColor = luna.titleText,
                            )
                        } else {
                            TopAppBarDefaults.topAppBarColors()
                        },
                        modifier = Modifier.titleBar(),
                    )
                },
                contentWindowInsets = if (imeVisible) WindowInsets.ime else ScaffoldDefaults.contentWindowInsets,
                bottomBar = {
                    if (!imeVisible) Column {
                        if (settings.showMiniPlayer) MiniPlayer(ui) { showPlayer = true }
                        if (luna.enabled) {
                            LunaTabBar(nav.map { it.label }, nav.map { it.icon }, shown.indexOf(tab).coerceAtLeast(0), themeStore.theme.tabLabels) { i -> tab = shown[i]; stack = emptyList() }
                        } else {
                            NavigationBar {
                                nav.forEachIndexed { i, item ->
                                    NavigationBarItem(
                                        selected = tab == shown[i],
                                        onClick = { tab = shown[i]; stack = emptyList() },
                                        icon = { Icon(item.icon, item.label) },
                                        label = if (themeStore.theme.tabLabels) ({ Text(item.label) }) else null,
                                    )
                                }
                            }
                        }
                    }
                },
            ) { padding ->
                Box(
                    Modifier
                        .padding(padding)
                        .fillMaxSize()
                        .padding(if (luna.enabled) 6.dp else 0.dp)
                        .sunkenPanel()
                        .padding(if (luna.enabled) 2.dp else 0.dp),
                ) {
                    when {
                        tab == 6 && !offline -> OnlineSearchTab(ctx.app.onlineSearch)

                        !hasPermission -> Column(
                            Modifier.fillMaxSize().padding(24.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text("Allow access to your music files to build your library.")
                            AppButton(onClick = onRequestPermission, Modifier.padding(top = 16.dp), tonal = true) { Text("Grant access") }
                        }

                        stack.isNotEmpty() -> key(stack.size, stack.last()) {
                            DetailScreen(
                                detail = stack.last(), songs = songs, stats = stats, vm = vm, actions = actions,
                                onBack = { stack = stack.dropLast(1) }, playList = playList, player = player,
                            )
                        }

                        loading && songs.isEmpty() ->
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { AppSpinner() }

                        else -> when (tab) {
                            0 -> SongsTab(songs, stats, actions, playList)
                            1 -> GroupList(
                                remember(songs) {
                                    songs.groupBy { it.albumId }.map { (id, l) ->
                                        val aa = l.firstOrNull { it.albumArtist.isNotBlank() }?.albumArtist ?: l.first().artist
                                        Group(
                                            id.toString(), l.first().album,
                                            "$aa · " + (l.maxOf { it.year }.takeIf { it > 0 }?.let { "$it · " } ?: "") + "${l.size} songs", l.first(),
                                            l.sortedWith(compareBy({ it.disc }, { it.trackNo }, { it.path })),
                                            normalizeForSearch(aa) + "\u0000" + normalizeForSearch(l.first().album),
                                        )
                                    }.sortedBy { it.sortKey }
                                },
                                query = albumQuery, onQuery = { albumQuery = it }, noun = "albums", actions = actions, playList = playList,
                                tab = "albums", fields = ALBUM_FIELDS, stats = stats,
                            ) { g -> stack = stack + Detail(Kind.Album, g.key, g.title) }

                            2 -> GroupList(
                                remember(songs) {
                                    songs.groupBy { it.artist }.map { (a, l) -> Group(a, a, "${l.size} songs", l.first(), l.sortedBy { it.path }) }
                                        .sortedBy { it.title.lowercase() }
                                },
                                query = artistQuery, onQuery = { artistQuery = it }, noun = "artists", actions = actions, playList = playList,
                                tab = "artists", fields = ARTIST_FIELDS, stats = stats,
                            ) { g -> stack = stack + Detail(Kind.Artist, g.key, g.title) }

                            3 -> GroupList(
                                remember(songs) {
                                    songs.groupBy { it.genre.trim() }.map { (g, l) ->
                                        Group(g, g.ifEmpty { "Unknown genre" }, "${l.size} songs", l.first(), l.sortedWith(compareBy({ it.artist.lowercase() }, { it.album.lowercase() }, { it.trackNo })))
                                    }.sortedWith(compareBy({ it.key.isEmpty() }, { it.title.lowercase() })) // unknown last
                                },
                                query = genreQuery, onQuery = { genreQuery = it }, noun = "genres", actions = actions, playList = playList,
                                tab = "genres", fields = GENRE_FIELDS, stats = stats,
                            ) { g -> stack = stack + Detail(Kind.Genre, g.key, g.title) }

                            4 -> FoldersTab(
                                songs, stats, actions, playList,
                                root = folderRoot, current = folderCur, onOpen = { folderCur = it },
                                query = folderQuery, onQuery = { folderQuery = it },
                                onFileOp = { fileOpReq = it },
                            )

                            else -> PlaylistsTab(
                                playlists, vm, playlistQuery, { playlistQuery = it }, toast,
                                onSmart = { k -> stack = stack + Detail(Kind.Smart, k.name, k.label) },
                                onRuleList = { l -> stack = stack + Detail(Kind.Smart, "rule:" + l.id, l.name) },
                                onStats = { showStats = true },
                                onArtistRank = { showArtistRank = true },
                                songs = songs,
                                playlistPaths = vm.playlistPaths.collectAsState().value, stats = stats,
                                onMatchAll = { matchSongs = it },
                            ) { p -> stack = stack + Detail(Kind.Playlist, p.id.toString(), p.name) }
                        }
                    }
                }
            }
        }

        if (showPlayer) {
            NowPlaying(
                ui, tracker,
                onSaveQueue = { name ->
                    val paths = List(player.mediaItemCount) { player.getMediaItemAt(it).mediaId }
                    vm.savePlaylist(name, paths)
                    toast("Saved \"$name\" (${paths.size} songs)")
                },
                onOpenArtist = { name -> stack = stack + Detail(Kind.Artist, name, name); showPlayer = false },
                onOpenAlbum = { id, name -> stack = stack + Detail(Kind.Album, id.toString(), name); showPlayer = false },
                onAddToPlaylist = { path -> songs.firstOrNull { it.path == path }?.let { pickFor = it } },
                onEditTags = { path -> songs.firstOrNull { it.path == path }?.let { editing = it } },
                onMoreLikeThis = { path ->
                    songs.firstOrNull { it.path == path }?.let { seed ->
                        val more = similarTo(seed, songs, stats, favoriteKeys)
                        if (more.isEmpty()) toast("No similar songs found (needs matching artist or genre tags)")
                        else {
                            com.varispeed.player.playback.QueueOps.insert(ctx.app.player, more.map { it.toMediaItem() }, true)
                            toast("Added ${more.size} similar songs after this one")
                        }
                    }
                },
                onReplaceCover = { path, bytes, whole ->
                    songs.firstOrNull { it.path == path }?.let { song ->
                        val targets = if (whole) songs.filter { it.albumId == song.albumId } else emptyList()
                        vm.saveTags(song, TagEdit().apply { art = bytes }, targets) { toast(it) }
                    }
                },
            ) { showPlayer = false }
        }

        if (showArtistRank) {
            MostPlayedArtistsDialog(
                songs, stats, onDismiss = { showArtistRank = false },
                onOpenArtist = { name -> showArtistRank = false; stack = stack + Detail(Kind.Artist, name, name) },
            )
        }

        FileOpHost(fileOpReq, songs, vm, toast) { fileOpReq = null }
        ConvertProgressHost()

        batch?.let { list ->
            BatchTagDialog(
                count = list.size,
                onApply = { artist, album, albumArtist, genre, year, done -> vm.saveTagsBatch(list, artist, album, albumArtist, genre, year, done) },
                onDismiss = { batch = null },
                toast = toast,
            )
        }

        editing?.let { song ->
            TagEditorScreen(
                song = song,
                albumSongs = remember(songs, song) { songs.filter { it.albumId == song.albumId } },
                onSave = { edit, targets, done -> vm.saveTags(song, edit, targets, done) },
                onBack = { editing = null },
                onMatch = { list -> editing = null; matchSongs = list },
            )
        }

        matchSongs?.let { list ->
            MatchScreen(
                songs = list,
                onApply = { edits, done -> vm.applyEdits(edits, done) },
                onClose = { matchSongs = null },
            )
        }

        if (showDownloads) DownloadsScreen(onBack = { showDownloads = false })

        if (showStats) {
            StatsScreen(
                songs, stats, onPlay = { list, i -> playList(list, i) }, onBack = { showStats = false },
                onOpenArtist = { name -> showStats = false; stack = stack + Detail(Kind.Artist, name, name) },
            )
        }

        if (showSettings) {
            SettingsScreen(
                store = themeStore,
                songCount = songs.size,
                onRescan = { vm.refresh() },
                onExport = { exportLauncher.launch("musivar-backup.json") },
                onImport = { importLauncher.launch(arrayOf("application/json", "*/*")) },
                onBack = { showSettings = false },
            )
        }
    }

    pickFor?.let { song ->
        PlaylistPickerDialog(
            playlists = playlists,
            onPick = { vm.addToPlaylist(it.id, song); pickFor = null },
            onCreate = { name -> vm.createPlaylist(name, song); pickFor = null },
            onDismiss = { pickFor = null },
        )
    }
}

@Composable
private fun SongsTab(
    songs: List<Song>,
    stats: Map<String, StatsEntity>,
    actions: SongActions,
    playList: (List<Song>, Int) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val sortH = rememberSort("songs", Sort(SortField.Title, true))
    val sort = sortH.value

    val shown = remember(songs, query, sort, stats) {
        val tokens = queryTokens(query)
        val filtered = if (tokens.isEmpty()) songs else songs.filter { matchesAll(it.searchKey, tokens) }
        sortSongs(filtered, sort, stats)
    }
    // The A-Z strip only fits a list that runs A to Z.
    val indexKey: ((Song) -> String)? = if (!sort.asc) null else when (sort.field) {
        SortField.Title -> Song::title
        SortField.Artist -> Song::artist
        SortField.Album -> Song::album
        else -> null
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            SearchField(query, { query = it }, "Search ${songs.size} songs", Modifier.weight(1f))
            SortButton(sort, SONG_FIELDS, Modifier.padding(start = 8.dp)) { sortH.set(it) }
        }
        SongList(
            shown, stats, actions, Modifier.weight(1f), indexKey = indexKey,
            resetKey = query to sort, onPlay = { playList(shown, it) }, info = { songInfo(it, sort.field, stats) },
        )
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun GroupList(
    all: List<Group>,
    query: String,
    onQuery: (String) -> Unit,
    noun: String,
    actions: SongActions,
    playList: (List<Song>, Int) -> Unit,
    tab: String,
    fields: List<SortField>,
    stats: Map<String, StatsEntity>,
    onClick: (Group) -> Unit,
) {
    val sortH = rememberSort(tab, Sort(SortField.Name, true))
    val sort = sortH.value
    var picked by remember(all) { mutableStateOf(setOf<String>()) }
    val state = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val showArt = LocalContext.current.app.settings.showArt
    val settingsArt = LocalContext.current.app.settings.artSize
    val groups = remember(all, query, sort, stats) {
        val tokens = queryTokens(query)
        val f = if (tokens.isEmpty()) all else all.filter { matchesAll(it.searchKey, tokens) }
        sortByGroup(f, sort, { it.sortKey }, { it.songs }, stats)
    }
    val byName = sort.field == SortField.Name && sort.asc
    val firstIndex = remember(groups, byName) { if (byName) buildLetterIndex(groups.map { it.sortKey }) else emptyMap() }
    LaunchedEffect(query) { state.scrollToItem(0) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            SearchField(query, onQuery, "Search ${all.size} $noun", Modifier.weight(1f))
            SortButton(sort, fields, Modifier.padding(start = 8.dp)) { sortH.set(it) }
        }
        if (groups.isEmpty()) NoMatches()
        Box(Modifier.weight(1f)) {
        LazyColumn(
            Modifier.fillMaxSize(), state = state,
            contentPadding = PaddingValues(end = if (groups.size > 40 && byName) 22.dp else 0.dp),
        ) {
            items(groups, key = { it.key }) { g ->
                ListItem(
                    headlineContent = { Text(g.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingContent = {
                        Column {
                            Text(g.subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            InfoLine(groupInfo(g.songs, sort.field, stats))
                        }
                    },
                    leadingContent = if (showArt) ({ g.art?.let { ArtImage("alb${it.albumId}", it.uri, it.folder, settingsArt.dp) } }) else null,
                    colors = rowColors(),
                    modifier = Modifier
                        .rowDensity()
                        .background(if (g.key in picked) LocalLuna.current.p.selection.copy(alpha = 0.35f) else Color.Transparent)
                        .combinedClickable(
                            onClick = { if (picked.isNotEmpty()) picked = if (g.key in picked) picked - g.key else picked + g.key else onClick(g) },
                            onLongClick = { picked = if (g.key in picked) picked - g.key else picked + g.key },
                        ),
                )
            }
        }
        if (groups.size > 40 && byName) {
            AlphaIndex(firstIndex, Modifier.fillMaxSize()) { idx -> scope.launch { state.scrollToItem(idx) } }
        }
        if (picked.isNotEmpty()) {
            val chosen = groups.filter { it.key in picked }
            SelectionBar(
                label = "${chosen.size}", songs = chosen.flatMap { it.songs }, actions = actions, playList = playList,
                onAll = { picked = if (picked.size < groups.size) groups.map { it.key }.toSet() else emptySet() },
                onClear = { picked = emptySet() },
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
        }
    }
}

@Composable
private fun PlaylistsTab(
    all: List<PlaylistEntity>,
    vm: LibraryViewModel,
    query: String,
    onQuery: (String) -> Unit,
    toast: (String) -> Unit,
    onSmart: (SmartKind) -> Unit,
    onRuleList: (RuleList) -> Unit,
    onStats: () -> Unit,
    onArtistRank: () -> Unit,
    songs: List<Song>,
    playlistPaths: Map<Long, List<String>>,
    stats: Map<String, StatsEntity>,
    onMatchAll: (List<Song>) -> Unit,
    onOpen: (PlaylistEntity) -> Unit,
) {
    val sortH = rememberSort("playlists", Sort(SortField.Name, true))
    val sort = sortH.value
    var sub by rememberSaveable { mutableIntStateOf(0) } // 0 Playlists, 1 Stats, 2 Tidy
    var creating by remember { mutableStateOf(false) }
    val tokens = queryTokens(query)
    val ruleStore = LocalContext.current.app.ruleLists
    var editingRule by remember { mutableStateOf<Pair<RuleList, Boolean>?>(null) }
    var deletingRule by remember { mutableStateOf<RuleList?>(null) }
    val favKeys = LocalContext.current.app.favorites.keys
    val myLists = ruleStore.lists.filter { tokens.isEmpty() || matchesAll(normalizeForSearch(it.name), tokens) }
    var deleting by remember { mutableStateOf<PlaylistEntity?>(null) }
    var exporting by remember { mutableStateOf<PlaylistEntity?>(null) }
    val plSongs = remember(playlistPaths, songs) {
        val byPath = songs.associateBy { it.path }
        playlistPaths.mapValues { e -> e.value.mapNotNull { byPath[it] } }
    }
    val playlists = remember(all, query, sort, playlistPaths, songs, stats) {
        val f = if (tokens.isEmpty()) all else all.filter { matchesAll(normalizeForSearch(it.name), tokens) }
        val byPath = songs.associateBy { it.path }
        val of = HashMap<Long, List<Song>>()
        f.forEach { p -> of[p.id] = playlistPaths[p.id].orEmpty().mapNotNull { byPath[it] } }
        // "Date created" is the order playlists were made in (their id); the other fields come from the songs inside.
        if (sort.field == SortField.Created) (if (sort.asc) f.sortedBy { it.id } else f.sortedByDescending { it.id })
        else sortByGroup(f, sort, { it.name }, { of[it.id].orEmpty() }, stats)
    }
    val statKinds = setOf(SmartKind.MostPlayed, SmartKind.RecentlyPlayed, SmartKind.NeverPlayed)
    fun smartIn(group: List<SmartKind>) =
        if (tokens.isEmpty()) group else group.filter { matchesAll(normalizeForSearch(it.label), tokens) }
    val smart = remember(query) { smartIn(SmartKind.entries.filter { it !in statKinds && it !in TIDY_KINDS }) } // Favorites first
    val statSmart = remember(query) { smartIn(SmartKind.entries.filter { it in statKinds }) }
    val tidySmart = remember(query) { smartIn(SmartKind.entries.filter { it in TIDY_KINDS }) }
    val tidyCounts = remember(songs, sub) { if (sub != 2) emptyMap() else TIDY_KINDS.associateWith { smartList(it, songs, emptyMap()).size } }
    val incomplete = remember(songs, sub) { if (sub != 2) emptyList() else incompleteAlbumSongs(songs) }
    val showStatsRow = tokens.isEmpty() || matchesAll("listening stats", tokens)

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importPlaylist(uri, toast)
    }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/x-mpegurl")) { uri ->
        val p = exporting
        exporting = null
        if (uri != null && p != null) vm.exportPlaylist(p.id, uri, toast)
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            SearchField(query, onQuery, when (sub) { 0 -> "Search playlists"; 1 -> "Search stats"; else -> "Search tidy lists" }, Modifier.weight(1f))
            if (sub == 0) SortButton(sort, PLAYLIST_FIELDS, Modifier.padding(start = 8.dp)) { sortH.set(it) }
            if (sub == 0) AppButton(onClick = { creating = true }, Modifier.padding(start = 8.dp)) { Text("+ New") }
        }
        AppTabs(listOf("Playlists", "Stats", "Tidy"), sub, { sub = it })
        if (sub == 0) Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppButton(onClick = {
                importLauncher.launch(arrayOf("audio/x-mpegurl", "audio/mpegurl", "application/x-mpegurl", "application/vnd.apple.mpegurl", "text/*", "*/*"))
            }) { Text("Import M3U…") }
            AppButton(onClick = { editingRule = RuleList(ruleStore.newId(), "") to true }) { Text("+ Smart playlist") }
        }
        if (sub == 0 && all.isEmpty() && tokens.isEmpty()) Text("No playlists yet. Tap + New, import an M3U, or use a song's menu → Add to playlist.", Modifier.padding(16.dp))
        LazyColumn(Modifier.weight(1f)) {
            if (sub == 2 && tokens.isEmpty()) item(key = "match-all") {
                val albums = incomplete.map { it.albumId }.distinct().size
                ListItem(
                    headlineContent = { Text("Match incomplete albums online") },
                    supportingContent = { Text(if (albums == 0) "Every album has year, genre and album artist" else "$albums album${if (albums == 1) "" else "s"} missing a year, genre or album artist; you review each before anything is written", maxLines = 2) },
                    leadingContent = { Icon(Icons.Filled.AutoAwesome, null, tint = MaterialTheme.colorScheme.primary) },
                    colors = rowColors(),
                    modifier = Modifier.clickable { if (albums == 0) toast("Nothing to match") else onMatchAll(incomplete) },
                )
            }
            if (sub == 0) items(myLists, key = { "rule-" + it.id }) { l ->
                val n = remember(songs, stats, favKeys, l) { ruleListSongs(l, songs, stats, favKeys).size }
                ListItem(
                    headlineContent = { Text(l.name) },
                    supportingContent = { Text("$n songs · ${ruleSummary(l)}", maxLines = 2) },
                    leadingContent = { Icon(Icons.Filled.AutoAwesome, null, tint = MaterialTheme.colorScheme.primary) },
                    trailingContent = {
                        Row {
                            IconButton(onClick = { editingRule = l to false }) { Icon(Icons.Filled.Edit, "Edit rules") }
                            IconButton(onClick = { deletingRule = l }) { Icon(Icons.Filled.Delete, "Delete smart playlist") }
                        }
                    },
                    colors = rowColors(),
                    modifier = Modifier.clickable { onRuleList(l) },
                )
            }
            items(when (sub) { 0 -> smart; 1 -> statSmart; else -> tidySmart }, key = { "smart-" + it.name }) { k ->
                ListItem(
                    headlineContent = { Text(k.label) },
                    supportingContent = { Text(if (sub == 2) "${k.blurb} · ${tidyCounts[k] ?: 0}" else k.blurb, maxLines = 2) },
                    leadingContent = {
                        val icon = when (k) {
                            SmartKind.Favorites -> Icons.Filled.Star
                            in statKinds -> Icons.Filled.BarChart
                            in TIDY_KINDS -> Icons.Filled.CleaningServices
                            else -> Icons.Filled.AutoAwesome
                        }
                        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
                    },
                    colors = rowColors(),
                    modifier = Modifier.clickable { onSmart(k) },
                )
            }
            if (sub == 1 && statSmart.isEmpty() && !showStatsRow) item(key = "nomatch-stats") { NoMatches() }
            if (sub == 1 && showStatsRow) item(key = "artist-rank") {
                ListItem(
                    headlineContent = { Text("Most played artists") },
                    supportingContent = { Text("Ranking with each artist's share, all time or recent", maxLines = 1) },
                    leadingContent = { Icon(Icons.Filled.BarChart, null, tint = MaterialTheme.colorScheme.primary) },
                    colors = rowColors(),
                    modifier = Modifier.clickable { onArtistRank() },
                )
            }
            if (sub == 1 && showStatsRow) item(key = "stats") {
                ListItem(
                    headlineContent = { Text("Listening stats") },
                    supportingContent = { Text("Totals, last 14 days, top songs, artists and albums", maxLines = 1) },
                    leadingContent = { Icon(Icons.Filled.BarChart, null, tint = MaterialTheme.colorScheme.primary) },
                    colors = rowColors(),
                    modifier = Modifier.clickable { onStats() },
                )
            }
            if (sub == 0 && all.isNotEmpty() && playlists.isEmpty()) item(key = "nomatch") { NoMatches() }
            items(if (sub == 0) playlists else emptyList(), key = { it.id }) { p ->
                ListItem(
                    headlineContent = { Text(p.name) },
                    supportingContent = if (sort.field == SortField.Name) null else ({ InfoLine(if (sort.field == SortField.Created) null else groupInfo(plSongs[p.id].orEmpty(), sort.field, stats)) }),
                    leadingContent = { Icon(Icons.AutoMirrored.Filled.QueueMusic, null) },
                    trailingContent = {
                        Row {
                            IconButton(onClick = { exporting = p; exportLauncher.launch(p.name.replace('/', '-') + ".m3u") }) {
                                Icon(Icons.Filled.FileUpload, "Export as M3U")
                            }
                            IconButton(onClick = { deleting = p }) { Icon(Icons.Filled.Delete, "Delete playlist") }
                        }
                    },
                    colors = rowColors(),
                    modifier = Modifier.clickable { onOpen(p) },
                )
            }
        }
    }
    editingRule?.let { (l, isNew) ->
        RuleListEditor(l, isNew, onSave = { ruleStore.upsert(it); editingRule = null }, onDismiss = { editingRule = null })
    }
    deletingRule?.let { l ->
        AlertDialog(
            onDismissRequest = { deletingRule = null },
            title = { Text("Delete \"${l.name}\"?") },
            text = { Text("Only the rules are removed; your songs stay.") },
            confirmButton = { AppButton(onClick = { ruleStore.remove(l.id); deletingRule = null }) { Text("Delete") } },
            dismissButton = { AppButton(onClick = { deletingRule = null }) { Text("Cancel") } },
        )
    }
    if (creating) NameDialog("New playlist", onConfirm = { vm.createPlaylist(it); creating = false }, onDismiss = { creating = false })
    deleting?.let { p ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete \"${p.name}\"?") },
            text = { Text("The songs themselves are not deleted.") },
            confirmButton = { AppButton(onClick = { vm.deletePlaylist(p.id); deleting = null }) { Text("Delete") } },
            dismissButton = { AppButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun DetailScreen(
    detail: Detail,
    songs: List<Song>,
    stats: Map<String, StatsEntity>,
    vm: LibraryViewModel,
    actions: SongActions,
    onBack: () -> Unit,
    playList: (List<Song>, Int) -> Unit,
    player: Player,
) {
    var removeFromBase: ((Int) -> Unit)? = null
    val favs = LocalContext.current.app.favorites.keys
    val seps = LocalContext.current.app.settings.artistSeparators
    val base: List<Song> = when (detail.kind) {
        Kind.Album -> remember(songs, detail) {
            songs.filter { it.albumId.toString() == detail.key }.sortedWith(compareBy({ it.disc }, { it.trackNo }, { it.title.lowercase() }))
        }
        Kind.Artist -> remember(songs, detail, seps) {
            songs.filter { it.artist == detail.key || splitArtists(it.artist, seps).contains(detail.key) }.sortedWith(compareBy({ it.album.lowercase() }, { it.trackNo }))
        }
        Kind.Genre -> remember(songs, detail) {
            songs.filter { it.genre.trim() == detail.key }.sortedWith(compareBy({ it.artist.lowercase() }, { it.album.lowercase() }, { it.trackNo }))
        }
        Kind.Folder -> remember(songs, detail) {
            songs.filter { it.folder == detail.key }.sortedBy { it.path.lowercase() }
        }
        Kind.Smart -> if (detail.key.startsWith("rule:")) {
            val rl = LocalContext.current.app.ruleLists.byId(detail.key.removePrefix("rule:").toLongOrNull() ?: -1)
            remember(songs, stats, favs, rl) { if (rl == null) emptyList() else ruleListSongs(rl, songs, stats, favs) }
        } else remember(songs, if (detail.key == SmartKind.DailyMix.name) null else stats, detail, favs) { smartList(SmartKind.valueOf(detail.key), songs, stats, favs) }
        Kind.Playlist -> {
            val entries by remember(detail) { vm.playlistEntries(detail.key.toLong()) }.collectAsState(emptyList())
            val present = entries.filter { it.song != null }
            removeFromBase = { i -> vm.removeFromPlaylist(present[i].itemId) }
            present.map { it.song!! }
        }
    }

    var query by rememberSaveable { mutableStateOf("") }
    // Indices into [base] that match; kept so "remove from playlist" still hits the right entry while filtered.
    val shownIdx = remember(base, query) {
        val tokens = queryTokens(query)
        if (tokens.isEmpty()) base.indices.toList() else base.indices.filter { matchesAll(base[it].searchKey, tokens) }
    }
    var detailSort by remember(detail) { mutableStateOf<Sort?>(null) }
    val ds = detailSort
    val list = remember(base, shownIdx, ds, stats) {
        val l = shownIdx.map { base[it] }
        if (ds == null || detail.kind == Kind.Playlist) l else sortSongs(l, ds, stats)
    }
    val removeAction: ((Int) -> Unit)? = removeFromBase?.let { r -> { i: Int -> r(shownIdx[i]) } }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            Column(Modifier.weight(1f)) {
                Text(detail.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    if (query.isBlank()) "${base.size} songs" else "${list.size} of ${base.size} songs",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            AppButton(onClick = { player.shuffleModeEnabled = false; playList(list, 0) }, Modifier.padding(end = 6.dp)) { Text("Play") }
            AppButton(onClick = {
                if (list.isNotEmpty()) {
                    player.shuffleModeEnabled = true
                    playList(list, list.indices.random())
                }
            }, Modifier.padding(end = 6.dp)) { Text("Shuffle") }
        }
        if (base.size > 8 || query.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                SearchField(query, { query = it }, "Search in ${detail.title}", Modifier.weight(1f))
                // A playlist keeps the order you gave it.
                if (detail.kind != Kind.Playlist) SortButton(
                    ds ?: Sort(SortField.Title, true), DETAIL_FIELDS, Modifier.padding(start = 8.dp),
                    label = if (ds == null) "Sort" else null, onDefault = { detailSort = null },
                ) { detailSort = it }
            }
        } else if (detail.kind != Kind.Playlist && base.size > 1) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.End) {
                SortButton(
                    ds ?: Sort(SortField.Title, true), DETAIL_FIELDS, label = if (ds == null) "Sort" else null, onDefault = { detailSort = null },
                ) { detailSort = it }
            }
        }
        if (list.isEmpty() && query.isNotEmpty()) NoMatches()
        SongList(list, stats, actions, Modifier.weight(1f), resetKey = query to ds, info = ds?.let { d -> { s: Song -> songInfo(s, d.field, stats) } }, showPath = detail.kind == Kind.Smart && detail.key == SmartKind.Duplicates.name, onPlay = { i -> playList(list, i) }, onRemove = removeAction)
    }
}

/**
 * [indexKey] enables the A–Z strip: pass the field the list is sorted by (the list must already be sorted by it).
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun SongList(
    songs: List<Song>,
    stats: Map<String, StatsEntity>,
    actions: SongActions,
    modifier: Modifier = Modifier,
    indexKey: ((Song) -> String)? = null,
    /** When this value changes (new search text, new sort) the list jumps back to the top. */
    resetKey: Any? = null,
    /** Extra rows shown above the songs (the folder tree uses this for subfolders). */
    headerContent: (androidx.compose.foundation.lazy.LazyListScope.() -> Unit)? = null,
    /** Show each file's folder under the title (used by the duplicate finder). */
    showPath: Boolean = false,
    /** An extra line under each song, e.g. its date added when the list is sorted that way. */
    info: ((Song) -> String?)? = null,
    onPlay: (Int) -> Unit,
    onRemove: ((Int) -> Unit)? = null,
) {
    val state = rememberLazyListState()
    val settings = LocalContext.current.app.settings
    val favorites = LocalContext.current.app.favorites
    val luna = LocalLuna.current
    // Long-press a row to start selecting; tapping then toggles rows. Indices refer to [songs].
    var selected by remember(songs) { mutableStateOf(setOf<Int>()) }
    val selecting = selected.isNotEmpty()
    LaunchedEffect(resetKey) { state.scrollToItem(0) }
    val scope = rememberCoroutineScope()
    val showIndex = indexKey != null && songs.size > 40
    val firstIndex = remember(songs, indexKey) {
        if (indexKey == null) emptyMap() else buildLetterIndex(songs.map(indexKey))
    }

    Box(modifier) {
        LazyColumn(
            Modifier.fillMaxSize(), state = state,
            contentPadding = PaddingValues(end = if (showIndex) 22.dp else 0.dp, bottom = if (selecting) 64.dp else 0.dp),
        ) {
            headerContent?.invoke(this)
            itemsIndexed(songs, key = { i, s -> if (onRemove != null) "p$i" else "s${s.id}" }) { i, s ->
                val st = stats[s.statsKey]
                var menu by remember { mutableStateOf(false) }
                ListItem(
                    headlineContent = { Text(s.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingContent = {
                        Column {
                            Text("${s.artist} · ${s.album}", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (info != null) InfoLine(info(s))
                            if (showPath) Text(s.path, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
                        }
                    },
                    leadingContent = if (settings.showArt) ({ ArtImage(if (s.isOnline) "yt${s.path}" else "alb${s.albumId}", s.uri, s.folder, settings.artSize.dp) }) else null,
                    trailingContent = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (s.statsKey in favorites.keys) {
                                Icon(Icons.Filled.Favorite, "Favorite", Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                if (settings.showPlayCounts) {
                                    if (st != null && st.playCount > 0) Text("${st.playCount}×", style = MaterialTheme.typography.labelSmall)
                                    st?.rate?.let { Text("%+.2f st".format(rateToSemitones(it)), style = MaterialTheme.typography.labelSmall) }
                                }
                            }
                            Box {
                                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "More") }
                                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                    DropdownMenuItem(text = { Text("Info") }, onClick = { menu = false; actions.fileOp(FileOp.Info(s)) })
                                    DropdownMenuItem(text = { Text("Play next") }, onClick = { menu = false; actions.playNext(s) })
                                    DropdownMenuItem(text = { Text("Add to queue") }, onClick = { menu = false; actions.enqueue(s) })
                                    DropdownMenuItem(text = { Text("Add to playlist…") }, onClick = { menu = false; actions.addToPlaylist(s) })
                                    DropdownMenuItem(
                                        text = { Text(if (s.statsKey in favorites.keys) "Remove from favorites" else "Add to favorites") },
                                        onClick = { menu = false; favorites.toggle(s.statsKey) },
                                    )
                                    if (!s.isOnline) DropdownMenuItem(text = { Text("Edit tags…") }, onClick = { menu = false; actions.editTags(s) })
                                    if (!s.isOnline) DropdownMenuItem(text = { Text("Rename file…") }, onClick = { menu = false; actions.fileOp(FileOp.RenameSong(s)) })
                                    if (!s.isOnline) DropdownMenuItem(text = { Text("Move to…") }, onClick = { menu = false; actions.fileOp(FileOp.MoveSongs(listOf(s))) })
                                    DropdownMenuItem(text = { Text("Transfer stats…") }, onClick = { menu = false; actions.fileOp(FileOp.TransferStats(s)) })
                                    if (!s.isOnline) DropdownMenuItem(text = { Text("Convert…") }, onClick = { menu = false; actions.fileOp(FileOp.Convert(listOf(s), "song")) })
                                    if (!s.isOnline) DropdownMenuItem(text = { Text("Delete…") }, onClick = { menu = false; actions.fileOp(FileOp.DeleteSongs(listOf(s))) })
                                    DropdownMenuItem(text = { Text("Select") }, onClick = { menu = false; selected = selected + i })
                                    if (onRemove != null) {
                                        DropdownMenuItem(text = { Text("Remove from playlist") }, onClick = { menu = false; onRemove(i) })
                                    }
                                }
                            }
                        }
                    },
                    colors = rowColors(),
                    modifier = Modifier
                        .rowDensity()
                        .background(if (i in selected) luna.p.selection.copy(alpha = 0.35f) else Color.Transparent)
                        .combinedClickable(
                            onClick = { if (selecting) selected = if (i in selected) selected - i else selected + i else onPlay(i) },
                            onLongClick = { selected = if (i in selected) selected - i else selected + i },
                        ),
                )
            }
        }
        if (selecting) {
            val chosen = selected.sorted().mapNotNull { songs.getOrNull(it) }
            Row(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .then(if (luna.enabled) Modifier.raisedPanel() else Modifier.background(MaterialTheme.colorScheme.surfaceVariant))
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                val pad = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                Text("${chosen.size}", Modifier.padding(horizontal = 6.dp), style = MaterialTheme.typography.titleSmall)
                AppButton({ chosen.reversed().forEach(actions.playNext); selected = emptySet() }, contentPadding = pad) { Text("Next", maxLines = 1) }
                AppButton({ chosen.forEach(actions.enqueue); selected = emptySet() }, contentPadding = pad) { Text("Queue", maxLines = 1) }
                AppButton({
                    val allFav = chosen.all { it.statsKey in favorites.keys }
                    favorites.setMany(chosen.map { it.statsKey }, !allFav)
                    selected = emptySet()
                }, contentPadding = pad) { Text("♥", maxLines = 1) }
                AppButton({ actions.batchTags(chosen.filter { !it.isOnline }); selected = emptySet() }, contentPadding = pad) { Text("Tags", maxLines = 1) }
                FilesMenuButton(chosen, actions, { selected = emptySet() }, pad)
                Spacer(Modifier.weight(1f))
                AppButton({ selected = if (selected.size < songs.size) songs.indices.toSet() else emptySet() }, contentPadding = pad) { Text("All", maxLines = 1) }
                AppButton({ selected = emptySet() }, tonal = true, contentPadding = pad) { Text("✕", maxLines = 1) }
            }
        }
        if (showIndex) {
            AlphaIndex(firstIndex, Modifier.fillMaxSize()) { idx -> scope.launch { state.scrollToItem(idx) } }
        }
    }
}

@Composable
private fun PlaylistPickerDialog(
    playlists: List<PlaylistEntity>,
    onPick: (PlaylistEntity) -> Unit,
    onCreate: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var creating by remember { mutableStateOf(false) }
    if (creating) {
        NameDialog("New playlist", onConfirm = onCreate, onDismiss = onDismiss)
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add to playlist") },
        text = {
            LazyColumn {
                item { AppButton(onClick = { creating = true }) { Text("+ New playlist") } }
                items(playlists, key = { it.id }) { p ->
                    ListItem(headlineContent = { Text(p.name) }, colors = rowColors(), modifier = Modifier.clickable { onPick(p) })
                }
            }
        },
        confirmButton = { AppButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun NameDialog(title: String, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { AppTextField(name, { name = it }, "Name") },
        confirmButton = { AppButton(onClick = { onConfirm(name) }, enabled = name.isNotBlank()) { Text("Create") } },
        dismissButton = { AppButton(onClick = onDismiss) { Text("Cancel") } },
    )
}


/** Bottom bar for acting on whole albums, artists or folders at once. */
@Composable
fun SelectionBar(
    label: String,
    songs: List<Song>,
    actions: SongActions,
    playList: (List<Song>, Int) -> Unit,
    onAll: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val luna = LocalLuna.current
    Row(
        modifier.fillMaxWidth()
            .then(if (luna.enabled) Modifier.raisedPanel() else Modifier.background(MaterialTheme.colorScheme.surfaceVariant))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val pad = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
        Text("$label · ${songs.size}", Modifier.padding(horizontal = 6.dp), style = MaterialTheme.typography.titleSmall, maxLines = 1)
        AppButton({ playList(songs, 0); onClear() }, enabled = songs.isNotEmpty(), contentPadding = pad) { Text("Play", maxLines = 1) }
        AppButton({ playList(songs.shuffled(), 0); onClear() }, enabled = songs.isNotEmpty(), contentPadding = pad) { Text("Shuffle", maxLines = 1) }
        AppButton({ songs.reversed().forEach(actions.playNext); onClear() }, enabled = songs.isNotEmpty(), contentPadding = pad) { Text("Next", maxLines = 1) }
        AppButton({ songs.forEach(actions.enqueue); onClear() }, enabled = songs.isNotEmpty(), contentPadding = pad) { Text("Queue", maxLines = 1) }
        AppButton({ actions.batchTags(songs); onClear() }, enabled = songs.isNotEmpty(), contentPadding = pad) { Text("Tags", maxLines = 1) }
        AppButton({ actions.matchOnline(songs); onClear() }, enabled = songs.isNotEmpty(), contentPadding = pad) { Text("Match", maxLines = 1) }
        FilesMenuButton(songs, actions, onClear, pad)
        Spacer(Modifier.weight(1f))
        AppButton(onAll, contentPadding = pad) { Text("All", maxLines = 1) }
        AppButton(onClear, tonal = true, contentPadding = pad) { Text("✕", maxLines = 1) }
    }
}

/** List row spacing from Settings → Appearance → Lists: compact trims the empty padding, roomy adds some. */
@Composable
fun Modifier.rowDensity(): Modifier = when (LocalContext.current.app.settings.rowDensity) {
    0 -> this.layout { m, c ->
        val p = m.measure(c)
        val cut = 6.dp.roundToPx().coerceAtMost(p.height / 4)
        layout(p.width, p.height - 2 * cut) { p.place(0, -cut) }
    }
    2 -> this.padding(vertical = 6.dp)
    else -> this
}


/** "Files" button for selection bars: move or delete the chosen songs. */
@Composable
fun FilesMenuButton(songs: List<Song>, actions: SongActions, onClear: () -> Unit, pad: PaddingValues) {
    var open by remember { mutableStateOf(false) }
    val local = songs.filter { !it.isOnline }
    Box {
        AppButton({ open = true }, enabled = local.isNotEmpty(), contentPadding = pad) { Text("Files", maxLines = 1) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("Convert…") }, onClick = { open = false; actions.fileOp(FileOp.Convert(local, "${local.size} songs")); onClear() })
            DropdownMenuItem(text = { Text("Move to…") }, onClick = { open = false; actions.fileOp(FileOp.MoveSongs(local)); onClear() })
            DropdownMenuItem(text = { Text("Delete…") }, onClick = { open = false; actions.fileOp(FileOp.DeleteSongs(local)); onClear() })
        }
    }
}
