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
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class DuplicateHit(
    val signatureLine: String,
    val otherLines: List<Int>,
    val extraSnippets: List<CodeSnippet>
)

data class CodeSnippet(
    val location: SourceLocation,
    val startLine: Int,
    val endLine: Int,
    val code: String,
    val duplicateHit: DuplicateHit? = null
)

sealed class PatchValidationResult {
    data class Valid(val normalizedJson: String, val summary: String, val patchCount: Int) : PatchValidationResult()
    data class Invalid(val error: String) : PatchValidationResult()
}

object UiSpecExporter {

    private const val FENCE = "```"
    private const val SNIPPET_RADIUS = 60
    private const val DUP_SNIPPET_RADIUS = 18
    private const val MAX_IMPORT_LINES = 220
    private const val MAX_DUP_SNIPPETS = 2
    const val MAX_EXPORT_PART_BYTES = 40_000
    const val SAFE_PASTE_CHAR_LIMIT = 18_000
    private val BOILERPLATE_PREFIXES = listOf(
        "modifier =",
        "style =",
        "contentAlignment =",
        "horizontalArrangement =",
        "verticalAlignment =",
        ".fillMaxWidth",
        ".fillMaxSize",
        ".padding(",
        ".clip(",
        ".background(",
        ".height(",
        ".width(",
        ".size(",
        "color =",
        "fontSize =",
        "fontWeight =",
        "return "
    )
    private val ALLOWED_PATH_REGEX = Regex("""^(app|ui|krespot-[a-z]+)/src/.+\.(kt|xml)$""")
    private val FENCED_JSON_REGEX = Regex("""```(?:json)?\s*([\s\S]*?)```""", setOf(RegexOption.IGNORE_CASE))

    private val fileCache = ConcurrentHashMap<String, List<String>>()

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

