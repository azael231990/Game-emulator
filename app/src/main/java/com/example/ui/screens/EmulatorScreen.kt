package com.example.ui.screens

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Gamepad
import androidx.compose.material.icons.filled.Mouse
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.prefs.EmulatorSettings
import com.example.emu.EmulatorUiState
import com.example.emu.VmRunState
import com.example.ui.components.SpiderwebTacticalOverlay
import com.example.ui.theme.JetBrainsMonoFamily

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EmulatorScreen(
    state: EmulatorUiState,
    settings: EmulatorSettings,
    bitmapProvider: () -> Bitmap?,
    onBack: () -> Unit,
    onTogglePause: () -> Unit,
    onStepInstruction: () -> Unit,
    onResetVm: () -> Unit,
    onSendKey: (Int) -> Unit,
    onSendMouseClick: (x: Int, y: Int, rightButton: Boolean) -> Unit,
    onDismissDialog: () -> Unit
) {
    var showOverlay by remember(settings.showSpiderwebOverlayByDefault) {
        mutableStateOf(settings.showSpiderwebOverlayByDefault)
    }
    var rightClickMode by remember(settings.rightClickModeDefault) {
        mutableStateOf(settings.rightClickModeDefault)
    }
    var showDebuggerSheet by remember { mutableStateOf(false) }

    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    BackHandler { onBack() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0A0C10))
            .focusRequester(focusRequester)
            .focusable()
            .onKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyDown) {
                    val vk = mapComposeKeyToVk(ev.key)
                    if (vk != null) {
                        onSendKey(vk)
                        return@onKeyEvent true
                    }
                }
                false
            }
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top Workstation Bar
            Surface(
                color = Color(0xFF13161E),
                contentColor = Color(0xFFF2ECE1),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("emu_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back)
                        )
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = state.windowTitle.ifBlank { state.gameTitle },
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (settings.showCpuHud) {
                            val ipsK = state.instructionsPerSec / 1000L
                            Text(
                                text = "${state.runState.name} · ${state.framebufferWidth}x${state.framebufferHeight} · ${ipsK}k IPS",
                                fontFamily = JetBrainsMonoFamily,
                                style = MaterialTheme.typography.labelSmall,
                                color = when (state.runState) {
                                    VmRunState.RUNNING -> MaterialTheme.colorScheme.secondary
                                    VmRunState.FAULTED -> MaterialTheme.colorScheme.error
                                    else -> MaterialTheme.colorScheme.primary
                                }
                            )
                        }
                    }

                    IconButton(
                        onClick = onTogglePause,
                        modifier = Modifier.testTag("emu_pause_button")
                    ) {
                        Icon(
                            imageVector = if (state.runState == VmRunState.PAUSED) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                            contentDescription = "Pause or resume VM"
                        )
                    }

                    if (state.runState == VmRunState.PAUSED) {
                        IconButton(
                            onClick = onStepInstruction,
                            modifier = Modifier.testTag("emu_step_button")
                        ) {
                            Icon(Icons.Filled.SkipNext, contentDescription = "Step x86 instruction")
                        }
                    }

                    IconButton(
                        onClick = onResetVm,
                        modifier = Modifier.testTag("emu_reset_button")
                    ) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Reset VM")
                    }

                    IconButton(
                        onClick = { rightClickMode = !rightClickMode },
                        modifier = Modifier.testTag("emu_rmb_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Mouse,
                            contentDescription = "Toggle Right-Click mode",
                            tint = if (rightClickMode) MaterialTheme.colorScheme.primary else Color(0xFFB3BAC7)
                        )
                    }

                    IconButton(
                        onClick = { showOverlay = !showOverlay },
                        modifier = Modifier.testTag("emu_overlay_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Gamepad,
                            contentDescription = "Toggle Spiderweb controls",
                            tint = if (showOverlay) MaterialTheme.colorScheme.primary else Color(0xFFB3BAC7)
                        )
                    }

                    IconButton(
                        onClick = { showDebuggerSheet = true },
                        modifier = Modifier.testTag("emu_console_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.BugReport,
                            contentDescription = "Open Win32 console and x86 registers",
                            tint = if (state.runState == VmRunState.FAULTED) MaterialTheme.colorScheme.error else Color(0xFFB3BAC7)
                        )
                    }
                }
            }

            // Virtual Win32 Display Viewport
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(6.dp),
                contentAlignment = Alignment.Center
            ) {
                val aspect = (state.framebufferWidth.toFloat() / maxOf(1, state.framebufferHeight).toFloat())
                val bmp = bitmapProvider()

                if (state.runState == VmRunState.FAULTED && state.faultMessage != null) {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainer
                        ),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "Win32 Runtime Diagnostic",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.error
                            )
                            Text(
                                text = state.faultMessage,
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Text(
                                text = "Commercial Spiderweb executables that import full DirectDraw7 / OpenGL32 / MSVC C++ runtime DLLs require those native libraries in the container. Open the Console & Registers drawer to inspect the exact instruction and API trace.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { showDebuggerSheet = true }) {
                                    Text("Inspect CPU & API Log")
                                }
                                TextButton(onClick = onBack) {
                                    Text("Back to Library")
                                }
                            }
                        }
                    }
                } else if (bmp != null) {
                    val frameTick = state.frameVersion
                    val filterQuality = if (settings.pixelCrispFilter) FilterQuality.None else FilterQuality.Low
                    Canvas(
                        modifier = Modifier
                            .aspectRatio(aspect)
                            .fillMaxSize()
                            .border(1.dp, Color(0xFF2E3442), RoundedCornerShape(4.dp))
                            .pointerInput(state.framebufferWidth, state.framebufferHeight, rightClickMode) {
                                detectTapGestures { offset ->
                                    val vx = ((offset.x / size.width.toFloat()) * state.framebufferWidth)
                                        .toInt()
                                        .coerceIn(0, state.framebufferWidth - 1)
                                    val vy = ((offset.y / size.height.toFloat()) * state.framebufferHeight)
                                        .toInt()
                                        .coerceIn(0, state.framebufferHeight - 1)
                                    onSendMouseClick(vx, vy, rightClickMode)
                                }
                            }
                            .testTag("emu_framebuffer_canvas")
                    ) {
                        // Read frameTick so Compose recomposes/redraws cleanly on each Win32 paint
                        if (frameTick >= 0L) {
                            drawImage(
                                image = bmp.asImageBitmap(),
                                dstOffset = IntOffset.Zero,
                                dstSize = IntSize(size.width.toInt(), size.height.toInt()),
                                filterQuality = filterQuality
                            )
                        }
                    }
                }
            }
        }

        // Translucent Spiderweb Tactical NumPad + Hotkeys
        if (showOverlay && state.runState != VmRunState.FAULTED) {
            SpiderwebTacticalOverlay(
                onKeyPress = onSendKey,
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }

        // Win32 MessageBoxA Native Dialog
        if (state.activeDialogMessage != null) {
            AlertDialog(
                onDismissRequest = onDismissDialog,
                title = { Text(state.activeDialogTitle ?: "Win32 Notice") },
                text = { Text(state.activeDialogMessage) },
                confirmButton = {
                    Button(onClick = onDismissDialog) {
                        Text("OK")
                    }
                }
            )
        }

        // Live x86 Registers & Win32 API Trace Sheet
        if (showDebuggerSheet) {
            val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            ModalBottomSheet(
                onDismissRequest = { showDebuggerSheet = false },
                sheetState = sheetState
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .navigationBarsPadding(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "x86-32 CPU Registers & Win32 Trace",
                        style = MaterialTheme.typography.titleMedium
                    )

                    state.registers?.let { r ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "EAX=${hex32(r.eax)}  ECX=${hex32(r.ecx)}  EDX=${hex32(r.edx)}  EBX=${hex32(r.ebx)}",
                                    fontFamily = JetBrainsMonoFamily,
                                    style = MaterialTheme.typography.labelSmall
                                )
                                Text(
                                    text = "ESP=${hex32(r.esp)}  EBP=${hex32(r.ebp)}  ESI=${hex32(r.esi)}  EDI=${hex32(r.edi)}",
                                    fontFamily = JetBrainsMonoFamily,
                                    style = MaterialTheme.typography.labelSmall
                                )
                                Text(
                                    text = "EIP=${hex32(r.eip)}  EFLAGS=${hex32(r.eflags)}  OPS=${r.instructionsExecuted}",
                                    fontFamily = JetBrainsMonoFamily,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }

                    Text(
                        text = "Win32 API / VM Console",
                        style = MaterialTheme.typography.labelLarge
                    )
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(240.dp)
                            .background(Color(0xFF0E1015), RoundedCornerShape(10.dp))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        items(state.logs.reversed()) { line ->
                            Text(
                                text = line,
                                fontFamily = JetBrainsMonoFamily,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (line.startsWith("FAULT") || line.startsWith("HALT")) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    Color(0xFFD6DCE8)
                                }
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
    }
}

private fun hex32(v: Int): String = "0x%08X".format(v)

private fun mapComposeKeyToVk(key: Key): Int? = when (key) {
    Key.DirectionUp, Key.W -> 0x26
    Key.DirectionDown, Key.S -> 0x28
    Key.DirectionLeft, Key.A -> 0x25
    Key.DirectionRight, Key.D -> 0x27
    Key.NumPad7 -> 0x67
    Key.NumPad8 -> 0x68
    Key.NumPad9 -> 0x69
    Key.NumPad4 -> 0x64
    Key.NumPad5 -> 0x65
    Key.NumPad6 -> 0x66
    Key.NumPad1 -> 0x61
    Key.NumPad2 -> 0x62
    Key.NumPad3 -> 0x63
    Key.F -> 0x46
    Key.C -> 0x43
    Key.G -> 0x47
    Key.R -> 0x52
    Key.Spacebar -> 0x20
    Key.Escape -> 0x1B
    else -> null
}
