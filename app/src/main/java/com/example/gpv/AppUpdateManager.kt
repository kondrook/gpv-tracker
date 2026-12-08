package com.example.gpv

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Environment
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import androidx.core.net.toUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.time.Duration.Companion.milliseconds

const val GITHUB_OWNER = "kondrook"
const val GITHUB_REPO = "gpv-tracker"

data class ReleaseInfo(
    val latestVersionName: String,
    val latestVersionCode: Int,
    val notes: String,
    val apkUrl: String,
)

fun getCurrentVersionCode(context: Context): Long {
    val pkgInfo = context.packageManager.getPackageInfo(context.packageName, 0)
    return PackageInfoCompat.getLongVersionCode(pkgInfo)
}

fun getCurrentVersionName(context: Context): String {
    val pkgInfo = context.packageManager.getPackageInfo(context.packageName, 0)
    return pkgInfo.versionName ?: "1.0.0"
}

suspend fun checkGitHubRelease(
    owner: String = GITHUB_OWNER,
    repo: String = GITHUB_REPO,
    currentVersionCode: Long,
): ReleaseInfo? = withContext(Dispatchers.IO) {
    if (owner.isBlank() || repo.isBlank()) return@withContext null

    val apiUrl = "https://api.github.com/repos/$owner/$repo/releases/latest"
    val conn = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
        requestMethod = "GET"
        setRequestProperty("Accept", "application/vnd.github+json")
        setRequestProperty("User-Agent", "GpvTrackerApp")
        connectTimeout = 10_000
        readTimeout = 10_000
    }

    try {
        if ((conn.responseCode !in 200..299)) return@withContext null
        val body = conn.inputStream.bufferedReader().use { it.readText() }
        val json = JSONObject(body)

        val tagName = json.optString("tag_name").removePrefix("v").trim()
        val notes = json.optString("body").trim()
        val assets = json.optJSONArray("assets") ?: return@withContext null

        var apkUrl: String? = null
        for (i in 0 until assets.length()) {
            val asset = assets.optJSONObject(i) ?: continue
            val name = asset.optString("name")
            if (name.endsWith(".apk", ignoreCase = true)) {
                apkUrl = asset.optString("browser_download_url")
                break
            }
        }
        if (apkUrl.isNullOrBlank()) return@withContext null

        val parsedCode = semverToCode(tagName)
        if (parsedCode <= currentVersionCode) return@withContext null

        ReleaseInfo(
            latestVersionName = tagName,
            latestVersionCode = parsedCode,
            notes = notes,
            apkUrl = apkUrl
        )
    } catch (_: Exception) {
        null
    } finally {
        conn.disconnect()
    }
}

private fun semverToCode(version: String): Int {
    val parts = version.split(".")
    val major = parts.getOrNull(0)?.takeWhile { it.isDigit() }?.toIntOrNull() ?: 0
    val minor = parts.getOrNull(1)?.takeWhile { it.isDigit() }?.toIntOrNull() ?: 0
    val patch = parts.getOrNull(2)?.takeWhile { it.isDigit() }?.toIntOrNull() ?: 0
    return (major * 10_000) + (minor * 100) + patch
}

fun enqueueApkDownload(context: Context, release: ReleaseInfo): Result<Pair<Long, File>> {
    return runCatching {
        val fileName = "gpv-${release.latestVersionName}.apk"
        val downloadsDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
        val targetFile = File(downloadsDir, fileName)
        if (targetFile.exists()) {
            targetFile.delete()
        }

        val request = DownloadManager.Request(release.apkUrl.toUri())
            .setTitle("Оновлення Графіка (${release.latestVersionName})")
            .setDescription("Завантаження нової версії...")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalFilesDir(context, Environment.DIRECTORY_DOWNLOADS, fileName)
            .setAllowedOverMetered(true)
            .setAllowedOverRoaming(true)

        val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val downloadId = dm.enqueue(request)
        downloadId to targetFile
    }
}

fun installApkFile(context: Context, apkFile: File): Boolean {
    return apkFile.exists() && runCatching {
        val authority = "${context.packageName}.fileprovider"
        val uri = FileProvider.getUriForFile(context, authority, apkFile)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        true
    }.getOrDefault(defaultValue = false)
}

@Composable
fun ApkDownloadListener(
    downloadId: Long?,
    targetFile: File?,
    onResult: (success: Boolean, errorMessage: String?) -> Unit
) {
    val context = LocalContext.current

    fun checkDownloadStatus(ctx: Context, id: Long, file: File): Pair<Boolean, String?>? {
        val dm = ctx.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val query = DownloadManager.Query().setFilterById(id)
        dm.query(query)?.use { cursor ->
            if (!cursor.moveToFirst()) {
                return false to "Завантаження скасовано"
            }
            val statusIdx = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS)
            if (statusIdx < 0) return null
            return when (cursor.getInt(statusIdx)) {
                DownloadManager.STATUS_SUCCESSFUL -> {
                    val launched = installApkFile(ctx, file)
                    if (launched) {
                        true to null
                    } else {
                        false to "Не вдалося відкрити інсталятор APK"
                    }
                }
                DownloadManager.STATUS_FAILED -> false to "Помилка завантаження APK"
                else -> null
            }
        }
        return false to "Не вдалося перевірити статус завантаження"
    }

    LaunchedEffect(downloadId, targetFile) {
        if (downloadId == null || targetFile == null) return@LaunchedEffect
        while (true) {
            delay(1_500.milliseconds)
            val (first, second) = checkDownloadStatus(context, downloadId, targetFile) ?: continue
            onResult(first, second)
            break
        }
    }

    DisposableEffect(downloadId, targetFile) {
        if (downloadId == null || targetFile == null) {
            return@DisposableEffect onDispose {}
        }

        var completed = false
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                if (completed) return
                val id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L)
                if (id != downloadId) return

                val (first, second) = checkDownloadStatus(ctx, downloadId, targetFile)
                    ?: (false to "Завантаження перервано")
                completed = true
                onResult(first, second)
            }
        }

        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE),
            ContextCompat.RECEIVER_EXPORTED
        )

        onDispose {
            runCatching { context.unregisterReceiver(receiver) }
        }
    }
}

@Composable
fun UpdateAvailableDialog(
    release: ReleaseInfo,
    currentVersionName: String,
    isDownloading: Boolean,
    errorText: String? = null,
    onUpdateClick: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Доступне оновлення ${release.latestVersionName}",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 280.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = "Поточна версія: $currentVersionName",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (release.notes.isNotBlank()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = release.notes,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                if (isDownloading) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "Завантаження APK у фоні... Після завершення відкриється вікно встановлення.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                if (!errorText.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = errorText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onUpdateClick,
                enabled = !isDownloading
            ) {
                Text(if (isDownloading) "Завантаження..." else "Оновити")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(if (isDownloading) "Згорнути" else "Пізніше")
            }
        }
    )
}