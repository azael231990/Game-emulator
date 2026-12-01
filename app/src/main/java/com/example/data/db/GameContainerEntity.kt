package com.example.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.pe.SpiderwebEngineProfile

@Entity(tableName = "game_containers")
data class GameContainerEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val title: String,
    val exeDisplayName: String,
    val exeUri: String,
    val folderUri: String? = null,
    val engineProfile: String = SpiderwebEngineProfile.CUSTOM_WIN32.name,
    val resolution: String = "800x600",
    val rendererBackend: String = "GDI32 Framebuffer",
    val audioMode: String = "WaveOut + MIDI Synth",
    val inputPreset: String = "Spiderweb Classic NumPad",
    val winVersion: String = "Windows XP (5.1)",
    val colorDepth16Bit: Boolean = false,
    val mouseWarpFix: Boolean = true,
    val isBuiltInSample: Boolean = false,
    val peSummary: String = "",
    val compatibilityPercent: Int = 100,
    val createdAt: Long = System.currentTimeMillis(),
    val lastPlayedAt: Long = 0L
) {
    fun parsedResolution(): Pair<Int, Int> {
        val parts = resolution.split("x")
        val w = parts.getOrNull(0)?.toIntOrNull() ?: 800
        val h = parts.getOrNull(1)?.toIntOrNull() ?: 600
        return w to h
    }

    fun parsedProfile(): SpiderwebEngineProfile {
        return runCatching { SpiderwebEngineProfile.valueOf(engineProfile) }
            .getOrDefault(SpiderwebEngineProfile.CUSTOM_WIN32)
    }
}
