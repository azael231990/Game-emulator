package com.example.pe

import java.nio.ByteBuffer
import java.nio.ByteOrder

object PeParser {

    private val implementedKernel32 = setOf(
        "GetModuleHandleA", "GetModuleHandleW", "GetCommandLineA", "GetCommandLineW",
        "GetStartupInfoA", "GetVersionExA", "GetVersion", "GetTickCount",
        "QueryPerformanceCounter", "QueryPerformanceFrequency", "Sleep", "ExitProcess",
        "GetProcessHeap", "HeapAlloc", "HeapReAlloc", "HeapFree", "HeapSize",
        "VirtualAlloc", "VirtualFree", "GlobalAlloc", "GlobalLock", "GlobalUnlock", "GlobalFree",
        "GetLastError", "SetLastError", "GetStdHandle", "WriteFile", "ReadFile",
        "CreateFileA", "CloseHandle", "GetFileSize", "SetFilePointer",
        "lstrlenA", "lstrcpyA", "lstrcatA", "GetCurrentThreadId", "GetCurrentProcessId",
        "InitializeCriticalSection", "EnterCriticalSection", "LeaveCriticalSection", "DeleteCriticalSection",
        "TlsAlloc", "TlsGetValue", "TlsSetValue", "TlsFree", "GetACP", "GetCPInfo",
        "MultiByteToWideChar", "WideCharToMultiByte", "GetSystemTimeAsFileTime",
        "IsDebuggerPresent", "SetUnhandledExceptionFilter", "GetProcAddress", "LoadLibraryA"
    )

    private val implementedUser32 = setOf(
        "RegisterClassA", "RegisterClassExA", "CreateWindowExA", "ShowWindow", "UpdateWindow",
        "DestroyWindow", "PeekMessageA", "GetMessageA", "TranslateMessage", "DispatchMessageA",
        "DefWindowProcA", "PostQuitMessage", "BeginPaint", "EndPaint", "GetDC", "ReleaseDC",
        "InvalidateRect", "FillRect", "DrawTextA", "MessageBoxA", "LoadCursorA", "LoadIconA",
        "SetTimer", "KillTimer", "GetClientRect", "GetWindowRect", "AdjustWindowRect",
        "SetWindowTextA", "GetKeyState", "GetAsyncKeyState", "wsprintfA", "GetSystemMetrics",
        "SetCursor", "ShowCursor", "SetCursorPos", "GetCursorPos", "ClientToScreen", "ScreenToClient"
    )

    private val implementedGdi32 = setOf(
        "GetStockObject", "CreateSolidBrush", "CreatePen", "SelectObject", "DeleteObject",
        "SetTextColor", "SetBkColor", "SetBkMode", "TextOutA", "Rectangle", "Ellipse",
        "MoveToEx", "LineTo", "SetPixel", "GetPixel", "CreateCompatibleDC", "DeleteDC",
        "CreateCompatibleBitmap", "CreateDIBSection", "BitBlt", "StretchBlt",
        "StretchDIBits", "SetDIBitsToDevice", "GetDeviceCaps", "CreateFontA", "CreateFontIndirectA"
    )

    private val shimmedDlls = mapOf(
        "DDRAW.DLL" to setOf("DirectDrawCreate", "DirectDrawCreateEx"),
        "WINMM.DLL" to setOf("timeGetTime", "timeBeginPeriod", "timeEndPeriod", "PlaySoundA"),
        "MSVCRT.DLL" to setOf(
            "malloc", "free", "calloc", "realloc", "memcpy", "memset", "memcmp", "memmove",
            "strlen", "strcpy", "strncpy", "strcmp", "stricmp", "_stricmp", "strcat", "sprintf",
            "snprintf", "_snprintf", "printf", "fprintf", "_initterm", "__getmainargs", "exit",
            "atoi", "rand", "srand", "fopen", "fread", "fwrite", "fclose", "fseek", "ftell"
        ),
        "ADVAPI32.DLL" to setOf("RegOpenKeyExA", "RegQueryValueExA", "RegCloseKey", "RegCreateKeyExA")
    )

