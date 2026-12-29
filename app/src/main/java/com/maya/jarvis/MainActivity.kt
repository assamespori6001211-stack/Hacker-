package com.maya.jarvis

import android.Manifest
import android.content.Intent
import android.provider.Settings
import android.os.Bundle
import android.os.Build
import android.content.pm.PackageManager
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.weight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.core.content.ContextCompat
import com.maya.jarvis.data.ChatMessage
import java.util.Locale

class MainActivity : ComponentActivity() {
    private var speechRecognizer: SpeechRecognizer? = null
    private var textToSpeech: TextToSpeech? = null
    private var ttsReady = false
    var pendingWakeTranscript by mutableStateOf<String?>(null)
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingWakeTranscript = intent.getStringExtra(EXTRA_WAKE_TRANSCRIPT)
        textToSpeech = TextToSpeech(this) { result -> ttsReady = result == TextToSpeech.SUCCESS }
        setContent {
            val assistantViewModel: AssistantViewModel = viewModel()
            MayaJarvisApp(assistantViewModel, this)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingWakeTranscript = intent.getStringExtra(EXTRA_WAKE_TRANSCRIPT)
    }

    fun clearWakeTranscript() {
        pendingWakeTranscript = null
    }

    fun listen(language: String, onResult: (String) -> Unit, onFailure: (String) -> Unit) {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            onFailure("Speech recognition is not available on this device.")
            return
        }
        speechRecognizer?.destroy()
        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this).also { recognizer ->
            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) = Unit
                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() = Unit
                override fun onEvent(eventType: Int, params: Bundle?) = Unit
                override fun onPartialResults(partialResults: Bundle?) = Unit

                override fun onResults(results: Bundle?) {
                    val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    if (text.isNullOrBlank()) onFailure("No speech was recognized. Please try again.")
                    else onResult(text)
                }

                override fun onError(error: Int) {
                    val message = when (error) {
                        SpeechRecognizer.ERROR_AUDIO -> "Microphone audio could not be captured."
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission is required."
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Speech recognition needs a working network connection."
                        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech was recognized. Please try again."
                        else -> "Speech recognition failed (code $error)."
                    }
                    onFailure(message)
                }
            })
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
                if (language != "Auto-detect") putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageLocale(language))
            }
            recognizer.startListening(intent)
        }
    }

    fun speak(text: String, language: String, rate: Float) {
        if (!ttsReady) return
        val locale = if (language == "Auto-detect") Locale.getDefault() else Locale.forLanguageTag(languageLocale(language))
        val result = textToSpeech?.setLanguage(locale)
        if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) return
        textToSpeech?.setSpeechRate(rate.coerceIn(0.65f, 1.5f))
        textToSpeech?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "maya-jarvis-reply")
    }

    override fun onDestroy() {
        speechRecognizer?.destroy()
        textToSpeech?.stop()
        textToSpeech?.shutdown()
        super.onDestroy()
    }

    private fun languageLocale(language: String): String = when (language) {
        "Hindi" -> "hi-IN"
        "English" -> "en-US"
        "Bhojpuri" -> "bho-IN"
        "Thethi" -> "hi-IN"
        "Maithili" -> "mai-IN"
        "Assamese" -> "as-IN"
        else -> "en-US"
    }

    companion object {
        const val EXTRA_WAKE_TRANSCRIPT = "wake_transcript"
    }
}

private enum class Destination(val title: String) {
    CHAT("Assistant"),
    HISTORY("History"),
    SETTINGS("Settings")
}

