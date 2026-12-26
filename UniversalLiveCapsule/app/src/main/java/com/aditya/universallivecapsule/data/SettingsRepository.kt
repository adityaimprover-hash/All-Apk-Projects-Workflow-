package com.aditya.universallivecapsule.data

import android.content.Context
import com.aditya.universallivecapsule.model.AppFilterRule
import com.aditya.universallivecapsule.model.AppPriorityTier
import com.aditya.universallivecapsule.model.CapsuleSettings
import com.aditya.universallivecapsule.model.CapsuleThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

class SettingsRepository(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<CapsuleSettings> = _settings.asStateFlow()

    fun update(transform: (CapsuleSettings) -> CapsuleSettings) {
        val updated = transform(_settings.value)
        _settings.value = updated
        saveSettings(updated)
    }

    fun setAppEnabled(packageName: String, enabled: Boolean) {
        update { current ->
            val existing = current.appRules[packageName] ?: AppFilterRule(packageName)
            current.copy(
                appRules = current.appRules + (packageName to existing.copy(enabled = enabled))
            )
        }
    }

    fun setAppPriority(packageName: String, priority: AppPriorityTier) {
        update { current ->
            val existing = current.appRules[packageName] ?: AppFilterRule(packageName)
            current.copy(
                appRules = current.appRules + (packageName to existing.copy(priority = priority))
            )
        }
    }

    fun isAppEnabled(packageName: String): Boolean {
        if (packageName.isBlank()) return true
        return _settings.value.appRules[packageName]?.enabled ?: true
    }

    fun getAppPriority(packageName: String): AppPriorityTier {
        if (packageName.isBlank()) return AppPriorityTier.NORMAL
        return _settings.value.appRules[packageName]?.priority ?: AppPriorityTier.NORMAL
    }

    private fun loadSettings(): CapsuleSettings {
        val themeOrdinal = prefs.getInt(KEY_THEME, CapsuleThemeMode.ADAPTIVE.ordinal)
        val theme = CapsuleThemeMode.entries.getOrElse(themeOrdinal) { CapsuleThemeMode.ADAPTIVE }
        val rulesJson = prefs.getString(KEY_APP_RULES, null)
        val rules = parseAppRules(rulesJson)

        return CapsuleSettings(
            overlayEnabled = prefs.getBoolean(KEY_OVERLAY_ENABLED, true),
            nativeRealmeLiveAlertsEnabled = prefs.getBoolean(KEY_NATIVE_BRIDGE, true),
            themeMode = theme,
            blurRadiusDp = prefs.getFloat(KEY_BLUR, 22f),
            surfaceOpacity = prefs.getFloat(KEY_OPACITY, 0.86f),
            topMarginDp = prefs.getInt(KEY_TOP_MARGIN, 8),
            horizontalOffsetDp = prefs.getInt(KEY_H_OFFSET, 0),
            hideSensitiveWhenLocked = prefs.getBoolean(KEY_HIDE_SENSITIVE, true),
            autoCollapseDelaySec = prefs.getInt(KEY_AUTO_COLLAPSE, 8),
            showCompletedDownloadsSec = prefs.getInt(KEY_SHOW_COMPLETED, 12),
            maxHistoryEntries = prefs.getInt(KEY_MAX_HISTORY, 120),
            appRules = rules
        )
    }

    private fun saveSettings(s: CapsuleSettings) {
        val rulesObj = JSONObject()
        s.appRules.forEach { (pkg, rule) ->
            val item = JSONObject()
            item.put("e", rule.enabled)
            item.put("p", rule.priority.name)
            rulesObj.put(pkg, item)
        }

        prefs.edit()
            .putBoolean(KEY_OVERLAY_ENABLED, s.overlayEnabled)
            .putBoolean(KEY_NATIVE_BRIDGE, s.nativeRealmeLiveAlertsEnabled)
            .putInt(KEY_THEME, s.themeMode.ordinal)
            .putFloat(KEY_BLUR, s.blurRadiusDp)
            .putFloat(KEY_OPACITY, s.surfaceOpacity)
            .putInt(KEY_TOP_MARGIN, s.topMarginDp)
            .putInt(KEY_H_OFFSET, s.horizontalOffsetDp)
            .putBoolean(KEY_HIDE_SENSITIVE, s.hideSensitiveWhenLocked)
            .putInt(KEY_AUTO_COLLAPSE, s.autoCollapseDelaySec)
            .putInt(KEY_SHOW_COMPLETED, s.showCompletedDownloadsSec)
            .putInt(KEY_MAX_HISTORY, s.maxHistoryEntries)
            .putString(KEY_APP_RULES, rulesObj.toString())
            .apply()
    }

    private fun parseAppRules(raw: String?): Map<String, AppFilterRule> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            val result = mutableMapOf<String, AppFilterRule>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val pkg = keys.next()
                val item = obj.optJSONObject(pkg) ?: continue
                val enabled = item.optBoolean("e", true)
                val priority = runCatching {
                    AppPriorityTier.valueOf(item.optString("p", AppPriorityTier.NORMAL.name))
                }.getOrDefault(AppPriorityTier.NORMAL)
                result[pkg] = AppFilterRule(pkg, enabled, priority)
            }
            result
        }.getOrDefault(emptyMap())
    }

    companion object {
        private const val PREFS_NAME = "universal_live_capsule_prefs"
        private const val KEY_OVERLAY_ENABLED = "overlay_enabled"
        private const val KEY_NATIVE_BRIDGE = "native_bridge_enabled"
        private const val KEY_THEME = "theme_mode"
        private const val KEY_BLUR = "blur_radius"
        private const val KEY_OPACITY = "surface_opacity"
        private const val KEY_TOP_MARGIN = "top_margin"
        private const val KEY_H_OFFSET = "h_offset"
        private const val KEY_HIDE_SENSITIVE = "hide_sensitive"
        private const val KEY_AUTO_COLLAPSE = "auto_collapse"
        private const val KEY_SHOW_COMPLETED = "show_completed"
        private const val KEY_MAX_HISTORY = "max_history"
        private const val KEY_APP_RULES = "app_rules"
    }
}
