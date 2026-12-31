package com.varispeed.player.ui

import android.Manifest
import android.content.ComponentName
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.varispeed.player.app
import com.varispeed.player.playback.PlaybackService

class MainActivity : ComponentActivity() {

    private val vm: LibraryViewModel by viewModels()
    private var controllerFuture: ListenableFuture<MediaController>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        takeSharedLink(intent)
        takeLaunch(intent)
        application.app.updater.autoCheck()
        application.app.downloads // restores the saved download queue (and resumes it if that is switched on)
        setContent {
            MusivaRTheme(application.app.themeStore) { Root(vm) }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        takeSharedLink(intent)
        takeLaunch(intent)
    }

    /** A widget button asked for something (open Now Playing, shuffle all, ...). */
    private fun takeLaunch(i: android.content.Intent?) {
        i?.getStringExtra(com.varispeed.player.widget.EXTRA_LAUNCH)?.let { application.app.pendingLaunch = it }
    }

    /** A link shared from another app opens the downloads screen. */
    private fun takeSharedLink(i: android.content.Intent?) {
        if (i?.action != android.content.Intent.ACTION_SEND) return
        val text = i.getStringExtra(android.content.Intent.EXTRA_TEXT) ?: return
        val url = Regex("https?://\\S+").find(text)?.value ?: text.trim()
        application.app.downloads.pendingUrl = url
    }

    // Connecting a controller binds the media session service, which then shows the playback
    // notification and handles lock-screen / Bluetooth controls. The UI itself drives the player directly.
    override fun onStart() {
        super.onStart()
        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        controllerFuture = MediaController.Builder(this, token).buildAsync()
    }

    override fun onStop() {
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        super.onStop()
    }
}

@Composable
private fun Root(vm: LibraryViewModel) {
    val ctx = LocalContext.current
    val audioPermission =
        if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
    val requested = remember {
        if (Build.VERSION.SDK_INT >= 33) arrayOf(audioPermission, Manifest.permission.POST_NOTIFICATIONS)
        else arrayOf(audioPermission)
    }

    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(ctx, audioPermission) == PackageManager.PERMISSION_GRANTED)
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        granted = result[audioPermission] == true
    }

    LaunchedEffect(granted) {
        if (granted) vm.refresh() else launcher.launch(requested)
    }

    val ui = remember { PlayerUi(ctx.app.player) }
    DisposableEffect(Unit) { onDispose { ui.release() } }

    AppRoot(vm, ui, granted) { launcher.launch(requested) }
    UpdateHost()
    TogetherHost()
}