@Composable
private fun MayaJarvisApp(viewModel: AssistantViewModel, activity: MainActivity) {
    val state by viewModel.state.collectAsState()
    var destination by remember { mutableStateOf(Destination.CHAT) }
    val palette = if (state.darkTheme) {
        darkColorScheme(
            primary = Color(0xFFB8A7FF),
            secondary = Color(0xFF73D9CF),
            background = Color(0xFF101118),
            surface = Color(0xFF191B25),
            surfaceVariant = Color(0xFF242633)
        )
    } else {
        lightColorScheme(
            primary = Color(0xFF5640B5),
            secondary = Color(0xFF006B63),
            background = Color(0xFFF7F5FC),
            surface = Color.White
        )
    }
    MaterialTheme(colorScheme = palette) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                    Destination.entries.forEach { item ->
                        val icon = when (item) {
                            Destination.CHAT -> Icons.Default.Chat
                            Destination.HISTORY -> Icons.Default.History
                            Destination.SETTINGS -> Icons.Default.Settings
                        }
                        NavigationBarItem(
                            selected = destination == item,
                            onClick = { destination = item },
                            icon = { Icon(icon, contentDescription = item.title) },
                            label = { Text(item.title) }
                        )
                    }
                }
            }
        ) { padding ->
            Column(Modifier.fillMaxSize().padding(padding)) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("MAYA + JARVIS", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(destination.title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.secondary)
                    }
                    if (destination == Destination.CHAT) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = viewModel::newConversation) {
                                Icon(Icons.Default.Add, contentDescription = "New chat")
                            }
                            PersonaPicker(state.assistant, viewModel::chooseAssistant)
                        }
                    }
                }
                when (destination) {
                    Destination.CHAT -> ChatScreen(state, viewModel, activity)
                    Destination.HISTORY -> HistoryScreen(state, viewModel) { destination = Destination.CHAT }
                    Destination.SETTINGS -> SettingsScreen(state, viewModel)
                }
            }
        }
    }
}

@Composable
private fun PersonaPicker(selected: String, onSelect: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { expanded = true }) { Text(selected) }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            listOf("MAYA", "JARVIS").forEach { name ->
                DropdownMenuItem(text = { Text(name) }, onClick = { onSelect(name); expanded = false })
            }
        }
    }
}

@Composable
private fun ChatScreen(state: AssistantState, viewModel: AssistantViewModel, activity: MainActivity) {
    var draft by remember { mutableStateOf("") }
    var voiceError by remember { mutableStateOf<String?>(null) }
    val wakeTranscript = activity.pendingWakeTranscript
    LaunchedEffect(wakeTranscript) {
        if (!wakeTranscript.isNullOrBlank()) {
            draft = wakeTranscript
            activity.clearWakeTranscript()
        }
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) activity.listen(state.language, { draft = it }, { voiceError = it })
        else voiceError = "Microphone permission was denied. Enable it in Android Settings to use voice input."
    }
    val lastAnswer = state.messages.lastOrNull()?.takeIf { it.role == "model" }
    LaunchedEffect(lastAnswer?.id, state.speakReplies, state.assistant, state.language, state.speechRate) {
        if (lastAnswer != null && state.speakReplies) {
            activity.speak(lastAnswer.text, state.language, state.speechRate)
        }
    }

    Column(Modifier.fillMaxSize()) {
        if (state.messages.isEmpty()) {
            Card(
                Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(Modifier.padding(20.dp)) {
                    Text("Your assistant, your choice.", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Chat with ${state.assistant}. Add a Gemini API key in Settings to begin.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(state.messages, key = { it.id }) { message -> MessageBubble(message) }
            if (state.busy) item { Text("${state.assistant} is thinking…", color = MaterialTheme.colorScheme.secondary) }
            state.error?.let { error ->
                item {
                    NoticeCard(error, isError = true) { viewModel.clearNotices() }
                }
            }
        }
        voiceError?.let { error ->
            NoticeCard(error, isError = true) { voiceError = null }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconButton(onClick = {
                if (androidx.core.content.ContextCompat.checkSelfPermission(activity, Manifest.permission.RECORD_AUDIO) ==
                    android.content.pm.PackageManager.PERMISSION_GRANTED
                ) activity.listen(state.language, { draft = it }, { voiceError = it })
                else permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }) {
                Icon(Icons.Default.Mic, contentDescription = "Speak", tint = MaterialTheme.colorScheme.secondary)
            }
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("Message ${state.assistant}…") },
                maxLines = 4,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text)
            )
            FloatingActionButton(
                onClick = { viewModel.send(draft); draft = "" },
                modifier = Modifier.size(48.dp),
                shape = CircleShape,
                containerColor = MaterialTheme.colorScheme.primary
            ) { Icon(Icons.Default.Send, contentDescription = "Send") }
        }
    }
}

@Composable
private fun MessageBubble(message: ChatMessage) {
    val fromUser = message.role == "user"
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (fromUser) Arrangement.End else Arrangement.Start) {
        Surface(
            color = if (fromUser) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
            contentColor = if (fromUser) Color(0xFF171421) else MaterialTheme.colorScheme.onSurface,
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth(0.88f)
        ) {
            Column(Modifier.padding(horizontal = 15.dp, vertical = 11.dp)) {
                Text(if (fromUser) "You" else message.assistant, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Text(message.text)
            }
        }
    }
}

