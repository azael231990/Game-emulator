package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.pe.ApiSupportStatus
import com.example.pe.PeAnalysisResult
import com.example.pe.SpiderwebEngineProfile
import com.example.ui.theme.JetBrainsMonoFamily

@Composable
fun ProfileBadgeChip(
    profile: SpiderwebEngineProfile,
    modifier: Modifier = Modifier
) {
    val (bg, fg) = when (profile) {
        SpiderwebEngineProfile.EXILE_WIN16 ->
            MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
        SpiderwebEngineProfile.AVERNUM_CLASSIC_DDRAW ->
            MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        SpiderwebEngineProfile.MODERN_SPIDERWEB_OGL ->
            MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
        SpiderwebEngineProfile.CUSTOM_WIN32 ->
            MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        color = bg,
        contentColor = fg,
        shape = RoundedCornerShape(8.dp),
        modifier = modifier
    ) {
        Text(
            text = profile.displayName,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

@Composable
fun PeAnalysisSection(
    analysis: PeAnalysisResult,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (analysis.parseError != null) {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(Icons.Filled.ErrorOutline, contentDescription = "Parse Error")
                    Text(
                        text = analysis.parseError,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
            return
        }

        // Binary Overview Card
        Card(
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainer
            ),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Memory,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "PE32 / Binary Header",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(Modifier.weight(1f))
                    val vmBadgeColor = if (analysis.canExecuteInBuiltinVm) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.errorContainer
                    }
                    val vmTextColor = if (analysis.canExecuteInBuiltinVm) {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    } else {
                        MaterialTheme.colorScheme.onErrorContainer
                    }
                    Surface(
                        color = vmBadgeColor,
                        contentColor = vmTextColor,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = if (analysis.canExecuteInBuiltinVm) "x86-32 VM Ready" else "External Runtime Needed",
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }

                HeaderRow("Format", analysis.format.label)
                HeaderRow("Architecture", analysis.machineLabel)
                HeaderRow("Subsystem", analysis.subsystemLabel)
                HeaderRow("Image Base", "0x${analysis.imageBase.toString(16).uppercase()}")
                HeaderRow("Entry Point RVA", "0x${analysis.entryPointRva.toString(16).uppercase()}")
                HeaderRow("File Size", "${analysis.fileSizeBytes / 1024} KB")
                HeaderRow(
                    "Built-in Win32 API Coverage",
                    "${analysis.supportedImportedApis} / ${analysis.totalImportedApis} (${analysis.compatibilityPercent}%)"
                )
            }
        }

        // Sections Card
        if (analysis.sections.isNotEmpty()) {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer
                ),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "PE Sections (${analysis.sections.size})",
                        style = MaterialTheme.typography.titleSmall
                    )
                    analysis.sections.forEach { sec ->
                        val perms = buildString {
                            append(if (sec.isReadable) 'R' else '-')
                            append(if (sec.isWritable) 'W' else '-')
                            append(if (sec.isExecutable) 'X' else '-')
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = sec.name.ifBlank { "(unnamed)" },
                                fontFamily = JetBrainsMonoFamily,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "RVA 0x${sec.virtualAddress.toString(16).uppercase()} · ${sec.rawSize} B",
                                fontFamily = JetBrainsMonoFamily,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = perms,
                                fontFamily = JetBrainsMonoFamily,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (sec.isExecutable) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        // Imported DLLs & APIs Card
        Card(
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainer
            ),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Imported DLLs (${analysis.imports.size})",
                    style = MaterialTheme.typography.titleSmall
                )
                if (analysis.imports.isEmpty()) {
                    Text(
                        text = "No standard Win32 PE import descriptors detected.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    analysis.imports.forEachIndexed { idx, dll ->
                        if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = dll.dllName,
                                    fontFamily = JetBrainsMonoFamily,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = "${dll.implementedCount}/${dll.functions.size} ready",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            @OptIn(ExperimentalLayoutApi::class)
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                dll.functions.take(24).forEach { fn ->
                                    val (dotColor, textColor) = when (fn.supportStatus) {
                                        ApiSupportStatus.IMPLEMENTED ->
                                            MaterialTheme.colorScheme.secondary to MaterialTheme.colorScheme.onSurface
                                        ApiSupportStatus.SHIMMED ->
                                            MaterialTheme.colorScheme.primary to MaterialTheme.colorScheme.onSurface
                                        ApiSupportStatus.UNSUPPORTED ->
                                            MaterialTheme.colorScheme.error to MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                    Surface(
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        shape = RoundedCornerShape(6.dp),
                                        border = BorderStroke(0.5.dp, dotColor.copy(alpha = 0.5f))
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(
                                                imageVector = if (fn.supportStatus == ApiSupportStatus.UNSUPPORTED) {
                                                    Icons.Filled.Tune
                                                } else {
                                                    Icons.Filled.CheckCircle
                                                },
                                                contentDescription = null,
                                                tint = dotColor,
                                                modifier = Modifier.size(11.dp)
                                            )
                                            Text(
                                                text = fn.name,
                                                fontFamily = JetBrainsMonoFamily,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = textColor
                                            )
                                        }
                                    }
                                }
                                if (dll.functions.size > 24) {
                                    Text(
                                        text = "+${dll.functions.size - 24} more",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(4.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HeaderRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            fontFamily = JetBrainsMonoFamily,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
fun SpiderwebTacticalOverlay(
    onKeyPress: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Bottom
    ) {
        // Left: 8-way Spiderweb NumPad (7,8,9 / 4,5,6 / 1,2,3)
        Surface(
            color = Color(0xCC151820),
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
        ) {
            Column(
                modifier = Modifier.padding(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                val rows = listOf(
                    listOf("↖" to 0x67, "↑" to 0x68, "↗" to 0x69),
                    listOf("←" to 0x64, "·" to 0x65, "→" to 0x66),
                    listOf("↙" to 0x61, "↓" to 0x62, "↘" to 0x63)
                )
                rows.forEachIndexed { rIdx, row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        row.forEachIndexed { cIdx, (label, vk) ->
                            OverlayPadButton(
                                label = label,
                                tag = "numpad_${rIdx}_$cIdx",
                                onClick = { onKeyPress(vk) }
                            )
                        }
                    }
                }
            }
        }

        // Right: Spiderweb CRPG Quick Actions (G Get, F Fight, C Cast, R Rest, Space Turn, Esc)
        Surface(
            color = Color(0xCC151820),
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
        ) {
            Column(
                modifier = Modifier.padding(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    OverlayActionButton("F\nHit", "hotkey_fight") { onKeyPress(0x46) }
                    OverlayActionButton("C\nCast", "hotkey_cast") { onKeyPress(0x43) }
                    OverlayActionButton("G\nGet", "hotkey_get") { onKeyPress(0x47) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    OverlayActionButton("R\nRest", "hotkey_rest") { onKeyPress(0x52) }
                    OverlayActionButton("SPC\nWait", "hotkey_space") { onKeyPress(0x20) }
                    OverlayActionButton("ESC\nMenu", "hotkey_esc") { onKeyPress(0x1B) }
                }
            }
        }
    }
}

@Composable
private fun OverlayPadButton(
    label: String,
    tag: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        color = Color(0x992A2F3C),
        contentColor = Color(0xFFF2ECE1),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier
            .size(48.dp)
            .border(1.dp, Color(0x55E89B3C), RoundedCornerShape(10.dp))
            .testTag(tag)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun OverlayActionButton(
    label: String,
    tag: String,
    onClick: () -> Unit
) {
    TextButton(
        onClick = onClick,
        contentPadding = PaddingValues(0.dp),
        modifier = Modifier
            .width(52.dp)
            .height(48.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0x992A2F3C))
            .border(1.dp, Color(0x554DB6AC), RoundedCornerShape(10.dp))
            .testTag(tag)
    ) {
        Text(
            text = label,
            fontFamily = JetBrainsMonoFamily,
            style = MaterialTheme.typography.labelSmall,
            color = Color(0xFFF2ECE1),
            maxLines = 2
        )
    }
}
