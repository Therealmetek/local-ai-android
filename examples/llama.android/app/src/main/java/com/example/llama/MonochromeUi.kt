// Keep the exact same `package ...` line that is at the top of your MainActivity.kt!
package com.example.llama

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

// ==========================================
// EDIT THESE TO CUSTOMIZE YOUR APP
// ==========================================
private val AppBg = Color(0xFF000000)         // Pure black background
private val SurfaceBg = Color(0xFF111111)     // Slightly lifted black for bars/cards
private val BorderColor = Color(0xFF2E2E2E)   // Thin gray borders
private val TextPrimary = Color(0xFFFFFFFF)   // Pure white text
private val TextMuted = Color(0xFF888888)     // Muted gray labels

private const val APP_TITLE = "LOCAL // AI"
private const val DEFAULT_RAM_LIMIT_GB = 2.0f // Safe default for 4GB RAM phones
// ==========================================

data class ChatSession(
    val id: String,
    val title: String,
    val modelName: String = "qwen2.5-1.5b-q4_k_m.gguf",
    val temperature: Float = 0.7f,
    val maxTpsCap: Int = 20
)

data class ChatMessage(
    val text: String,
    val isUser: Boolean
)

@Composable
fun MonochromeLlamaApp(
    messages: List<ChatMessage>,
    liveTps: String = "0.0 t/s",
    liveRam: String = "1.4 / 4.0 GB",
    onSendMessage: (String) -> Unit,
    onPickModelFile: () -> Unit
) {
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    var showSettings by remember { mutableStateOf(false) }
    var ramLimitGb by remember { mutableFloatStateOf(DEFAULT_RAM_LIMIT_GB) }
    var chats by remember {
        mutableStateOf(
            listOf(
                ChatSession("1", "New Chat"),
                ChatSession("2", "Qwen 1.5B Test")
            )
        )
    }
    var activeChatId by remember { mutableStateOf("1") }
    var editingChat by remember { mutableStateOf<ChatSession?>(null) }

    // Full-screen Settings View
    if (showSettings) {
        SettingsScreen(
            ramLimitGb = ramLimitGb,
            onRamLimitChange = { ramLimitGb = it },
            onPickModelFile = onPickModelFile,
            onBack = { showSettings = false }
        )
        return
    }

    // Main Screen + Left-Side Slider Drawer
    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = SurfaceBg,
                drawerContentColor = TextPrimary,
                modifier = Modifier.width(290.dp)
            ) {
                // PINNED TOP HEADER (Does not scroll)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "CHATS",
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 14.sp,
                        color = TextPrimary
                    )
                    IconButton(onClick = {
                        scope.launch { drawerState.close() }
                        showSettings = true
                    }) {
                        Icon(Icons.Default.Settings, contentDescription = "Settings", tint = TextPrimary)
                    }
                }
                HorizontalDivider(color = BorderColor)

                // SCROLLABLE CHAT LIST
                LazyColumn(modifier = Modifier.weight(1f)) {
                    items(chats, key = { it.id }) { chat ->
                        var menuExpanded by remember { mutableStateOf(false) }
                        val isSelected = chat.id == activeChatId

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(if (isSelected) Color(0xFF1F1F1F) else Color.Transparent)
                                .clickable {
                                    activeChatId = chat.id
                                    scope.launch { drawerState.close() }
                                }
                                .padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(chat.title, color = TextPrimary, fontSize = 14.sp)
                                Text(
                                    text = "${chat.modelName} • T:${"%.1f".format(chat.temperature)}",
                                    color = TextMuted,
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace
                                )
                            }

                            // 3-DOTS MENU PER CHAT
                            Box {
                                IconButton(onClick = { menuExpanded = true }) {
                                    Icon(Icons.Default.MoreVert, contentDescription = "Options", tint = TextMuted)
                                }
                                DropdownMenu(
                                    expanded = menuExpanded,
                                    onDismissRequest = { menuExpanded = false },
                                    containerColor = SurfaceBg
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("Edit Model / Temp / t/s", color = TextPrimary) },
                                        onClick = {
                                            menuExpanded = false
                                            editingChat = chat
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Delete Chat", color = TextPrimary) },
                                        onClick = {
                                            menuExpanded = false
                                            chats = chats.filterNot { it.id == chat.id }
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    ) {
        // MAIN CHAT SCREEN
        var inputText by remember { mutableStateOf("") }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(AppBg)
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // Top Bar + Compact Telemetry
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(SurfaceBg)
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { scope.launch { drawerState.open() } }) {
                    Icon(Icons.Default.Menu, contentDescription = "Menu", tint = TextPrimary)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(APP_TITLE, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp, fontFamily = FontFamily.Monospace)
                    Text("$liveTps  |  RAM: $liveRam", color = TextMuted, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                }
            }
            HorizontalDivider(color = BorderColor)

            // Message Feed
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(vertical = 14.dp)
            ) {
                items(messages) { msg ->
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = if (msg.isUser) Alignment.CenterEnd else Alignment.CenterStart
                    ) {
                        Text(
                            text = msg.text,
                            color = if (msg.isUser) AppBg else TextPrimary,
                            fontSize = 14.sp,
                            modifier = Modifier
                                .background(
                                    color = if (msg.isUser) TextPrimary else SurfaceBg,
                                    shape = RoundedCornerShape(6.dp)
                                )
                                .border(1.dp, BorderColor, RoundedCornerShape(6.dp))
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }
            }

            // Bottom Input Bar
            HorizontalDivider(color = BorderColor)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(SurfaceBg)
                    .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    placeholder = { Text("Prompt...", color = TextMuted) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        focusedBorderColor = TextPrimary,
                        unfocusedBorderColor = BorderColor
                    ),
                    modifier = Modifier.weight(1f),
                    singleLine = true
                )
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = {
                        if (inputText.isNotBlank()) {
                            onSendMessage(inputText.trim())
                            inputText = ""
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = TextPrimary, contentColor = AppBg),
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text("SEND", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                }
            }
        }
    }

    // Per-Chat Edit Popup (Temperature, t/s Cap, Model)
    editingChat?.let { chat ->
        var temp by remember { mutableFloatStateOf(chat.temperature) }
        var tpsCap by remember { mutableFloatStateOf(chat.maxTpsCap.toFloat()) }

        AlertDialog(
            onDismissRequest = { editingChat = null },
            containerColor = SurfaceBg,
            titleContentColor = TextPrimary,
            textContentColor = TextPrimary,
            title = { Text("CHAT CONFIG", fontFamily = FontFamily.Monospace, fontSize = 15.sp) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Model: ${chat.modelName}", color = TextMuted, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                    Text("Temperature: ${"%.2f".format(temp)}", fontSize = 13.sp)
                    Slider(value = temp, onValueChange = { temp = it }, valueRange = 0.0f..1.5f)
                    Text("Tokens/sec Cap: ${tpsCap.toInt()} t/s", fontSize = 13.sp)
                    Slider(value = tpsCap, onValueChange = { tpsCap = it }, valueRange = 5f..60f)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    chats = chats.map {
                        if (it.id == chat.id) it.copy(temperature = temp, maxTpsCap = tpsCap.toInt()) else it
                    }
                    editingChat = null
                }) {
                    Text("SAVE", color = TextPrimary, fontFamily = FontFamily.Monospace)
                }
            }
        )
    }
}

