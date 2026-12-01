package com.example.pe

enum class ExecutableFormat(val label: String) {
    PE32("Win32 PE32 (x86)"),
    PE32_PLUS("Win64 PE32+ (x64)"),
    NE_WIN16("Win16 NE (16-bit)"),
    UNKNOWN("Unknown Binary")
}

enum class SpiderwebEngineProfile(
    val displayName: String,
    val description: String,
    val recommendedResolution: String,
    val recommendedRenderer: String
) {
    EXILE_WIN16(
        displayName = "Exile / Win16 Legacy",
        description = "16-bit NE / WinG palette-indexed engine used by Exile I–III & Blades of Exile.",
        recommendedResolution = "640x480",
        recommendedRenderer = "GDI Palette 16-bit"
    ),
    AVERNUM_CLASSIC_DDRAW(
        displayName = "Classic Avernum / Geneforge (DirectDraw)",
        description = "32-bit Win32 DirectDraw + WinMM engine (Avernum 1–6, Geneforge 1–5, Nethergate).",
        recommendedResolution = "800x600",
        recommendedRenderer = "DirectDraw Software"
    ),
    MODERN_SPIDERWEB_OGL(
        displayName = "Modern Spiderweb (OpenGL / SDL2)",
        description = "OpenGL + SDL2/Direct3D9 engine (Avernum EFTP, Avadon 1–3, Queen's Wish, Geneforge Mutagen).",
        recommendedResolution = "1280x800",
        recommendedRenderer = "OpenGL ES Shim"
    ),
    CUSTOM_WIN32(
        displayName = "Standard Win32 PE32",
        description = "Generic 32-bit Windows GDI32 / User32 / Kernel32 executable.",
        recommendedResolution = "800x600",
        recommendedRenderer = "GDI32 Framebuffer"
    )
}

enum class ApiSupportStatus {
    IMPLEMENTED,
    SHIMMED,
    UNSUPPORTED
}

data class PeSectionInfo(
    val name: String,
    val virtualAddress: Long,
    val virtualSize: Long,
    val rawOffset: Long,
    val rawSize: Long,
    val characteristics: Long
) {
    val isExecutable: Boolean get() = (characteristics and 0x20000000L) != 0L
    val isReadable: Boolean get() = (characteristics and 0x40000000L) != 0L
    val isWritable: Boolean get() = (characteristics and 0x80000000L) != 0L
}

data class PeImportFunction(
    val name: String,
    val iatRva: Long,
    val supportStatus: ApiSupportStatus
)

data class PeImportDll(
    val dllName: String,
    val functions: List<PeImportFunction>
) {
    val implementedCount: Int get() = functions.count { it.supportStatus != ApiSupportStatus.UNSUPPORTED }
}

data class PeAnalysisResult(
    val fileName: String,
    val fileSizeBytes: Long,
    val format: ExecutableFormat,
    val machineCode: Int,
    val machineLabel: String,
    val subsystem: Int,
    val subsystemLabel: String,
    val imageBase: Long,
    val entryPointRva: Long,
    val sizeOfImage: Long,
    val timestampSeconds: Long,
    val sections: List<PeSectionInfo>,
    val imports: List<PeImportDll>,
    val detectedProfile: SpiderwebEngineProfile,
    val totalImportedApis: Int,
    val supportedImportedApis: Int,
    val parseError: String? = null
) {
    val canExecuteInBuiltinVm: Boolean
        get() = parseError == null && format == ExecutableFormat.PE32 && machineCode == 0x014C

    val compatibilityPercent: Int
        get() = if (totalImportedApis == 0) {
            if (canExecuteInBuiltinVm) 100 else 0
        } else {
            ((supportedImportedApis * 100f) / totalImportedApis).toInt().coerceIn(0, 100)
        }
}
