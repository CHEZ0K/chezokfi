package com.quackify.app.uieditor

import android.content.Context
import android.content.SharedPreferences

class UiEditorStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val securePrefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(SECURE_PREFS_NAME, Context.MODE_PRIVATE)

    fun loadQueue(): List<UiEditItem> = parseEditItemsJson(prefs.getString(KEY_QUEUE, null))

    fun saveQueue(items: List<UiEditItem>) {
        prefs.edit().putString(KEY_QUEUE, items.toJsonString()).apply()
    }

    fun getPillYFraction(): Float = prefs.getFloat(KEY_PILL_Y, 0.34f).coerceIn(0.05f, 0.88f)

    fun isPillOnRight(): Boolean = prefs.getBoolean(KEY_PILL_RIGHT, true)

    fun savePillPosition(yFraction: Float, onRight: Boolean) {
        prefs.edit()
            .putFloat(KEY_PILL_Y, yFraction.coerceIn(0.05f, 0.88f))
            .putBoolean(KEY_PILL_RIGHT, onRight)
            .apply()
    }

    fun isShowMasks(): Boolean = prefs.getBoolean(KEY_SHOW_MASKS, true)

    fun setShowMasks(show: Boolean) {
        prefs.edit().putBoolean(KEY_SHOW_MASKS, show).apply()
    }

    fun getMaskColor(): Int = prefs.getInt(KEY_MASK_COLOR, 0xFF000000.toInt())

    fun setMaskColor(argb: Int) {
        prefs.edit().putInt(KEY_MASK_COLOR, argb).apply()
    }

    fun loadGitHubConfig(): GitHubSyncConfig = GitHubSyncConfig(
        repo = prefs.getString(KEY_GH_REPO, DEFAULT_REPO).orEmpty().ifBlank { DEFAULT_REPO },
        branch = prefs.getString(KEY_GH_BRANCH, "main").orEmpty().ifBlank { "main" },
        workflowFile = prefs.getString(KEY_GH_WORKFLOW, "build.yml").orEmpty().ifBlank { "build.yml" },
        token = securePrefs.getString(KEY_GH_TOKEN, "").orEmpty(),
        triggerWorkflow = prefs.getBoolean(KEY_GH_TRIGGER, true)
    )

    fun saveGitHubConfig(config: GitHubSyncConfig) {
        prefs.edit()
            .putString(KEY_GH_REPO, config.repo.trim())
            .putString(KEY_GH_BRANCH, config.branch.trim().ifBlank { "main" })
            .putString(KEY_GH_WORKFLOW, config.workflowFile.trim().ifBlank { "build.yml" })
            .putBoolean(KEY_GH_TRIGGER, config.triggerWorkflow)
            .apply()
        securePrefs.edit()
            .putString(KEY_GH_TOKEN, config.token.trim())
            .apply()
    }

    /**
     * Detects when the APK has been updated or rebuilt (including UI-patch rebuilds
     * where versionCode stays the same, via `lastUpdateTime`).
     * Returns true when we should auto-hide stale preview masks and offer to clear the old queue.
     */
    fun checkAndMarkAppUpdated(context: Context, hasExistingQueue: Boolean): Boolean {
        val currentStamp = runCatching {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            @Suppress("DEPRECATION")
            val code = info.versionCode
            "$code:${info.lastUpdateTime}"
        }.getOrDefault("")
        if (currentStamp.isBlank()) return false

        val savedStamp = prefs.getString(KEY_APP_UPDATE_STAMP, "").orEmpty()
        if (savedStamp == currentStamp) return false

        prefs.edit().putString(KEY_APP_UPDATE_STAMP, currentStamp).apply()
        return hasExistingQueue
    }

    companion object {
        private const val PREFS_NAME = "quackify_ui_editor"
        private const val SECURE_PREFS_NAME = "quackify_ui_editor_secure"
        private const val DEFAULT_REPO = "CHEZ0K/chezokfi"
        private const val KEY_QUEUE = "edit_queue"
        private const val KEY_PILL_Y = "pill_y_fraction"
        private const val KEY_PILL_RIGHT = "pill_on_right"
        private const val KEY_SHOW_MASKS = "show_masks"
        private const val KEY_MASK_COLOR = "mask_color"
        private const val KEY_GH_REPO = "gh_repo"
        private const val KEY_GH_BRANCH = "gh_branch"
        private const val KEY_GH_WORKFLOW = "gh_workflow"
        private const val KEY_GH_TOKEN = "gh_token"
        private const val KEY_GH_TRIGGER = "gh_trigger_workflow"
        private const val KEY_APP_UPDATE_STAMP = "last_app_update_stamp"
    }
}
