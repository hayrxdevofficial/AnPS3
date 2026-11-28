package com.hayrxdev.anps3

import android.content.Context
import android.net.Uri
import java.io.File
import java.util.UUID
import java.util.zip.ZipInputStream

data class ImportedPs1Game(val name: String, val binUri: Uri, val cueUri: Uri)

object ZipGameImporter {
    fun importPs1Zip(context: Context, zipUri: Uri): ImportedPs1Game {
        val root = File(context.filesDir, "ps1/imports/\${UUID.randomUUID()}").apply { mkdirs() }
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
                            if (count <= 0) break
                            totalBytes += count
                            if (totalBytes > 1024L * 1024L * 1024L) error("Распакованный архив больше 1 ГБ")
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
        val fileLine = Regex("""(?im)^\s*FILE\s+(?:"([^"]+)"|(\S+))\s+BINARY\s*$""")
        val matches = fileLine.findAll(cueText).toList()
        if (matches.size != 1) error("Пока поддерживается CUE с одной дорожкой BIN.")
        val groups = matches.single().groupValues
        val binName = if (groups[1].isNotBlank()) groups[1] else groups[2]
        val bin = File(cue.parentFile, binName).canonicalFile
        if (!bin.path.startsWith(rootPath) || !bin.isFile) error("BIN-файл из CUE не найден в ZIP.")
        return ImportedPs1Game(cue.nameWithoutExtension, Uri.fromFile(bin), Uri.fromFile(cue))
    }
}
