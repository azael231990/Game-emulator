package com.example.emu

import android.graphics.Bitmap
import com.example.pe.PeAnalysisResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class VmRunState {
    IDLE,
    RUNNING,
    PAUSED,
    EXITED,
    FAULTED
}

data class EmulatorUiState(
    val gameId: Long = 0L,
    val gameTitle: String = "",
    val windowTitle: String = "ArachneWin VM",
    val runState: VmRunState = VmRunState.IDLE,
    val framebufferWidth: Int = 800,
    val framebufferHeight: Int = 600,
    val frameVersion: Long = 0L,
    val registers: CpuRegistersSnapshot? = null,
    val instructionsPerSec: Long = 0L,
    val logs: List<String> = emptyList(),
    val faultMessage: String? = null,
    val activeDialogTitle: String? = null,
    val activeDialogMessage: String? = null
)

class EmulatorSession(
    private val scope: CoroutineScope
) {
    private val _state = MutableStateFlow(EmulatorUiState())
    val state: StateFlow<EmulatorUiState> = _state.asStateFlow()

    private var runtime: Win32Runtime? = null
    private var vmBitmap: Bitmap? = null
    private var vmJob: Job? = null

    private var currentBytes: ByteArray? = null
    private var currentAnalysis: PeAnalysisResult? = null
    private var currentExeName: String = ""

    fun getBitmap(): Bitmap? = vmBitmap

    fun start(
        gameId: Long,
        gameTitle: String,
        exeBytes: ByteArray,
        analysis: PeAnalysisResult,
        resWidth: Int,
        resHeight: Int
    ) {
        stop()
        currentBytes = exeBytes
        currentAnalysis = analysis
        currentExeName = analysis.fileName

        if (!analysis.canExecuteInBuiltinVm) {
            val reason = analysis.parseError
                ?: "Binary format ${analysis.format.label} (${analysis.machineLabel}) requires a 64-bit or 16-bit Wine/Box64 runtime not supported in the built-in 32-bit x86 VM."
            _state.value = EmulatorUiState(
                gameId = gameId,
                gameTitle = gameTitle,
                windowTitle = gameTitle,
                runState = VmRunState.FAULTED,
                framebufferWidth = resWidth,
                framebufferHeight = resHeight,
                logs = listOf("Loader rejected ${analysis.fileName}: $reason"),
                faultMessage = reason
            )
            return
        }

        val bmp = Bitmap.createBitmap(resWidth, resHeight, Bitmap.Config.ARGB_8888)
        vmBitmap = bmp

        val rt = Win32Runtime(
            width = resWidth,
            height = resHeight,
            onLog = { line -> appendLog(line) },
            onTitleChanged = { title ->
                _state.update { it.copy(windowTitle = title) }
            },
            onMessageBox = { caption, text ->
                _state.update { it.copy(activeDialogTitle = caption, activeDialogMessage = text) }
            }
        )
        runtime = rt

        _state.value = EmulatorUiState(
            gameId = gameId,
            gameTitle = gameTitle,
            windowTitle = gameTitle,
            runState = VmRunState.RUNNING,
            framebufferWidth = resWidth,
            framebufferHeight = resHeight,
            logs = listOf("Initializing x86-32 Win32 container (${resWidth}x${resHeight})...")
        )

        rt.loadPe(exeBytes, analysis, analysis.fileName)
        launchVmLoop(rt, bmp)
    }

    private fun launchVmLoop(rt: Win32Runtime, bmp: Bitmap) {
        vmJob?.cancel()
        vmJob = scope.launch(Dispatchers.Default) {
            var ipsWindowStart = System.currentTimeMillis()
            var ipsAccum = 0L

            while (isActive && !rt.exitRequested) {
                val curState = _state.value.runState
                if (curState == VmRunState.PAUSED) {
                    delay(40L)
                    continue
                }
                if (curState != VmRunState.RUNNING) break

                try {
                    rt.tickTimersAndWake()
                    val steps = rt.cpu.runBatch(50_000)
                    ipsAccum += steps

                    if (rt.framebufferDirty) {
                        rt.framebufferDirty = false
                        bmp.setPixels(rt.framebuffer, 0, rt.width, 0, 0, rt.width, rt.height)
                        _state.update { it.copy(frameVersion = it.frameVersion + 1L) }
                    }

                    val now = System.currentTimeMillis()
                    if (now - ipsWindowStart >= 500L) {
                        val ips = (ipsAccum * 1000L) / maxOf(1L, now - ipsWindowStart)
                        ipsAccum = 0L
                        ipsWindowStart = now
                        _state.update {
                            it.copy(
                                registers = rt.cpu.snapshot(),
                                instructionsPerSec = ips
                            )
                        }
                    }

                    if (rt.exitRequested) {
                        _state.update {
                            it.copy(
                                runState = VmRunState.EXITED,
                                registers = rt.cpu.snapshot()
                            )
                        }
                        break
                    }

                    // Yield smoothly when waiting for Win32 message or between frames
                    delay(if (rt.cpu.waitingForMessage && !rt.hasPendingMessages()) 16L else 4L)
                } catch (fault: CpuFaultException) {
                    appendLog("FAULT: ${fault.message}")
                    _state.update {
                        it.copy(
                            runState = VmRunState.FAULTED,
                            registers = rt.cpu.snapshot(),
                            faultMessage = fault.message
                        )
                    }
                    break
                } catch (e: Exception) {
                    val msg = e.message ?: "Unexpected VM exception"
                    appendLog("VM ERROR: $msg")
                    _state.update {
                        it.copy(
                            runState = VmRunState.FAULTED,
                            registers = rt.cpu.snapshot(),
                            faultMessage = msg
                        )
                    }
                    break
                }
            }
        }
    }

    fun togglePause() {
        val cur = _state.value.runState
        if (cur == VmRunState.RUNNING) {
            _state.update { it.copy(runState = VmRunState.PAUSED, registers = runtime?.cpu?.snapshot()) }
            appendLog("VM paused by user.")
        } else if (cur == VmRunState.PAUSED) {
            _state.update { it.copy(runState = VmRunState.RUNNING) }
            appendLog("VM resumed.")
        }
    }

    fun stepSingleInstruction() {
        val rt = runtime ?: return
        if (_state.value.runState != VmRunState.PAUSED) return
        try {
            rt.cpu.step()
            if (rt.framebufferDirty) {
                rt.framebufferDirty = false
                vmBitmap?.setPixels(rt.framebuffer, 0, rt.width, 0, 0, rt.width, rt.height)
            }
            _state.update {
                it.copy(
                    frameVersion = it.frameVersion + 1L,
                    registers = rt.cpu.snapshot()
                )
            }
        } catch (fault: CpuFaultException) {
            appendLog("FAULT: ${fault.message}")
            _state.update {
                it.copy(runState = VmRunState.FAULTED, faultMessage = fault.message)
            }
        }
    }

    fun resetVm() {
        val bytes = currentBytes ?: return
        val analysis = currentAnalysis ?: return
        val st = _state.value
        start(st.gameId, st.gameTitle, bytes, analysis, st.framebufferWidth, st.framebufferHeight)
    }

    fun sendKey(vkCode: Int) {
        val rt = runtime ?: return
        rt.postMessage(0x0100, vkCode, 0) // WM_KEYDOWN
        rt.postMessage(0x0101, vkCode, 0) // WM_KEYUP
    }

    fun sendMouseClick(x: Int, y: Int, rightButton: Boolean = false) {
        val rt = runtime ?: return
        val lParam = ((y and 0xFFFF) shl 16) or (x and 0xFFFF)
        rt.postMessage(0x0200, 0, lParam) // WM_MOUSEMOVE
        if (rightButton) {
            rt.postMessage(0x0204, 2, lParam)
            rt.postMessage(0x0205, 0, lParam)
        } else {
            rt.postMessage(0x0201, 1, lParam)
            rt.postMessage(0x0202, 0, lParam)
        }
    }

    fun dismissDialog() {
        _state.update { it.copy(activeDialogTitle = null, activeDialogMessage = null) }
    }

    fun stop() {
        vmJob?.cancel()
        vmJob = null
        runtime = null
    }

    private fun appendLog(line: String) {
        _state.update { cur ->
            val updated = (cur.logs + line).takeLast(80)
            cur.copy(logs = updated)
        }
    }
}