    fun parse(fileName: String, bytes: ByteArray): PeAnalysisResult {
        if (bytes.size < 64) {
            return errorResult(fileName, bytes.size.toLong(), "File is smaller than 64-byte DOS header.")
        }

        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val mz = buf.getShort(0).toInt() and 0xFFFF
        if (mz != 0x5A4D) {
            return errorResult(fileName, bytes.size.toLong(), "Missing MZ DOS signature (not a Windows executable).")
        }

        val lfanew = buf.getInt(0x3C)
        if (lfanew < 0 || lfanew + 4 > bytes.size) {
            return errorResult(fileName, bytes.size.toLong(), "Invalid e_lfanew offset: 0x${lfanew.toString(16)}.")
        }

        val sig16 = buf.getShort(lfanew).toInt() and 0xFFFF
        if (sig16 == 0x454E) {
            // 16-bit NE executable (Classic Exile I/II/III / Blades of Exile)
            return PeAnalysisResult(
                fileName = fileName,
                fileSizeBytes = bytes.size.toLong(),
                format = ExecutableFormat.NE_WIN16,
                machineCode = 0x014C,
                machineLabel = "80286 / Win16",
                subsystem = 2,
                subsystemLabel = "Windows 16-bit GUI (NE)",
                imageBase = 0x00010000L,
                entryPointRva = 0L,
                sizeOfImage = bytes.size.toLong(),
                timestampSeconds = 0L,
                sections = emptyList(),
                imports = emptyList(),
                detectedProfile = SpiderwebEngineProfile.EXILE_WIN16,
                totalImportedApis = 0,
                supportedImportedApis = 0
            )
        }

        val peSig = buf.getInt(lfanew)
        if (peSig != 0x00004550) {
            return errorResult(fileName, bytes.size.toLong(), "Invalid PE signature: 0x${peSig.toString(16)}.")
        }

        val coffOffset = lfanew + 4
        if (coffOffset + 20 > bytes.size) {
            return errorResult(fileName, bytes.size.toLong(), "Truncated COFF header.")
        }

        val machine = buf.getShort(coffOffset).toInt() and 0xFFFF
        val numberOfSections = buf.getShort(coffOffset + 2).toInt() and 0xFFFF
        val timestamp = buf.getInt(coffOffset + 4).toLong() and 0xFFFFFFFFL
        val sizeOfOptionalHeader = buf.getShort(coffOffset + 16).toInt() and 0xFFFF

        val optOffset = coffOffset + 20
        if (optOffset + sizeOfOptionalHeader > bytes.size || sizeOfOptionalHeader < 28) {
            return errorResult(fileName, bytes.size.toLong(), "Truncated Optional Header.")
        }

        val magic = buf.getShort(optOffset).toInt() and 0xFFFF
        val format = when (magic) {
            0x010B -> ExecutableFormat.PE32
            0x020B -> ExecutableFormat.PE32_PLUS
            else -> ExecutableFormat.UNKNOWN
        }

        val entryPointRva = buf.getInt(optOffset + 16).toLong() and 0xFFFFFFFFL
        val imageBase: Long
        val sizeOfImage: Long
        val subsystem: Int
        val importDirRva: Long
        val importDirSize: Long

        if (format == ExecutableFormat.PE32 && sizeOfOptionalHeader >= 96) {
            imageBase = buf.getInt(optOffset + 28).toLong() and 0xFFFFFFFFL
            sizeOfImage = buf.getInt(optOffset + 56).toLong() and 0xFFFFFFFFL
            subsystem = buf.getShort(optOffset + 68).toInt() and 0xFFFF
            val numDirs = buf.getInt(optOffset + 92)
            if (numDirs >= 2 && sizeOfOptionalHeader >= 112) {
                importDirRva = buf.getInt(optOffset + 104).toLong() and 0xFFFFFFFFL
                importDirSize = buf.getInt(optOffset + 108).toLong() and 0xFFFFFFFFL
            } else {
                importDirRva = 0L
                importDirSize = 0L
            }
        } else if (format == ExecutableFormat.PE32_PLUS && sizeOfOptionalHeader >= 112) {
            imageBase = buf.getLong(optOffset + 24)
            sizeOfImage = buf.getInt(optOffset + 56).toLong() and 0xFFFFFFFFL
            subsystem = buf.getShort(optOffset + 68).toInt() and 0xFFFF
            val numDirs = buf.getInt(optOffset + 108)
            if (numDirs >= 2 && sizeOfOptionalHeader >= 128) {
                importDirRva = buf.getInt(optOffset + 120).toLong() and 0xFFFFFFFFL
                importDirSize = buf.getInt(optOffset + 124).toLong() and 0xFFFFFFFFL
            } else {
                importDirRva = 0L
                importDirSize = 0L
            }
        } else {
            return errorResult(fileName, bytes.size.toLong(), "Unsupported Optional Header magic: 0x${magic.toString(16)}")
        }

        // Sections
        val secTableOffset = optOffset + sizeOfOptionalHeader
        val sections = mutableListOf<PeSectionInfo>()
        for (i in 0 until numberOfSections) {
            val sOff = secTableOffset + i * 40
            if (sOff + 40 > bytes.size) break
            val nameBytes = bytes.copyOfRange(sOff, sOff + 8)
            val secName = nameBytes.takeWhile { it != 0.toByte() }.toByteArray().toString(Charsets.US_ASCII)
            val vSize = buf.getInt(sOff + 8).toLong() and 0xFFFFFFFFL
            val vAddr = buf.getInt(sOff + 12).toLong() and 0xFFFFFFFFL
            val rawSize = buf.getInt(sOff + 16).toLong() and 0xFFFFFFFFL
            val rawPtr = buf.getInt(sOff + 20).toLong() and 0xFFFFFFFFL
            val chars = buf.getInt(sOff + 36).toLong() and 0xFFFFFFFFL
            sections.add(PeSectionInfo(secName, vAddr, vSize, rawPtr, rawSize, chars))
        }

        // Parse Import Directory
        val imports = parseImports(bytes, buf, sections, importDirRva, importDirSize, format == ExecutableFormat.PE32_PLUS)

        val totalApis = imports.sumOf { it.functions.size }
        val supportedApis = imports.sumOf { it.implementedCount }
        val profile = detectProfile(fileName, format, imports)

        return PeAnalysisResult(
            fileName = fileName,
            fileSizeBytes = bytes.size.toLong(),
            format = format,
            machineCode = machine,
            machineLabel = machineName(machine),
            subsystem = subsystem,
            subsystemLabel = subsystemName(subsystem),
            imageBase = imageBase,
            entryPointRva = entryPointRva,
            sizeOfImage = sizeOfImage,
            timestampSeconds = timestamp,
            sections = sections,
            imports = imports,
            detectedProfile = profile,
            totalImportedApis = totalApis,
            supportedImportedApis = supportedApis
        )
    }

