package com.example.data.db

import com.example.pe.PeParser
import com.example.pe.SamplePeBuilder
import com.example.pe.SpiderwebEngineProfile
import kotlinx.coroutines.flow.Flow

class GameContainerRepository(private val dao: GameContainerDao) {
    val containers: Flow<List<GameContainerEntity>> = dao.observeAll()

    fun observeContainer(id: Long): Flow<GameContainerEntity?> = dao.observeById(id)

    suspend fun getContainer(id: Long): GameContainerEntity? = dao.getById(id)

    suspend fun ensureBuiltInHarnessSeeded() {
        if (dao.count() == 0) {
            val sampleBytes = SamplePeBuilder.buildSamplePe()
            val analysis = PeParser.parse("arachne_dungeon.exe", sampleBytes)
            dao.insert(
                GameContainerEntity(
                    title = "Arachne Basalt Cavern (Win32 Test)",
                    exeDisplayName = "arachne_dungeon.exe",
                    exeUri = SamplePeBuilder.SAMPLE_ASSET_ID,
                    engineProfile = SpiderwebEngineProfile.AVERNUM_CLASSIC_DDRAW.name,
                    resolution = "800x600",
                    rendererBackend = "GDI32 Framebuffer",
                    audioMode = "WaveOut + MIDI Synth",
                    inputPreset = "Spiderweb Classic NumPad",
                    winVersion = "Windows XP (5.1)",
                    colorDepth16Bit = false,
                    mouseWarpFix = true,
                    isBuiltInSample = true,
                    peSummary = "${analysis.format.label} · ${analysis.imports.size} DLLs · ${analysis.totalImportedApis} APIs",
                    compatibilityPercent = analysis.compatibilityPercent
                )
            )
        }
    }

    suspend fun insert(entity: GameContainerEntity): Long = dao.insert(entity)

    suspend fun update(entity: GameContainerEntity) = dao.update(entity)

    suspend fun delete(id: Long) = dao.deleteById(id)
}
