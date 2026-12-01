package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.prefs.EmulatorSettings
import com.example.ui.theme.ThemePreference

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: EmulatorSettings,
    onSetPixelCrisp: (Boolean) -> Unit,
    onSetShowCpuHud: (Boolean) -> Unit,
    onSetShowOverlay: (Boolean) -> Unit,
    onSetTheme: (ThemePreference) -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Text(
                    text = "Workstation Settings",
                    style = MaterialTheme.typography.headlineMedium
                )
            }

            item {
                SettingsGroupCard(title = "Display & Input Defaults") {
                    SettingSwitchRow(
                        title = "Crisp Pixel Scaling (Nearest-Neighbor)",
                        subtitle = "Keeps classic 800x600 Spiderweb bitmap sprites sharp without blur.",
                        checked = settings.pixelCrispFilter,
                        onCheckedChange = onSetPixelCrisp,
                        tag = "setting_pixel_crisp"
                    )
                    SettingSwitchRow(
                        title = "Show CPU & IPS Telemetry HUD",
                        subtitle = "Displays active x86 instruction rate and framebuffer size.",
                        checked = settings.showCpuHud,
                        onCheckedChange = onSetShowCpuHud,
                        tag = "setting_cpu_hud"
                    )
                    SettingSwitchRow(
                        title = "Show Spiderweb NumPad Overlay",
                        subtitle = "Auto-show 8-directional movement pad and CRPG hotkeys (F/C/G/R).",
                        checked = settings.showSpiderwebOverlayByDefault,
                        onCheckedChange = onSetShowOverlay,
                        tag = "setting_overlay_default"
                    )
                }
            }

            item {
                SettingsGroupCard(title = "Appearance") {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ThemePreference.entries.forEach { pref ->
                            val label = when (pref) {
                                ThemePreference.DARK -> "Obsidian Dark"
                                ThemePreference.LIGHT -> "Parchment Light"
                                ThemePreference.SYSTEM -> "Follow System"
                            }
                            FilterChip(
                                selected = settings.themePreference == pref,
                                onClick = { onSetTheme(pref) },
                                label = { Text(label) }
                            )
                        }
                    }
                }
            }

            item {
                SettingsGroupCard(title = "Spiderweb Software Setup Guide") {
                    Text(
                        text = "1. Copy your Windows game folder (GOG, Steam, or Spiderweb installer directory containing the .exe and Data/Scenario files) onto your Android storage.\n\n" +
                            "2. Tap 'Import .EXE' in the Library tab and pick the game executable (e.g. Avernum.exe, Geneforge.exe, Exile3.exe).\n\n" +
                            "3. Open 'Inspect' on the container card to examine real PE32/NE imports and mount the game's C:\\ folder via Android SAF.\n\n" +
                            "4. Classic Win32 GDI/User32 binaries run directly inside the built-in x86-32 VM; heavy DirectDraw7 / OpenGL32 commercial titles display full DLL & API diagnostic readiness.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsGroupCard(
    title: String,
    content: @Composable () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(text = title, style = MaterialTheme.typography.titleSmall)
            content()
        }
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    tag: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(tag)
        )
    }
}
