package com.example.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.ui.theme.ThemePreference
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "arachne_prefs")

data class EmulatorSettings(
    val pixelCrispFilter: Boolean = true,
    val showCpuHud: Boolean = true,
    val showSpiderwebOverlayByDefault: Boolean = true,
    val rightClickModeDefault: Boolean = false,
    val themePreference: ThemePreference = ThemePreference.DARK
)

class EmulatorPreferences(private val context: Context) {
    private object Keys {
        val PIXEL_CRISP = booleanPreferencesKey("pixel_crisp_filter")
        val SHOW_CPU_HUD = booleanPreferencesKey("show_cpu_hud")
        val SHOW_SPIDERWEB_OVERLAY = booleanPreferencesKey("show_spiderweb_overlay")
        val RIGHT_CLICK_DEFAULT = booleanPreferencesKey("right_click_default")
        val THEME_PREF = stringPreferencesKey("theme_preference")
    }

    val settings: Flow<EmulatorSettings> = context.dataStore.data.map { prefs ->
        EmulatorSettings(
            pixelCrispFilter = prefs[Keys.PIXEL_CRISP] ?: true,
            showCpuHud = prefs[Keys.SHOW_CPU_HUD] ?: true,
            showSpiderwebOverlayByDefault = prefs[Keys.SHOW_SPIDERWEB_OVERLAY] ?: true,
            rightClickModeDefault = prefs[Keys.RIGHT_CLICK_DEFAULT] ?: false,
            themePreference = runCatching {
                ThemePreference.valueOf(prefs[Keys.THEME_PREF] ?: ThemePreference.DARK.name)
            }.getOrDefault(ThemePreference.DARK)
        )
    }

    suspend fun setPixelCrispFilter(enabled: Boolean) {
        context.dataStore.edit { it[Keys.PIXEL_CRISP] = enabled }
    }

    suspend fun setShowCpuHud(enabled: Boolean) {
        context.dataStore.edit { it[Keys.SHOW_CPU_HUD] = enabled }
    }

    suspend fun setShowSpiderwebOverlay(enabled: Boolean) {
        context.dataStore.edit { it[Keys.SHOW_SPIDERWEB_OVERLAY] = enabled }
    }

    suspend fun setThemePreference(pref: ThemePreference) {
        context.dataStore.edit { it[Keys.THEME_PREF] = pref.name }
    }
}