@Composable
private fun SettingsScreen(
    ramLimitGb: Float,
    onRamLimitChange: (Float) -> Unit,
    onPickModelFile: () -> Unit,
    onBack: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppBg)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Top Bar with Left-Facing Back Arrow
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(SurfaceBg)
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TextPrimary)
            }
            Text("SETTINGS", color = TextPrimary, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
        }
        HorizontalDivider(color = BorderColor)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            // 1. System Compatibility & RAM Limiter
            Text("SYSTEM COMPATIBILITY", color = TextMuted, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(SurfaceBg, RoundedCornerShape(6.dp))
                    .border(1.dp, BorderColor, RoundedCornerShape(6.dp))
                    .padding(14.dp)
            ) {
                Text("RAM Limiter: ${"%.1f".format(ramLimitGb)} GB", color = TextPrimary, fontSize = 14.sp)
                Text("Blocks models that exceed safe free RAM.", color = TextMuted, fontSize = 12.sp)
                Slider(value = ramLimitGb, onValueChange = onRamLimitChange, valueRange = 1.0f..8.0f)
            }

            // 2. Llama Checking
            Text("LLAMA ENGINE", color = TextMuted, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(SurfaceBg, RoundedCornerShape(6.dp))
                    .border(1.dp, BorderColor, RoundedCornerShape(6.dp))
                    .padding(14.dp)
            ) {
                Text("Status: libai_chat.so Loaded", color = TextPrimary, fontSize = 14.sp, fontFamily = FontFamily.Monospace)
                Text("Context Cap: 2048 tokens (4GB safe)", color = TextMuted, fontSize = 12.sp)
            }

            // 3. Models (GGUF Connection)
            Text("MODELS (GGUF)", color = TextMuted, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
            Button(
                onClick = onPickModelFile,
                colors = ButtonDefaults.buttonColors(containerColor = TextPrimary, contentColor = AppBg),
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("SELECT .GGUF FILE", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
            }
        }
    }
}