    fun rvaToFileOffset(rva: Long, sections: List<PeSectionInfo>): Int? {
        if (rva == 0L) return null
        for (sec in sections) {
            val span = maxOf(sec.virtualSize, sec.rawSize)
            if (rva >= sec.virtualAddress && rva < sec.virtualAddress + span) {
                val offset = sec.rawOffset + (rva - sec.virtualAddress)
                if (offset >= 0 && offset < Int.MAX_VALUE) return offset.toInt()
            }
        }
        return rva.toInt().takeIf { it >= 0 }
    }

    private fun parseImports(
        bytes: ByteArray,
        buf: ByteBuffer,
        sections: List<PeSectionInfo>,
        importRva: Long,
        importSize: Long,
        is64Bit: Boolean
    ): List<PeImportDll> {
        if (importRva == 0L) return emptyList()
        val baseOff = rvaToFileOffset(importRva, sections) ?: return emptyList()
        val result = mutableListOf<PeImportDll>()

        var idx = 0
        while (idx < 128) {
            val descOff = baseOff + idx * 20
            if (descOff + 20 > bytes.size) break
            val origFirstThunk = buf.getInt(descOff).toLong() and 0xFFFFFFFFL
            val nameRva = buf.getInt(descOff + 12).toLong() and 0xFFFFFFFFL
            val firstThunk = buf.getInt(descOff + 16).toLong() and 0xFFFFFFFFL

            if (origFirstThunk == 0L && nameRva == 0L && firstThunk == 0L) break

            val nameOff = rvaToFileOffset(nameRva, sections)
            val dllName = if (nameOff != null) readAsciiZ(bytes, nameOff) else "UNKNOWN.dll"
            val lookupRva = if (origFirstThunk != 0L) origFirstThunk else firstThunk
            val lookupOff = rvaToFileOffset(lookupRva, sections)

            val funcs = mutableListOf<PeImportFunction>()
            if (lookupOff != null) {
                val entrySize = if (is64Bit) 8 else 4
                var fIdx = 0
                while (fIdx < 1024) {
                    val entryOff = lookupOff + fIdx * entrySize
                    if (entryOff + entrySize > bytes.size) break
                    val entryVal = if (is64Bit) buf.getLong(entryOff) else (buf.getInt(entryOff).toLong() and 0xFFFFFFFFL)
                    if (entryVal == 0L) break

                    val isOrdinal = if (is64Bit) (entryVal and Long.MIN_VALUE) != 0L else (entryVal and 0x80000000L) != 0L
                    val fnName = if (isOrdinal) {
                        "Ordinal#${entryVal and 0xFFFFL}"
                    } else {
                        val hintNameRva = entryVal and 0x7FFFFFFFL
                        val hintOff = rvaToFileOffset(hintNameRva, sections)
                        if (hintOff != null && hintOff + 2 < bytes.size) {
                            readAsciiZ(bytes, hintOff + 2)
                        } else {
                            "Func@0x${hintNameRva.toString(16)}"
                        }
                    }

                    val iatEntryRva = firstThunk + fIdx * entrySize
                    val status = classifyApi(dllName, fnName)
                    funcs.add(PeImportFunction(fnName, iatEntryRva, status))
                    fIdx++
                }
            }
            result.add(PeImportDll(dllName, funcs))
            idx++
        }
        return result
    }

