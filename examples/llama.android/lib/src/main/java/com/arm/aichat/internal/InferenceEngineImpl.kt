package com.arm.aichat.internal

import android.content.Context
import com.arm.aichat.InferenceEngine
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors

class InferenceEngineImpl(context: Context) : InferenceEngine {

    private val nativeDispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private var isModelLoaded = false

    companion object {
        @Volatile
        private var instance: InferenceEngine? = null

        fun getInstance(context: Context): InferenceEngine {
            return instance ?: synchronized(this) {
                instance ?: InferenceEngineImpl(context.applicationContext).also { instance = it }
            }
        }

        init {
            System.loadLibrary("ai-chat")
        }
    }

    private external fun init(nativeLibDir: String)
    private external fun nativeSetConfig(ctxSize: Int, threads: Int)
    private external fun load(modelPath: String): Int
    private external fun prepare(): Int
    private external fun clearChatMemory()
    private external fun processSystemPrompt(systemPrompt: String): Int
    private external fun processUserPrompt(userPrompt: String, nPredict: Int): Int
    private external fun generateNextToken(): String?
    private external fun unload()
    private external fun shutdown()

    init {
        init(context.applicationInfo.nativeLibraryDir)
    }

    override fun setConfig(ctxSize: Int, threads: Int) {
        nativeSetConfig(ctxSize, threads)
    }

    override suspend fun loadModel(path: String): Boolean = withContext(nativeDispatcher) {
        if (isModelLoaded) {
            unload()
            isModelLoaded = false
        }
        val loadRes = load(path)
        if (loadRes != 0) return@withContext false

        val prepRes = prepare()
        if (prepRes != 0) {
            unload()
            return@withContext false
        }
        isModelLoaded = true
        true
    }

    override suspend fun setSystemPrompt(prompt: String): Boolean = withContext(nativeDispatcher) {
        if (!isModelLoaded) return@withContext false
        processSystemPrompt(prompt) == 0
    }

    override fun sendUserPrompt(prompt: String, predictLength: Int): Flow<String> = flow {
        if (!isModelLoaded) return@flow
        if (processUserPrompt(prompt, predictLength) != 0) return@flow

        while (currentCoroutineContext().isActive) {
            val token = generateNextToken() ?: break
            if (token.isNotEmpty()) {
                emit(token)
            }
        }
    }.flowOn(nativeDispatcher)

    override suspend fun resetChat() = withContext(nativeDispatcher) {
        if (isModelLoaded) {
            clearChatMemory()
        }
    }

    override suspend fun unloadModel() = withContext(nativeDispatcher) {
        if (isModelLoaded) {
            unload()
            isModelLoaded = false
        }
    }

    override fun destroy() {
        if (isModelLoaded) {
            unload()
            isModelLoaded = false
        }
        shutdown()
        nativeDispatcher.close()
        instance = null
    }
}
