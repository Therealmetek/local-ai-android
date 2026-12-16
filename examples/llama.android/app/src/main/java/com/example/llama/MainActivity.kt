package com.example.llama

import android.app.ActivityManager
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.GravityCompat
import androidx.drawerlayout.widget.DrawerLayout
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.arm.aichat.InferenceEngine
import com.arm.aichat.internal.InferenceEngineImpl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : AppCompatActivity() {

    private lateinit var engine: InferenceEngine
    private val prefs by lazy { getSharedPreferences("local_ai_prefs", MODE_PRIVATE) }

    // Views
    private lateinit var drawerLayout: DrawerLayout
    private lateinit var tvModelTitle: TextView
    private lateinit var tvStatusBadge: TextView
    private lateinit var tvWarningBanner: TextView
    private lateinit var tvRamInfo: TextView
    private lateinit var rvChat: RecyclerView
    private lateinit var cbThink: CheckBox
    private lateinit var etPrompt: EditText
    private lateinit var btnSend: Button

    // State
    private val chatAdapter = SimpleChatAdapter()
    private var activeModelPfd: ParcelFileDescriptor? = null
    private var activeModelUri: Uri? = null
    private var activeModelName: String = ""
    private var supportsThinking: Boolean = false
    private var isModelReady: Boolean = false
    private var isGenerating: Boolean = false
    private var generationJob: Job? = null

    // Saved slider settings (Moto G7 4GB defaults)
    private var selectedCtx = 1024
    private var selectedThreads = 4
    private var selectedMaxPredict = 256
    private var appliedCtx = 1024
    private var appliedThreads = 4

    private val systemPrompt = "You are a concise, helpful offline AI assistant."

    // Zero-copy Storage Access Framework picker
    private val openModelLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: SecurityException) {
                // Provider only allows temporary permission
            }
            prefs.edit().putString("last_model_uri", uri.toString()).apply()
            drawerLayout.closeDrawer(GravityCompat.START)
            loadModelFromUriZeroCopy(uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        engine = InferenceEngineImpl(applicationContext)

        // Bind views
        drawerLayout = findViewById(R.id.drawer_layout)
        tvModelTitle = findViewById(R.id.tv_model_title)
        tvStatusBadge = findViewById(R.id.tv_status_badge)
        tvWarningBanner = findViewById(R.id.tv_warning_banner)
        tvRamInfo = findViewById(R.id.tv_ram_info)
        rvChat = findViewById(R.id.rv_chat)
        cbThink = findViewById(R.id.cb_think)
        etPrompt = findViewById(R.id.et_prompt)
        btnSend = findViewById(R.id.btn_send)

        rvChat.layoutManager = LinearLayoutManager(this).apply { stackFromEnd = true }
        rvChat.adapter = chatAdapter

        findViewById<Button>(R.id.btn_menu).setOnClickListener {
            updateRamInfo()
            drawerLayout.openDrawer(GravityCompat.START)
        }

        setupDrawerControls()
        setupChatControls()
        updateRamInfo()

        // Autoload last selected .gguf without copying
        val savedUri = prefs.getString("last_model_uri", null)
        if (!savedUri.isNullOrBlank()) {
            loadModelFromUriZeroCopy(Uri.parse(savedUri))
        } else {
            showWarning("Open the ☰ menu to select a .gguf model from your phone.")
        }
    }

    private fun setupDrawerControls() {
        selectedCtx = prefs.getInt("ctx_size", 1024)
        selectedThreads = prefs.getInt("threads", 4)
        selectedMaxPredict = prefs.getInt("max_predict", 256)
        appliedCtx = selectedCtx
        appliedThreads = selectedThreads

        val tvCtx = findViewById<TextView>(R.id.tv_ctx_label)
        val seekCtx = findViewById<SeekBar>(R.id.seek_ctx)
        val tvThreads = findViewById<TextView>(R.id.tv_threads_label)
        val seekThreads = findViewById<SeekBar>(R.id.seek_threads)
        val tvPredict = findViewById<TextView>(R.id.tv_predict_label)
        val seekPredict = findViewById<SeekBar>(R.id.seek_predict)

        // Context Slider: 512 to 4096 (step 256)
        tvCtx.text = "Context Window: $selectedCtx tokens"
        seekCtx.progress = ((selectedCtx - 512) / 256).coerceIn(0, 14)
        seekCtx.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                selectedCtx = 512 + (progress * 256)
                tvCtx.text = "Context Window: $selectedCtx tokens"
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {
                prefs.edit().putInt("ctx_size", selectedCtx).apply()
                engine.setConfig(selectedCtx, selectedThreads)
                checkPendingReloadWarning()
            }
        })

        // Threads Slider: 1 to 8
        tvThreads.text = "CPU Threads: $selectedThreads"
        seekThreads.progress = (selectedThreads - 1).coerceIn(0, 7)
        seekThreads.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                selectedThreads = progress + 1
                tvThreads.text = "CPU Threads: $selectedThreads"
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {
                prefs.edit().putInt("threads", selectedThreads).apply()
                engine.setConfig(selectedCtx, selectedThreads)
                checkPendingReloadWarning()
            }
        })

        // Max Predict Slider: 128 to 1024 (step 128)
        tvPredict.text = "Max Reply Length: $selectedMaxPredict tokens"
        seekPredict.progress = ((selectedMaxPredict - 128) / 128).coerceIn(0, 7)
        seekPredict.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                selectedMaxPredict = 128 + (progress * 128)
                tvPredict.text = "Max Reply Length: $selectedMaxPredict tokens"
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {
                prefs.edit().putInt("max_predict", selectedMaxPredict).apply()
            }
        })

        // + New Chat button
        findViewById<Button>(R.id.btn_new_chat).setOnClickListener {
            drawerLayout.closeDrawer(GravityCompat.START)
            startNewChat()
        }

        // Select .gguf button
        findViewById<Button>(R.id.btn_select_model).setOnClickListener {
            openModelLauncher.launch(arrayOf("*/*"))
        }

        // Reload Model button
        findViewById<Button>(R.id.btn_reload_model).setOnClickListener {
            val uri = activeModelUri
            if (uri == null) {
                Toast.makeText(this, "Select a .gguf model first.", Toast.LENGTH_SHORT).show()
            } else {
                drawerLayout.closeDrawer(GravityCompat.START)
                loadModelFromUriZeroCopy(uri)
            }
        }
    }

    private fun setupChatControls() {
        btnSend.setOnClickListener {
            if (isGenerating) {
                // Allow user to cancel slow generation immediately
                generationJob?.cancel()
            } else {
                sendMessage()
            }
        }
    }

    private fun checkPendingReloadWarning() {
        if (isModelReady && (selectedCtx != appliedCtx || selectedThreads != appliedThreads)) {
            showWarning("Context/Threads changed — tap 'RELOAD MODEL (APPLY)' in the ☰ menu to apply (starts a new chat).")
        } else {
            hideWarning()
        }
    }

    private fun startNewChat() {
        generationJob?.cancel()
        isGenerating = false
        chatAdapter.clear()
        updateSendButtonState()

        if (!isModelReady) return

        tvStatusBadge.text = "RESETTING..."
        lifecycleScope.launch {
            engine.resetChat()
            engine.setSystemPrompt(systemPrompt)
            tvStatusBadge.text = "READY"
            updateRamInfo()
            if (selectedCtx != appliedCtx || selectedThreads != appliedThreads) {
                checkPendingReloadWarning()
            } else {
                hideWarning()
            }
        }
    }

    private fun loadModelFromUriZeroCopy(uri: Uri) {
        generationJob?.cancel()
        isGenerating = false
        isModelReady = false
        activeModelUri = uri
        tvStatusBadge.text = "LOADING..."
        updateSendButtonState()

        lifecycleScope.launch(Dispatchers.IO) {
            try {
                // Unload previous model before closing its file descriptor
                engine.unloadModel()
                activeModelPfd?.close()

                val pfd = contentResolver.openFileDescriptor(uri, "r")
                    ?: throw IllegalStateException("Cannot access file. Please re-select it.")
                activeModelPfd = pfd

                var displayName = "model.gguf"
                contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) displayName = cursor.getString(idx) ?: displayName
                    }
                }
                activeModelName = displayName

                // RAM pre-flight check
                val am = getSystemService(ACTIVITY_SERVICE) as ActivityManager
                val memInfo = ActivityManager.MemoryInfo()
                am.getMemoryInfo(memInfo)
                val availMb = memInfo.availMem / (1024 * 1024)
                val modelMb = (pfd.statSize.coerceAtLeast(0L)) / (1024 * 1024)
                val estNeededMb = modelMb + 300 + (selectedCtx / 8)

                withContext(Dispatchers.Main) {
                    tvModelTitle.text = displayName
                    if (modelMb > 0 && availMb < estNeededMb) {
                        showWarning("Low RAM: ${availMb}MB free, model + ${selectedCtx} ctx needs ~${estNeededMb}MB. Lower Context slider if it crashes.")
                    } else {
                        hideWarning()
                    }
                }

                engine.setConfig(selectedCtx, selectedThreads)
                val loaded = engine.loadModel("/proc/self/fd/${pfd.fd}")
                if (!loaded) {
                    throw IllegalStateException("Failed to load GGUF. Try lowering Context to 512.")
                }

                engine.setSystemPrompt(systemPrompt)
                appliedCtx = selectedCtx
                appliedThreads = selectedThreads
                isModelReady = true

                // Detect if model supports <think> reasoning
                val lower = displayName.lowercase()
                supportsThinking = listOf("qwen3", "deepseek", "r1", "qwq", "think")
                    .any { lower.contains(it) }

                withContext(Dispatchers.Main) {
                    chatAdapter.clear()
                    cbThink.isEnabled = supportsThinking
                    cbThink.alpha = if (supportsThinking) 1.0f else 0.4f
                    if (!supportsThinking) cbThink.isChecked = false
                    tvStatusBadge.text = "READY"
                    updateRamInfo()
                    updateSendButtonState()
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    isModelReady = false
                    tvStatusBadge.text = "ERROR"
                    showWarning("Load failed: ${e.message}")
                    updateSendButtonState()
                }
            }
        }
    }

    private fun sendMessage() {
        val rawPrompt = etPrompt.text.toString().trim()
        if (rawPrompt.isEmpty() || !isModelReady) return

        val allowThink = supportsThinking && cbThink.isChecked
        val promptToSend = if (supportsThinking && !allowThink) "$rawPrompt /no_think" else rawPrompt

        etPrompt.setText("")
        chatAdapter.addMessage(ChatMsg(isUser = true, text = rawPrompt))
        val assistantIndex = chatAdapter.addMessage(ChatMsg(isUser = false, text = "..."))
        rvChat.scrollToPosition(assistantIndex)

        isGenerating = true
        tvStatusBadge.text = "TYPING..."
        updateSendButtonState()

        val rawBuffer = StringBuilder()

        generationJob = lifecycleScope.launch {
            try {
                engine.sendUserPrompt(promptToSend, selectedMaxPredict).collect { token ->
                    rawBuffer.append(token)
                    val display = formatOutput(rawBuffer.toString(), allowThink)
                    chatAdapter.updateMessage(assistantIndex, display.ifEmpty { "..." })
                    rvChat.scrollToPosition(assistantIndex)
                }
                val finalDisplay = formatOutput(rawBuffer.toString(), allowThink)
                if (finalDisplay.isNotEmpty()) {
                    chatAdapter.updateMessage(assistantIndex, finalDisplay)
                }
            } catch (e: Exception) {
                if (rawBuffer.isEmpty()) {
                    chatAdapter.updateMessage(assistantIndex, "[Stopped]")
                }
            } finally {
                // Guarantees Turn 2 is ALWAYS unlocked
                isGenerating = false
                tvStatusBadge.text = "READY"
                updateSendButtonState()
            }
        }
    }

    private fun formatOutput(raw: String, showThink: Boolean): String {
        if (showThink) return raw.trim()
        val withoutClosed = raw.replace(Regex("<think>[\\s\\S]*?</think>\\s*"), "")
        val openIdx = withoutClosed.indexOf("<think>")
        return if (openIdx >= 0) withoutClosed.substring(0, openIdx).trim() else withoutClosed.trim()
    }

    private fun updateSendButtonState() {
        etPrompt.isEnabled = isModelReady && !isGenerating
        btnSend.isEnabled = isModelReady
        btnSend.text = if (isGenerating) "Stop" else "Send"
        btnSend.backgroundTintList = android.content.res.ColorStateList.valueOf(
            if (isGenerating) Color.parseColor("#CC3333") else Color.parseColor("#1E90FF")
        )
    }

    private fun updateRamInfo() {
        val am = getSystemService(ACTIVITY_SERVICE) as ActivityManager
        val info = ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        val availMb = info.availMem / (1024 * 1024)
        val totalMb = info.totalMem / (1024 * 1024)
        tvRamInfo.text = "RAM: ${availMb}MB free / ${totalMb}MB total"
    }

    private fun showWarning(msg: String) {
        tvWarningBanner.text = msg
        tvWarningBanner.visibility = View.VISIBLE
    }

    private fun hideWarning() {
        tvWarningBanner.visibility = View.GONE
    }

    override fun onDestroy() {
        generationJob?.cancel()
        engine.destroy()
        activeModelPfd?.close()
        activeModelPfd = null
        super.onDestroy()
    }

    // Lightweight built-in chat bubble adapter (no extra XML file needed)
    data class ChatMsg(val isUser: Boolean, var text: String)

    private class SimpleChatAdapter : RecyclerView.Adapter<SimpleChatAdapter.VH>() {
        private val items = mutableListOf<ChatMsg>()

        class VH(val container: LinearLayout, val tv: TextView) : RecyclerView.ViewHolder(container)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val container = LinearLayout(parent.context).apply {
                layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(0, 6, 0, 6) }
                orientation = LinearLayout.HORIZONTAL
            }
            val tv = TextView(parent.context).apply {
                setTextColor(Color.WHITE)
                textSize = 14f
                setPadding(28, 20, 28, 20)
                setTextIsSelectable(true)
            }
            container.addView(tv)
            return VH(container, tv)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val msg = items[position]
            holder.container.gravity = if (msg.isUser) Gravity.END else Gravity.START
            holder.tv.text = msg.text
            holder.tv.background = GradientDrawable().apply {
                cornerRadius = 24f
                setColor(if (msg.isUser) Color.parseColor("#1E90FF") else Color.parseColor("#222222"))
            }
        }

        override fun getItemCount(): Int = items.size

        fun addMessage(msg: ChatMsg): Int {
            items.add(msg)
            val idx = items.size - 1
            notifyItemInserted(idx)
            return idx
        }

        fun updateMessage(index: Int, newText: String) {
            if (index in items.indices) {
                items[index].text = newText
                notifyItemChanged(index)
            }
        }

        fun clear() {
            items.clear()
            notifyDataSetChanged()
        }
    }
}