    fun classifyApi(dllName: String, fnName: String): ApiSupportStatus {
        return when (dllName.uppercase()) {
            "KERNEL32.DLL" -> if (fnName in implementedKernel32) ApiSupportStatus.IMPLEMENTED else ApiSupportStatus.UNSUPPORTED
            "USER32.DLL" -> if (fnName in implementedUser32) ApiSupportStatus.IMPLEMENTED else ApiSupportStatus.UNSUPPORTED
            "GDI32.DLL" -> if (fnName in implementedGdi32) ApiSupportStatus.IMPLEMENTED else ApiSupportStatus.UNSUPPORTED
            else -> {
                val shims = shimmedDlls[dllName.uppercase()]
                if (shims != null && fnName in shims) ApiSupportStatus.SHIMMED else ApiSupportStatus.UNSUPPORTED
            }
        }
    }

    private fun detectProfile(
        fileName: String,
        format: ExecutableFormat,
        imports: List<PeImportDll>
    ): SpiderwebEngineProfile {
        if (format == ExecutableFormat.NE_WIN16) return SpiderwebEngineProfile.EXILE_WIN16
        val dllNames = imports.map { it.dllName.uppercase() }.toSet()
        val lower = fileName.lowercase()

        if (dllNames.any { it.contains("OPENGL32") || it.contains("SDL2") || it.contains("D3D9") || it.contains("XINPUT") } ||
            lower.contains("avadon") || lower.contains("queen") || lower.contains("mutagen") || lower.contains("escape")
        ) {
            return SpiderwebEngineProfile.MODERN_SPIDERWEB_OGL
        }

        if (dllNames.any { it.contains("DDRAW") || it.contains("DINPUT") || it.contains("DSOUND") || it.contains("WINMM") } ||
            lower.contains("avernum") || lower.contains("geneforge") || lower.contains("nethergate") || lower.contains("exile")
        ) {
            return SpiderwebEngineProfile.AVERNUM_CLASSIC_DDRAW
        }

        return SpiderwebEngineProfile.CUSTOM_WIN32
    }

    private fun readAsciiZ(bytes: ByteArray, offset: Int): String {
        if (offset < 0 || offset >= bytes.size) return ""
        val sb = StringBuilder()
        var i = offset
        while (i < bytes.size && bytes[i] != 0.toByte() && sb.length < 256) {
            sb.append((bytes[i].toInt() and 0xFF).toChar())
            i++
        }
        return sb.toString()
    }

    private fun machineName(machine: Int): String = when (machine) {
        0x014C -> "x86 (i386)"
        0x8664 -> "x64 (AMD64)"
        0x01C0 -> "ARM"
        0xAA64 -> "ARM64"
        else -> "0x${machine.toString(16)}"
    }

    private fun subsystemName(subsystem: Int): String = when (subsystem) {
        2 -> "Windows GUI (Win32)"
        3 -> "Windows Console (CUI)"
        else -> "Subsystem #$subsystem"
    }

    private fun errorResult(fileName: String, size: Long, msg: String) = PeAnalysisResult(
        fileName = fileName,
        fileSizeBytes = size,
        format = ExecutableFormat.UNKNOWN,
        machineCode = 0,
        machineLabel = "Unknown",
        subsystem = 0,
        subsystemLabel = "Unknown",
        imageBase = 0L,
        entryPointRva = 0L,
        sizeOfImage = 0L,
        timestampSeconds = 0L,
        sections = emptyList(),
        imports = emptyList(),
        detectedProfile = SpiderwebEngineProfile.CUSTOM_WIN32,
        totalImportedApis = 0,
        supportedImportedApis = 0,
        parseError = msg
    )
}
