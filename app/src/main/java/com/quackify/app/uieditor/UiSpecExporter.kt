package com.quackify.app.uieditor

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

object UiSpecExporter {

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(25, TimeUnit.SECONDS)
        .build()

    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

    fun buildMarkdown(
        context: Context,
        items: List<UiEditItem>,
        screenWidthPx: Int,
        screenHeightPx: Int,
        density: Float
    ): String {
        val deletions = items.filter { it.type == EditItemType.DELETE }
        val edits = items.filter { it.type == EditItemType.EDIT }
        val appVersion = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "unknown"
        }.getOrDefault("unknown")
        val now = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())

        fun Int.toDp(): Int = (this / density.coerceAtLeast(1f)).toInt()

        return buildString {
            appendLine("# ИНСТРУКЦИЯ ДЛЯ НЕЙРОСЕТИ / АВТОСБОРКИ (Quackify Native UI)")
            appendLine()
            appendLine(
                "Роль: эксперт по Kotlin + Jetpack Compose в проекте Quackify (`com.quackify.app`)."
            )
            appendLine(
                "Задача: внести ВСЕ перечисленные ниже правки прямо в исходники `.kt` " +
                    "(удалить скрытые элементы и применить пожелания по дизайну), " +
                    "закоммитить в GitHub и пересобрать APK через GitHub Actions."
            )
            appendLine()
            appendLine("Правила:")
            appendLine("1. Не ломай бизнес-логику, воспроизведение, авторизацию и навигацию — убирай/меняй только указанные UI-блоки.")
            appendLine("2. При удалении элемента корректно перераспределяй отступы/вес/сетку, чтобы не оставалось пустых дыр.")
            appendLine("3. Всегда проверяй компиляцию модулей `:ui` и `:app` и запускай `build.yml` (`assembleStandardDebug` или `assembleRelease`).")
            appendLine()
            appendLine("## Контекст устройства")
            appendLine("- Приложение: Quackify v$appVersion")
            appendLine("- Экран: ${screenWidthPx}x${screenHeightPx}px (density: ${"%.2f".format(Locale.US, density)})")
            appendLine("- Дата: $now")
            appendLine()
            appendLine("## 1. Удалить из интерфейса (HIDE) — ${deletions.size}")
            if (deletions.isEmpty()) {
                appendLine("_Список пуст._")
            } else {
                deletions.forEachIndexed { idx, item ->
                    val n = item.node
                    val r = n.rect
                    appendLine("### [DEL-${idx + 1}] ${n.displayLabel}")
                    appendLine("- Экран: `${n.screenHint}`")
                    appendLine("- Вероятный файл: `${n.sourceFileHint}`")
                    if (n.text.isNotBlank()) appendLine("- Text: `${n.text}`")
                    if (n.contentDescription.isNotBlank()) appendLine("- contentDescription: `${n.contentDescription}`")
                    if (n.resourceId.isNotBlank()) appendLine("- resourceId/testTag: `${n.resourceId}`")
                    appendLine("- Class: `${n.shortClass}` (clickable=${n.isClickable}, scrollable=${n.isScrollable})")
                    appendLine("- Координаты: `${r.left},${r.top}..${r.right},${r.bottom}` px (`${r.width.toDp()}x${r.height.toDp()}dp`)")
                    if (n.parentChain.isNotBlank()) appendLine("- Parent chain: `${n.parentChain}`")
                    appendLine("- Цвет превью-маски: `#${"%08X".format(item.maskColorArgb)}`")
                    appendLine()
                }
            }
            appendLine()
            appendLine("## 2. Изменить стиль / вёрстку (EDIT) — ${edits.size}")
            if (edits.isEmpty()) {
                appendLine("_Список пуст._")
            } else {
                edits.forEachIndexed { idx, item ->
                    val n = item.node
                    val r = n.rect
                    appendLine("### [EDIT-${idx + 1}] ${n.displayLabel}")
                    appendLine("- Пожелание пользователя: **${item.note.trim()}**")
                    appendLine("- Экран: `${n.screenHint}`")
                    appendLine("- Вероятный файл: `${n.sourceFileHint}`")
                    if (n.text.isNotBlank()) appendLine("- Text: `${n.text}`")
                    if (n.contentDescription.isNotBlank()) appendLine("- contentDescription: `${n.contentDescription}`")
                    if (n.resourceId.isNotBlank()) appendLine("- resourceId/testTag: `${n.resourceId}`")
                    appendLine("- Class: `${n.shortClass}` (clickable=${n.isClickable}, scrollable=${n.isScrollable})")
                    appendLine("- Координаты: `${r.left},${r.top}..${r.right},${r.bottom}` px (`${r.width.toDp()}x${r.height.toDp()}dp`)")
                    if (n.parentChain.isNotBlank()) appendLine("- Parent chain: `${n.parentChain}`")
                    appendLine()
                }
            }
        }
    }

    fun exportLocally(context: Context, markdown: String): LocalExportResult {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val fileName = "quackify_ui_spec_$stamp.md"

        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText(fileName, markdown))

        val savedToDownloads = saveToDownloads(context, fileName, markdown)
        val shareUri = saveForShare(context, fileName, markdown)

        val message = if (savedToDownloads) {
            "Скопировано в буфер и сохранено в Downloads/$fileName"
        } else {
            "Скопировано в буфер (не удалось сохранить в Downloads)"
        }
        return LocalExportResult(fileName, markdown, shareUri, savedToDownloads, message)
    }

    private fun saveToDownloads(context: Context, fileName: String, content: String): Boolean {
        return try {
            val bytes = content.toByteArray(Charsets.UTF_8)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "text/markdown")
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return false
                resolver.openOutputStream(uri)?.use {
                    it.write(bytes)
                    it.flush()
                } ?: return false
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                true
            } else {
                @Suppress("DEPRECATION")
                val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                if (!dir.exists()) dir.mkdirs()
                FileOutputStream(File(dir, fileName)).use {
                    it.write(bytes)
                    it.flush()
                }
                true
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun saveForShare(context: Context, fileName: String, content: String): Uri? {
        return try {
            val shareDir = File(context.cacheDir, "share").apply { if (!exists()) mkdirs() }
            shareDir.listFiles()
                ?.filter { it.name.startsWith("quackify_ui_spec_") }
                ?.sortedByDescending { it.lastModified() }
                ?.drop(4)
                ?.forEach { it.delete() }
            val file = File(shareDir, fileName)
            file.writeText(content, Charsets.UTF_8)
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        } catch (_: Exception) {
            null
        }
    }

    fun createShareIntent(uri: Uri, fileName: String): Intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/markdown"
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, fileName)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    suspend fun pushSpecToGitHub(
        config: GitHubSyncConfig,
        markdown: String
    ): GitHubPushResult = withContext(Dispatchers.IO) {
        val repo = config.repo.trim().removePrefix("https://github.com/").removeSuffix(".git").trim('/')
        if (!repo.matches(Regex("^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$"))) {
            return@withContext GitHubPushResult(
                success = false,
                message = "Неверный формат репозитория. Укажите owner/repo (например: CHEZ0K/spotishell)."
            )
        }
        val token = config.token.trim()
        if (token.isEmpty()) {
            return@withContext GitHubPushResult(
                success = false,
                message = "Введите GitHub Token (права: contents: write, actions: write)."
            )
        }
        val branch = config.branch.trim().ifBlank { "main" }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val repoPath = "ui_edits/ui_spec_$stamp.md"
        val encoded = Base64.encodeToString(markdown.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)

        val commitBody = JSONObject().apply {
            put("message", "ui-editor: submit UI edit spec ($stamp)")
            put("content", encoded)
            put("branch", branch)
        }.toString().toRequestBody(JSON_MEDIA_TYPE)

        val putReq = Request.Builder()
            .url("https://api.github.com/repos/$repo/contents/$repoPath")
            .header("Accept", "application/vnd.github+json")
            .header("Authorization", "Bearer $token")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .put(commitBody)
            .build()

        val fileUrl = try {
            httpClient.newCall(putReq).execute().use { resp ->
                val raw = resp.body.string()
                if (!resp.isSuccessful) {
                    val apiMsg = runCatching { JSONObject(raw).optString("message") }.getOrDefault("")
                    return@withContext GitHubPushResult(
                        success = false,
                        message = "Ошибка GitHub (${resp.code}): ${apiMsg.ifBlank { "проверьте токен, имя репо и ветку" }}"
                    )
                }
                runCatching {
                    JSONObject(raw).optJSONObject("content")?.optString("html_url").orEmpty()
                }.getOrDefault("https://github.com/$repo/blob/$branch/$repoPath")
            }
        } catch (e: Exception) {
            return@withContext GitHubPushResult(
                success = false,
                message = "Сетевая ошибка: ${e.message ?: "нет соединения"}"
            )
        }

        if (!config.triggerWorkflow) {
            return@withContext GitHubPushResult(
                success = true,
                message = "Спецификация отправлена в $repoPath!",
                fileUrl = fileUrl
            )
        }

        val workflow = config.workflowFile.trim().ifBlank { "build.yml" }
        val dispatchBody = JSONObject().apply {
            put("ref", branch)
        }.toString().toRequestBody(JSON_MEDIA_TYPE)

        val dispatchReq = Request.Builder()
            .url("https://api.github.com/repos/$repo/actions/workflows/$workflow/dispatches")
            .header("Accept", "application/vnd.github+json")
            .header("Authorization", "Bearer $token")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .post(dispatchBody)
            .build()

        val actionsUrl = "https://github.com/$repo/actions"
        return@withContext try {
            httpClient.newCall(dispatchReq).execute().use { resp ->
                if (resp.isSuccessful) {
                    GitHubPushResult(
                        success = true,
                        message = "Файл отправлен в $repoPath и сборка $workflow запущена (~2 мин)!",
                        fileUrl = fileUrl,
                        actionsUrl = actionsUrl
                    )
                } else {
                    GitHubPushResult(
                        success = true,
                        message = "Файл отправлен в $repoPath, но запуск $workflow вернул HTTP ${resp.code}.",
                        fileUrl = fileUrl,
                        actionsUrl = actionsUrl
                    )
                }
            }
        } catch (e: Exception) {
            GitHubPushResult(
                success = true,
                message = "Файл отправлен в $repoPath, но не удалось запустить workflow: ${e.message}",
                fileUrl = fileUrl,
                actionsUrl = actionsUrl
            )
        }
    }
}
