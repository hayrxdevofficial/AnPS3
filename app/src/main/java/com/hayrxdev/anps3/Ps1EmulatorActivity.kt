package com.hayrxdev.anps3

import android.graphics.Bitmap
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.view.MotionEvent
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent as AndroidKeyEvent
import android.widget.ImageView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File

object PsxNative {
    init { System.loadLibrary("psxbridge") }
    external fun nativeLoad(corePath: String, cuePath: String, systemPath: String, savePath: String): Boolean
    external fun nativeRunFrame()
    external fun nativeGetFrame(): IntArray?
    external fun nativeGetWidth(): Int
    external fun nativeGetHeight(): Int
    external fun nativeSetButton(id: Int, down: Boolean)
    external fun nativeGetLastError(): String
    external fun nativeSetGun(x: Float, y: Float, pressed: Boolean)
    external fun nativeReadAudio(maxSamples: Int): ShortArray
    external fun nativeUnload()
}

class Ps1EmulatorActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bin = intent.getStringExtra("binUri")
        val cue = intent.getStringExtra("cueUri")
        setContent {
            MaterialTheme {
                Ps1EmulatorScreen(
                    binUri = bin?.let(Uri::parse),
                    cueUri = cue?.let(Uri::parse),
                    onExit = { finish() }
                )
            }
        }
    }

    override fun dispatchKeyEvent(event: AndroidKeyEvent): Boolean {
        val button = when (event.keyCode) {
            AndroidKeyEvent.KEYCODE_W, AndroidKeyEvent.KEYCODE_DPAD_UP -> 4
            AndroidKeyEvent.KEYCODE_S, AndroidKeyEvent.KEYCODE_DPAD_DOWN -> 5
            AndroidKeyEvent.KEYCODE_A, AndroidKeyEvent.KEYCODE_DPAD_LEFT -> 6
            AndroidKeyEvent.KEYCODE_D, AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> 7
            AndroidKeyEvent.KEYCODE_E -> 1
            AndroidKeyEvent.KEYCODE_R -> 8
            AndroidKeyEvent.KEYCODE_T -> 9
            AndroidKeyEvent.KEYCODE_Y -> 0
            AndroidKeyEvent.KEYCODE_H, AndroidKeyEvent.KEYCODE_ENTER -> 3
            else -> return super.dispatchKeyEvent(event)
        }
        if (event.action == AndroidKeyEvent.ACTION_DOWN) PsxNative.nativeSetButton(button, true)
        if (event.action == AndroidKeyEvent.ACTION_UP) PsxNative.nativeSetButton(button, false)
        return true
    }

    override fun onDestroy() {
        PsxNative.nativeUnload()
        super.onDestroy()
    }
}