    /**
     * Resolves exact source locations via bundled `ui_source_map.json` and fetches live
     * Kotlin snippets from the public GitHub repo (no token needed!) so free AI chats
     * like DeepSeek/Gemini/ChatGPT see the REAL code and can produce exact patches.
     */
    /**
     * Generates one or more self-contained `.md` parts, automatically splitting when the
     * total UTF-8 size exceeds [MAX_EXPORT_PART_BYTES] (~40 KB / ~12K tokens) so free AI
     * web chats like DeepSeek never silently truncate the file.
     */
    suspend fun buildMarkdownPartsWithRealCode(
        context: Context,
        items: List<UiEditItem>,
        repoConfig: GitHubSyncConfig,
        screenWidthPx: Int,
        screenHeightPx: Int,
        density: Float
    ): List<Pair<Int, String>> = withContext(Dispatchers.IO) {
        val repo = normalizeRepo(repoConfig.repo).ifBlank { "CHEZ0K/chezokfi" }
        val branch = repoConfig.branch.trim().ifBlank { "main" }

        // Pre-fetch snippets & imports once (cached in memory for instant chunking)
        val snippetsByItemId = HashMap<String, List<CodeSnippet>>()
        val locationsByItemId = HashMap<String, List<SourceLocation>>()
        val importsByFile = LinkedHashMap<String, String>()

        for (item in items) {
            val locs = SourceMapIndex.resolve(context, item.node)
            locationsByItemId[item.id] = locs
            val snippets = mutableListOf<CodeSnippet>()
            for (loc in locs.take(3)) {
                val lines = fetchRepoFileLines(repo, branch, loc.file) ?: continue
                if (lines.isEmpty()) continue
                if (!importsByFile.containsKey(loc.file)) {
                    val imports = extractImportsBlock(lines)
                    if (imports.isNotBlank()) importsByFile[loc.file] = imports
                }
                val startIdx = (loc.line - 1 - SNIPPET_RADIUS).coerceAtLeast(0)
                val endIdx = (loc.line - 1 + SNIPPET_RADIUS).coerceAtMost(lines.lastIndex)
                val code = lines.subList(startIdx, endIdx + 1).joinToString("\n")
                val dupHit = findDuplicateBlocks(lines, loc, startIdx + 1, endIdx + 1)
                snippets.add(CodeSnippet(loc, startIdx + 1, endIdx + 1, code, dupHit))
            }
            snippetsByItemId[item.id] = snippets
        }

        fun renderChunk(chunk: List<UiEditItem>, partLabel: String): String {
            val chunkImports = LinkedHashMap<String, String>()
            chunk.forEach { it ->
                snippetsByItemId[it.id].orEmpty().forEach { sn ->
                    val imp = importsByFile[sn.location.file]
                    if (!imp.isNullOrBlank() && !chunkImports.containsKey(sn.location.file)) {
                        chunkImports[sn.location.file] = imp
                    }
                }
            }
            return buildMarkdown(
                context = context,
                items = chunk,
                repo = repo,
                branch = branch,
                importsByFile = chunkImports,
                locationsByItemId = locationsByItemId,
                snippetsByItemId = snippetsByItemId,
                screenWidthPx = screenWidthPx,
                screenHeightPx = screenHeightPx,
                density = density,
                partLabel = partLabel
            )
        }

        val single = renderChunk(items, "")
        if (items.size <= 1 || single.toByteArray(Charsets.UTF_8).size <= MAX_EXPORT_PART_BYTES) {
            return@withContext listOf(items.size to single)
        }

        val chunks = mutableListOf<List<UiEditItem>>()
        var current = mutableListOf<UiEditItem>()
        for (item in items) {
            val trial = current + item
            val trialSize = renderChunk(trial, " (Часть 99 из 99)").toByteArray(Charsets.UTF_8).size
            if (current.isNotEmpty() && trialSize > MAX_EXPORT_PART_BYTES) {
                chunks.add(current)
                current = mutableListOf(item)
            } else {
                current.add(item)
            }
        }
        if (current.isNotEmpty()) chunks.add(current)

        val total = chunks.size
        chunks.mapIndexed { idx, chunk ->
            chunk.size to renderChunk(chunk, " (Часть ${idx + 1} из $total)")
        }
    }

    suspend fun buildMarkdownWithRealCode(
        context: Context,
        items: List<UiEditItem>,
        repoConfig: GitHubSyncConfig,
        screenWidthPx: Int,
        screenHeightPx: Int,
        density: Float
    ): String = buildMarkdownPartsWithRealCode(
        context = context,
        items = items,
        repoConfig = repoConfig,
        screenWidthPx = screenWidthPx,
        screenHeightPx = screenHeightPx,
        density = density
    ).joinToString("\n\n---\n\n") { it.second }

    private fun extractImportsBlock(lines: List<String>): String {
        val result = mutableListOf<String>()
        var started = false
        for (line in lines.take(MAX_IMPORT_LINES)) {
            val t = line.trim()
            if (t.startsWith("package ") || t.startsWith("import ")) {
                started = true
                result.add(line)
            } else if (started && t.isEmpty()) {
                continue
            } else if (started) {
                break
            }
        }
        return result.joinToString("\n").trim()
    }

