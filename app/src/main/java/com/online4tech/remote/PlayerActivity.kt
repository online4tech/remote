@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.online4tech.remote

import android.Manifest
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.util.Base64
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.MediaItem
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Full-screen live player (OpenWebIf stream) with OSD overlay and built-in screen recording. */
class PlayerActivity : ComponentActivity() {

    private var micOn by mutableStateOf(true)

    private val projLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val data = res.data
        if (res.resultCode == RESULT_OK && data != null) {
            val dm = DisplayMetrics()
            @Suppress("DEPRECATION")
            val display = (getSystemService(WINDOW_SERVICE) as WindowManager).defaultDisplay
            @Suppress("DEPRECATION")
            display.getRealMetrics(dm)
            val i = Intent(this, RecorderService::class.java)
                .putExtra("code", res.resultCode).putExtra("data", data)
                .putExtra("mic", micOn)
                .putExtra("w", dm.widthPixels).putExtra("h", dm.heightPixels).putExtra("dpi", dm.densityDpi)
            ContextCompat.startForegroundService(this, i)
        }
    }

    private val permLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val mgr = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projLauncher.launch(mgr.createScreenCaptureIntent())
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        val r = Receiver(
            name = intent.getStringExtra("name") ?: "",
            host = intent.getStringExtra("host") ?: "",
            port = intent.getIntExtra("port", 23),
            user = intent.getStringExtra("user") ?: "root",
            password = intent.getStringExtra("pass") ?: ""
        )
        setContent {
            O4TTheme {
                PlayerScreen(
                    r, micOn,
                    onMic = { micOn = !micOn },
                    onRec = {
                        val perms = mutableListOf(Manifest.permission.RECORD_AUDIO)
                        if (Build.VERSION.SDK_INT >= 33) perms += Manifest.permission.POST_NOTIFICATIONS
                        permLauncher.launch(perms.toTypedArray())
                    },
                    onStopRec = {
                        startService(Intent(this, RecorderService::class.java).setAction(RecorderService.ACTION_STOP))
                    },
                    onClose = { finish() }
                )
            }
        }
    }

    companion object {
        fun launch(ctx: Context, r: Receiver) {
            ctx.startActivity(
                Intent(ctx, PlayerActivity::class.java)
                    .putExtra("name", r.name).putExtra("host", r.host).putExtra("port", r.port)
                    .putExtra("user", r.user).putExtra("pass", r.password)
            )
        }
    }
}

/** OSD grab has no alpha: pure-black pixels are treated as transparent. */
private fun keyOsd(bytes: ByteArray): ImageBitmap? {
    val src = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
    val w = src.width
    val h = src.height
    val px = IntArray(w * h)
    src.getPixels(px, 0, w, 0, 0, w, h)
    var any = false
    for (i in px.indices) {
        val p = px[i]
        val r = (p shr 16) and 0xFF
        val g = (p shr 8) and 0xFF
        val b = p and 0xFF
        if (r < 10 && g < 10 && b < 10) px[i] = 0 else { px[i] = p or (0xFF shl 24); any = true }
    }
    if (!any) return null
    return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888).asImageBitmap()
}

@Composable
private fun PlayerScreen(
    r: Receiver, micOn: Boolean,
    onMic: () -> Unit, onRec: () -> Unit, onStopRec: () -> Unit, onClose: () -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val rec by RecorderService.state.collectAsState()
    var status by remember { mutableStateOf("بجيب القناة…") }
    var osd by remember { mutableStateOf<ImageBitmap?>(null) }
    var showOsd by remember { mutableStateOf(true) }
    var controls by remember { mutableStateOf(true) }

    val exo = remember {
        val http = DefaultHttpDataSource.Factory()
        if (r.password.isNotEmpty()) {
            val token = Base64.encodeToString("${r.user}:${r.password}".toByteArray(), Base64.NO_WRAP)
            http.setDefaultRequestProperties(mapOf("Authorization" to "Basic $token"))
        }
        ExoPlayer.Builder(ctx).setMediaSourceFactory(DefaultMediaSourceFactory(http)).build()
    }
    DisposableEffect(Unit) { onDispose { exo.release() } }

    val reload: () -> Unit = {
        scope.launch {
            status = "بجيب القناة…"
            runCatching { Net.currentRef(r) }
                .onSuccess { ref ->
                    exo.setMediaItem(MediaItem.fromUri("http://${r.host}:8001/$ref"))
                    exo.prepare()
                    exo.playWhenReady = true
                    status = ""
                }
                .onFailure { status = "مقدرتش أجيب القناة (OpenWebIf لازم يكون شغال): ${it.message}" }
        }
    }
    LaunchedEffect(Unit) { reload() }

    LaunchedEffect(showOsd) {
        while (showOsd) {
            osd = runCatching { withContext(Dispatchers.IO) { keyOsd(Net.grab(r, "osd")) } }.getOrNull()
            delay(300)
        }
        osd = null
    }
    LaunchedEffect(rec.running) { if (rec.running) controls = false else controls = true }

    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) { controls = !controls }
    ) {
        Box(Modifier.align(Alignment.Center).fillMaxHeight().aspectRatio(16f / 9f)) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { c ->
                    PlayerView(c).apply {
                        useController = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        this.player = exo
                    }
                }
            )
            osd?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
        }
        if (status.isNotEmpty()) {
            Text(status, color = O4T.Amber, fontSize = 14.sp, modifier = Modifier.align(Alignment.Center).padding(24.dp))
        }
        if (controls) {
            Row(
                Modifier.align(Alignment.TopCenter).padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (!rec.running) {
                    IconTile(Icons.Filled.Close, tint = O4T.Text, onClick = onClose)
                    IconTile(Icons.Filled.Refresh, onClick = reload)
                    IconTile(if (showOsd) Icons.Filled.Visibility else Icons.Filled.VisibilityOff, onClick = { showOsd = !showOsd })
                    IconTile(if (micOn) Icons.Filled.Mic else Icons.Filled.MicOff,
                        tint = if (micOn) O4T.Green else O4T.Muted, onClick = onMic)
                    IconTile(Icons.Filled.FiberManualRecord, tint = O4T.Red, onClick = onRec)
                } else {
                    IconTile(Icons.Filled.Stop, tint = O4T.Red, onClick = onStopRec)
                }
            }
        }
        if (!rec.running && rec.message.isNotEmpty()) {
            Text(rec.message, color = O4T.Green, fontSize = 12.sp,
                modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp))
        }
    }
}