@Composable
private fun Ps1EmulatorScreen(binUri: Uri?, cueUri: Uri?, onExit: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var status by remember { mutableStateOf("Подготовка игры…") }
    var imageView by remember { mutableStateOf<ImageView?>(null) }
    var audioEnabled by remember { mutableStateOf(true) }
    var paused by remember { mutableStateOf(false) }
    var showHelp by remember { mutableStateOf(false) }
    var scEnabled by remember { mutableStateOf(false) }
    val scServer = remember { ServerController { id, down -> PsxNative.nativeSetButton(id, down) } }
    DisposableEffect(scServer) { onDispose { scServer.stop() } }

    LaunchedEffect(binUri, cueUri) {
        if (binUri == null || cueUri == null) {
            status = "Не найдены BIN/CUE. Вернись в библиотеку и добавь игру заново."
            return@LaunchedEffect
        }

        val prepared = withContext(Dispatchers.IO) {
            runCatching {
                if (cueUri.scheme == "file") {
                    val cueFile = File(cueUri.path ?: error("Путь к CUE пуст")).canonicalFile
                    require(cueFile.isFile) { "CUE-файл не найден во внутренней папке игры" }
                    val cueText = cueFile.readText()
                    val fileRegex = Regex("""(?im)^\s*FILE\s+(?:"([^"]+)"|(\S+))\s+(\S+)\s*$""")
                    val files = fileRegex.findAll(cueText).toList()
                    require(files.isNotEmpty()) { "В CUE не найдены команды FILE" }
                    files.forEach { match ->
                        val groups = match.groupValues
                        val relativeName = if (groups[1].isNotBlank()) groups[1] else groups[2]
                        val fileType = groups[3].uppercase()
                        require(fileType == "BINARY") { "Неподдерживаемый тип дорожки: $fileType" }
                        val referenced = File(cueFile.parentFile, relativeName).canonicalFile
                        require(referenced.canonicalPath.startsWith(cueFile.parentFile.canonicalPath + File.separator) && referenced.isFile) {
                            "Не найден BIN-файл дорожки: $relativeName"
                        }
                    }
                    cueFile.absolutePath
                } else {
                    // Совместимость со старыми записями библиотеки, созданными выбором одного BIN и одного CUE.
                    val binName = DocumentFile.fromSingleUri(context, binUri)?.name ?: error("Не удалось определить имя BIN")
                    val cueName = DocumentFile.fromSingleUri(context, cueUri)?.name ?: "game.cue"
                    val safeBinName = File(binName).name
                    val safeCueName = File(cueName).name
                    val gameDir = File(context.filesDir, "ps1/legacy-${safeBinName.hashCode().toUInt().toString(16)}")
                    gameDir.mkdirs()
                    val binFile = File(gameDir, safeBinName)
                    val binInput = context.contentResolver.openInputStream(binUri)
                    binInput?.use { input -> binFile.outputStream().use { output -> input.copyTo(output) } }
                        ?: error("Не удалось прочитать BIN")
                    val cueInput = context.contentResolver.openInputStream(cueUri)
                    val cueText = cueInput?.bufferedReader()?.use { it.readText() } ?: error("Не удалось прочитать CUE")
                    val fileRegex = Regex("""(?im)^\s*FILE\s+(?:"([^"]+)"|(\S+))\s+(\S+)\s*$""")
                    val files = fileRegex.findAll(cueText).toList()
                    require(files.size == 1) { "Для CUE с несколькими BIN выбери папку игры через Add App." }
                    val patchedCue = fileRegex.replace(cueText, "FILE \"$safeBinName\" BINARY")
                    val cueFile = File(gameDir, safeCueName)
                    cueFile.writeText(patchedCue)
                    cueFile.absolutePath
                }
            }
        }

        val cuePath = prepared.getOrElse {
            val errorMessage = it.message ?: "неизвестная ошибка"
            status = "Ошибка подготовки диска: $errorMessage"
            return@LaunchedEffect
        }

        val systemDir = File(context.filesDir, "ps1/system").apply { mkdirs() }
        val saveDir = File(context.filesDir, "ps1/saves").apply { mkdirs() }
        val corePath = File(context.applicationInfo.nativeLibraryDir, "libpcsx_rearmed_libretro.so").absolutePath
        status = "Запуск PCSX-ReARMed…"
        val loaded = withContext(Dispatchers.Default) {
            runCatching { PsxNative.nativeLoad(corePath, cuePath, systemDir.absolutePath, saveDir.absolutePath) }.getOrDefault(false)
        }
        if (!loaded) {
            val detail = PsxNative.nativeGetLastError()
            status = if (detail.isBlank()) "Не удалось загрузить игру: причина не определена." else "Не удалось загрузить игру: $detail"
            return@LaunchedEffect
        }
        status = "Игра запущена • звук включён"
        val minBuffer = AudioTrack.getMinBufferSize(44100, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)
        val audioTrack = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(44100).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
            .setBufferSizeInBytes(maxOf(minBuffer * 2, 32768))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        audioTrack.play()
        try {
        while (isActive) {
            val frame = withContext(Dispatchers.Default) {
                if (!paused) PsxNative.nativeRunFrame()
                val audio = PsxNative.nativeReadAudio(4096)
                if (audioEnabled && !paused && audio.isNotEmpty()) {
                    // Blocking writes avoid silently dropping samples when AudioTrack's queue is briefly full.
                    audioTrack.write(audio, 0, audio.size, AudioTrack.WRITE_BLOCKING)
                }
                val pixels = PsxNative.nativeGetFrame()
                val width = PsxNative.nativeGetWidth()
                val height = PsxNative.nativeGetHeight()
                if (pixels != null && width > 0 && height > 0 && pixels.size == width * height)
                    Triple(pixels, width, height)
                else null
            }
            if (frame != null) {
                withContext(Dispatchers.Main) {
                    val bitmap = Bitmap.createBitmap(frame.second, frame.third, Bitmap.Config.ARGB_8888)
                    bitmap.setPixels(frame.first, 0, frame.second, 0, 0, frame.second, frame.third)
                    imageView?.setImageBitmap(bitmap)
                }
            }
            delay(16)
        }
        } finally { audioTrack.pause(); audioTrack.flush(); audioTrack.release() }
    }

    Surface(Modifier.fillMaxSize(), color = Color.Black) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().background(Color(0xFF101D2D)).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("AnPS3 • PS1", color = Color.White, modifier = Modifier.weight(1f))
                Button(onClick = onExit) { Text("Выйти") }
            }
            AndroidView(
                factory = { ctx ->
                    ImageView(ctx).apply {
                        scaleType = ImageView.ScaleType.FIT_CENTER
                        setBackgroundColor(android.graphics.Color.BLACK)
                        imageView = this
                        setOnTouchListener { view, event ->
                            val nx = ((event.x / view.width.coerceAtLeast(1)) * 2f - 1f).coerceIn(-1f, 1f)
                            val ny = ((event.y / view.height.coerceAtLeast(1)) * 2f - 1f).coerceIn(-1f, 1f)
                            when (event.actionMasked) {
                                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> PsxNative.nativeSetGun(nx, ny, event.actionMasked == MotionEvent.ACTION_DOWN)
                                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> PsxNative.nativeSetGun(nx, ny, false)
                            }
                            true
                        }
                        setOnGenericMotionListener { view, event ->
                            if (event.action == MotionEvent.ACTION_HOVER_MOVE) {
                                val nx = ((event.x / view.width.coerceAtLeast(1)) * 2f - 1f).coerceIn(-1f, 1f)
                                val ny = ((event.y / view.height.coerceAtLeast(1)) * 2f - 1f).coerceIn(-1f, 1f)
                                PsxNative.nativeSetGun(nx, ny, false)
                                true
                            } else false
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth().weight(1f),
                update = { imageView = it }
            )
            Row(Modifier.fillMaxWidth().background(Color(0xFF101D2D)).padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { paused = !paused }) { Text(if (paused) "Продолжить" else "Пауза") }
                Spacer(Modifier.width(6.dp))
                Button(onClick = { audioEnabled = !audioEnabled; if (!audioEnabled) status = "Звук выключен" }) { Text(if (audioEnabled) "Звук ВКЛ" else "Звук ВЫКЛ") }
                Spacer(Modifier.width(6.dp))
                Button(onClick = { showHelp = !showHelp }) { Text("Инструкция") }
            }
            Row(Modifier.fillMaxWidth().background(Color(0xFF101D2D)).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("SC • телефон как контроллер", color = Color.White, modifier = Modifier.weight(1f))
                Button(onClick = { scEnabled = !scEnabled; if (scEnabled) scServer.start() else scServer.stop() }) { Text(if (scEnabled) "Отключить SC" else "Включить SC") }
            }
            if (scEnabled) {
                Text("Подключи оба устройства к одной Wi-Fi сети и открой на телефоне:\\n${scServer.address}", color = Color(0xFFB8D5F2), modifier = Modifier.fillMaxWidth().background(Color(0xFF18283B)).padding(10.dp))
            }
            if (showHelp) {
                Text("Клавиатура: WASD — движение; стрелки — крестовина; E — квадрат; R — круг; T — треугольник; Y — крест; H / Enter — Start.\nGunCon: наведение мышью (Samsung DeX) или пальцем по игровому экрану; касание/ЛКМ — выстрел. Если игра не реагирует, профиль управления может не поддерживать GunCon в текущей конфигурации ядра.", color = Color(0xFFE2EAF4), modifier = Modifier.fillMaxWidth().background(Color(0xFF18283B)).padding(10.dp))
            }
            Text(
                status,
                color = Color(0xFFB8D5F2),
                modifier = Modifier.fillMaxWidth().background(Color(0xFF101D2D)).padding(10.dp)
            )
        }
    }
}