    private fun findDuplicateBlocks(
        lines: List<String>,
        loc: SourceLocation,
        snippetStartLine: Int,
        snippetEndLine: Int
    ): DuplicateHit? {
        val targetIdx = (loc.line - 1).coerceIn(0, lines.lastIndex)
        val probeIndices = listOf(targetIdx, targetIdx - 1, targetIdx + 1)
            .filter { it in lines.indices }

        var bestSig = ""
        var bestOtherLines = emptyList<Int>()
        for (idx in probeIndices) {
            val t = lines[idx].trim()
            if (t.length < 14) continue
            if (t.startsWith("//") || t.startsWith("/*") || t.startsWith("*")) continue
            if (BOILERPLATE_PREFIXES.any { t.startsWith(it) }) continue
            val allMatches = mutableListOf<Int>()
            for (i in lines.indices) {
                if (lines[i].trim() == t) allMatches.add(i + 1)
            }
            if (allMatches.size in 2..6) {
                val others = allMatches.filter { it < snippetStartLine || it > snippetEndLine }
                if (others.isNotEmpty() && (bestOtherLines.isEmpty() || others.size < bestOtherLines.size)) {
                    bestSig = t
                    bestOtherLines = others
                }
            }
        }
        if (bestOtherLines.isEmpty()) return null

        val extras = bestOtherLines.take(MAX_DUP_SNIPPETS).map { dupLine ->
            val s = (dupLine - 1 - DUP_SNIPPET_RADIUS).coerceAtLeast(0)
            val e = (dupLine - 1 + DUP_SNIPPET_RADIUS).coerceAtMost(lines.lastIndex)
            CodeSnippet(
                location = loc.copy(line = dupLine, note = "Похожий дубликат"),
                startLine = s + 1,
                endLine = e + 1,
                code = lines.subList(s, e + 1).joinToString("\n")
            )
        }
        return DuplicateHit(bestSig, bestOtherLines, extras)
    }

