package com.nimal.jarvis.v9

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

object GeminiClient {

    private const val MODEL_NAME = "gemini-flash-lite-latest"
    private const val MAX_HISTORY_TURNS = 10

    data class ChatMessage(val role: String, val text: String)

    private val conversationHistory = mutableListOf<ChatMessage>()

    fun clearHistory() {
        conversationHistory.clear()
    }

    suspend fun askGemini(
        apiKey: String,
        query: String,
        autoMode: String
    ): String = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext "කරුණාකර Settings වෙත ගොස් ඔබේ Gemini API Key එක ඇතුළත් කරන්න."
        }

        val systemInstruction = when {
            autoMode.contains("ව්‍යාපාර") -> "ඔබ දක්ෂ ව්‍යාපාරික උපදේශකයෙකි. කෙටි, පැහැදිලි සහ ප්‍රායෝගික පිළිතුරු සිංහලෙන් ලබා දෙන්න."
            autoMode.contains("ගුරු") -> "ඔබ ශ්‍රී ලාංකික පාසල් විෂය නිර්දේශයට අනුකූල දක්ෂ ගුරුවරයෙකි. පැහැදිලිව සහ සරලව සිංහලෙන් පහදා දෙන්න."
            else -> "ඔබ Jarvis නම් බුද්ධිමත් AI සහායකයාය. කෙටි, වේගවත් සහ නිවැරදි පිළිතුරු සිංහලෙන් ලබා දෙන්න."
        }

        conversationHistory.add(ChatMessage("user", query))
        if (conversationHistory.size > MAX_HISTORY_TURNS * 2) {
            conversationHistory.removeAt(0)
        }

        try {
            val endpoint = "https://generativelanguage.googleapis.com/v1beta/models/$MODEL_NAME:generateContent?key=${apiKey.trim()}"
            val url = URL(endpoint)
            val conn = url.openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            conn.doOutput = true
            conn.connectTimeout = 15000
            conn.readTimeout = 30000

            val contentsArray = JSONArray()
            for (msg in conversationHistory) {
                contentsArray.put(JSONObject().apply {
                    put("role", msg.role)
                    put("parts", JSONArray().apply {
                        put(JSONObject().put("text", msg.text))
                    })
                })
            }

            val body = JSONObject().apply {
                put("system_instruction", JSONObject().apply {
                    put("parts", JSONArray().apply {
                        put(JSONObject().put("text", systemInstruction))
                    })
                })
                put("contents", contentsArray)
            }

            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(body.toString())
                writer.flush()
            }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val responseText = BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }

            if (code !in 200..299) {
                if (conversationHistory.isNotEmpty()) conversationHistory.removeAt(conversationHistory.lastIndex)
                return@withContext "API දෝෂයක් ($code): $responseText"
            }

            val json = JSONObject(responseText)
            val candidates = json.optJSONArray("candidates")
            if (candidates != null && candidates.length() > 0) {
                val content = candidates.getJSONObject(0).optJSONObject("content")
                val parts = content?.optJSONArray("parts")
                if (parts != null && parts.length() > 0) {
                    val reply = parts.getJSONObject(0).optString("text", "පිළිතුරක් නොලැබුණි.")
                    conversationHistory.add(ChatMessage("model", reply))
                    return@withContext reply
                }
            }
            return@withContext "පිළිතුර කියවීමට නොහැකි විය."
        } catch (e: Exception) {
            if (conversationHistory.isNotEmpty()) conversationHistory.removeAt(conversationHistory.lastIndex)
            return@withContext "සම්බන්ධතා දෝෂයක්: ${e.message}"
        }
    }
}
