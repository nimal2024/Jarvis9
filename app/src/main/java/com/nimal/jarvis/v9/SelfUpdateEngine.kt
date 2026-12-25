package com.nimal.jarvis.v9

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

object SelfUpdateEngine {

    fun canInstallPackages(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun openInstallUnknownAppsSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            context.startActivity(intent)
        }
    }

    private fun resolveDirectApkUrl(inputUrl: String): String? {
        val clean = inputUrl.trim().removeSuffix("/")
        if (clean.endsWith(".apk", ignoreCase = true) || clean.contains("/download/")) {
            return clean
        }

        val regex = Regex("https?://github\\.com/([^/]+)/([^/]+)")
        val match = regex.find(clean) ?: return null
        val owner = match.groupValues[1]
        val repo = match.groupValues[2].removeSuffix(".git")

        val apiUrl = URL("https://api.github.com/repos/$owner/$repo/releases/latest")
        val conn = apiUrl.openConnection() as HttpURLConnection
        conn.requestMethod = "GET"
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        conn.setRequestProperty("User-Agent", "Jarvis-PRO-v9-Updater")
        conn.connectTimeout = 15000
        conn.readTimeout = 15000

        if (conn.responseCode != HttpURLConnection.HTTP_OK) return null

        val response = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { it.readText() }
        val json = JSONObject(response)
        val assets = json.optJSONArray("assets") ?: return null
        for (i in 0 until assets.length()) {
            val asset = assets.getJSONObject(i)
            val name = asset.optString("name", "")
            if (name.endsWith(".apk", ignoreCase = true)) {
                return asset.optString("browser_download_url")
            }
        }
        return null
    }

    suspend fun downloadAndInstallApk(
        context: Context,
        rawUrl: String,
        onProgress: (progress: Int, isIndeterminate: Boolean) -> Unit,
        onStatusUpdate: (String) -> Unit
    ) {
        if (!canInstallPackages(context)) {
            withContext(Dispatchers.Main) {
                onStatusUpdate("කරුණාකර 'Install unknown apps' අවසරය ලබා දෙන්න.")
                Toast.makeText(
                    context,
                    "Update කිරීමට Install Unknown Apps අවසරය සක්‍රිය කරන්න.",
                    Toast.LENGTH_LONG
                ).show()
                openInstallUnknownAppsSettings(context)
            }
            return
        }

        withContext(Dispatchers.IO) {
            try {
                withContext(Dispatchers.Main) {
                    onProgress(0, true)
                    onStatusUpdate("GitHub හි නවතම APK ගොනුව සොයමින් පවතී...")
                }

                val apkUrl = resolveDirectApkUrl(rawUrl)
                if (apkUrl.isNullOrBlank()) {
                    withContext(Dispatchers.Main) {
                        onProgress(0, false)
                        onStatusUpdate("දෝෂයක්: මෙම Repo එකේ Releases යටතේ .apk ගොනුවක් හමු නොවීය.")
                    }
                    return@withContext
                }

                val url = URL(apkUrl)
                val connection = url.openConnection() as HttpURLConnection
                connection.instanceFollowRedirects = true
                connection.connectTimeout = 15000
                connection.readTimeout = 30000
                connection.connect()

                if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                    withContext(Dispatchers.Main) {
                        onProgress(0, false)
                        onStatusUpdate("දෝෂයක්: බාගත කිරීම අසාර්ථකයි (HTTP ${connection.responseCode})")
                    }
                    return@withContext
                }

                val fileLength = connection.contentLength
                val updateFile = File(context.externalCacheDir ?: context.cacheDir, "jarvis_update.apk")
                if (updateFile.exists()) updateFile.delete()

                val input = connection.inputStream
                val output = FileOutputStream(updateFile)
                val buffer = ByteArray(4096)
                var total: Long = 0
                var bytesRead: Int
                var lastProgress = -1

                while (input.read(buffer).also { bytesRead = it } != -1) {
                    total += bytesRead
                    output.write(buffer, 0, bytesRead)
                    if (fileLength > 0) {
                        val progress = ((total * 100) / fileLength).toInt()
                        if (progress != lastProgress) {
                            lastProgress = progress
                            withContext(Dispatchers.Main) {
                                onProgress(progress, false)
                                onStatusUpdate("බාගත වෙමින් පවතී... $progress%")
                            }
                        }
                    } else {
                        withContext(Dispatchers.Main) {
                            onProgress(0, true)
                            onStatusUpdate("බාගත වෙමින් පවතී... (${total / 1024} KB)")
                        }
                    }
                }
                output.flush()
                output.close()
                input.close()

                withContext(Dispatchers.Main) {
                    onProgress(100, false)
                    onStatusUpdate("බාගත වීම අවසන්! ස්ථාපනය ආරම්භ වේ...")
                    installApk(context, updateFile)
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onProgress(0, false)
                    onStatusUpdate("දෝෂයක්: ${e.message}")
                    Toast.makeText(context, "Update අසාර්ථකයි: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun installApk(context: Context, apkFile: File) {
        val apkUri: Uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )

        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, "application/vnd.android.package-archive")
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION
        }
        context.startActivity(intent)
    }
}
