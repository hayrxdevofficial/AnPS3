package com.hayrxdev.anps3

import android.graphics.Bitmap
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
    external fun nativeGetLastError(): String\n    external fun nativeUnload()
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

    LaunchedEffect(binUri, cueUri) {
        if (binUri == null || cueUri == null) {
            status = "Не найдены BIN/CUE. Вернись в библиотеку и добавь игру заново."
            return@LaunchedEffect
        }

        val prepared = withContext(Dispatchers.IO) {
            runCatching {
                val binName = DocumentFile.fromSingleUri(context, binUri)?.name
                    ?: error("Не удалось определить имя BIN")
                val cueName = DocumentFile.fromSingleUri(context, cueUri)?.name ?: "game.cue"
                val safeBinName = File(binName).name
                val safeCueName = File(cueName).name
                val gameDir = File(context.filesDir, "ps1/${safeBinName.hashCode().toUInt().toString(16)}")
                gameDir.mkdirs()
                val binFile = File(gameDir, safeBinName)
                context.contentResolver.openInputStream(binUri)?.use { input ->
                    binFile.outputStream().use { output -> input.copyTo(output) }
                } ?: error("Не удалось прочитать BIN")
                val cueText = context.contentResolver.openInputStream(cueUri)?.bufferedReader()?.use { it.readText() }
                    ?: error("Не удалось прочитать CUE")
                val fileLine = Regex("(?im)^\\s*FILE\\s+(?:\"[^\"]+\"|\\S+)\\s+BINARY\\s*$")
                val matches = fileLine.findAll(cueText).toList()
                if (matches.size != 1) error("Пока поддерживается CUE с одной дорожкой BIN.")
                val patchedCue = fileLine.replace(cueText, "FILE \"$safeBinName\" BINARY")
                val cueFile = File(gameDir, safeCueName)
                cueFile.writeText(patchedCue)
                cueFile.absolutePath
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
            val detail = PsxNative.nativeGetLastError()\n            status = if (detail.isBlank()) "Не удалось загрузить игру: причина не определена." else "Не удалось загрузить игру: $detail"
            return@LaunchedEffect
        }
        status = "Игра запущена • H / Enter — Start"

        while (isActive) {
            val frame = withContext(Dispatchers.Default) {
                PsxNative.nativeRunFrame()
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
                    }
                },
                modifier = Modifier.fillMaxWidth().weight(1f),
                update = { imageView = it }
            )
            Text(
                status,
                color = Color(0xFFB8D5F2),
                modifier = Modifier.fillMaxWidth().background(Color(0xFF101D2D)).padding(10.dp)
            )
        }
    }
}