    private fun fetchRepoFileLines(repo: String, branch: String, filePath: String): List<String>? {
        val cacheKey = "$repo@$branch:$filePath"
        fileCache[cacheKey]?.let { return it }
        val url = "https://raw.githubusercontent.com/$repo/$branch/$filePath"
        return try {
            val req = Request.Builder().url(url).get().build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val lines = resp.body.string().lines()
                fileCache[cacheKey] = lines
                lines
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun buildMarkdown(
        context: Context,
        items: List<UiEditItem>,
        repo: String,
        branch: String,
        importsByFile: Map<String, String>,
        locationsByItemId: Map<String, List<SourceLocation>>,
        snippetsByItemId: Map<String, List<CodeSnippet>>,
        screenWidthPx: Int,
        screenHeightPx: Int,
        density: Float,
        partLabel: String = ""
    ): String {
        val deletions = items.filter { it.type == EditItemType.DELETE }
        val edits = items.filter { it.type == EditItemType.EDIT }
        val appVersion = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "unknown"
        }.getOrDefault("unknown")
        val now = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())

        fun Int.toDp(): Int = (this / density.coerceAtLeast(1f)).toInt()

        return buildString {
            appendLine("# ИНСТРУКЦИЯ ДЛЯ НЕЙРОСЕТИ (НЕ ИГНОРИРОВАТЬ)$partLabel")
            appendLine()
            appendLine(
                "Ты эксперт по Kotlin + Jetpack Compose в проекте **chezokfi** (`$repo`, ветка `$branch`)."
            )
            appendLine(
                "Ниже уже вложены **настоящие фрагменты Kotlin-кода** из репозитория (получены автоматически с GitHub)."
            )
            appendLine(
                "Твоя задача: вернуть **ТОЛЬКО один валидный Markdown-блок `${FENCE}json`** с точными заменами `search` -> `replace`."
            )
            appendLine()
            appendLine("Строгие правила ответа:")
            appendLine("1. Верни ТОЛЬКО один блок `${FENCE}json` — БЕЗ приветствий, советов, шаблонов и лишнего текста.")
            appendLine("2. Формат ответа строго такой:")
            appendLine("${FENCE}json")
            appendLine("""{"summary": "Краткое описание изменений", "patches": [{"file": "путь/к/файлу.kt", "search": "ТОЧНЫЕ строки ИЗ кода ниже (скопированные символ-в-символ)", "replace": "новый валидный Kotlin-код"}]}""")
            appendLine(FENCE)
            appendLine("3. Строка `search` ОБЯЗАНА дословно символ-в-символ (без переписывания и изменения отступов!) и **уникально во всём файле** встречаться в коде. Всегда захватывай **5–8 строк контекста** вокруг (заголовок функции/`Row`/`Column`, `modifier`, соседние строки) — НЕ используй короткие шаблонные куски вроде `Column(modifier = Modifier.weight(1f)) {` или `AnimatedVisibility(visible = visible,`.")
            appendLine("4. Если несколько правок относятся к **одной и той же функции/блоку** — **ОБЪЕДИНЯЙ их в ОДИН патч** (не делай 2 пересекающихся `search`, иначе второй патч не найдёт изменённые первым строки!).")
            appendLine("5. Не ломай компиляцию, скобки, импорты, воспроизведение и навигацию. НЕ дублируй именованные аргументы в `copy(...)` и вызовах Composable (ошибка `Argument already passed`). Если нужен редкий класс, которого нет в импортах фрагмента, пиши полное имя пакета (например `androidx.compose.ui.text.font.FontFamily.Monospace`, `java.util.Locale.US`). При удалении блока аккуратно перераспредели отступы/padding (не забывай `top`).")
            appendLine("6. Разрешены только файлы из `app/src/`, `ui/src/` и `krespot-*/src/` (`.kt` / `.xml`).")
            appendLine()
            appendLine("## Контекст устройства")
            appendLine("- Приложение: chezokfi v$appVersion")
            appendLine("- Репозиторий: https://github.com/$repo/tree/$branch")
            appendLine("- Экран: ${screenWidthPx}x${screenHeightPx}px (density: ${"%.2f".format(Locale.US, density)})")
            appendLine("- Дата: $now")
            appendLine()

            if (importsByFile.isNotEmpty()) {
                appendLine("## Импорты затронутых файлов")
                importsByFile.forEach { (filePath, imports) ->
                    appendLine("Файл: `$filePath`")
                    appendLine("${FENCE}kotlin")
                    appendLine(imports)
                    appendLine(FENCE)
                }
                appendLine()
            }

            fun appendLocationsAndSnippets(item: UiEditItem) {
                val locs = locationsByItemId[item.id].orEmpty()
                if (locs.isNotEmpty()) {
                    appendLine("- Точные места в репозитории:")
                    locs.forEach { loc ->
                        val url = "https://github.com/$repo/blob/$branch/${loc.file}#L${loc.line}"
                        val note = if (loc.note.isNotBlank()) " — ${loc.note}" else ""
                        appendLine("  - [`${loc.file}:${loc.line}`]($url)$note")
                    }
                }
                val snippets = snippetsByItemId[item.id].orEmpty()
                if (snippets.isNotEmpty()) {
                    appendLine("- **Реальный код из репозитория:**")
                    snippets.forEach { sn ->
                        val link = "https://github.com/$repo/blob/$branch/${sn.location.file}#L${sn.startLine}-L${sn.endLine}"
                        appendLine("  Файл: `${sn.location.file}` (строки ${sn.startLine}–${sn.endLine}) — $link")
                        appendLine("${FENCE}kotlin")
                        appendLine(sn.code)
                        appendLine(FENCE)
                        sn.duplicateHit?.let { dup ->
                            val linesList = dup.otherLines.joinToString(", ")
                            appendLine("  > ⚠️ **ВНИМАНИЕ (дубликаты в `${sn.location.file}`):** строка `${dup.signatureLine}` встречается также на строках **$linesList**. Чтобы патч прошёл проверку уникальности, обязательно включай в `search` уникальный заголовок `Row`/`Column` или соседние строки (при желании поправь оба места отдельными патчами).")
                            dup.extraSnippets.forEach { dsn ->
                                val dlink = "https://github.com/$repo/blob/$branch/${dsn.location.file}#L${dsn.startLine}-L${dsn.endLine}"
                                appendLine("  Похожий дубликат: `${dsn.location.file}` (строки ${dsn.startLine}–${dsn.endLine}) — $dlink")
                                appendLine("${FENCE}kotlin")
                                appendLine(dsn.code)
                                appendLine(FENCE)
                            }
                        }
                    }
                }
            }

            appendLine("## 1. Удалить из интерфейса (HIDE) — ${deletions.size}")
            if (deletions.isEmpty()) {
                appendLine("_Список пуст._")
            } else {
                deletions.forEachIndexed { idx, item ->
                    val n = item.node
                    val r = n.rect
                    appendLine("### [DEL-${idx + 1}] ${n.displayLabel}")
                    appendLine("- Экран: `${n.screenHint}` | Class: `${n.shortClass}`")
                    if (n.text.isNotBlank()) appendLine("- Text: `${n.text}`")
                    if (n.contentDescription.isNotBlank()) appendLine("- contentDescription: `${n.contentDescription}`")
                    if (n.resourceId.isNotBlank()) appendLine("- testTag/id: `${n.resourceId}`")
                    appendLine("- Координаты: `${r.left},${r.top}..${r.right},${r.bottom}` px (`${r.width.toDp()}x${r.height.toDp()}dp`)")
                    if (n.parentChain.isNotBlank()) appendLine("- Parent chain: `${n.parentChain}`")
                    appendLocationsAndSnippets(item)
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
                    appendLine("- **Пожелание пользователя:** ${item.note.trim()}")
                    appendLine("- Экран: `${n.screenHint}` | Class: `${n.shortClass}`")
                    if (n.text.isNotBlank()) appendLine("- Text: `${n.text}`")
                    if (n.contentDescription.isNotBlank()) appendLine("- contentDescription: `${n.contentDescription}`")
                    if (n.resourceId.isNotBlank()) appendLine("- testTag/id: `${n.resourceId}`")
                    appendLine("- Координаты: `${r.left},${r.top}..${r.right},${r.bottom}` px (`${r.width.toDp()}x${r.height.toDp()}dp`)")
                    if (n.parentChain.isNotBlank()) appendLine("- Parent chain: `${n.parentChain}`")
                    appendLocationsAndSnippets(item)
                    appendLine()
                }
            }
        }
    }

