package com.hayrxdev.anps3

import android.content.Context
import android.net.Uri
import java.io.File
import java.util.UUID
import java.util.zip.ZipInputStream

data class ImportedPs1Game(val name: String, val binUri: Uri, val cueUri: Uri)

object ZipGameImporter {
    fun importPs1Zip(context: Context, zipUri: Uri): ImportedPs1Game {
        val root = File(context.filesDir, "ps1/imports/${UUID.randomUUID()}").apply { mkdirs() }
        val rootPath = root.canonicalPath + File.separator
        var totalBytes = 0L
        val input = context.contentResolver.openInputStream(zipUri) ?: error("Не удалось открыть ZIP")
        ZipInputStream(input).use { zip ->
            val buffer = ByteArray(16 * 1024)
            var entry = zip.nextEntry
            while (entry != null) {
                val outputFile = File(root, entry.name)
                if (!outputFile.canonicalPath.startsWith(rootPath)) error("В ZIP обнаружен недопустимый путь")
                if (entry.isDirectory) {
                    outputFile.mkdirs()
                } else {
                    outputFile.parentFile?.mkdirs()
                    outputFile.outputStream().use { output ->
                        while (true) {
                            val count = zip.read(buffer)
                            if (count < 0) break
                            totalBytes += count
                            if (totalBytes > 8L * 1024L * 1024L * 1024L) error("Распакованный архив больше 8 ГБ")
                            output.write(buffer, 0, count)
                        }
                    }
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }

        val cue = root.walkTopDown().firstOrNull { it.isFile && it.extension.equals("cue", true) }
            ?: error("В ZIP не найден CUE-файл. Для PS1 нужен комплект BIN/CUE.")
        val cueText = cue.readText()
        val fileRegex = Regex("""(?im)^\\s*FILE\\s+(?:"([^"]+)"|(\\S+))\\s+(\\S+)\\s*$""")
        val fileMatches = fileRegex.findAll(cueText).toList()
        if (fileMatches.isEmpty()) error("В CUE не найдены команды FILE.")
        if (!Regex("""(?im)^\\s*TRACK\\s+\\d+\\s+""").containsMatchIn(cueText)) {
            error("В CUE не найдены дорожки TRACK.")
        }

        val bins = fileMatches.map { match ->
            val groups = match.groupValues
            val relativeName = if (groups[1].isNotBlank()) groups[1] else groups[2]
            val fileType = groups[3].uppercase()
            if (fileType != "BINARY") error("Пока поддерживаются BIN-дорожки типа BINARY (найдено $fileType).")
            val bin = File(cue.parentFile, relativeName).canonicalFile
            if (!bin.path.startsWith(rootPath) || !bin.isFile || bin.length() == 0L) {
                error("BIN-файл из CUE не найден в ZIP: $relativeName")
            }
            bin
        }.distinctBy { it.canonicalPath }

        return ImportedPs1Game(cue.nameWithoutExtension, Uri.fromFile(bins.first()), Uri.fromFile(cue.canonicalFile))
    }
}
