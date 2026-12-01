package com.example.emu

import com.example.pe.PeAnalysisResult
import com.example.pe.PeParser
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.ArrayDeque

data class Win32Message(
    val hwnd: Int,
    val msg: Int,
    val wParam: Int,
    val lParam: Int
)

class Win32Runtime(
    val width: Int = 800,
    val height: Int = 600,
    private val onLog: (String) -> Unit,
    private val onTitleChanged: (String) -> Unit,
    private val onMessageBox: (title: String, text: String) -> Unit
) {
    val mem = Win32Memory()
    val framebuffer = IntArray(width * height) { 0xFF111318.toInt() }
    @Volatile var framebufferDirty: Boolean = true
    @Volatile var exitRequested: Boolean = false
    @Volatile var exitCode: Int = 0

    lateinit var cpu: X86Cpu
        private set

    private data class ThunkEntry(val dll: String, val fn: String)
    private val thunks = mutableListOf<ThunkEntry>()
    private val messageQueue = ArrayDeque<Win32Message>()

    // Win32 GDI / Window state
    private var wndProcMap = HashMap<Int, Int>() // hwnd -> wndProc
    private val registeredClasses = HashMap<String, Int>() // className -> wndProc
    private var mainHwnd = 0
    private var needsPaint = false
    private var timerEnabled = false
    private var timerIntervalMs = 140L
    private var lastTimerTickMs = System.currentTimeMillis()
    private var lastError = 0
    private var startTickMs = System.currentTimeMillis()

    // GDI objects
    private var nextHandle = 0x1000
    private val brushes = HashMap<Int, Int>() // handle -> ARGB
    private val pens = HashMap<Int, Int>() // handle -> ARGB
    private val dcTextColor = HashMap<Int, Int>()
    private val dcBkColor = HashMap<Int, Int>()
    private val dcBkMode = HashMap<Int, Int>() // 1=TRANSPARENT, 2=OPAQUE
    private val dcBrush = HashMap<Int, Int>()
    private val dcPen = HashMap<Int, Int>()
    private val dcCursorX = HashMap<Int, Int>()
    private val dcCursorY = HashMap<Int, Int>()

    // Key state for GetKeyState / GetAsyncKeyState
    private val pressedKeys = HashSet<Int>()

    // Guest string buffer for GetCommandLineA, etc.
    private var cmdLineAddr = 0
    private var lastLoggedUnsupported = HashSet<String>()

    fun loadPe(bytes: ByteArray, analysis: PeAnalysisResult, mountedExeName: String) {
        mem.reset()
        thunks.clear()
        messageQueue.clear()
        wndProcMap.clear()
        registeredClasses.clear()
        brushes.clear()
        pens.clear()
        dcTextColor.clear()
        dcBkColor.clear()
        dcBkMode.clear()
        dcBrush.clear()
        dcPen.clear()
        pressedKeys.clear()
        lastLoggedUnsupported.clear()
        framebuffer.fill(0xFF111318.toInt())
        framebufferDirty = true
        exitRequested = false
        needsPaint = false
        timerEnabled = false
        mainHwnd = 0
        startTickMs = System.currentTimeMillis()

        val imageBase = analysis.imageBase.toInt()
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)

        // Map PE headers at ImageBase
        val hdrCopyLen = minOf(bytes.size, 4096)
        mem.writeBytes(imageBase, bytes, hdrCopyLen)

        // Map each section at ImageBase + VirtualAddress
        for (sec in analysis.sections) {
            val destVa = imageBase + sec.virtualAddress.toInt()
            val rawOff = sec.rawOffset.toInt()
            val rawSz = sec.rawSize.toInt()
            if (rawOff >= 0 && rawOff < bytes.size && rawSz > 0) {
                val copyLen = minOf(rawSz, bytes.size - rawOff)
                for (i in 0 until copyLen) {
                    mem.writeU8(destVa + i, bytes[rawOff + i].toInt() and 0xFF)
                }
            }
        }

        // Populate IAT thunks
        for (dll in analysis.imports) {
            for (fn in dll.functions) {
                val thunkId = thunks.size
                thunks.add(ThunkEntry(dll.dllName.uppercase(), fn.name))
                val thunkAddr = X86Cpu.THUNK_BASE + (thunkId shl 2)
                mem.writeI32(imageBase + fn.iatRva.toInt(), thunkAddr)
            }
        }

        // Allocate command line string in guest memory
        cmdLineAddr = mem.allocHeap(256, zeroInit = true)
        mem.writeAsciiZ(cmdLineAddr, "\"C:\\Program Files\\Spiderweb\\$mountedExeName\"")

        // Setup TEB/PEB minimal stub at 0x7FFDF000
        mem.writeI32(0x7FFDF018, 0x7FFDF000)
        mem.writeI32(0x7FFDF030, 0x7FFDE000)

        cpu = X86Cpu(mem) { thunkId -> handleThunk(thunkId) }
        val entryVa = imageBase + analysis.entryPointRva.toInt()
        cpu.reset(entryPoint = entryVa, stackTop = 0x001FFF00)

        onLog("PE32 loaded at 0x${imageBase.toUInt().toString(16).uppercase()}, EIP=0x${entryVa.toUInt().toString(16).uppercase()} (${thunks.size} IAT thunks)")
    }

    fun postMessage(msg: Int, wParam: Int, lParam: Int) {
        if (mainHwnd != 0) {
            messageQueue.addLast(Win32Message(mainHwnd, msg, wParam, lParam))
            if (msg == 0x0100) pressedKeys.add(wParam)
            if (msg == 0x0101) pressedKeys.remove(wParam)
        }
    }

    fun tickTimersAndWake() {
        if (!::cpu.isInitialized || exitRequested) return
        val now = System.currentTimeMillis()
        if (timerEnabled && mainHwnd != 0 && (now - lastTimerTickMs) >= timerIntervalMs) {
            lastTimerTickMs = now
            if (messageQueue.size < 16) {
                messageQueue.addLast(Win32Message(mainHwnd, 0x0113, 1, 0)) // WM_TIMER
            }
        }
        if (needsPaint && mainHwnd != 0 && messageQueue.none { it.msg == 0x000F }) {
            messageQueue.addLast(Win32Message(mainHwnd, 0x000F, 0, 0)) // WM_PAINT
        }
    }

    fun hasPendingMessages(): Boolean = messageQueue.isNotEmpty() || needsPaint

    private fun handleThunk(thunkId: Int): Boolean {
        val entry = thunks.getOrNull(thunkId) ?: return false
        val dll = entry.dll
        val fn = entry.fn

        // Helper for stdcall return: read retAddr at [ESP], pop args, set EAX, jump retAddr
        fun stdReturn(argCount: Int, retVal: Int) {
            val retAddr = mem.readI32(cpu.regs[X86Cpu.ESP])
            cpu.regs[X86Cpu.ESP] += 4 + argCount * 4
            cpu.regs[X86Cpu.EAX] = retVal
            cpu.eip = retAddr
        }

        // Helper for cdecl return: caller cleans stack!
        fun cdeclReturn(retVal: Int) {
            val retAddr = mem.readI32(cpu.regs[X86Cpu.ESP])
            cpu.regs[X86Cpu.ESP] += 4
            cpu.regs[X86Cpu.EAX] = retVal
            cpu.eip = retAddr
        }

        fun arg(index: Int): Int = mem.readI32(cpu.regs[X86Cpu.ESP] + 4 + index * 4)

        when (dll) {
            "KERNEL32.DLL" -> when (fn) {
                "GetModuleHandleA", "GetModuleHandleW" -> {
                    stdReturn(1, 0x00400000)
                }
                "GetCommandLineA", "GetCommandLineW" -> {
                    stdReturn(0, cmdLineAddr)
                }
                "GetStartupInfoA" -> {
                    val ptr = arg(0)
                    for (i in 0 until 68 step 4) mem.writeI32(ptr + i, 0)
                    mem.writeI32(ptr, 68)
                    stdReturn(1, 0)
                }
                "GetVersionExA" -> {
                    val ptr = arg(0)
                    mem.writeI32(ptr + 4, 5) // Windows XP (5.1) compatibility for Spiderweb games
                    mem.writeI32(ptr + 8, 1)
                    mem.writeI32(ptr + 12, 2600)
                    mem.writeI32(ptr + 16, 2)
                    stdReturn(1, 1)
                }
                "GetVersion" -> stdReturn(0, 0x0A280105)
                "GetTickCount" -> stdReturn(0, (System.currentTimeMillis() - startTickMs).toInt())
                "QueryPerformanceCounter" -> {
                    val ptr = arg(0)
                    val t = System.nanoTime()
                    mem.writeI32(ptr, t.toInt())
                    mem.writeI32(ptr + 4, (t ushr 32).toInt())
                    stdReturn(1, 1)
                }
                "QueryPerformanceFrequency" -> {
                    val ptr = arg(0)
                    mem.writeI32(ptr, 1_000_000_000)
                    mem.writeI32(ptr + 4, 0)
                    stdReturn(1, 1)
                }
                "Sleep" -> stdReturn(1, 0)
                "ExitProcess" -> {
                    exitCode = arg(0)
                    exitRequested = true
                    cpu.halted = true
                    onLog("KERNEL32!ExitProcess($exitCode)")
                    stdReturn(1, 0)
                }
                "GetProcessHeap" -> stdReturn(0, 0x00010000)
                "HeapAlloc" -> {
                    val flags = arg(1)
                    val sz = arg(2)
                    val ptr = mem.allocHeap(sz, zeroInit = (flags and 0x08) != 0)
                    stdReturn(3, ptr)
                }
                "HeapReAlloc" -> {
                    val flags = arg(1)
                    val oldPtr = arg(2)
                    val sz = arg(3)
                    val ptr = mem.reallocHeap(oldPtr, sz, zeroInit = (flags and 0x08) != 0)
                    stdReturn(4, ptr)
                }
                "HeapFree" -> stdReturn(3, 1)
                "HeapSize" -> stdReturn(3, mem.getHeapSize(arg(2)))
                "VirtualAlloc" -> {
                    val sz = arg(1)
                    stdReturn(4, mem.virtualAlloc(sz))
                }
                "VirtualFree" -> stdReturn(3, 1)
                "GlobalAlloc" -> {
                    val flags = arg(0)
                    val sz = arg(1)
                    stdReturn(2, mem.allocHeap(sz, zeroInit = (flags and 0x40) != 0))
                }
                "GlobalLock" -> stdReturn(1, arg(0))
                "GlobalUnlock", "GlobalFree" -> stdReturn(1, 0)
                "GetLastError" -> stdReturn(0, lastError)
                "SetLastError" -> { lastError = arg(0); stdReturn(1, 0) }
                "GetStdHandle" -> stdReturn(1, 0x10)
                "lstrlenA" -> stdReturn(1, mem.readAsciiZ(arg(0)).length)
                "lstrcpyA" -> {
                    val dst = arg(0); val s = mem.readAsciiZ(arg(1))
                    mem.writeAsciiZ(dst, s)
                    stdReturn(2, dst)
                }
                "lstrcatA" -> {
                    val dst = arg(0)
                    val s = mem.readAsciiZ(dst) + mem.readAsciiZ(arg(1))
                    mem.writeAsciiZ(dst, s)
                    stdReturn(2, dst)
                }
                "GetCurrentThreadId", "GetCurrentProcessId" -> stdReturn(0, 1001)
                "InitializeCriticalSection", "EnterCriticalSection",
                "LeaveCriticalSection", "DeleteCriticalSection" -> stdReturn(1, 0)
                "TlsAlloc" -> stdReturn(0, 1)
                "TlsGetValue" -> stdReturn(1, 0)
                "TlsSetValue" -> stdReturn(2, 1)
                "TlsFree" -> stdReturn(1, 1)
                "GetACP" -> stdReturn(0, 1252)
                "IsDebuggerPresent" -> stdReturn(0, 0)
                "SetUnhandledExceptionFilter" -> stdReturn(1, 0)
                "GetSystemTimeAsFileTime" -> {
                    val ptr = arg(0)
                    mem.writeI32(ptr, 0); mem.writeI32(ptr + 4, 0)
                    stdReturn(1, 0)
                }
                else -> return reportUnsupported(dll, fn)
            }

            "USER32.DLL" -> when (fn) {
                "RegisterClassA" -> {
                    val wcPtr = arg(0)
                    val wndProc = mem.readI32(wcPtr + 4)
                    val className = mem.readAsciiZ(mem.readI32(wcPtr + 36))
                    registeredClasses[className] = wndProc
                    onLog("USER32!RegisterClassA('$className', WndProc=0x${wndProc.toUInt().toString(16)})")
                    stdReturn(1, 0xC001)
                }
                "RegisterClassExA" -> {
                    val wcPtr = arg(0)
                    val wndProc = mem.readI32(wcPtr + 8)
                    val className = mem.readAsciiZ(mem.readI32(wcPtr + 40))
                    registeredClasses[className] = wndProc
                    onLog("USER32!RegisterClassExA('$className')")
                    stdReturn(1, 0xC002)
                }
                "CreateWindowExA" -> {
                    val clsName = mem.readAsciiZ(arg(1))
                    val title = mem.readAsciiZ(arg(2))
                    val hwnd = nextHandle++
                    val wndProc = registeredClasses[clsName] ?: 0
                    wndProcMap[hwnd] = wndProc
                    if (mainHwnd == 0) mainHwnd = hwnd
                    onTitleChanged(title)
                    onLog("USER32!CreateWindowExA('$title', ${width}x$height) -> HWND=0x${hwnd.toString(16)}")
                    // Send WM_CREATE synchronously if wndProc exists
                    if (wndProc != 0) invokeWndProc(wndProc, hwnd, 0x0001, 0, 0)
                    stdReturn(12, hwnd)
                }
                "ShowWindow" -> {
                    needsPaint = true
                    stdReturn(2, 1)
                }
                "UpdateWindow" -> {
                    val hwnd = arg(0)
                    val wndProc = wndProcMap[hwnd]
                    if (wndProc != null && wndProc != 0) {
                        needsPaint = false
                        invokeWndProc(wndProc, hwnd, 0x000F, 0, 0)
                    }
                    stdReturn(1, 1)
                }
                "DestroyWindow" -> {
                    val hwnd = arg(0)
                    wndProcMap[hwnd]?.let { if (it != 0) invokeWndProc(it, hwnd, 0x0002, 0, 0) }
                    stdReturn(1, 1)
                }
                "GetMessageA" -> {
                    tickTimersAndWake()
                    val msgPtr = arg(0)
                    if (messageQueue.isEmpty()) {
                        // Do NOT advance EIP past thunk; yield cleanly until next message!
                        return false
                    }
                    val m = messageQueue.removeFirst()
                    writeMsgStruct(msgPtr, m)
                    if (m.msg == 0x000F) needsPaint = false
                    val ret = if (m.msg == 0x0012) 0 else 1 // WM_QUIT -> 0
                    stdReturn(4, ret)
                }
                "PeekMessageA" -> {
                    tickTimersAndWake()
                    val msgPtr = arg(0)
                    val remove = (arg(4) and 1) != 0
                    if (messageQueue.isEmpty()) {
                        stdReturn(5, 0)
                    } else {
                        val m = if (remove) messageQueue.removeFirst() else messageQueue.first()
                        writeMsgStruct(msgPtr, m)
                        if (remove && m.msg == 0x000F) needsPaint = false
                        stdReturn(5, 1)
                    }
                }
                "TranslateMessage" -> stdReturn(1, 1)
                "DispatchMessageA" -> {
                    val msgPtr = arg(0)
                    val hwnd = mem.readI32(msgPtr)
                    val msg = mem.readI32(msgPtr + 4)
                    val wp = mem.readI32(msgPtr + 8)
                    val lp = mem.readI32(msgPtr + 12)
                    val wndProc = wndProcMap[hwnd] ?: 0
                    val res = if (wndProc != 0) invokeWndProc(wndProc, hwnd, msg, wp, lp) else 0
                    stdReturn(1, res)
                }
                "DefWindowProcA" -> stdReturn(4, 0)
                "PostQuitMessage" -> {
                    messageQueue.addLast(Win32Message(mainHwnd, 0x0012, arg(0), 0))
                    stdReturn(1, 0)
                }
                "BeginPaint" -> {
                    val hdc = createDc()
                    val psPtr = arg(1)
                    mem.writeI32(psPtr, hdc)
                    stdReturn(2, hdc)
                }
                "EndPaint" -> {
                    framebufferDirty = true
                    stdReturn(2, 1)
                }
                "GetDC" -> stdReturn(1, createDc())
                "ReleaseDC" -> { framebufferDirty = true; stdReturn(2, 1) }
                "InvalidateRect" -> { needsPaint = true; stdReturn(3, 1) }
                "FillRect" -> {
                    val rectPtr = arg(1)
                    val hBrush = arg(2)
                    val l = mem.readI32(rectPtr)
                    val t = mem.readI32(rectPtr + 4)
                    val r = mem.readI32(rectPtr + 8)
                    val b = mem.readI32(rectPtr + 12)
                    val argb = brushes[hBrush] ?: 0xFF000000.toInt()
                    fillRectArgb(l, t, r, b, argb)
                    stdReturn(3, 1)
                }
                "SetTimer" -> {
                    timerIntervalMs = maxOf(50L, arg(2).toLong())
                    timerEnabled = true
                    lastTimerTickMs = System.currentTimeMillis()
                    stdReturn(4, arg(1))
                }
                "KillTimer" -> { timerEnabled = false; stdReturn(2, 1) }
                "LoadCursorA", "LoadIconA" -> stdReturn(2, 0x2001)
                "SetCursor", "ShowCursor" -> stdReturn(1, 1)
                "GetClientRect", "GetWindowRect" -> {
                    val rectPtr = arg(1)
                    mem.writeI32(rectPtr, 0)
                    mem.writeI32(rectPtr + 4, 0)
                    mem.writeI32(rectPtr + 8, width)
                    mem.writeI32(rectPtr + 12, height)
                    stdReturn(2, 1)
                }
                "AdjustWindowRect" -> stdReturn(3, 1)
                "SetWindowTextA" -> {
                    onTitleChanged(mem.readAsciiZ(arg(1)))
                    stdReturn(2, 1)
                }
                "MessageBoxA" -> {
                    val text = mem.readAsciiZ(arg(1))
                    val caption = mem.readAsciiZ(arg(2))
                    onLog("USER32!MessageBoxA('$caption': '$text')")
                    onMessageBox(caption, text)
                    stdReturn(4, 1) // IDOK
                }
                "GetKeyState", "GetAsyncKeyState" -> {
                    val vk = arg(0)
                    val down = if (vk in pressedKeys) 0x8000 else 0
                    stdReturn(1, down)
                }
                "GetSystemMetrics" -> {
                    val idx = arg(0)
                    val v = when (idx) { 0 -> width; 1 -> height; else -> 0 }
                    stdReturn(1, v)
                }
                "wsprintfA" -> {
                    // cdecl varargs!
                    val outPtr = arg(0)
                    val fmt = mem.readAsciiZ(arg(1))
                    val formatted = formatCPrintf(fmt, argStartIdx = 2)
                    mem.writeAsciiZ(outPtr, formatted)
                    cdeclReturn(formatted.length)
                }
                "DrawTextA" -> {
                    val hdc = arg(0)
                    val text = mem.readAsciiZ(arg(1))
                    val count = arg(2)
                    val rectPtr = arg(3)
                    val x = mem.readI32(rectPtr)
                    val y = mem.readI32(rectPtr + 4)
                    val s = if (count in 0 until text.length) text.substring(0, count) else text
                    drawGdiText(hdc, x, y, s)
                    stdReturn(5, 16)
                }
                else -> return reportUnsupported(dll, fn)
            }

            "GDI32.DLL" -> when (fn) {
                "GetStockObject" -> {
                    val id = arg(0)
                    val handle = nextHandle++
                    val argb = when (id) {
                        0 -> 0xFFFFFFFF.toInt() // WHITE_BRUSH
                        1 -> 0xFFC0C0C0.toInt() // LTGRAY_BRUSH
                        2 -> 0xFF808080.toInt() // GRAY_BRUSH
                        3 -> 0xFF404040.toInt() // DKGRAY_BRUSH
                        else -> 0xFF000000.toInt()
                    }
                    brushes[handle] = argb
                    stdReturn(1, handle)
                }
                "CreateSolidBrush" -> {
                    val handle = nextHandle++
                    brushes[handle] = colorRefToArgb(arg(0))
                    stdReturn(1, handle)
                }
                "CreatePen" -> {
                    val handle = nextHandle++
                    pens[handle] = colorRefToArgb(arg(2))
                    stdReturn(3, handle)
                }
                "SelectObject" -> {
                    val hdc = arg(0)
                    val obj = arg(1)
                    var prev = 0
                    if (obj in brushes) {
                        prev = dcBrush[hdc] ?: 0
                        dcBrush[hdc] = obj
                    } else if (obj in pens) {
                        prev = dcPen[hdc] ?: 0
                        dcPen[hdc] = obj
                    }
                    stdReturn(2, prev)
                }
                "DeleteObject" -> {
                    val obj = arg(0)
                    brushes.remove(obj)
                    pens.remove(obj)
                    stdReturn(1, 1)
                }
                "SetTextColor" -> {
                    val hdc = arg(0)
                    val prev = dcTextColor[hdc] ?: 0xFFFFFFFF.toInt()
                    dcTextColor[hdc] = colorRefToArgb(arg(1))
                    stdReturn(2, prev)
                }
                "SetBkColor" -> {
                    val hdc = arg(0)
                    val prev = dcBkColor[hdc] ?: 0xFF000000.toInt()
                    dcBkColor[hdc] = colorRefToArgb(arg(1))
                    stdReturn(2, prev)
                }
                "SetBkMode" -> {
                    val hdc = arg(0)
                    val prev = dcBkMode[hdc] ?: 2
                    dcBkMode[hdc] = arg(1)
                    stdReturn(2, prev)
                }
                "TextOutA" -> {
                    val hdc = arg(0)
                    val x = arg(1)
                    val y = arg(2)
                    val raw = mem.readAsciiZ(arg(3))
                    val len = arg(4)
                    val txt = if (len in 0 until raw.length) raw.substring(0, len) else raw
                    drawGdiText(hdc, x, y, txt)
                    stdReturn(5, 1)
                }
                "Rectangle" -> {
                    val hdc = arg(0)
                    val l = arg(1); val t = arg(2); val r = arg(3); val b = arg(4)
                    val fillArgb = brushes[dcBrush[hdc]] ?: 0xFF202020.toInt()
                    val strokeArgb = pens[dcPen[hdc]] ?: 0xFF808080.toInt()
                    fillRectArgb(l, t, r, b, fillArgb)
                    strokeRectArgb(l, t, r, b, strokeArgb)
                    stdReturn(5, 1)
                }
                "SetPixel" -> {
                    val x = arg(1); val y = arg(2)
                    val c = colorRefToArgb(arg(3))
                    if (x in 0 until width && y in 0 until height) framebuffer[y * width + x] = c
                    stdReturn(4, arg(3))
                }
                "GetPixel" -> {
                    val x = arg(1); val y = arg(2)
                    val px = if (x in 0 until width && y in 0 until height) framebuffer[y * width + x] else 0
                    stdReturn(3, px and 0xFFFFFF)
                }
                "MoveToEx" -> {
                    val hdc = arg(0)
                    dcCursorX[hdc] = arg(1)
                    dcCursorY[hdc] = arg(2)
                    stdReturn(4, 1)
                }
                "LineTo" -> {
                    val hdc = arg(0)
                    val x0 = dcCursorX[hdc] ?: 0
                    val y0 = dcCursorY[hdc] ?: 0
                    val x1 = arg(1); val y1 = arg(2)
                    val c = pens[dcPen[hdc]] ?: 0xFFFFFFFF.toInt()
                    drawLineArgb(x0, y0, x1, y1, c)
                    dcCursorX[hdc] = x1; dcCursorY[hdc] = y1
                    stdReturn(3, 1)
                }
                "GetDeviceCaps" -> stdReturn(2, 32)
                "CreateCompatibleDC" -> stdReturn(1, createDc())
                "DeleteDC" -> stdReturn(1, 1)
                else -> return reportUnsupported(dll, fn)
            }

            "WINMM.DLL" -> when (fn) {
                "timeGetTime" -> stdReturn(0, (System.currentTimeMillis() - startTickMs).toInt())
                "timeBeginPeriod", "timeEndPeriod" -> stdReturn(1, 0)
                "PlaySoundA" -> stdReturn(3, 1)
                else -> return reportUnsupported(dll, fn)
            }

            "MSVCRT.DLL" -> when (fn) {
                "malloc" -> cdeclReturn(mem.allocHeap(arg(0)))
                "calloc" -> cdeclReturn(mem.allocHeap(arg(0) * arg(1), zeroInit = true))
                "realloc" -> cdeclReturn(mem.reallocHeap(arg(0), arg(1)))
                "free" -> cdeclReturn(0)
                "strlen" -> cdeclReturn(mem.readAsciiZ(arg(0)).length)
                "strcpy" -> { val d = arg(0); mem.writeAsciiZ(d, mem.readAsciiZ(arg(1))); cdeclReturn(d) }
                "strcmp" -> cdeclReturn(mem.readAsciiZ(arg(0)).compareTo(mem.readAsciiZ(arg(1))))
                "memset" -> {
                    val dst = arg(0); val v = arg(1) and 0xFF; val len = arg(2)
                    for (i in 0 until len) mem.writeU8(dst + i, v)
                    cdeclReturn(dst)
                }
                "memcpy", "memmove" -> {
                    val dst = arg(0); val src = arg(1); val len = arg(2)
                    val tmp = mem.readBytes(src, len)
                    mem.writeBytes(dst, tmp)
                    cdeclReturn(dst)
                }
                "sprintf" -> {
                    val outPtr = arg(0)
                    val fmt = mem.readAsciiZ(arg(1))
                    val formatted = formatCPrintf(fmt, 2)
                    mem.writeAsciiZ(outPtr, formatted)
                    cdeclReturn(formatted.length)
                }
                "exit" -> {
                    exitCode = arg(0); exitRequested = true; cpu.halted = true
                    cdeclReturn(0)
                }
                else -> return reportUnsupported(dll, fn)
            }

            else -> return reportUnsupported(dll, fn)
        }
        return true
    }

    private fun invokeWndProc(wndProc: Int, hwnd: Int, msg: Int, wp: Int, lp: Int): Int {
        val savedEip = cpu.eip
        cpu.push32(lp)
        cpu.push32(wp)
        cpu.push32(msg)
        cpu.push32(hwnd)
        cpu.push32(X86Cpu.CALLBACK_SENTINEL)
        cpu.eip = wndProc
        val result = cpu.runUntilSentinel()
        cpu.eip = savedEip
        return result
    }

    private fun reportUnsupported(dll: String, fn: String): Boolean {
        val key = "$dll!$fn"
        if (lastLoggedUnsupported.add(key)) {
            onLog("HALT: Unimplemented Win32 API $key at EIP=0x${cpu.eip.toUInt().toString(16).uppercase()}")
        }
        throw CpuFaultException(
            faultAddress = cpu.eip,
            opcodeBytes = "IAT_THUNK",
            message = "Required Win32 API '$key' is not implemented in the built-in VM."
        )
    }

    private fun writeMsgStruct(msgPtr: Int, m: Win32Message) {
        mem.writeI32(msgPtr + 0, m.hwnd)
        mem.writeI32(msgPtr + 4, m.msg)
        mem.writeI32(msgPtr + 8, m.wParam)
        mem.writeI32(msgPtr + 12, m.lParam)
        mem.writeI32(msgPtr + 16, (System.currentTimeMillis() - startTickMs).toInt())
        mem.writeI32(msgPtr + 20, 0)
        mem.writeI32(msgPtr + 24, 0)
    }

    private fun createDc(): Int {
        val hdc = nextHandle++
        dcTextColor[hdc] = 0xFFFFFFFF.toInt()
        dcBkColor[hdc] = 0xFF000000.toInt()
        dcBkMode[hdc] = 2
        return hdc
    }

    private fun colorRefToArgb(colorRef: Int): Int {
        val r = colorRef and 0xFF
        val g = (colorRef ushr 8) and 0xFF
        val b = (colorRef ushr 16) and 0xFF
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun fillRectArgb(l: Int, t: Int, r: Int, b: Int, argb: Int) {
        val x0 = l.coerceIn(0, width)
        val x1 = r.coerceIn(0, width)
        val y0 = t.coerceIn(0, height)
        val y1 = b.coerceIn(0, height)
        for (y in y0 until y1) {
            val row = y * width
            for (x in x0 until x1) framebuffer[row + x] = argb
        }
    }

    private fun strokeRectArgb(l: Int, t: Int, r: Int, b: Int, argb: Int) {
        for (x in l.coerceIn(0, width) until r.coerceIn(0, width)) {
            if (t in 0 until height) framebuffer[t * width + x] = argb
            if ((b - 1) in 0 until height) framebuffer[(b - 1) * width + x] = argb
        }
        for (y in t.coerceIn(0, height) until b.coerceIn(0, height)) {
            if (l in 0 until width) framebuffer[y * width + l] = argb
            if ((r - 1) in 0 until width) framebuffer[y * width + (r - 1)] = argb
        }
    }

    private fun drawLineArgb(x0: Int, y0: Int, x1: Int, y1: Int, argb: Int) {
        var cx = x0; var cy = y0
        val dx = kotlin.math.abs(x1 - x0)
        val dy = -kotlin.math.abs(y1 - y0)
        val sx = if (x0 < x1) 1 else -1
        val sy = if (y0 < y1) 1 else -1
        var err = dx + dy
        while (true) {
            if (cx in 0 until width && cy in 0 until height) framebuffer[cy * width + cx] = argb
            if (cx == x1 && cy == y1) break
            val e2 = 2 * err
            if (e2 >= dy) { err += dy; cx += sx }
            if (e2 <= dx) { err += dx; cy += sy }
        }
    }

    private fun drawGdiText(hdc: Int, x: Int, y: Int, text: String) {
        val fg = dcTextColor[hdc] ?: 0xFFFFFFFF.toInt()
        val bg = if ((dcBkMode[hdc] ?: 2) == 1) null else (dcBkColor[hdc] ?: 0xFF000000.toInt())
        Win32BitmapFont.drawString(framebuffer, width, height, x, y, text, fg, bg, scale = 2)
    }

    private fun formatCPrintf(fmt: String, argStartIdx: Int): String {
        val sb = StringBuilder()
        var i = 0
        var argIdx = argStartIdx
        fun nextArg(): Int = mem.readI32(cpu.regs[X86Cpu.ESP] + 4 + (argIdx++) * 4)
        while (i < fmt.length) {
            if (fmt[i] == '%' && i + 1 < fmt.length) {
                when (fmt[i + 1]) {
                    'd', 'i' -> { sb.append(nextArg()); i += 2 }
                    'u' -> { sb.append(nextArg().toUInt()); i += 2 }
                    'x', 'X' -> { sb.append(nextArg().toUInt().toString(16)); i += 2 }
                    's' -> { sb.append(mem.readAsciiZ(nextArg())); i += 2 }
                    '%' -> { sb.append('%'); i += 2 }
                    else -> { sb.append(fmt[i]); i++ }
                }
            } else {
                sb.append(fmt[i])
                i++
            }
        }
        return sb.toString()
    }
}