    fun looksLikeGitHubToken(raw: String): Boolean {
        val t = raw.trim()
        return t.startsWith("ghp_") ||
            t.startsWith("github_pat_") ||
            t.startsWith("gho_") ||
            t.startsWith("ghu_") ||
            t.startsWith("ghs_") ||
            t.startsWith("ghr_")
    }

    fun extractCleanPatchForAutoPaste(rawText: String): PatchValidationResult.Valid? {
        val t = rawText.trim()
        if (t.isEmpty() || looksLikeGitHubToken(t)) return null
        return parseAndValidatePatch(t) as? PatchValidationResult.Valid
    }

    fun copyToClipboard(context: Context, label: String, text: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText(label, text))
    }

    fun buildGitHubNewPatchUrl(repo: String, branch: String): String {
        val cleanRepo = normalizeRepo(repo).ifBlank { "CHEZ0K/chezokfi" }
        val cleanBranch = branch.trim().ifBlank { "main" }
        return "https://github.com/$cleanRepo/new/$cleanBranch/ui_edits?filename=patch_${timestamp()}.json"
    }

    fun buildGitHubUploadUrl(repo: String, branch: String): String {
        val cleanRepo = normalizeRepo(repo).ifBlank { "CHEZ0K/chezokfi" }
        val cleanBranch = branch.trim().ifBlank { "main" }
        return "https://github.com/$cleanRepo/upload/$cleanBranch/ui_edits"
    }

    fun buildRevertWorkflowUrl(repo: String): String {
        val cleanRepo = normalizeRepo(repo).ifBlank { "CHEZ0K/chezokfi" }
        return "https://github.com/$cleanRepo/actions/workflows/revert-last-patch.yml"
    }

    fun buildSyncWorkflowUrl(repo: String): String {
        val cleanRepo = normalizeRepo(repo).ifBlank { "CHEZ0K/chezokfi" }
        return "https://github.com/$cleanRepo/actions/workflows/sync-upstream.yml"
    }

    suspend fun fetchLastErrorMarkdown(repo: String, branch: String): String? = withContext(Dispatchers.IO) {
        val cleanRepo = normalizeRepo(repo).ifBlank { "CHEZ0K/chezokfi" }
        val cleanBranch = branch.trim().ifBlank { "main" }
        val url = "https://raw.githubusercontent.com/$cleanRepo/$cleanBranch/ui_edits/last_error_for_ai.md"
        try {
            val req = Request.Builder().url(url).get().build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                resp.body.string().takeIf { it.isNotBlank() }
            }
        } catch (_: Exception) {
            null
        }
    }

    fun savePatchJsonToDownloads(context: Context, jsonContent: String): String? {
        val fileName = "patch_${timestamp()}.json"
        return if (saveToDownloads(context, fileName, jsonContent, "application/json")) fileName else null
    }

    private fun extractBalancedJsonObjects(text: String): List<String> {
        val results = mutableListOf<String>()
        var i = 0
        while (i < text.length) {
            if (text[i] == '{') {
                var depth = 0
                var inString = false
                var escaped = false
                var j = i
                while (j < text.length) {
                    val ch = text[j]
                    if (inString) {
                        if (escaped) {
                            escaped = false
                        } else if (ch == '\\') {
                            escaped = true
                        } else if (ch == '"') {
                            inString = false
                        }
                    } else {
                        when (ch) {
                            '"' -> inString = true
                            '{' -> depth++
                            '}' -> {
                                depth--
                                if (depth == 0) {
                                    results.add(text.substring(i, j + 1))
                                    i = j
                                    break
                                }
                            }
                        }
                    }
                    j++
                }
            }
            i++
        }
        return results
    }

    fun parseAndValidatePatch(rawText: String): PatchValidationResult {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) {
            return PatchValidationResult.Invalid("Текст пустой. Скопируйте JSON-ответ нейросети.")
        }
        if (looksLikeGitHubToken(trimmed)) {
            return PatchValidationResult.Invalid("Похоже, вы вставили GitHub-токен вместо JSON-патча. Токен нужно вставлять в отдельное поле ниже.")
        }

        val candidates = mutableListOf<String>()
        FENCED_JSON_REGEX.findAll(trimmed).forEach { m ->
            val inner = m.groupValues.getOrNull(1)?.trim().orEmpty()
            val s = inner.indexOf('{')
            val e = inner.lastIndexOf('}')
            if (s in 0 until e) candidates.add(inner.substring(s, e + 1))
        }
        extractBalancedJsonObjects(trimmed).asReversed().forEach { obj ->
            if (obj.contains("\"patches\"") && !candidates.contains(obj)) {
                candidates.add(obj)
            }
        }
        val fs = trimmed.indexOf('{')
        val fe = trimmed.lastIndexOf('}')
        if (fs in 0 until fe) {
            val sliced = trimmed.substring(fs, fe + 1)
            if (!candidates.contains(sliced)) candidates.add(sliced)
        }
        if (candidates.isEmpty()) {
            return PatchValidationResult.Invalid("Не найден JSON-блок { \"patches\": [...] }.")
        }

        var lastError = "Неверный формат JSON-патча."
        for (cand in candidates) {
            val obj = try {
                JSONObject(cand)
            } catch (e: JSONException) {
                lastError = "Синтаксическая ошибка JSON: ${e.message}"
                continue
            }
            val arr = obj.optJSONArray("patches")
            if (arr == null || arr.length() == 0) {
                lastError = "Поле \"patches\" отсутствует или пусто."
                continue
            }
            val cleanPatches = JSONArray()
            var error: String? = null
            for (i in 0 until arr.length()) {
                val p = arr.optJSONObject(i)
                if (p == null) {
                    error = "Элемент patches[$i] должен быть объектом."
                    break
                }
                val file = p.optString("file", "").trim().replace('\\', '/')
                val search = p.optString("search", "")
                val replace = p.optString("replace", "")
                if (file.contains("..") || !ALLOWED_PATH_REGEX.matches(file)) {
                    error = "Недопустимый путь файла: \"$file\"."
                    break
                }
                if (search.isEmpty()) {
                    error = "patches[$i]: поле \"search\" не может быть пустым."
                    break
                }
                cleanPatches.put(JSONObject().apply {
                    put("file", file)
                    put("search", search)
                    put("replace", replace)
                })
            }
            if (error != null) {
                lastError = error
                continue
            }
            val summary = obj.optString("summary", "UI edits").trim().ifBlank { "UI edits" }
            val normalized = JSONObject().apply {
                put("summary", summary)
                put("patches", cleanPatches)
            }.toString(2)
            return PatchValidationResult.Valid(normalized, summary, cleanPatches.length())
        }
        return PatchValidationResult.Invalid(lastError)
    }

    fun mergeValidPatches(parts: List<PatchValidationResult.Valid>): PatchValidationResult.Valid? {
        if (parts.isEmpty()) return null
        if (parts.size == 1) return parts.first()
        val combinedPatches = JSONArray()
        val summaries = mutableListOf<String>()
        for (part in parts) {
            val obj = runCatching { JSONObject(part.normalizedJson) }.getOrNull() ?: continue
            val arr = obj.optJSONArray("patches") ?: continue
            for (i in 0 until arr.length()) {
                val p = arr.optJSONObject(i) ?: continue
                combinedPatches.put(p)
            }
            if (part.summary.isNotBlank()) summaries.add(part.summary)
        }
        if (combinedPatches.length() == 0) return null
        val mergedSummary = if (summaries.size == 1) {
            summaries.first()
        } else {
            "Merged ${parts.size} parts (${combinedPatches.length()} patches): ${summaries.first().take(80)}"
        }
        val normalized = JSONObject().apply {
            put("summary", mergedSummary)
            put("patches", combinedPatches)
        }.toString(2)
        return PatchValidationResult.Valid(normalized, mergedSummary, combinedPatches.length())
    }

    fun exportPartsLocally(context: Context, rawParts: List<Pair<Int, String>>): LocalExportResult {
        if (rawParts.size <= 1) {
            val singleMd = rawParts.firstOrNull()?.second.orEmpty()
            return exportLocally(context, singleMd)
        }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val total = rawParts.size
        val exported = rawParts.mapIndexed { idx, (count, md) ->
            val partNum = idx + 1
            val fileName = "chezokfi_ui_spec_${stamp}_part${partNum}of${total}.md"
            val saved = saveToDownloads(context, fileName, md)
            val uri = saveForShare(context, fileName, md)
            ExportPart(partNum, total, fileName, md, uri, saved, count)
        }
        val first = exported.first()
        copyToClipboard(context, first.fileName, first.markdown)
        val savedCount = exported.count { it.savedToDownloads }
        val message = "Объём правок большой для одного чата — разбито на $total части (~до 40 КБ). Сохранено в Downloads: $savedCount/$total. Часть 1 скопирована в буфер — отправляйте их в ИИ по очереди!"
        return LocalExportResult(first.fileName, first.markdown, first.shareUri, savedCount == total, message, exported)
    }

    fun exportLocally(context: Context, markdown: String): LocalExportResult {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val fileName = "chezokfi_ui_spec_$stamp.md"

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

    private fun saveToDownloads(
        context: Context,
        fileName: String,
        content: String,
        mimeType: String = "text/markdown"
    ): Boolean {
        return try {
            val bytes = content.toByteArray(Charsets.UTF_8)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, mimeType)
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
                ?.filter { it.name.startsWith("chezokfi_ui_spec_") }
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
    ): GitHubPushResult = pushContentToGitHub(
        config = config,
        repoPath = "ui_edits/ui_spec_${timestamp()}.md",
        commitMessage = "ui-editor: submit UI edit spec (${timestamp()})",
        content = markdown,
        triggerWorkflow = config.triggerWorkflow
    )

    suspend fun pushPatchToGitHub(
        config: GitHubSyncConfig,
        normalizedPatchJson: String,
        summary: String
    ): GitHubPushResult {
        val stamp = timestamp()
        return pushContentToGitHub(
            config = config,
            repoPath = "ui_edits/patch_$stamp.json",
            commitMessage = "ui-editor: submit patch ($summary)",
            content = normalizedPatchJson,
            triggerWorkflow = false // apply-patch.yml auto-triggers on push to ui_edits/patch_*.json
        )
    }

    suspend fun revertLastPatch(config: GitHubSyncConfig): GitHubPushResult = withContext(Dispatchers.IO) {
        val repo = normalizeRepo(config.repo)
        if (!repo.matches(Regex("^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$"))) {
            return@withContext GitHubPushResult(
                success = false,
                message = "Неверный формат репозитория. Укажите owner/repo (например: CHEZ0K/chezokfi)."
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
        val actionsUrl = "https://github.com/$repo/actions"
        val dispatchBody = JSONObject().apply {
            put("ref", branch)
        }.toString().toRequestBody(JSON_MEDIA_TYPE)

        val req = Request.Builder()
            .url("https://api.github.com/repos/$repo/actions/workflows/revert-last-patch.yml/dispatches")
            .header("Accept", "application/vnd.github+json")
            .header("Authorization", "Bearer $token")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .post(dispatchBody)
            .build()

        return@withContext try {
            httpClient.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    GitHubPushResult(
                        success = true,
                        message = "Запущен откат последнего ui-patch! GitHub Actions вернёт код назад и пересоберёт APK с той же подписью.",
                        actionsUrl = actionsUrl
                    )
                } else {
                    val raw = resp.body.string()
                    val apiMsg = runCatching { JSONObject(raw).optString("message") }.getOrDefault("")
                    GitHubPushResult(
                        success = false,
                        message = "Ошибка GitHub (${resp.code}): ${apiMsg.ifBlank { "не удалось запустить revert-last-patch.yml" }}",
                        actionsUrl = actionsUrl
                    )
                }
            }
        } catch (e: Exception) {
            GitHubPushResult(
                success = false,
                message = "Сетевая ошибка: ${e.message ?: "нет соединения"}"
            )
        }
    }

    private suspend fun pushContentToGitHub(
        config: GitHubSyncConfig,
        repoPath: String,
        commitMessage: String,
        content: String,
        triggerWorkflow: Boolean
    ): GitHubPushResult = withContext(Dispatchers.IO) {
        val repo = normalizeRepo(config.repo)
        if (!repo.matches(Regex("^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$"))) {
            return@withContext GitHubPushResult(
                success = false,
                message = "Неверный формат репозитория. Укажите owner/repo (например: CHEZ0K/chezokfi)."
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
        val encoded = Base64.encodeToString(content.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)

        val commitBody = JSONObject().apply {
            put("message", commitMessage)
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

        val actionsUrl = "https://github.com/$repo/actions"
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

        if (!triggerWorkflow) {
            return@withContext GitHubPushResult(
                success = true,
                message = if (repoPath.endsWith(".json")) {
                    "Патч отправлен в $repoPath! GitHub Actions (apply-patch.yml) применит его и запустит сборку нового APK."
                } else {
                    "Спецификация отправлена в $repoPath!"
                },
                fileUrl = fileUrl,
                actionsUrl = actionsUrl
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

        return@withContext try {
            httpClient.newCall(dispatchReq).execute().use { resp ->
                if (resp.isSuccessful) {
                    GitHubPushResult(
                        success = true,
                        message = "Файл отправлен в $repoPath и сборка $workflow запущена!",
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

    private fun normalizeRepo(raw: String): String =
        raw.trim().removePrefix("https://github.com/").removeSuffix(".git").trim('/')

    private fun timestamp(): String =
        SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
}