@Composable
private fun HistoryScreen(state: AssistantState, viewModel: AssistantViewModel, openChat: () -> Unit) {
    var query by remember { mutableStateOf("") }
    var pendingDelete by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it; viewModel.search(it) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Search messages") },
            singleLine = true
        )
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(if (query.isBlank()) "Conversations" else "Matching messages", style = MaterialTheme.typography.titleMedium)
            if (state.conversations.isNotEmpty()) {
                TextButton(onClick = { pendingDelete = "__all__" }) { Text("Clear all") }
            }
        }
        val results = if (query.isBlank()) emptyList() else state.searchResults
        if (query.isNotBlank()) {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(results, key = { it.id }) { message ->
                    Card(onClick = { viewModel.openConversation(message.conversationId); openChat() }, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                        Column(Modifier.padding(14.dp)) {
                            Text("${message.assistant} · ${message.role}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                            Text(message.text, maxLines = 3)
                        }
                    }
                }
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(state.conversations, key = { it }) { id ->
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                        Row(Modifier.fillMaxWidth().padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Chat · ${id.take(8)}", Modifier.weight(1f))
                            TextButton(onClick = { viewModel.openConversation(id); openChat() }) { Text("Open") }
                            IconButton(onClick = { pendingDelete = id }) { Icon(Icons.Default.Delete, contentDescription = "Delete chat") }
                        }
                    }
                }
                if (state.conversations.isEmpty()) item { Text("Your saved conversations will appear here.", Modifier.padding(top = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }
    if (pendingDelete != null) {
        val deleteAll = pendingDelete == "__all__"
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(if (deleteAll) "Clear all chat history?" else "Delete this chat?") },
            text = { Text("This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    if (deleteAll) viewModel.clearHistory() else viewModel.deleteConversation(pendingDelete!!)
                    pendingDelete = null
                }) { Text(if (deleteAll) "Clear history" else "Delete") }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun SettingsScreen(state: AssistantState, viewModel: AssistantViewModel) {
    var showKeyDialog by remember { mutableStateOf(false) }
    var editIndex by remember { mutableStateOf<Int?>(null) }
    var deleteIndex by remember { mutableStateOf<Int?>(null) }
    var keyLabel by remember { mutableStateOf("") }
    var keyValue by remember { mutableStateOf("") }
    var expanded by remember { mutableStateOf(false) }
    var languageExpanded by remember { mutableStateOf(false) }
    var keyExpanded by remember { mutableStateOf(false) }
    var appPickerVisible by remember { mutableStateOf(false) }
    var accessibilityEnabled by remember { mutableStateOf(false) }
    var accessibilityStatus by remember { mutableStateOf<String?>(null) }
    var listeningStatus by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val installedApps = remember(context) {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        context.packageManager.queryIntentActivities(launcher, 0)
            .mapNotNull { info ->
                val activityInfo = info.activityInfo ?: return@mapNotNull null
                InstalledApp(info.loadLabel(context.packageManager).toString(), activityInfo.packageName)
            }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
    }
    fun startListeningService() {
        try {
            ContextCompat.startForegroundService(context, Intent(context, WakeListeningService::class.java))
            listeningStatus = "Listening started with a visible foreground notification."
        } catch (exception: IllegalStateException) {
            listeningStatus = "Android did not allow the listening service to start: ${exception.message}"
        }
    }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startListeningService()
        else listeningStatus = "Notification permission is required for the visible listening service."
    }
    val microphonePermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) {
            listeningStatus = "Microphone permission is required to listen."
        } else if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            startListeningService()
        }
    }
    fun requestListeningStart() {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            microphonePermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        } else if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            startListeningService()
        }
    }

    DisposableEffect(lifecycleOwner, context) {
        val refresh = { accessibilityEnabled = MayaAccessibilityService.isEnabled(context) }
        refresh()
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refresh()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp)
    ) {
        item {
            SettingsSection("Gemini API") {
                Text("Keys are encrypted on this device. Up to four keys can be stored.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                state.keys.forEach { key ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(key.label, fontWeight = FontWeight.Medium)
                            Text("••••${key.value.takeLast(4)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton(onClick = { viewModel.validateKey(key.value) }) { Text("Test") }
                        TextButton(onClick = {
                            editIndex = key.slot
                            keyLabel = key.label
                            keyValue = ""
                            showKeyDialog = true
                        }) { Text("Edit") }
                        IconButton(onClick = { deleteIndex = key.slot }) { Icon(Icons.Default.Delete, contentDescription = "Delete API key") }
                    }
                }
                if (state.keys.size < 4) {
                    OutlinedButton(onClick = {
                        editIndex = null
                        keyLabel = "Gemini key ${state.keys.size + 1}"
                        keyValue = ""
                        showKeyDialog = true
                    }) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Text(" Add API key")
                    }
                }
                state.status?.let { Text(it, color = MaterialTheme.colorScheme.secondary) }
                state.error?.let { NoticeCard(it, true) { viewModel.clearNotices() } }
                if (state.keys.isNotEmpty()) {
                    Box {
                        OutlinedButton(onClick = { keyExpanded = true }) {
                            Text("Primary key: ${state.keys.firstOrNull { it.slot == state.selectedKeySlot }?.label ?: state.keys.first().label}")
                        }
                        DropdownMenu(expanded = keyExpanded, onDismissRequest = { keyExpanded = false }) {
                            state.keys.forEach { key ->
                                DropdownMenuItem(
                                    text = { Text(key.label) },
                                    onClick = { viewModel.chooseKeySlot(key.slot); keyExpanded = false }
                                )
                            }
                        }
                    }
                }
            }
        }
        item {
            SettingsSection("AI model") {
                Box {
                    OutlinedButton(onClick = { expanded = true }) { Text(state.model) }
                    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                        state.models.forEach { model ->
                            DropdownMenuItem(text = { Text(model) }, onClick = { viewModel.chooseModel(model); expanded = false })
                        }
                    }
                }
                Text("Model availability can vary by API key, region and Gemini account quota.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            SettingsSection("Voice and language") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Speak assistant replies")
                        Text("Uses voices installed on this device.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = state.speakReplies, onCheckedChange = viewModel::setSpeakReplies)
                }
                Text("Speech speed: ${"%.1f".format(state.speechRate)}×")
                Slider(value = state.speechRate, onValueChange = viewModel::chooseSpeechRate, valueRange = 0.65f..1.5f)
                Box {
                    OutlinedButton(onClick = { languageExpanded = true }) { Text("Response language: ${state.language}") }
                    DropdownMenu(expanded = languageExpanded, onDismissRequest = { languageExpanded = false }) {
                        listOf("Auto-detect", "Hindi", "English", "Hinglish", "Bhojpuri", "Thethi", "Maithili", "Assamese").forEach { language ->
                            DropdownMenuItem(text = { Text(language) }, onClick = { viewModel.chooseLanguage(language); languageExpanded = false })
                        }
                    }
                }
                Text("Voice recognition is one turn at a time and may use your device's speech service. Continuous/background wake listening is not enabled.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            SettingsSection("Background listening") {
                Text("Wake names: MAYA and JARVIS")
                Text(
                    "Starts only while this app is open and after you grant microphone and notification permission. Android shows an ongoing notification. This does not start after reboot.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = ::requestListeningStart) { Text("Start listening") }
                    OutlinedButton(onClick = {
                        context.stopService(Intent(context, WakeListeningService::class.java))
                        listeningStatus = "Background listening stopped."
                    }) { Text("Stop") }
                }
                listeningStatus?.let { Text(it, color = MaterialTheme.colorScheme.secondary) }
            }
        }
        item {
            SettingsSection("Installed apps") {
                Text("Open an installed app. Cross-app screen interaction requires the accessibility service below.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedButton(onClick = { appPickerVisible = true }) { Text("Choose installed app") }
            }
        }
        item {
            SettingsSection("Accessibility and virtual mouse") {
                Text(
                    if (accessibilityEnabled) "Accessibility service is enabled."
                    else "Accessibility service is off. Android requires you to enable it manually."
                )
                if (!accessibilityEnabled) {
                    Button(onClick = {
                        context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    }) { Text("Open Android Accessibility settings") }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            accessibilityStatus = if (MayaAccessibilityService.startFloatingControls()) {
                                "Floating cursor controls started. Use Close on the floating panel to stop."
                            } else {
                                "Could not start the controls. Re-open Accessibility settings and check that the service is enabled."
                            }
                        }) { Text("Start floating mouse") }
                        OutlinedButton(onClick = {
                            MayaAccessibilityService.stopFloatingControls()
                            accessibilityStatus = "Floating controls stopped."
                        }) { Text("Stop") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            accessibilityStatus = if (MayaAccessibilityService.goBack()) "Back action performed." else "Back action is unavailable."
                        }) { Text("Back") }
                        OutlinedButton(onClick = {
                            accessibilityStatus = if (MayaAccessibilityService.goHome()) "Home action performed." else "Home action is unavailable."
                        }) { Text("Home") }
                        if (android.os.Build.VERSION.SDK_INT >= 28) {
                            OutlinedButton(onClick = {
                                accessibilityStatus = if (MayaAccessibilityService.lockScreen()) "Screen locked." else "Lock screen action is unavailable."
                            }) { Text("Lock screen") }
                        }
                    }
                }
                accessibilityStatus?.let { Text(it, color = MaterialTheme.colorScheme.secondary) }
                Text(
                    "When enabled, Android grants this service access to screen content and gestures in other apps. It runs only after your explicit system-level approval. Power-off, restart and screen-on remain blocked by Android.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        item {
            SettingsSection("Privacy and device access") {
                Text("MAYA + JARVIS stores chat history locally and sends prompts to Google Gemini using your selected API key. Microphone access is requested only when you tap the microphone.")
                Text("Accessibility automation, call/SMS actions, wake-word service, reboot controls and backup/export are not included in this build. No background recording or device control runs.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            SettingsSection("Appearance") {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(if (state.darkTheme) "Dark theme" else "Light theme")
                    Switch(checked = state.darkTheme, onCheckedChange = viewModel::setDarkTheme)
                }
            }
        }
        item {
            SettingsSection("About") {
                Text("MAYA + JARVIS · Version 1.0.0")
                Text("Native Android · Kotlin · Jetpack Compose", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    if (showKeyDialog) {
        AlertDialog(
            onDismissRequest = { showKeyDialog = false },
            title = { Text(if (editIndex == null) "Add Gemini API key" else "Edit Gemini API key") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(value = keyLabel, onValueChange = { keyLabel = it }, label = { Text("Label") }, singleLine = true)
                    OutlinedTextField(
                        value = keyValue,
                        onValueChange = { keyValue = it },
                        label = { Text(if (editIndex == null) "API key" else "New API key (optional)") },
                        placeholder = { if (editIndex != null) Text("Leave blank to keep current key") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true
                    )
                }
                if (appPickerVisible) {
                    AlertDialog(
                        onDismissRequest = { appPickerVisible = false },
                        title = { Text("Open installed app") },
                        text = {
                            LazyColumn {
                                items(installedApps, key = { it.packageName }) { app ->
                                    TextButton(
                                        modifier = Modifier.fillMaxWidth(),
                                        onClick = {
                                            val launchIntent = context.packageManager.getLaunchIntentForPackage(app.packageName)
                                            if (launchIntent == null) {
                                                accessibilityStatus = "Could not open ${app.label}."
                                            } else {
                                                context.startActivity(launchIntent)
                                            }
                                            appPickerVisible = false
                                        }
                                    ) { Text(app.label, Modifier.fillMaxWidth()) }
                                }
                            }
                        },
                        confirmButton = { TextButton(onClick = { appPickerVisible = false }) { Text("Close") } }
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.saveKey(keyLabel, keyValue, editIndex)
                    showKeyDialog = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showKeyDialog = false }) { Text("Cancel") } }
        )
    }

    private data class InstalledApp(val label: String, val packageName: String)
    deleteIndex?.let { index ->
        AlertDialog(
            onDismissRequest = { deleteIndex = null },
            title = { Text("Delete API key?") },
            text = { Text("The encrypted key will be removed from this device.") },
            confirmButton = { TextButton(onClick = { viewModel.deleteKey(index); deleteIndex = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleteIndex = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun SettingsSection(title: String, content: @Composable () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}

@Composable
private fun NoticeCard(text: String, isError: Boolean, onDismiss: () -> Unit) {
    Card(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        colors = CardDefaults.cardColors(containerColor = if (isError) Color(0xFF402328) else MaterialTheme.colorScheme.surface)
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, Modifier.weight(1f), color = if (isError) Color(0xFFFFC1C1) else MaterialTheme.colorScheme.onSurface)
            TextButton(onClick = onDismiss) { Text("Dismiss") }
        }
    }
}
