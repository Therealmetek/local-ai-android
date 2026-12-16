package com.arm.aichat

import kotlinx.coroutines.flow.Flow

interface InferenceEngine {
    fun setConfig(ctxSize: Int, threads: Int)
    suspend fun loadModel(path: String): Boolean
    suspend fun setSystemPrompt(prompt: String): Boolean
    fun sendUserPrompt(prompt: String, predictLength: Int = 256): Flow<String>
    suspend fun resetChat()
    suspend fun unloadModel()
    fun destroy()
}
