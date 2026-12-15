package com.example.llama

import android.app.ActivityManager
import android.net.Uri
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import com.arm.aichat.AiChat
import com.arm.aichat.InferenceEngine
import com.arm.aichat.gguf.GgufMetadata
import com.arm.aichat.gguf.GgufMetadataReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream

class MainActivity : ComponentActivity() {

    private lateinit var engine: InferenceEngine
    private var generationJob: Job? = null

    private var isModelReady by mutableStateOf(false)
    private var isGenerating by mutableStateOf(false)
    private var liveTps by mutableStateOf("0.0 t/s")
    private var liveRam by mutableStateOf("-- / -- GB")

    private val uiMessages = mutableStateListOf(
        ChatMessage("Engine ready. Open Menu -> Settings -> SELECT .GGUF FILE to load a model.", isUser = false)
    )
    private val lastAssistantMsg = StringBuilder()

    private val getContent = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let { handleSelectedModel(it) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        updateRamReadout()

        lifecycleScope.launch(Dispatchers.Default) {
            engine = AiChat.getInferenceEngine(applicationContext)
        }

        setContent {
            MonochromeLlamaApp(
                messages = uiMessages,
                liveTps = liveTps,
                liveRam = liveRam,
                onSendMessage = { prompt -> handleUserInput(prompt) },
                onPickModelFile = { getContent.launch(arrayOf("*/*")) }
            )
        }
    }

    private fun handleSelectedModel(uri: Uri) {
        uiMessages.add(ChatMessage("Parsing GGUF metadata...", isUser = false))

        lifecycleScope.launch(Dispatchers.IO) {
            contentResolver.openInputStream(uri)?.use {
                GgufMetadataReader.create().readStructuredMetadata(it)
            }?.let { metadata ->
                val modelName = metadata.filename() + FILE_EXTENSION_GGUF
                contentResolver.openInputStream(uri)?.use { input ->
                    ensureModelFile(modelName, input)
                }?.let { modelFile ->
                    loadModel(modelName, modelFile)
                    withContext(Dispatchers.Main) {
                        isModelReady = true
                        updateRamReadout()
                        uiMessages.add(ChatMessage("Loaded $modelName. Ready to chat.", isUser = false))
                    }
                }
            }
        }
    }

    private suspend fun ensureModelFile(modelName: String, input: InputStream) =
        withContext(Dispatchers.IO) {
            File(ensureModelsDirectory(), modelName).also { file ->
                if (!file.exists()) {
                    withContext(Dispatchers.Main) {
                        uiMessages.add(ChatMessage("Copying $modelName to app storage...", isUser = false))
                    }
                    FileOutputStream(file).use { input.copyTo(it) }
                }
            }
        }

    private suspend fun loadModel(modelName: String, modelFile: File) =
        withContext(Dispatchers.IO) {
            withContext(Dispatchers.Main) {
                uiMessages.add(ChatMessage("Loading $modelName into RAM...", isUser = false))
            }
            engine.loadModel(modelFile.path)
        }

    private fun handleUserInput(userMsg: String) {
        if (!isModelReady) {
            uiMessages.add(ChatMessage("No model loaded yet. Open Settings to select a .gguf file.", isUser = false))
            return
        }
        if (isGenerating) return

        isGenerating = true
        uiMessages.add(ChatMessage(userMsg, isUser = true))
        lastAssistantMsg.clear()
        uiMessages.add(ChatMessage("", isUser = false))

        var tokenCount = 0
        val startTimeNs = System.nanoTime()

        generationJob = lifecycleScope.launch(Dispatchers.Default) {
            engine.sendUserPrompt(userMsg)
                .onCompletion {
                    withContext(Dispatchers.Main) {
                        isGenerating = false
                        updateRamReadout()
                    }
                }.collect { token ->
                    tokenCount++
                    val elapsedSec = (System.nanoTime() - startTimeNs) / 1_000_000_000.0
                    val tps = if (elapsedSec > 0.05) tokenCount / elapsedSec else 0.0

                    withContext(Dispatchers.Main) {
                        liveTps = "${"%.1f".format(tps)} t/s"
                        val lastIndex = uiMessages.lastIndex
                        if (lastIndex >= 0 && !uiMessages[lastIndex].isUser) {
                            uiMessages[lastIndex] = ChatMessage(
                                text = lastAssistantMsg.append(token).toString(),
                                isUser = false
                            )
                        }
                    }
                }
        }
    }

    private fun updateRamReadout() {
        val am = getSystemService(ACTIVITY_SERVICE) as ActivityManager
        val info = ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        val totalGb = info.totalMem / (1024.0 * 1024.0 * 1024.0)
        val usedGb = (info.totalMem - info.availMem) / (1024.0 * 1024.0 * 1024.0)
        liveRam = "${"%.1f".format(usedGb)} / ${"%.1f".format(totalGb)} GB"
    }

    private fun ensureModelsDirectory() =
        File(filesDir, DIRECTORY_MODELS).also {
            if (it.exists() && !it.isDirectory) { it.delete() }
            if (!it.exists()) { it.mkdir() }
        }

    override fun onStop() {
        generationJob?.cancel()
        super.onStop()
    }

    override fun onDestroy() {
        if (::engine.isInitialized) engine.destroy()
        super.onDestroy()
    }

    companion object {
        private val TAG = MainActivity::class.java.simpleName
        private const val DIRECTORY_MODELS = "models"
        private const val FILE_EXTENSION_GGUF = ".gguf"
    }
}

fun GgufMetadata.filename() = when {
    basic.name != null -> {
        basic.name?.let { name ->
            basic.sizeLabel?.let { size -> "$name-$size" } ?: name
        }
    }
    architecture?.architecture != null -> {
        architecture?.architecture?.let { arch ->
            basic.uuid?.let { uuid -> "$arch-$uuid" } ?: "$arch-${System.currentTimeMillis()}"
        }
    }
    else -> "model-${System.currentTimeMillis()}"
}
