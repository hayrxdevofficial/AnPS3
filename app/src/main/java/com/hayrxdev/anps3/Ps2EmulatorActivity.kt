package com.hayrxdev.anps3

import android.graphics.PixelFormat
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent as AndroidKeyEvent
import android.view.View
import android.opengl.GLSurfaceView
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

object Ps2Native {
    init { System.loadLibrary("ps2bridge") }
    external fun nativeLoad(corePath: String, gamePath: String, systemPath: String, savePath: String): Boolean
    external fun nativeRunFrame()
    external fun nativeSetButton(id: Int, down: Boolean)
    external fun nativeSetAxis(axis: Int, value: Short)
    external fun nativeReadAudio(maxSamples: Int): ShortArray
    external fun nativeGetLastError(): String
    external fun nativeContextReset()
    external fun nativeUnload()
}

class Ps2EmulatorActivity : ComponentActivity() {
    private var gameSurface: GLSurfaceView? = null

    @Suppress("DEPRECATION")
    private fun enterImmersiveMode() {
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        )
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enterImmersiveMode()
        val game = intent.getStringExtra("gameUri")?.let(Uri::parse)
        setContent {
            MaterialTheme {
                Ps2EmulatorScreen(
                    game,
                    onSurfaceReady = { gameSurface = it },
                    onExit = { finish() },
                    isAndroidOnline = { isAndroidNetworkValidated() }
                )
            }
        }
    }

    private fun isAndroidNetworkValidated(): Boolean {
        val cm = getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    override fun dispatchKeyEvent(event: AndroidKeyEvent): Boolean {
        val id = when (event.keyCode) {
            AndroidKeyEvent.KEYCODE_W, AndroidKeyEvent.KEYCODE_DPAD_UP -> 4
            AndroidKeyEvent.KEYCODE_S, AndroidKeyEvent.KEYCODE_DPAD_DOWN -> 5
            AndroidKeyEvent.KEYCODE_A, AndroidKeyEvent.KEYCODE_DPAD_LEFT -> 6
            AndroidKeyEvent.KEYCODE_D, AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> 7
            AndroidKeyEvent.KEYCODE_E -> 1
            AndroidKeyEvent.KEYCODE_R -> 8
            AndroidKeyEvent.KEYCODE_T -> 9
            AndroidKeyEvent.KEYCODE_Y -> 0
            AndroidKeyEvent.KEYCODE_H, AndroidKeyEvent.KEYCODE_ENTER -> 3
            AndroidKeyEvent.KEYCODE_SPACE -> 2
            AndroidKeyEvent.KEYCODE_Q -> 10
            AndroidKeyEvent.KEYCODE_U -> 11
            AndroidKeyEvent.KEYCODE_1 -> 12
            AndroidKeyEvent.KEYCODE_3 -> 13
            else -> return super.dispatchKeyEvent(event)
        }
        if (event.action == AndroidKeyEvent.ACTION_DOWN) Ps2Native.nativeSetButton(id, true)
        if (event.action == AndroidKeyEvent.ACTION_UP) Ps2Native.nativeSetButton(id, false)
        return true
    }

    override fun onResume() {
        super.onResume()
        enterImmersiveMode()
        gameSurface?.onResume()
    }

    override fun onPause() {
        gameSurface?.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        gameSurface?.let { view ->
            view.onResume()
            val latch = CountDownLatch(1)
            view.queueEvent { try { Ps2Native.nativeUnload() } finally { latch.countDown() } }
            latch.await(900, TimeUnit.MILLISECONDS)
            view.onPause()
        }
        super.onDestroy()
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun Ps2EmulatorScreen(
    gameUri: Uri?,
    onSurfaceReady: (GLSurfaceView) -> Unit,
    onExit: () -> Unit,
    isAndroidOnline: () -> Boolean
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var gamePath by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf("Подготовка PS2…") }
    var paused by remember { mutableStateOf(false) }
    var scEnabled by remember { mutableStateOf(false) }
    var controlsVisible by remember { mutableStateOf(true) }
    var androidOnline by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val scServer = remember { ServerController { id, down -> Ps2Native.nativeSetButton(id, down) } }
    DisposableEffect(scServer) { onDispose { scServer.stop() } }

    LaunchedEffect(Unit) {
        while (isActive) {
            androidOnline = runCatching(isAndroidOnline).getOrDefault(false)
            delay(2000)
        }
    }

    LaunchedEffect(controlsVisible, gamePath, notice, scEnabled) {
        if (controlsVisible && gamePath != null && notice == null) {
            delay(3500)
            controlsVisible = false
        }
    }

    LaunchedEffect(gameUri) {
        if (gameUri == null) {
            status = "Не выбран образ PS2."
            return@LaunchedEffect
        }
        val result = withContext(Dispatchers.IO) {
            runCatching {
                if (gameUri.scheme == "file") {
                    File(gameUri.path ?: error("Путь к файлу пуст")).absolutePath
                } else {
                    val name = File(gameUri.lastPathSegment?.substringAfterLast('/') ?: "ps2-game.iso").name
                    val folder = File(context.filesDir, "ps2/games/${gameUri.toString().hashCode().toUInt().toString(16)}")
                    folder.mkdirs()
                    val target = File(folder, name)
                    if (!target.exists() || target.length() == 0L) {
                        val input = context.contentResolver.openInputStream(gameUri) ?: error("Не удалось открыть выбранный файл")
                        input.use { source -> target.outputStream().use { sink -> source.copyTo(sink) } }
                    }
                    target.absolutePath
                }
            }
        }
        result.onSuccess {
            gamePath = it
            status = "ISO подготовлен • запускаем Play!…"
        }.onFailure {
            status = "Ошибка чтения игры: ${it.message ?: "неизвестная ошибка"}"
        }
    }

    val audioTrack = remember(gamePath) {
        if (gamePath == null) null else runCatching {
            val min = AudioTrack.getMinBufferSize(44100, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)
            AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(44100).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                .setBufferSizeInBytes(maxOf(min * 2, 32768))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        }.getOrNull()
    }
    DisposableEffect(audioTrack) {
        audioTrack?.play()
        onDispose { runCatching { audioTrack?.pause(); audioTrack?.flush(); audioTrack?.release() } }
    }
    LaunchedEffect(audioTrack, gamePath) {
        val track = audioTrack ?: return@LaunchedEffect
        while (isActive) {
            val samples = withContext(Dispatchers.Default) { Ps2Native.nativeReadAudio(4096) }
            if (samples.isNotEmpty()) track.write(samples, 0, samples.size, AudioTrack.WRITE_BLOCKING)
            else delay(4)
        }
    }

    Surface(Modifier.fillMaxSize(), color = Color.Black) {
        Box(
            Modifier.fillMaxSize().background(Color.Black).pointerInteropFilter { event ->
                if (event.actionMasked == MotionEvent.ACTION_DOWN) controlsVisible = true
                false
            }
        ) {
            if (gamePath == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(status, color = Color(0xFFB8D5F2))
                }
            } else {
                AndroidView(
                    factory = { ctx ->
                        GLSurfaceView(ctx).apply {
                            setEGLContextClientVersion(3)
                            setEGLConfigChooser(8, 8, 8, 8, 24, 8)
                            preserveEGLContextOnPause = true
                            val path = gamePath!!
                            val corePath = File(context.applicationInfo.nativeLibraryDir, "libplay_ps2_libretro.so").absolutePath
                            val systemDir = File(context.filesDir, "ps2/system").apply { mkdirs() }
                            val saveDir = File(context.filesDir, "ps2/saves").apply { mkdirs() }
                            var coreLoaded = false
                            setRenderer(object : GLSurfaceView.Renderer {
                                override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
                                    if (!coreLoaded) {
                                        coreLoaded = Ps2Native.nativeLoad(corePath, path, systemDir.absolutePath, saveDir.absolutePath)
                                        val detail = if (coreLoaded) "PS2 запущена • Play! ARM64" else "Ошибка запуска PS2: ${Ps2Native.nativeGetLastError()}"
                                        mainHandler.post { status = detail }
                                    } else {
                                        Ps2Native.nativeContextReset()
                                    }
                                }
                                override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {}
                                override fun onDrawFrame(gl: GL10?) {
                                    if (coreLoaded && !paused) Ps2Native.nativeRunFrame()
                                }
                            })
                            renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
                            onSurfaceReady(this)
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }

            if (controlsVisible || gamePath == null) {
                Row(
                    Modifier.align(Alignment.TopEnd).fillMaxWidth()
                        .background(Color(0xCC101D2D), RoundedCornerShape(bottomStart = 16.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        if (androidOnline) "● Android" else "○ Android",
                        color = if (androidOnline) Color(0xFF75D99A) else Color(0xFFFFB36B),
                        modifier = Modifier.padding(end = 8.dp)
                    )
                    Button(onClick = {
                        notice = if (androidOnline) {
                            "Android подключён к интернету, но виртуальный сетевой адаптер PS2 пока не подключён. NCPS не будет показывать ложный статус онлайн."
                        } else {
                            "Android сейчас не имеет подтверждённого интернет-подключения. Подключи Wi‑Fi или мобильную сеть."
                        }
                    }) { Text("Network Connect PS (NCPS)") }
                    Spacer(Modifier.width(6.dp))
                    Button(onClick = {
                        scEnabled = !scEnabled
                        if (scEnabled) scServer.start() else scServer.stop()
                        notice = if (scEnabled) "SC включён. Открой адрес на втором устройстве в той же Wi‑Fi сети: ${scServer.address}" else "SC отключён."
                    }) { Text(if (scEnabled) "SC ✓" else "SC") }
                    Spacer(Modifier.width(6.dp))
                    Button(onClick = onExit) { Text("Выйти") }
                }
            }

            if (controlsVisible && scEnabled && gamePath != null) {
                Text(
                    "SC: ${scServer.address}",
                    color = Color.White,
                    modifier = Modifier.align(Alignment.BottomCenter)
                        .background(Color(0xCC101D2D), RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }

            if (controlsVisible && notice != null) {
                Column(
                    Modifier.align(Alignment.Center).fillMaxWidth(0.88f)
                        .background(Color(0xF21A2A3D), RoundedCornerShape(16.dp))
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(notice!!, color = Color.White)
                    Spacer(Modifier.height(10.dp))
                    Button(onClick = { notice = null; controlsVisible = true }) { Text("Понятно") }
                }
            }

            if (gamePath != null && status.startsWith("Ошибка")) {
                Text(status, color = Color.White, modifier = Modifier.align(Alignment.Center)
                    .background(Color(0xDD7A2020), RoundedCornerShape(12.dp)).padding(14.dp))
            }
        }
    }
}
