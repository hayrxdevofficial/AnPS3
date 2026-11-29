package com.hayrxdev.anps3

import android.content.Intent
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import coil.compose.AsyncImage
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Gamepad
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.focusable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.documentfile.provider.DocumentFile

private data class GameEntry(val name: String, val uri: Uri, val extension: String, val cueUri: Uri? = null, val coverUri: Uri? = null)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { AnPSApp() }
    }
}

@Composable
private fun AnPSApp() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("anps3", 0) }
    val games = remember { mutableStateListOf<GameEntry>() }
    val scope = rememberCoroutineScope()
    var zipImportStatus by remember { mutableStateOf("") }
    var selected by remember { mutableIntStateOf(-1) }
    var showSettings by remember { mutableStateOf(false) }
    var showBiosViewer by remember { mutableStateOf(false) }
    var biosReport by remember { mutableStateOf("Выбери BIOS, firmware, ELF или PKG для анализа.") }
    var biosLoading by remember { mutableStateOf(false) }
    var profiles by remember { mutableStateOf(prefs.getStringSet("local_profiles", setOf("Игрок 1"))?.toList()?.ifEmpty { listOf("Игрок 1") } ?: listOf("Игрок 1")) }
    var activeProfile by remember { mutableStateOf(prefs.getString("active_profile", profiles.first()) ?: profiles.first()) }
    var showAccount by remember { mutableStateOf(!prefs.getBoolean("profile_selected", false)) }
    var showStore by remember { mutableStateOf(false) }
    var storeSearch by remember { mutableStateOf("") }
    var pendingCoverUri by remember { mutableStateOf<Uri?>(null) }
    var showPlatformPicker by remember { mutableStateOf(false) }
    var selectedPlatform by remember { mutableStateOf(prefs.getString("platform", "PS1") ?: "PS1") }
    var controlMode by remember { mutableStateOf(prefs.getString("controls", "Авто") ?: "Авто") }
    var soundEnabled by remember { mutableStateOf(prefs.getBoolean("sounds", true)) }
    var startupScreen by remember { mutableStateOf(true) }
    var revealHeader by remember { mutableStateOf(false) }
    var revealLibrary by remember { mutableStateOf(false) }
    var revealAddButton by remember { mutableStateOf(false) }
    var focusedControl by remember { mutableStateOf("") }
    var pressedButtons by remember { mutableStateOf(setOf<VirtualButton>()) }
    var pendingBinUri by remember { mutableStateOf<Uri?>(null) }
    var pendingGenericUri by remember { mutableStateOf<Uri?>(null) }
    var pendingGenericName by remember { mutableStateOf("") }
    var pendingBinName by remember { mutableStateOf("") }
    var pendingGameName by remember { mutableStateOf("") }
    var pendingCueUri by remember { mutableStateOf<Uri?>(null) }
    var installerError by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        if (soundEnabled) {
            playSound(context, R.raw.ps3_startup) { startupScreen = false }
            delay(8000)
            startupScreen = false
        } else {
            delay(350)
            startupScreen = false
        }
    }

    LaunchedEffect(startupScreen) {
        if (!startupScreen) {
            delay(120)
            revealHeader = true
            delay(180)
            revealLibrary = true
            delay(220)
            revealAddButton = true
        }
    }

    val ps1FolderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            try { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) { }
            zipImportStatus = "Импорт папки PS1…"
            scope.launch {
                val result = withContext(Dispatchers.IO) { runCatching { Ps1FolderImporter.importFolder(context, uri) } }
                result.onSuccess { imported ->
                    val entry = GameEntry(imported.name, imported.binUri, "PS1", imported.cueUri)
                    val existing = games.indexOfFirst { it.name == entry.name && it.extension == "PS1" }
                    if (existing >= 0) games[existing] = entry else games.add(entry)
                    selected = games.indexOf(entry)
                    zipImportStatus = "Добавлено: ${entry.name} • все дорожки CUE проверены"
                    android.widget.Toast.makeText(context, "Добавлена игра: ${entry.name}", android.widget.Toast.LENGTH_LONG).show()
                }.onFailure {
                    zipImportStatus = "Ошибка импорта: ${it.message ?: "не удалось прочитать папку"}"
                    installerError = zipImportStatus
                    android.widget.Toast.makeText(context, zipImportStatus, android.widget.Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    val cuePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) { }
            val cueName = DocumentFile.fromSingleUri(context, uri)?.name ?: "file"
            if (!cueName.endsWith(".cue", ignoreCase = true)) {
                installerError = "Нужен файл .cue"
            } else {
                pendingCueUri = uri
                installerError = ""
            }
        }
    }

    val coverPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) { }
            pendingCoverUri = uri
        }
    }

    val zipPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            zipImportStatus = "Распаковка ZIP…"
            scope.launch {
                val result = withContext(Dispatchers.IO) { runCatching { ZipGameImporter.importPs1Zip(context, uri) } }
                result.onSuccess { imported ->
                    val entry = GameEntry(imported.name, imported.binUri, "PS1", imported.cueUri)
                    val existing = games.indexOfFirst { it.name == entry.name && it.extension == "PS1" }
                    if (existing >= 0) games[existing] = entry else games.add(entry)
                    selected = games.indexOf(entry)
                    zipImportStatus = "Добавлено: " + entry.name
                }.onFailure { zipImportStatus = "Ошибка ZIP: " + (it.message ?: "не удалось распаковать") }
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) { }
            val fileName = DocumentFile.fromSingleUri(context, uri)?.name ?: "game.bin"
            if (!fileName.endsWith(".bin", ignoreCase = true)) {
                installerError = "Сначала выбери BIN-файл игры (.bin)."
            } else {
                pendingBinUri = uri
                pendingBinName = fileName
                pendingGameName = fileName.substringBeforeLast('.', fileName)
                pendingCueUri = null
                installerError = ""
            }
        }
    }

    val genericGamePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) { }
            val fileName = DocumentFile.fromSingleUri(context, uri)?.name ?: "game"
            val ext = fileName.substringAfterLast(".", "").lowercase()
            val allowed = when (selectedPlatform) {
                "PS2" -> setOf("iso", "chd", "cso", "elf", "isz")
                "PS3" -> setOf("iso", "pkg", "elf")
                "PS4" -> setOf("pkg", "iso", "elf")
                else -> emptySet()
            }
            if (ext !in allowed) installerError = "Для $selectedPlatform неподдерживаемый тип файла: .$ext"
            else { pendingGenericUri = uri; pendingGenericName = fileName; installerError = "" }
        }
    }

    val biosFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) { }
            biosLoading = true
            scope.launch {
                val result = withContext(Dispatchers.IO) { runCatching { BiosInspector.inspect(context, uri).asText() } }
                biosReport = result.getOrElse { "Не удалось прочитать файл: ${it.message ?: "ошибка доступа"}" }
                biosLoading = false
                showBiosViewer = true
            }
        }
    }

    MaterialTheme(colorScheme = darkColorScheme(
        primary = Color(0xFF69B7FF), secondary = Color(0xFF9BCEFF),
        background = Color(0xFF080F1C), surface = Color(0xFF111D30)
    )) {
        Box(Modifier.fillMaxSize()
            .onPreviewKeyEvent { event ->
                if (showSettings || showAccount || showStore || controlMode == "Контроллер") {
                    false
                } else {
                    val native = event.nativeKeyEvent
                    val button = VirtualButton.fromKeyCode(native.keyCode)
                    if (button == null) {
                        false
                    } else {
                        when (native.action) {
                            AndroidKeyEvent.ACTION_DOWN -> pressedButtons = pressedButtons + button
                            AndroidKeyEvent.ACTION_UP -> pressedButtons = pressedButtons - button
                        }
                        true
                    }
                }
            }
            .background(Brush.verticalGradient(listOf(
                if (selected >= 0) Color(0xFF173D64) else Color(0xFF142B49),
                Color(0xFF0B1424), Color(0xFF070C15)
            )))) {
            AnimatedVisibility(
                visible = !startupScreen,
                enter = fadeIn(tween(500)) + slideInVertically(initialOffsetY = { it / 24 }, animationSpec = tween(500))
            ) {
                val platformGames = games.filter { it.extension == selectedPlatform }
                val featuredGame = platformGames.firstOrNull { games.indexOf(it) == selected }
                    ?: platformGames.firstOrNull()

                Column(Modifier.fillMaxSize().padding(horizontal = 26.dp, vertical = 14.dp)) {
                    AnimatedVisibility(visible = revealHeader, enter = fadeIn(tween(450)) + slideInVertically(initialOffsetY = { -it / 4 })) {
                        Row(Modifier.fillMaxWidth().padding(bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column {
                                Text("AnPS", color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.sp)
                                Text("Добро пожаловать, $activeProfile", color = Color(0xFFA8BBD3), fontSize = 11.sp)
                            }
                            Spacer(Modifier.width(30.dp))
                            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                listOf("PS1", "PS2", "PS3", "PS4").forEach { platform ->
                                    val active = selectedPlatform == platform
                                    Surface(
                                        onClick = {
                                            selectedPlatform = platform
                                            prefs.edit().putString("platform", platform).apply()
                                            selected = games.indexOfFirst { it.extension == platform }
                                        },
                                        shape = RoundedCornerShape(22.dp),
                                        color = if (active) Color(0xFF315F91) else Color.Transparent,
                                        border = BorderStroke(1.dp, if (active) Color(0xFF8CCBFF) else Color(0x335E82AA))
                                    ) {
                                        Text(platform, modifier = Modifier.padding(horizontal = 15.dp, vertical = 8.dp),
                                            color = if (active) Color.White else Color(0xFFA9BBD0), fontSize = 12.sp,
                                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium)
                                    }
                                }
                            }
                            TextButton(onClick = { showStore = true }) { Text("Магазин", color = Color(0xFFB8D7F5)) }
                            TextButton(onClick = { showAccount = true }) { Text("Профиль", color = Color(0xFFB8D7F5)) }
                            TextButton(onClick = { showSettings = true }) { Text("Настройки", color = Color(0xFFB8D7F5)) }
                        }
                    }

                    AnimatedVisibility(visible = revealLibrary, modifier = Modifier.weight(1f), enter = fadeIn(tween(650)) + slideInVertically(initialOffsetY = { it / 12 })) {
                        Box(Modifier.fillMaxWidth().fillMaxHeight(), contentAlignment = Alignment.CenterStart) {
                            if (featuredGame?.coverUri != null) {
                                AsyncImage(model = featuredGame.coverUri, contentDescription = null, modifier = Modifier.fillMaxSize(),
                                    contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                            }
                            Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(
                                0f to Color(0xF5081426), 0.48f to Color(0xCC081426), 1f to Color(0x33081426))))
                            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0x22050A12), Color(0xFF080F1C)))))
                            if (featuredGame == null) {
                                Column(Modifier.fillMaxWidth(0.72f).padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(13.dp)) {
                                    Text("ИГРОВАЯ БИБЛИОТЕКА", color = Color(0xFF8FC9FF), fontSize = 12.sp, letterSpacing = 3.sp)
                                    Text("Твоя следующая\nигра начинается здесь", color = Color.White, fontSize = 34.sp, lineHeight = 39.sp, fontWeight = FontWeight.Bold)
                                    Text(when (selectedPlatform) {
                                        "PS1" -> "Добавь папку с CUE и BIN-дорожками, чтобы начать."
                                        "PS2" -> "Добавь ISO, CHD, CSO, ISZ или ELF."
                                        else -> "Добавь файл игры. Поддержка запуска зависит от готовности движка."
                                    }, color = Color(0xFFB2C4D9), fontSize = 14.sp)
                                    Button(onClick = {
                                        if (selectedPlatform == "PS1") ps1FolderPicker.launch(null)
                                        else genericGamePicker.launch(arrayOf("*/*"))
                                    }, shape = RoundedCornerShape(10.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEAF4FF), contentColor = Color(0xFF10243B))) {
                                        Icon(Icons.Default.Add, null)
                                        Spacer(Modifier.width(7.dp))
                                        Text("Добавить игру", fontWeight = FontWeight.Bold)
                                    }
                                }
                            } else {
                                Column(Modifier.fillMaxWidth(0.68f).padding(start = 12.dp, end = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Text("ИЗ ТВОЕЙ БИБЛИОТЕКИ  •  $selectedPlatform", color = Color(0xFF9BCFFF), fontSize = 11.sp, letterSpacing = 2.sp, fontWeight = FontWeight.Bold)
                                    Text(featuredGame.name, color = Color.White, fontSize = 36.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold,
                                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Text("Выбрана в твоей игровой коллекции", color = Color(0xFFB6C7DB), fontSize = 13.sp)
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Button(onClick = {
                                            val game = featuredGame
                                            if (game.extension == "PS1" && game.cueUri != null) {
                                                context.startActivity(Intent(context, Ps1EmulatorActivity::class.java).apply {
                                                    putExtra("binUri", game.uri.toString()); putExtra("cueUri", game.cueUri.toString())
                                                })
                                            } else if (game.extension == "PS2") {
                                                context.startActivity(Intent(context, Ps2EmulatorActivity::class.java).apply { putExtra("gameUri", game.uri.toString()) })
                                            } else if (game.extension == "PS3" || game.extension == "PS4") {
                                                biosLoading = true
                                                scope.launch {
                                                    val result = withContext(Dispatchers.IO) { runCatching { BiosInspector.inspect(context, game.uri).asText() } }
                                                    biosReport = result.getOrElse { "Не удалось проверить файл: ${it.message ?: "ошибка чтения"}" } +
                                                        "\n\nИгровой движок ${game.extension} пока не запускает эту игру."
                                                    biosLoading = false
                                                    showBiosViewer = true
                                                }
                                            } else {
                                                android.widget.Toast.makeText(context, "${game.extension}: игровой движок ещё не подключён.", android.widget.Toast.LENGTH_LONG).show()
                                            }
                                        }, shape = RoundedCornerShape(10.dp),
                                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEAF4FF), contentColor = Color(0xFF10243B))) {
                                            Icon(Icons.Default.Gamepad, null); Spacer(Modifier.width(8.dp)); Text("Играть", fontWeight = FontWeight.Bold)
                                        }
                                        OutlinedButton(onClick = { biosReport = "Игра: ${featuredGame.name}\nПлатформа: ${featuredGame.extension}"; showBiosViewer = true },
                                            shape = RoundedCornerShape(10.dp), border = BorderStroke(1.dp, Color(0xFF8DBCE8))) {
                                            Text("Информация", color = Color.White)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    AnimatedVisibility(visible = revealAddButton, enter = fadeIn(tween(450)) + slideInVertically(initialOffsetY = { it / 5 })) {
                        Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 10.dp)) {
                            Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("ТВОИ ИГРЫ", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                                Spacer(Modifier.weight(1f))
                                TextButton(onClick = {
                                    if (selectedPlatform == "PS1") ps1FolderPicker.launch(null)
                                    else genericGamePicker.launch(arrayOf("*/*"))
                                }) {
                                    Icon(Icons.Default.Add, null, tint = Color(0xFF9BCFFF)); Text("Добавить", color = Color(0xFF9BCFFF))
                                }
                            }
                            if (platformGames.isEmpty()) {
                                Text("Здесь появятся добавленные игры", color = Color(0xFF8197B1), fontSize = 12.sp)
                            } else {
                                androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(end = 12.dp)) {
                                    items(platformGames) { game ->
                                        val gameIndex = games.indexOf(game)
                                        val active = featuredGame == game
                                        val interaction = remember { MutableInteractionSource() }
                                        val hovered by interaction.collectIsHoveredAsState()
                                        Surface(modifier = Modifier.width(158.dp).height(94.dp).hoverable(interaction).clickable {
                                            selected = gameIndex
                                            if (soundEnabled) playSound(context, R.raw.snd_cursor)
                                        }, shape = RoundedCornerShape(10.dp), color = Color(0xFF172A42),
                                            border = BorderStroke(if (active || hovered) 2.dp else 1.dp,
                                                if (active || hovered) Color(0xFF8CCBFF) else Color(0x446C91B8)),
                                            shadowElevation = if (active || hovered) 10.dp else 2.dp) {
                                            Box(Modifier.fillMaxSize()) {
                                                if (game.coverUri != null) {
                                                    AsyncImage(model = game.coverUri, contentDescription = game.name, modifier = Modifier.fillMaxSize(),
                                                        contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                                                } else {
                                                    Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                                                        Icon(Icons.Default.Gamepad, null, tint = Color(0xFFB7D9FA), modifier = Modifier.size(27.dp))
                                                        Text(game.extension, color = Color(0xFFA6C9ED), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                                    }
                                                }
                                                Box(Modifier.fillMaxWidth().align(Alignment.BottomCenter)
                                                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE9000814))))
                                                    .padding(horizontal = 8.dp, vertical = 6.dp)) {
                                                    Text(game.name, color = Color.White, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (pressedButtons.isNotEmpty() && !startupScreen) {
                Text(
                    "Ввод: " + pressedButtons.joinToString(" + ") { it.displayName },
                    color = Color.White,
                    fontSize = 12.sp,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 86.dp)
                )
            }

            if (startupScreen) {
                Box(Modifier.fillMaxSize().background(Color(0xFF0066B3)), contentAlignment = Alignment.Center) {
                    Text("AnPS", color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Bold)
                }
            }

            if (showStore) {
                AlertDialog(
                    onDismissRequest = { showStore = false },
                    title = { Text("Магазин игр AnPS") },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedTextField(value = storeSearch, onValueChange = { storeSearch = it }, label = { Text("Поиск по каталогу") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            Text("Каталог homebrew и бесплатных проектов. Коммерческие игры и BIOS здесь не распространяются.", color = Color(0xFF9CB8D6), fontSize = 12.sp)
                            val ps1CatalogUrl = "https://www.psx-place.com/resources/categories/homebrew-games.22/"
                            val ps2CatalogUrl = "https://www.psx-place.com/resources/?page=1&prefix_id=3"
                            @Composable
                            fun CatalogLink(title: String, subtitle: String, url: String) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = Color(0xFF1A3454),
                                    modifier = Modifier.fillMaxWidth().clickable {
                                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                                    }
                                ) {
                                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text(title, color = Color.White, fontWeight = FontWeight.Bold)
                                            Text(subtitle, color = Color(0xFFBBD7F5), fontSize = 12.sp)
                                        }
                                        Text("↗", color = Color(0xFF8FBCEB), fontSize = 20.sp)
                                    }
                                }
                            }
                            CatalogLink("Каталог игр PS1", "Открыть проверяемый раздел homebrew-проектов", ps1CatalogUrl)
                            CatalogLink("Каталог игр PS2", "Открыть проекты и загрузки PS2", ps2CatalogUrl)
                            OutlinedButton(
                                onClick = { showStore = false; zipPicker.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Импортировать скачанный ZIP") }
                            if (zipImportStatus.isNotBlank()) Text(zipImportStatus, color = Color(0xFFBBD7F5), fontSize = 12.sp)
                            Text("PS1: можно импортировать ZIP или выбрать папку с CUE и всеми BIN-дорожками. PS2: модуль Play! уже подключён; импортируй поддерживаемый образ через библиотеку PS2. Каталоги homebrew открываются в браузере.", color = Color(0xFF9CB8D6), fontSize = 12.sp)
                        }
                    },
                    confirmButton = { TextButton(onClick = { showStore = false; storeSearch = "" }) { Text("Закрыть") } }
                )
            }

            if (showPlatformPicker) {
                AlertDialog(
                    onDismissRequest = { showPlatformPicker = false },
                    title = { Text("Выбрать PlayStation") },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("PS1", "PS2", "PS3", "PS4").forEach { platform ->
                                OutlinedButton(
                                    onClick = {
                                        selectedPlatform = platform
                                        prefs.edit().putString("platform", platform).apply()
                                        selected = -1
                                        showPlatformPicker = false
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text(if (selectedPlatform == platform) "✓  $platform" else platform) }
                            }
                        }
                    },
                    confirmButton = { TextButton(onClick = { showPlatformPicker = false }) { Text("Закрыть") } }
                )
            }

            if (showSettings) {
                AlertDialog(onDismissRequest = { showSettings = false },
                    title = { Text("Настройки AnPS") },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("Управление", fontWeight = FontWeight.Bold)
                            listOf("Авто", "Контроллер", "Клавиатура").forEach { option ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    RadioButton(selected = controlMode == option, onClick = {
                                        controlMode = option
                                        prefs.edit().putString("controls", option).apply()
                                        pressedButtons = emptySet()
                                    })
                                    Text(option)
                                }
                            }
                            Text("Раскладка клавиатуры", fontWeight = FontWeight.Bold)
                            Text("W / A / S / D — движение (левый стик)")
                            Text("Стрелки — D-pad")
                            Text("E — квадрат   R — круг")
                            Text("T — треугольник   Y — крестик")
                            Text("H — PS / Home")
                            Text("Управление активно в режимах «Авто» и «Клавиатура».")
                            HorizontalDivider()
                            Text("Система", fontWeight = FontWeight.Bold)
                            OutlinedButton(
                                onClick = { showSettings = false; showBiosViewer = true },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("BIOSPS — BIOS / Firmware Viewer") }
                            Text("Чтение выбранных файлов без root и без прав администратора Android.", color = Color(0xFF9CB8D6), fontSize = 11.sp)
                            HorizontalDivider()
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Звуки интерфейса", Modifier.weight(1f))
                                Switch(checked = soundEnabled, onCheckedChange = {
                                    soundEnabled = it
                                    prefs.edit().putBoolean("sounds", it).apply()
                                })
                            }
                        }
                    },
                    confirmButton = { TextButton(onClick = { showSettings = false }) { Text("Готово") } })
            }

            if (showBiosViewer) {
                AlertDialog(
                    onDismissRequest = { showBiosViewer = false },
                    title = { Text("BIOSPS — анализ BIOS / Firmware") },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                if (biosLoading) "Анализ файла…" else biosReport,
                                color = Color(0xFFBBD7F5),
                                fontSize = 11.sp,
                                lineHeight = 15.sp,
                                maxLines = 22,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "BIOSPS только читает файл, вычисляет SHA-256 и проверяет известные заголовки. Он не устанавливает, не изменяет и не расшифровывает прошивки.",
                                color = Color(0xFF9CB8D6),
                                fontSize = 11.sp
                            )
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            biosFilePicker.launch(arrayOf("*/*"))
                        }) { Text("Выбрать файл") }
                    },
                    dismissButton = {
                        TextButton(onClick = { showBiosViewer = false }) { Text("Закрыть") }
                    }
                )
            }

            if (pendingBinUri != null) {
                AlertDialog(
                    onDismissRequest = { pendingBinUri = null; pendingCueUri = null; pendingCoverUri = null; installerError = "" },
                    title = { Text("AnPS Game Installer") },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            OutlinedTextField(
                                value = pendingGameName,
                                onValueChange = { pendingGameName = it },
                                label = { Text("Game Name") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text("BIN: $pendingBinName", color = Color(0xFFBBD7F5))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                OutlinedButton(onClick = { coverPicker.launch(arrayOf("image/*")) }) { Text("Выбрать обложку") }
                                Spacer(Modifier.width(8.dp))
                                Text(pendingCoverUri?.let { "Обложка выбрана" } ?: "Без обложки", color = Color(0xFF9CB8D6), maxLines = 1)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Button(onClick = { cuePicker.launch(arrayOf("*/*")) }) { Text("Cue: Select") }
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    pendingCueUri?.let { DocumentFile.fromSingleUri(context, it)?.name ?: "Selected" } ?: "Не выбран",
                                    color = if (pendingCueUri == null) Color(0xFF9CB8D6) else Color(0xFF8FE0B0),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (installerError.isNotBlank()) {
                                Text(installerError, color = MaterialTheme.colorScheme.error)
                            }
                            Text("Выбери CUE-файл, который описывает этот BIN. После установки нажми плитку игры в библиотеке, чтобы запустить её.",
                                color = Color(0xFF9CB8D6), fontSize = 12.sp)
                        }
                    },
                    confirmButton = {
                        TextButton(
                            enabled = pendingGameName.isNotBlank() && pendingCueUri != null,
                            onClick = {
                                val binUri = pendingBinUri
                                val cueUri = pendingCueUri
                                if (binUri != null && cueUri != null) {
                                    val entry = GameEntry(pendingGameName.trim(), binUri, "PS1", cueUri, pendingCoverUri)
                                    val existing = games.indexOfFirst { it.uri == binUri }
                                    if (existing >= 0) games[existing] = entry else games.add(entry)
                                    selected = games.indexOfFirst { it.uri == binUri }
                                    if (soundEnabled) playSound(context, R.raw.snd_trophy)
                                    pendingBinUri = null
                                    pendingCueUri = null
                                    pendingCoverUri = null
                                    installerError = ""
                                }
                            }
                        ) { Text("Install") }
                    },
                    dismissButton = {
                        TextButton(onClick = { pendingBinUri = null; pendingCueUri = null; installerError = "" }) { Text("Cancel") }
                    }
                )
            }

            if (pendingGenericUri != null) {
                AlertDialog(
                    onDismissRequest = { pendingGenericUri = null; pendingGenericName = "" },
                    title = { Text("Добавить игру $selectedPlatform") },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(pendingGenericName, color = Color(0xFFBBD7F5))
                            Text(when (selectedPlatform) {
                                "PS2" -> "Образы: ISO, CHD, CSO, ISZ и ELF. Многодорожечные CUE/BIN добавим отдельно. Play! использует встроенный HLE BIOS — отдельный BIOS-файл не нужен."
                                "PS3" -> "ISO, PKG и ELF добавляются в библиотеку. Сейчас развиваем загрузчик ELF, анализ PKG и PowerPC/PPU; полноценный игровой запуск ещё не готов."
                                else -> "PKG, ISO и ELF добавляются в библиотеку для анализа. PS4 использует x86-64, но полноценный совместимый движок и запуск игр ещё не реализованы."
                            }, color = Color(0xFF9CB8D6), fontSize = 12.sp)
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            val uri = pendingGenericUri
                            if (uri != null) {
                                val entry = GameEntry(pendingGenericName.substringBeforeLast("."), uri, selectedPlatform)
                                val existing = games.indexOfFirst { it.uri == uri && it.extension == selectedPlatform }
                                if (existing >= 0) games[existing] = entry else games.add(entry)
                                selected = games.indexOf(entry)
                                if (soundEnabled) playSound(context, R.raw.snd_trophy)
                            }
                            pendingGenericUri = null; pendingGenericName = ""
                        }) { Text("Добавить") }
                    },
                    dismissButton = { TextButton(onClick = { pendingGenericUri = null; pendingGenericName = "" }) { Text("Отмена") } }
                )
            }

            if (showAccount) {
                LocalProfilePicker(
                    profiles = profiles,
                    activeProfile = activeProfile,
                    onChoose = { name ->
                        activeProfile = name
                        prefs.edit().putString("active_profile", name).putBoolean("profile_selected", true).apply()
                        showAccount = false
                    },
                    onAdd = { name ->
                        profiles = (profiles + name).distinct()
                        activeProfile = name
                        prefs.edit()
                            .putStringSet("local_profiles", profiles.toSet())
                            .putString("active_profile", name)
                            .putBoolean("profile_selected", true)
                            .apply()
                        showAccount = false
                    },
                    onDismiss = { showAccount = false }
                )
            }
        }
    }
}

private fun playSound(context: android.content.Context, soundRes: Int, onComplete: () -> Unit = {}) {
    try {
        MediaPlayer.create(context, soundRes)?.apply {
            setOnCompletionListener { player -> player.release(); onComplete() }
            setOnErrorListener { player, _, _ -> player.release(); onComplete(); true }
            start()
        }
    } catch (_: Exception) {
        onComplete()
        // Audio is optional; the interface remains usable if playback is unavailable.
    }
}
