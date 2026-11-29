package com.hayrxdev.anps3

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.ByteArrayOutputStream
import java.security.MessageDigest

object BiosInspector {
    data class Report(
        val fileName: String,
        val sizeBytes: Long,
        val detectedType: String,
        val platformHint: String,
        val details: List<String>,
        val sha256: String
    ) {
        fun asText(): String = buildString {
            appendLine("BIOSPS — FILE REPORT")
            appendLine("Файл: $fileName")
            appendLine("Размер: ${BiosInspector.formatSize(sizeBytes)}")
            appendLine("Тип: $detectedType")
            appendLine("Платформа: $platformHint")
            details.forEach { appendLine(it) }
            append("SHA-256: $sha256")
        }
    }

    fun inspect(context: Context, uri: Uri): Report {
        val resolver = context.contentResolver
        var name = uri.lastPathSegment ?: "unknown"
        var size = -1L
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIndex >= 0) name = cursor.getString(nameIndex) ?: name
                if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) size = cursor.getLong(sizeIndex)
            }
        }

        val digest = MessageDigest.getInstance("SHA-256")
        val sample = ByteArrayOutputStream()
        var total = 0L
        resolver.openInputStream(uri)?.use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                if (read == 0) continue
                digest.update(buffer, 0, read)
                total += read
                if (sample.size() < MAX_SAMPLE) {
                    val keep = minOf(read, MAX_SAMPLE - sample.size())
                    sample.write(buffer, 0, keep)
                }
            }
        } ?: throw IllegalArgumentException("Android не смог открыть выбранный файл")

        if (size < 0) size = total
        val bytes = sample.toByteArray()
        val details = mutableListOf<String>()
        val ext = name.substringAfterLast('.', "").lowercase()
        var type = "Неизвестный бинарный файл"
        var platform = "Не определена"

        if (bytes.size >= 4 && bytes[0] == 0x7f.toByte() && bytes[1] == 0x45.toByte() &&
            bytes[2] == 0x4c.toByte() && bytes[3] == 0x46.toByte()) {
            type = "ELF executable"
            val elfClass = if (bytes.size > 4) bytes[4].toInt() and 0xff else 0
            val endian = if (bytes.size > 5) bytes[5].toInt() and 0xff else 0
            val machine = if (bytes.size >= 20) {
                if (endian == 2) (((bytes[18].toInt() and 0xff) shl 8) or (bytes[19].toInt() and 0xff))
                else ((bytes[19].toInt() and 0xff) shl 8) or (bytes[18].toInt() and 0xff)
            } else -1
            details += "ELF класс: " + when (elfClass) { 1 -> "32-bit"; 2 -> "64-bit"; else -> "неизвестен" }
            details += "Машина ELF: $machine"
            platform = when (machine) {
                21 -> "PowerPC64 (возможно PS3)"
                62 -> "x86-64 (архитектура CPU PS4)"
                8 -> "MIPS (возможно PS2)"
                3 -> "x86"
                40 -> "ARM"
                183 -> "AArch64"
                else -> "ELF: поколение не установлено"
            }
            if (machine == 21) {
                val ppuOk = Ps3CoreDiagnostics.runPpuSmokeTestSafely()
                details += "PS3 PPU core: " + if (ppuOk) "базовая проверка инструкции пройдена" else "проверка недоступна или завершилась ошибкой"
                details += "Это проверка CPU-интерпретатора, не запуск выбранного ELF"
            } else if (machine == 62) {
                details += "PS4: распознана архитектура x86-64; CPU-эмулятор и загрузчик PS4 ещё не подключены"
            }
        } else if (bytes.size >= 4 && bytes[0] == 0x7f.toByte() && bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4b.toByte() && bytes[3] == 0x47.toByte()) {
            type = "Sony PKG container"
            platform = "Похоже на пакет PlayStation; поколение проверяется по заголовку"
            details += "Найден PKG magic (0x7F504B47)"
            if (bytes.size >= 0x80) {
                val revision = readU16BE(bytes, 4)
                val platformId = readU16BE(bytes, 6)
                details += "Revision: $revision"
                details += "Platform ID: $platformId"
                details += "Content ID: " + ascii(bytes, 0x30, minOf(0x60, bytes.size)).trim().ifBlank { "не указан" }
                platform = when (platformId) {
                    1 -> "PS3 package"
                    2 -> "PSP package"
                    else -> "Sony PKG, поколение не подтверждено"
                }
            } else details += "Заголовок слишком короткий для подробного разбора"
        } else if (startsWith(bytes, "SCEUF") || startsWith(bytes, "SCE") || ext == "pup") {
            type = "Sony PUP / firmware candidate"
            platform = "PS3/PS4: требуется разбор версии заголовка; по одному расширению не определяется"
            details += "PUP/firmware-подпись или расширение обнаружены"
            details += "Содержимое прошивки не распаковывалось и не изменялось"
        } else {
            val marker = findScph(bytes)
            val romVersion = findRomVersion(bytes)
            if (marker != null || romVersion != null) {
                type = "PlayStation BIOS image candidate"
                platform = if (ext in setOf("rom1", "rom2", "erom", "nvm") || romVersion != null) "PS2 BIOS/component candidate" else "PS1/PS2 BIOS candidate"
                if (marker != null) details += "Идентификатор BIOS: $marker"
                if (romVersion != null) {
                    details += "Кандидат ROMVER: $romVersion"
                    details += "Дата из ROMVER: ${romVersion.takeLast(8)}"
                }
            } else if (ext in setOf("bin", "rom", "bios", "rom1", "rom2", "erom", "nvm")) {
                type = "BIOS/ROM binary candidate"
                platform = if (ext in setOf("rom1", "rom2", "erom", "nvm")) "PS2 component candidate" else "PS1/PS2: не подтверждено"
                details += "Подпись BIOS не распознана; имя расширения не доказывает подлинность"
            }
        }

        details += "Прочитано байт: $total"
        details += "Проверка: только чтение и анализ заголовка; файл не изменён"
        return Report(name, size, type, platform, details, digest.digest().joinToString("") { "%02x".format(it) })
    }

    private fun startsWith(bytes: ByteArray, value: String): Boolean {
        if (bytes.size < value.length) return false
        return value.indices.all { bytes[it] == value[it].code.toByte() }
    }

    private fun findScph(bytes: ByteArray): String? {
        val prefix = byteArrayOf(0x53, 0x43, 0x50, 0x48, 0x2d)
        for (i in 0..(bytes.size - prefix.size - 4).coerceAtLeast(-1)) {
            var matches = true
            for (j in prefix.indices) if (bytes[i + j] != prefix[j]) { matches = false; break }
            if (!matches) continue
            var end = i + prefix.size
            while (end < bytes.size && end < i + prefix.size + 5 &&
                (bytes[end].toInt() and 0xff) in 48..57) end++
            val digits = end - (i + prefix.size)
            if (digits in 4..5) return String(bytes, i, prefix.size + digits, Charsets.US_ASCII)
        }
        return null
    }

    private fun ascii(bytes: ByteArray, start: Int, end: Int): String =
        (start until end).joinToString("") { index ->
            val value = bytes[index].toInt() and 0xff
            if (value in 32..126) value.toChar().toString() else " "
        }

    private fun findRomVersion(bytes: ByteArray): String? {
        // ROMVER is commonly represented as four digits, two region letters, and an eight-digit date.
        val digits = "0123456789"
        val letters = "ABCDEFGHIJKLMNOPQRSTUVWXYZ"
        for (i in 0..(bytes.size - 14).coerceAtLeast(-1)) {
            var valid = true
            for (j in 0 until 4) if ((bytes[i + j].toInt() and 0xff).toChar() !in digits) valid = false
            for (j in 4 until 6) if ((bytes[i + j].toInt() and 0xff).toChar() !in letters) valid = false
            for (j in 6 until 14) if ((bytes[i + j].toInt() and 0xff).toChar() !in digits) valid = false
            if (valid) return String(bytes, i, 14, Charsets.US_ASCII)
        }
        return null
    }

    private fun readU16BE(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0xff) shl 8) or (bytes[offset + 1].toInt() and 0xff)

    private fun formatSize(value: Long): String {
        if (value < 0) return "неизвестен"
        val units = listOf("B", "KB", "MB", "GB")
        var amount = value.toDouble()
        var index = 0
        while (amount >= 1024 && index < units.lastIndex) { amount /= 1024; index++ }
        return "%.2f %s".format(amount, units[index])
    }

    private const val MAX_SAMPLE = 4 * 1024 * 1024
}
