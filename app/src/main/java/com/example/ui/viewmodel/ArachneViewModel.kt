package com.example.ui.viewmodel

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.MountedFileEntry
import com.example.data.SafBinaryLoader
import com.example.data.db.ArachneDatabase
import com.example.data.db.GameContainerEntity
import com.example.data.db.GameContainerRepository
import com.example.data.prefs.EmulatorPreferences
import com.example.data.prefs.EmulatorSettings
import com.example.emu.EmulatorSession
import com.example.emu.EmulatorUiState
import com.example.pe.PeAnalysisResult
import com.example.pe.PeParser
import com.example.pe.SpiderwebEngineProfile
import com.example.ui.theme.ThemePreference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ArachneViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val repository = GameContainerRepository(
        ArachneDatabase.getInstance(appContext).gameContainerDao()
    )
    private val preferences = EmulatorPreferences(appContext)
    private val emulatorSession = EmulatorSession(viewModelScope)

    val containers: StateFlow<List<GameContainerEntity>> = repository.containers
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val settings: StateFlow<EmulatorSettings> = preferences.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), EmulatorSettings())

    val emulatorState: StateFlow<EmulatorUiState> = emulatorSession.state

    private val _selectedAnalysis = MutableStateFlow<PeAnalysisResult?>(null)
    val selectedAnalysis: StateFlow<PeAnalysisResult?> = _selectedAnalysis.asStateFlow()

    private val _isAnalyzing = MutableStateFlow(false)
    val isAnalyzing: StateFlow<Boolean> = _isAnalyzing.asStateFlow()

    private val _mountedFiles = MutableStateFlow<List<MountedFileEntry>>(emptyList())
    val mountedFiles: StateFlow<List<MountedFileEntry>> = _mountedFiles.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    init {
        viewModelScope.launch {
            repository.ensureBuiltInHarnessSeeded()
        }
    }

    fun observeContainer(id: Long) = repository.observeContainer(id)

    fun importExecutable(
        uri: Uri,
        customTitle: String? = null,
        profileOverride: SpiderwebEngineProfile? = null,
        onImported: (Long) -> Unit = {}
    ) {
        viewModelScope.launch {
            _isAnalyzing.value = true
            SafBinaryLoader.persistUriPermission(appContext, uri)
            val fileName = SafBinaryLoader.resolveDisplayName(appContext, uri)
            val bytesResult = SafBinaryLoader.loadExecutableBytes(appContext, uri.toString())

            bytesResult.onSuccess { bytes ->
                val analysis = withContext(Dispatchers.Default) {
                    PeParser.parse(fileName, bytes)
                }
                val profile = profileOverride ?: analysis.detectedProfile
                val cleanTitle = customTitle?.takeIf { it.isNotBlank() }
                    ?: fileName.substringBeforeLast('.').replace('_', ' ')
                val entity = GameContainerEntity(
                    title = cleanTitle,
                    exeDisplayName = fileName,
                    exeUri = uri.toString(),
                    engineProfile = profile.name,
                    resolution = profile.recommendedResolution,
                    rendererBackend = profile.recommendedRenderer,
                    audioMode = "WaveOut + MIDI Synth",
                    inputPreset = "Spiderweb Classic NumPad",
                    winVersion = if (profile == SpiderwebEngineProfile.EXILE_WIN16) "Windows 98 SE" else "Windows XP (5.1)",
                    colorDepth16Bit = profile == SpiderwebEngineProfile.EXILE_WIN16,
                    mouseWarpFix = true,
                    isBuiltInSample = false,
                    peSummary = "${analysis.format.label} · ${analysis.imports.size} DLLs · ${analysis.totalImportedApis} APIs",
                    compatibilityPercent = analysis.compatibilityPercent
                )
                val newId = repository.insert(entity)
                _selectedAnalysis.value = analysis
                _statusBanner.value = "Imported $fileName (${analysis.format.label})"
                _isAnalyzing.value = false
                onImported(newId)
            }.onFailure { err ->
                _statusBanner.value = "Failed to read executable: ${err.message}"
                _isAnalyzing.value = false
            }
        }
    }

    fun inspectContainer(container: GameContainerEntity) {
        viewModelScope.launch {
            _isAnalyzing.value = true
            _mountedFiles.value = if (container.folderUri != null) {
                SafBinaryLoader.listMountedFolderFiles(appContext, container.folderUri)
            } else {
                emptyList()
            }

            val bytesResult = SafBinaryLoader.loadExecutableBytes(appContext, container.exeUri)
            bytesResult.onSuccess { bytes ->
                val analysis = withContext(Dispatchers.Default) {
                    PeParser.parse(container.exeDisplayName, bytes)
                }
                _selectedAnalysis.value = analysis
            }.onFailure { err ->
                _statusBanner.value = "Could not inspect ${container.exeDisplayName}: ${err.message}"
                _selectedAnalysis.value = null
            }
            _isAnalyzing.value = false
        }
    }

    fun mountFolderToContainer(container: GameContainerEntity, folderUri: Uri) {
        viewModelScope.launch {
            SafBinaryLoader.persistUriPermission(appContext, folderUri)
            val updated = container.copy(folderUri = folderUri.toString())
            repository.update(updated)
            _mountedFiles.value = SafBinaryLoader.listMountedFolderFiles(appContext, folderUri.toString())
            _statusBanner.value = "Mounted game directory (${_mountedFiles.value.size} entries)"
        }
    }

    fun updateContainer(updated: GameContainerEntity) {
        viewModelScope.launch {
            repository.update(updated)
            _statusBanner.value = "Saved container settings for ${updated.title}"
        }
    }

    fun deleteContainer(id: Long) {
        viewModelScope.launch {
            repository.delete(id)
            _statusBanner.value = "Removed container"
        }
    }

    fun launchContainer(container: GameContainerEntity, onReady: () -> Unit = {}) {
        viewModelScope.launch {
            val bytesResult = SafBinaryLoader.loadExecutableBytes(appContext, container.exeUri)
            bytesResult.onSuccess { bytes ->
                val analysis = withContext(Dispatchers.Default) {
                    PeParser.parse(container.exeDisplayName, bytes)
                }
                val (w, h) = container.parsedResolution()
                repository.update(container.copy(lastPlayedAt = System.currentTimeMillis()))
                emulatorSession.start(
                    gameId = container.id,
                    gameTitle = container.title,
                    exeBytes = bytes,
                    analysis = analysis,
                    resWidth = w,
                    resHeight = h
                )
                onReady()
            }.onFailure { err ->
                _statusBanner.value = "Launch failed: ${err.message}"
            }
        }
    }

    fun getEmulatorBitmap(): Bitmap? = emulatorSession.getBitmap()
    fun togglePause() = emulatorSession.togglePause()
    fun stepInstruction() = emulatorSession.stepSingleInstruction()
    fun resetVm() = emulatorSession.resetVm()
    fun stopVm() = emulatorSession.stop()
    fun sendKey(vkCode: Int) = emulatorSession.sendKey(vkCode)
    fun sendMouseClick(x: Int, y: Int, rightButton: Boolean = false) =
        emulatorSession.sendMouseClick(x, y, rightButton)
    fun dismissVmDialog() = emulatorSession.dismissDialog()

    fun clearStatusBanner() {
        _statusBanner.value = null
    }

    fun setPixelCrispFilter(enabled: Boolean) = viewModelScope.launch {
        preferences.setPixelCrispFilter(enabled)
    }

    fun setShowCpuHud(enabled: Boolean) = viewModelScope.launch {
        preferences.setShowCpuHud(enabled)
    }

    fun setShowSpiderwebOverlay(enabled: Boolean) = viewModelScope.launch {
        preferences.setShowSpiderwebOverlay(enabled)
    }

    fun setThemePreference(pref: ThemePreference) = viewModelScope.launch {
        preferences.setThemePreference(pref)
    }

    override fun onCleared() {
        emulatorSession.stop()
        super.onCleared()
    }
}
