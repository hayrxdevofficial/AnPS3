package com.hayrxdev.anps3

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

@Composable
fun LocalProfilePicker(
    profiles: List<String>,
    activeProfile: String,
    onChoose: (String) -> Unit,
    onAdd: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var newName by remember { mutableStateOf("") }
    var creating by remember { mutableStateOf(false) }
    val avatars = listOf("🎮", "👾", "🚀", "🌌", "🦊", "🐼", "⭐", "🤖")

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(listOf(Color(0xFF101A2D), Color(0xFF050914)))
            ).padding(horizontal = 24.dp, vertical = 28.dp)
        ) {
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("AnPS", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onDismiss) { Text("Назад", color = Color(0xFF9BCBFF)) }
                }
                Spacer(Modifier.weight(1f))
                Text("КТО ИГРАЕТ?", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                Spacer(Modifier.height(10.dp))
                Text("Выбери локальный профиль", color = Color(0xFF9DB5D3), fontSize = 14.sp)
                Spacer(Modifier.height(34.dp))
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    items(profiles) { profile ->
                        val index = profiles.indexOf(profile)
                        val selected = profile == activeProfile
                        Column(
                            Modifier.width(112.dp).clickable { onChoose(profile) },
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(
                                Modifier.size(88.dp)
                                    .background(Color(0xFF1C3558), CircleShape)
                                    .border(if (selected) 3.dp else 1.dp, if (selected) Color(0xFF66B8FF) else Color(0x665A88B7), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(avatars[index % avatars.size], fontSize = 39.sp)
                            }
                            Spacer(Modifier.height(12.dp))
                            Text(profile, color = if (selected) Color.White else Color(0xFFB7C8DD), fontSize = 14.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal, textAlign = TextAlign.Center, maxLines = 1)
                            if (selected) Text("Активный", color = Color(0xFF78C2FF), fontSize = 11.sp)
                        }
                    }
                    item {
                        Column(
                            Modifier.width(112.dp).clickable { creating = true },
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(
                                Modifier.size(88.dp).background(Color(0xFF17263D), CircleShape)
                                    .border(1.dp, Color(0x665A88B7), CircleShape),
                                contentAlignment = Alignment.Center
                            ) { Text("+", color = Color.White, fontSize = 42.sp) }
                            Spacer(Modifier.height(12.dp))
                            Text("Добавить", color = Color(0xFFB7C8DD), fontSize = 14.sp)
                        }
                    }
                }
                if (creating) {
                    Spacer(Modifier.height(26.dp))
                    Surface(color = Color(0xFF14243B), shape = RoundedCornerShape(18.dp), modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth()) {
                        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("Новый пользователь", color = Color.White, fontWeight = FontWeight.Bold)
                            OutlinedTextField(
                                value = newName,
                                onValueChange = { newName = it.take(20) },
                                singleLine = true,
                                label = { Text("Имя профиля") },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(
                                onClick = {
                                    val name = newName.trim()
                                    if (name.isNotEmpty() && profiles.none { it.equals(name, true) }) {
                                        onAdd(name)
                                        newName = ""
                                        creating = false
                                    }
                                },
                                enabled = newName.trim().isNotEmpty() && profiles.none { it.equals(newName.trim(), true) },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Создать профиль") }
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                Text("Профили хранятся только на этом устройстве. PSN не используется.", color = Color(0xFF7189A6), fontSize = 11.sp, textAlign = TextAlign.Center)
            }
        }
    }
}
