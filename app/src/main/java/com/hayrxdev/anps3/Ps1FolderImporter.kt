package com.hayrxdev.anps3

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import java.io.File
import java.util.UUID

data class ImportedPs1Folder(val name: String, val binUri: Uri, val cueUri: Uri)

object Ps1FolderImporter {
    private const val MAX_TOTAL_BYTES = 8L * 1024L * 1024L * 1024L

    fun importFolder(context: Context, treeUri: Uri): ImportedPs1Folder {
        val tree = DocumentFile.fromTreeUri(context, treeUri)
            ?: error("Не удалось открыть выбранную папку")
        val root = File(context.filesDir, "ps1/imports/folder-\${UUID.randomUUID()}")
        check(root.mkdirs() || root.isDirectory) { "Не удалось создать папку импорта" }
        val rootPath = root.canonicalPath + File.separator
        var totalBytes = 0L

        fun copyTree(source: DocumentFile, relative: String) {
            for (child in source.listFiles()) {
                val name = child.name ?: continue
                require(name != "." && name != ".." && !name.contains('/') && !name.contains('\\')) {
                    "В папке найдено недопустимое имя файла"
                }
                val relPath = if (relative.isEmpty()) name else "$relative/$name"
                val target = File(root, relPath).canonicalFile
                require(target.path.startsWith(rootPath)) { "Недопустимый путь в папке игры" }

                if (child.isDirectory) {
                    check(target.mkdirs() || target.isDirectory) { "Не удалось создать каталог: $name" }
                    copyTree(child, relPath)
                } else if (child.isFile) {
                    target.parentFile?.let { check(it.mkdirs() || it.isDirectory) }
                    val input = context.contentResolver.openInputStream(child.uri)
                        ?: error("Не удалось прочитать файл: $name")
                    input.use { src ->
                        target.outputStream().use { dst ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                val count = src.read(buffer)
                                if (count < 0) break
                                totalBytes += count
                                require(totalBytes <= MAX_TOTAL_BYTES) {
                                    "Размер папки игры превышает 8 ГБ"
                                }
                                dst.write(buffer, 0, count)
                            }
                        }
                    }
                }
            }
        }

        copyTree(tree, "")
        val cue = root.walkTopDown().firstOrNull {
            it.isFile && it.extension.equals("cue", ignoreCase = true)
        } ?: error("В выбранной папке не найден CUE-файл")
        val cueText = cue.readText()
        val fileRegex = Regex("""(?im)^\s*FILE\s+(?:"([^"]+)"|(\S+))\s+(\S+)\s*$""")
        val fileMatches = fileRegex.findAll(cueText).toList()
        require(fileMatches.isNotEmpty()) { "В CUE не найдены команды FILE" }
        require(Regex("""(?im)^\s*TRACK\s+\d+\s+""").containsMatchIn(cueText)) {
            "В CUE не найдены дорожки TRACK"
        }

        val binFiles = fileMatches.map { match ->
            val groups = match.groupValues
            val relativeName = if (groups[1].isNotBlank()) groups[1] else groups[2]
            val fileType = groups[3].uppercase()
            require(fileType == "BINARY") {
                "Пока поддерживаются дорожки типа BINARY (найдено $fileType)"
            }
            val referenced = File(cue.parentFile, relativeName).canonicalFile
            require(referenced.path.startsWith(rootPath)) {
                "CUE ссылается за пределы папки игры"
            }
            require(referenced.isFile && referenced.length() > 0L) {
                "Не найден файл дорожки из CUE: $relativeName"
            }
            referenced
        }.distinctBy { it.canonicalPath }

        return ImportedPs1Folder(
            name = cue.nameWithoutExtension,
            binUri = Uri.fromFile(binFiles.first()),
            cueUri = Uri.fromFile(cue.canonicalFile)
        )
    }
}
