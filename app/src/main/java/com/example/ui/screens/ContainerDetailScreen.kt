package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.MountedFileEntry
import com.example.data.db.GameContainerEntity
import com.example.pe.PeAnalysisResult
import com.example.pe.SpiderwebEngineProfile
import com.example.ui.components.PeAnalysisSection
import com.example.ui.theme.JetBrainsMonoFamily

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ContainerDetailScreen(
    container: GameContainerEntity?,
    analysis: PeAnalysisResult?,
    isAnalyzing: Boolean,
    mountedFiles: List<MountedFileEntry>,
    onBack: () -> Unit,
    onMountFolder: (GameContainerEntity, Uri) -> Unit,
    onSaveContainer: (GameContainerEntity) -> Unit,
    onDeleteContainer: (Long) -> Unit,
    onLaunchContainer: (GameContainerEntity) -> Unit
) {
    if (container == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    var selectedTab by remember { mutableIntStateOf(0) }
    var title by remember(container.id) { mutableStateOf(container.title) }
    var profile by remember(container.id) { mutableStateOf(container.parsedProfile()) }
    var resolution by remember(container.id) { mutableStateOf(container.resolution) }
    var renderer by remember(container.id) { mutableStateOf(container.rendererBackend) }
    var winVersion by remember(container.id) { mutableStateOf(container.winVersion) }
    var colorDepth16 by remember(container.id) { mutableStateOf(container.colorDepth16Bit) }
    var mouseWarpFix by remember(container.id) { mutableStateOf(container.mouseWarpFix) }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            onMountFolder(container, uri)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = container.title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("detail_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back)
                        )
                    }
                },
                actions = {
                    Button(
                        onClick = {
                            val updated = container.copy(
                                title = title.ifBlank { container.title },
                                engineProfile = profile.name,
                                resolution = resolution,
                                rendererBackend = renderer,
                                winVersion = winVersion,
                                colorDepth16Bit = colorDepth16,
                                mouseWarpFix = mouseWarpFix
                            )
                            onSaveContainer(updated)
                            onLaunchContainer(updated)
                        },
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        modifier = Modifier
                            .padding(end = 8.dp)
                            .testTag("detail_launch_button")
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.action_launch))
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            TabRow(
                selectedTabIndex = selectedTab,
                modifier = Modifier.widthIn(max = 720.dp)
            ) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text("Container Config") },
                    modifier = Modifier.testTag("tab_config")
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text("PE Binary & DLLs") },
                    modifier = Modifier.testTag("tab_pe")
                )
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 720.dp),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (selectedTab == 0) {
                    item {
                        OutlinedTextField(
                            value = title,
                            onValueChange = { title = it },
                            label = { Text("Container Label") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("container_title_input")
                        )
                    }

                    item {
                        ConfigSectionCard(title = "Spiderweb Engine Profile") {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                SpiderwebEngineProfile.entries.forEach { entry ->
                                    FilterChip(
                                        selected = profile == entry,
                                        onClick = {
                                            profile = entry
                                            resolution = entry.recommendedResolution
                                            renderer = entry.recommendedRenderer
                                        },
                                        label = { Text(entry.displayName) }
                                    )
                                }
                            }
                            Text(
                                text = profile.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    item {
                        ConfigSectionCard(title = "Virtual Display & Graphics Wrapper") {
                            Text("Resolution", style = MaterialTheme.typography.labelLarge)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf("640x480", "800x600", "1024x768", "1280x800").forEach { res ->
                                    FilterChip(
                                        selected = resolution == res,
                                        onClick = { resolution = res },
                                        label = { Text(res, fontFamily = JetBrainsMonoFamily) }
                                    )
                                }
                            }

                            Text("Renderer Backend", style = MaterialTheme.typography.labelLarge)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(
                                    "GDI32 Framebuffer",
                                    "DirectDraw Software",
                                    "OpenGL ES Shim",
                                    "GDI Palette 16-bit"
                                ).forEach { r ->
                                    FilterChip(
                                        selected = renderer == r,
                                        onClick = { renderer = r },
                                        label = { Text(r) }
                                    )
                                }
                            }

                            Text("Windows OS Spoof", style = MaterialTheme.typography.labelLarge)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf("Windows 98 SE", "Windows XP (5.1)", "Windows 7").forEach { wv ->
                                    FilterChip(
                                        selected = winVersion == wv,
                                        onClick = { winVersion = wv },
                                        label = { Text(wv) }
                                    )
                                }
                            }
                        }
                    }

                    item {
                        ConfigSectionCard(title = "Spiderweb Compatibility Tweaks") {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("16-bit HighColor Emulation", style = MaterialTheme.typography.bodyLarge)
                                    Text(
                                        "Needed for Exile III & early Avernum 1–3 DirectDraw palettes.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = colorDepth16,
                                    onCheckedChange = { colorDepth16 = it }
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Touch-to-Cursor Warp Fix", style = MaterialTheme.typography.bodyLarge)
                                    Text(
                                        "Prevents edge-scroll jump when tapping isometric tiles.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = mouseWarpFix,
                                    onCheckedChange = { mouseWarpFix = it }
                                )
                            }
                        }
                    }

                    item {
                        ConfigSectionCard(title = "Mounted C:\\ Game Directory") {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (container.folderUri == null) {
                                        "No game data directory mounted yet."
                                    } else {
                                        "${mountedFiles.size} files visible in mounted folder"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedButton(
                                    onClick = { folderPickerLauncher.launch(null) },
                                    modifier = Modifier.testTag("mount_folder_button")
                                ) {
                                    Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.action_mount_folder))
                                }
                            }

                            mountedFiles.take(10).forEach { entry ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = if (entry.isDirectory) "[DIR] ${entry.name}" else entry.name,
                                        fontFamily = JetBrainsMonoFamily,
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (!entry.isDirectory) {
                                        Text(
                                            text = "${entry.sizeBytes / 1024} KB",
                                            fontFamily = JetBrainsMonoFamily,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }

                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = {
                                    onSaveContainer(
                                        container.copy(
                                            title = title.ifBlank { container.title },
                                            engineProfile = profile.name,
                                            resolution = resolution,
                                            rendererBackend = renderer,
                                            winVersion = winVersion,
                                            colorDepth16Bit = colorDepth16,
                                            mouseWarpFix = mouseWarpFix
                                        )
                                    )
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("save_container_button")
                            ) {
                                Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Save Container")
                            }

                            if (!container.isBuiltInSample) {
                                TextButton(
                                    onClick = {
                                        onDeleteContainer(container.id)
                                        onBack()
                                    },
                                    modifier = Modifier.testTag("delete_container_button")
                                ) {
                                    Icon(
                                        Icons.Filled.Delete,
                                        contentDescription = "Delete container",
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text("Delete", color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                } else {
                    item {
                        if (isAnalyzing) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(32.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator()
                            }
                        } else if (analysis != null) {
                            PeAnalysisSection(analysis = analysis)
                        } else {
                            Text(
                                text = "Could not load executable bytes for inspection.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ConfigSectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(text = title, style = MaterialTheme.typography.titleSmall)
            content()
        }
    }
}
