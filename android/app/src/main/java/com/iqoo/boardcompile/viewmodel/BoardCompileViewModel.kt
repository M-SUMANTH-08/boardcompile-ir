package com.iqoo.boardcompile.viewmodel

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.camera.core.ImageCapture
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.iqoo.boardcompile.core.camera.ImagePreprocessor
import com.iqoo.boardcompile.core.camera.PreprocessedBoardImage
import com.iqoo.boardcompile.core.compiler.BoardDiffEngine
import com.iqoo.boardcompile.core.compiler.BoardDiffResult
import com.iqoo.boardcompile.core.compiler.GraphIR
import com.iqoo.boardcompile.core.compiler.GraphLinter
import com.iqoo.boardcompile.core.compiler.NativeSqliteVerifier
import com.iqoo.boardcompile.core.compiler.SandboxEvaluationResult
import com.iqoo.boardcompile.core.compiler.SimulationControlType
import com.iqoo.boardcompile.core.compiler.SqlVerificationResult
import com.iqoo.boardcompile.core.compiler.StepRunEngine
import com.iqoo.boardcompile.core.compiler.StepRunState
import com.iqoo.boardcompile.core.compiler.StepRunStatus
import com.iqoo.boardcompile.core.compiler.WhatIfSimulator
import com.iqoo.boardcompile.core.exam.ExamDossier
import com.iqoo.boardcompile.core.exam.ExamFlagManager
import com.iqoo.boardcompile.core.exam.FlaggedExamRecord
import com.iqoo.boardcompile.core.hardware.DeviceTelemetryReader
import com.iqoo.boardcompile.core.hardware.DeviceTelemetrySnapshot
import com.iqoo.boardcompile.core.vision.BoardCompileResult
import com.iqoo.boardcompile.core.vision.CompilerEngineMode
import com.iqoo.boardcompile.core.vision.UniversalBoardCompiler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.concurrent.Executors

enum class AppTab {
    CAPTURE,
    COMPILE,
    BOARD_DIFF,
    SILICON,
}

enum class SpeechTarget {
    EDIT_OVERRIDE,
    PROFESSOR_NOTE,
}

private fun defaultExamTimestampMillis(): Long {
    val cal = Calendar.getInstance()
    cal.add(Calendar.DAY_OF_YEAR, 7)
    cal.set(Calendar.HOUR_OF_DAY, 9)
    cal.set(Calendar.MINUTE, 0)
    cal.set(Calendar.SECOND, 0)
    cal.set(Calendar.MILLISECOND, 0)
    return cal.timeInMillis
}

data class BoardCompileUiState(
    val activeTab: AppTab = AppTab.CAPTURE,
    val v1Ir: GraphIR? = null,
    val v2Ir: GraphIR? = null,
    val currentIr: GraphIR? = null,
    val diffResult: BoardDiffResult? = null,
    val stepRun: StepRunState = StepRunState(),
    val isAutoStepping: Boolean = false,
    val branchCondition: Boolean = true,
    val sandboxBoolValues: Map<String, Boolean> = emptyMap(),
    val sandboxNumValues: Map<String, Float> = emptyMap(),
    val sandboxEval: SandboxEvaluationResult? = null,
    val sqlResult: SqlVerificationResult? = null,
    val isVerifyingSql: Boolean = false,
    val zoomRatio: Float = 1.0f,
    val appliedZoomRatio: Float = 1.0f,
    val maxZoomSupported: Float = 3.0f,
    val torchEnabled: Boolean = false,
    val hasFlashUnit: Boolean = false,
    val scanningPreviewBitmap: Bitmap? = null,
    val capturedImage: PreprocessedBoardImage? = null,
    val autoCropEnabled: Boolean = true,
    val compiledWithAutoCrop: Boolean = true,
    val selectedNodeId: String? = null,
    val scanPhaseLabel: String = "Trimming clutter...",
    val isCloudFailover: Boolean = false,
    val arOverlayEnabled: Boolean = true,
    val offlineOnlyMode: Boolean = false,
    val apiBaseUrl: String = UniversalBoardCompiler.DEFAULT_API_BASE_URL,
    val lastEngineMode: CompilerEngineMode? = null,
    val activeEngineBadge: String = "Idle",
    val isCapturing: Boolean = false,
    val isCompiling: Boolean = false,
    val compileError: String? = null,
    val compileLatencyMs: Long? = null,
    val opticsOrMlKitMs: Long? = null,
    val graphIrMs: Long? = null,
    val linterMs: Double? = null,
    val sqliteOrExamMs: Double? = null,
    val cloudBytesTransferred: Long = 0L,
    val isListening: Boolean = false,
    val speechTarget: SpeechTarget = SpeechTarget.EDIT_OVERRIDE,
    val speechAvailable: Boolean = false,
    val transcript: String = "",
    val interimTranscript: String = "",
    val speechError: String? = null,
    val flaggedExams: List<FlaggedExamRecord> = emptyList(),
    val showFlagExamSheet: Boolean = false,
    val showExamVaultSheet: Boolean = false,
    val activeFlagDossier: ExamDossier? = null,
    val professorNoteDraft: String = "",
    val examDateMillisDraft: Long = defaultExamTimestampMillis(),
    val leadDaysDraft: Int = 3,
    val selectedVaultExamId: String? = null,
    val examStatusBanner: String? = null,
    val telemetry: DeviceTelemetrySnapshot,
)

class BoardCompileViewModel(
    application: Application,
) : AndroidViewModel(application) {

    private val examFlagManager = ExamFlagManager(application)

    private val _uiState = MutableStateFlow(
        BoardCompileUiState(
            speechAvailable = SpeechRecognizer.isRecognitionAvailable(application),
            apiBaseUrl = UniversalBoardCompiler.getApiBaseUrl(application),
            telemetry = DeviceTelemetryReader.read(application),
        ),
    )
    val uiState: StateFlow<BoardCompileUiState> = _uiState.asStateFlow()

    private val captureExecutor = Executors.newSingleThreadExecutor()
    private var speechRecognizer: SpeechRecognizer? = null
    private var activeSpeechTarget: SpeechTarget = SpeechTarget.EDIT_OVERRIDE
    private var stepJob: Job? = null
    private var scanTickerJob: Job? = null

    companion object {
        private val SCAN_PHASES = listOf(
            "Trimming clutter...",
            "Extracting GraphIR...",
            "Linting logic...",
            "Building SQL/Exam...",
        )
    }

    private fun startScanPhaseTicker() {
        scanTickerJob?.cancel()
        scanTickerJob = viewModelScope.launch {
            var idx = 0
            while (isActive) {
                _uiState.update { it.copy(scanPhaseLabel = SCAN_PHASES[idx % SCAN_PHASES.size]) }
                idx++
                delay(650L)
            }
        }
    }

    private fun stopScanPhaseTicker() {
        scanTickerJob?.cancel()
        scanTickerJob = null
    }

    init {
        refreshFlaggedExams()
    }

    fun refreshFlaggedExams() {
        viewModelScope.launch {
            val saved = examFlagManager.listFlaggedExams()
            _uiState.update { it.copy(flaggedExams = saved) }
        }
    }

    fun selectTab(tab: AppTab) {
        _uiState.update { it.copy(activeTab = tab) }
        if (tab == AppTab.SILICON) {
            refreshTelemetry()
        }
    }

    fun refreshTelemetry() {
        val snapshot = DeviceTelemetryReader.read(getApplication())
        _uiState.update { it.copy(telemetry = snapshot) }
    }

    fun setZoomRatio(ratio: Float) {
        _uiState.update { it.copy(zoomRatio = ratio) }
    }

    fun onCameraZoomReported(minZoom: Float, maxZoom: Float, appliedZoom: Float) {
        _uiState.update {
            it.copy(
                maxZoomSupported = maxOf(minZoom, maxZoom),
                appliedZoomRatio = appliedZoom,
            )
        }
    }

    fun onFlashUnitAvailable(available: Boolean) {
        _uiState.update {
            it.copy(
                hasFlashUnit = available,
                torchEnabled = if (available) it.torchEnabled else false,
            )
        }
    }

    fun toggleTorch() {
        _uiState.update { it.copy(torchEnabled = !it.torchEnabled) }
    }

    fun toggleArOverlay() {
        _uiState.update { it.copy(arOverlayEnabled = !it.arOverlayEnabled) }
    }

    fun toggleAutoCrop() {
        _uiState.update { it.copy(autoCropEnabled = !it.autoCropEnabled) }
    }

    fun selectNode(nodeId: String?) {
        _uiState.update { state ->
            val next = if (nodeId != null && state.selectedNodeId == nodeId) null else nodeId
            state.copy(selectedNodeId = next)
        }
    }

    fun setOfflineOnlyMode(offlineOnly: Boolean) {
        refreshTelemetry()
        _uiState.update { it.copy(offlineOnlyMode = offlineOnly, compileError = null) }
    }

    fun updateApiBaseUrl(newUrl: String) {
        val saved = UniversalBoardCompiler.setApiBaseUrl(getApplication(), newUrl)
        _uiState.update { it.copy(apiBaseUrl = saved, compileError = null) }
    }

    fun updateTranscript(value: String) {
        _uiState.update { it.copy(transcript = value, speechError = null) }
    }

    fun clearError() {
        _uiState.update { it.copy(compileError = null) }
    }

    fun startListening(target: SpeechTarget = SpeechTarget.EDIT_OVERRIDE) {
        val app = getApplication<Application>()
        if (!SpeechRecognizer.isRecognitionAvailable(app)) {
            _uiState.update {
                it.copy(
                    speechError = "On-device SpeechRecognizer unavailable. Type your edit instead.",
                )
            }
            return
        }

        stopListeningInternal(clearError = true)
        activeSpeechTarget = target
        _uiState.update { it.copy(speechTarget = target) }

        val recognizer = SpeechRecognizer.createSpeechRecognizer(app)
        speechRecognizer = recognizer

        recognizer.setRecognitionListener(
            object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    _uiState.update { it.copy(isListening = true, speechError = null) }
                }

                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit

                override fun onEndOfSpeech() {
                    _uiState.update { it.copy(isListening = false) }
                }

                override fun onError(error: Int) {
                    val label = when (error) {
                        SpeechRecognizer.ERROR_AUDIO -> "Audio recording error"
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission required"
                        SpeechRecognizer.ERROR_NO_MATCH -> "No speech matched — type edit manually"
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Speech timeout"
                        else -> "Speech recognizer code $error"
                    }
                    _uiState.update {
                        it.copy(
                            isListening = false,
                            interimTranscript = "",
                            speechError = label,
                        )
                    }
                }

                override fun onResults(results: Bundle?) {
                    val matches = results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val spoken = matches?.firstOrNull()?.trim().orEmpty()
                    _uiState.update { state ->
                        if (activeSpeechTarget == SpeechTarget.PROFESSOR_NOTE) {
                            val mergedNote = when {
                                spoken.isEmpty() -> state.professorNoteDraft
                                state.professorNoteDraft.isBlank() -> spoken
                                else -> "${state.professorNoteDraft.trim()} $spoken"
                            }
                            val updatedDossier = state.currentIr?.let { ir ->
                                examFlagManager.compileExamDossier(ir, mergedNote)
                            } ?: state.activeFlagDossier
                            state.copy(
                                isListening = false,
                                professorNoteDraft = mergedNote,
                                activeFlagDossier = updatedDossier,
                                interimTranscript = "",
                            )
                        } else {
                            val merged = if (spoken.isEmpty()) {
                                state.transcript
                            } else if (state.transcript.isBlank()) {
                                spoken
                            } else {
                                "${state.transcript.trim()} $spoken"
                            }
                            state.copy(
                                isListening = false,
                                transcript = merged,
                                interimTranscript = "",
                            )
                        }
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val matches = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val partial = matches?.firstOrNull()?.trim().orEmpty()
                    _uiState.update { it.copy(interimTranscript = partial) }
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            },
        )

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
            )
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        }

        try {
            recognizer.startListening(intent)
            _uiState.update { it.copy(isListening = true, speechError = null) }
        } catch (ex: Exception) {
            _uiState.update {
                it.copy(
                    isListening = false,
                    speechError = ex.message ?: "Unable to start speech recognition.",
                )
            }
        }
    }

    fun stopListening() {
        stopListeningInternal(clearError = false)
    }

    private fun stopListeningInternal(clearError: Boolean) {
        speechRecognizer?.let { recognizer ->
            try {
                recognizer.stopListening()
                recognizer.destroy()
            } catch (_: Exception) {
            }
        }
        speechRecognizer = null
        _uiState.update {
            it.copy(
                isListening = false,
                interimTranscript = "",
                speechError = if (clearError) null else it.speechError,
            )
        }
    }

    fun snapAndCompile(imageCapture: ImageCapture?) {
        if (imageCapture == null) {
            _uiState.update {
                it.copy(compileError = "CameraX ImageCapture is not ready yet.")
            }
            return
        }
        if (_uiState.value.isCapturing || _uiState.value.isCompiling) return

        stepJob?.cancel()
        _uiState.update {
            it.copy(
                isCapturing = true,
                isCompiling = true,
                scanningPreviewBitmap = null,
                scanPhaseLabel = "Capturing photo...",
                compileError = null,
            )
        }

        viewModelScope.launch {
            try {
                val decodedBitmap = ImagePreprocessor.decodeCameraCaptureBitmap(
                    imageCapture = imageCapture,
                    executor = captureExecutor,
                )
                _uiState.update {
                    it.copy(
                        isCapturing = false,
                        scanningPreviewBitmap = decodedBitmap,
                        scanPhaseLabel = SCAN_PHASES.first(),
                    )
                }
                startScanPhaseTicker()
                val prepared = ImagePreprocessor.prepareFromDecodedBitmap(decodedBitmap)
                compilePreparedImage(prepared, forceOffline = false)
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                _uiState.update {
                    it.copy(
                        isCapturing = false,
                        isCompiling = false,
                        scanningPreviewBitmap = null,
                        compileError = t.message ?: "Failed to capture board image.",
                    )
                }
                refreshTelemetry()
            } finally {
                stopScanPhaseTicker()
                _uiState.update {
                    it.copy(
                        isCapturing = false,
                        isCompiling = false,
                        scanningPreviewBitmap = null,
                    )
                }
            }
        }
    }

    fun compileFromGallery(uri: Uri) {
        if (_uiState.value.isCapturing || _uiState.value.isCompiling) return

        stepJob?.cancel()
        _uiState.update {
            it.copy(
                isCapturing = true,
                isCompiling = true,
                scanningPreviewBitmap = null,
                scanPhaseLabel = "Decoding gallery photo...",
                compileError = null,
            )
        }

        viewModelScope.launch {
            try {
                val decodedBitmap = ImagePreprocessor.decodeGalleryUriBitmap(
                    context = getApplication(),
                    uri = uri,
                )
                _uiState.update {
                    it.copy(
                        isCapturing = false,
                        scanningPreviewBitmap = decodedBitmap,
                        scanPhaseLabel = SCAN_PHASES.first(),
                    )
                }
                startScanPhaseTicker()
                val prepared = ImagePreprocessor.prepareFromDecodedBitmap(decodedBitmap)
                compilePreparedImage(prepared, forceOffline = false)
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                _uiState.update {
                    it.copy(
                        isCapturing = false,
                        isCompiling = false,
                        scanningPreviewBitmap = null,
                        compileError = t.message ?: "Failed to decode gallery image.",
                    )
                }
                refreshTelemetry()
            } finally {
                stopScanPhaseTicker()
                _uiState.update {
                    it.copy(
                        isCapturing = false,
                        isCompiling = false,
                        scanningPreviewBitmap = null,
                    )
                }
            }
        }
    }

    fun retryLastCapturedImage(forceOffline: Boolean = false) {
        val prepared = _uiState.value.capturedImage ?: return
        if (_uiState.value.isCompiling || _uiState.value.isCapturing) return
        viewModelScope.launch {
            try {
                compilePreparedImage(prepared, forceOffline = forceOffline)
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                _uiState.update {
                    it.copy(
                        isCapturing = false,
                        isCompiling = false,
                        scanningPreviewBitmap = null,
                        compileError = t.message ?: "Board retry failed.",
                    )
                }
            } finally {
                stopScanPhaseTicker()
                _uiState.update {
                    it.copy(
                        isCapturing = false,
                        isCompiling = false,
                        scanningPreviewBitmap = null,
                    )
                }
            }
        }
    }

    private suspend fun compilePreparedImage(
        prepared: PreprocessedBoardImage,
        forceOffline: Boolean,
    ) {
        val telemetry = DeviceTelemetryReader.read(getApplication())
        val stateBefore = _uiState.value
        val useOffline =
            forceOffline ||
                stateBefore.offlineOnlyMode ||
                telemetry.isAirplaneMode ||
                !telemetry.isNetworkConnected

        val useAutoCrop = stateBefore.autoCropEnabled && prepared.trimmedPercent > 0
        val activeBitmap = if (useAutoCrop) prepared.croppedBitmap else prepared.originalBitmap
        val activeBase64 = if (useAutoCrop) prepared.croppedBase64Jpeg else prepared.originalBase64Jpeg
        val spokenOverride = stateBefore.transcript.trim()

        _uiState.update {
            it.copy(
                capturedImage = prepared,
                scanningPreviewBitmap = activeBitmap,
                isCapturing = false,
                isCompiling = true,
                compileError = null,
                telemetry = telemetry,
            )
        }
        startScanPhaseTicker()

        try {
            val result = if (useOffline) {
                UniversalBoardCompiler.compileImageOfflineMlKit(
                    bitmap = activeBitmap,
                    spokenOverride = spokenOverride,
                )
            } else {
                UniversalBoardCompiler.compileWithCircuitBreaker(
                    apiBaseUrl = stateBefore.apiBaseUrl,
                    bitmap = activeBitmap,
                    base64Jpeg = activeBase64,
                    spokenOverride = spokenOverride,
                )
            }

            applyCompileResult(
                result = result,
                isRevision = false,
                navigateToCompile = true,
                usedAutoCrop = useAutoCrop,
            )
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            _uiState.update {
                it.copy(
                    isCapturing = false,
                    isCompiling = false,
                    scanningPreviewBitmap = null,
                    compileError = t.message ?: "Board compilation failed.",
                )
            }
            refreshTelemetry()
        } finally {
            stopScanPhaseTicker()
            _uiState.update {
                it.copy(
                    isCapturing = false,
                    isCompiling = false,
                    scanningPreviewBitmap = null,
                )
            }
        }
    }

    fun applyVoiceOrTextEdit(explicitEditText: String? = null) {
        val state = _uiState.value
        val baseIr = state.currentIr ?: return
        val editText = (explicitEditText ?: state.transcript).trim()
        if (editText.isEmpty() || state.isCompiling) return

        stepJob?.cancel()
        val telemetry = DeviceTelemetryReader.read(getApplication())
        val useOffline =
            state.offlineOnlyMode ||
                telemetry.isAirplaneMode ||
                !telemetry.isNetworkConnected

        _uiState.update {
            it.copy(
                isCompiling = true,
                compileError = null,
                telemetry = telemetry,
            )
        }
        startScanPhaseTicker()

        viewModelScope.launch {
            try {
                val result = if (useOffline) {
                    UniversalBoardCompiler.applyEditOfflineMlKit(
                        previousIr = baseIr,
                        spokenOverride = editText,
                    )
                } else {
                    UniversalBoardCompiler.applyEditWithCircuitBreaker(
                        apiBaseUrl = state.apiBaseUrl,
                        previousIr = baseIr,
                        spokenOverride = editText,
                    )
                }

                applyCompileResult(
                    result = result,
                    isRevision = true,
                    navigateToCompile = false,
                    usedAutoCrop = state.compiledWithAutoCrop,
                )
                _uiState.update { it.copy(transcript = "") }
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                _uiState.update {
                    it.copy(
                        isCompiling = false,
                        compileError = t.message ?: "Failed to apply edit.",
                    )
                }
                refreshTelemetry()
            } finally {
                stopScanPhaseTicker()
                _uiState.update { it.copy(isCompiling = false) }
            }
        }
    }

    private suspend fun applyCompileResult(
        result: BoardCompileResult,
        isRevision: Boolean,
        navigateToCompile: Boolean,
        usedAutoCrop: Boolean,
    ) {
        val nextIr = result.ir
        val linterMs = if (result.linterMs > 0.0) {
            ((result.linterMs * 100.0).toInt()) / 100.0
        } else {
            val t0 = System.nanoTime()
            GraphLinter.reconcileOnClientEdit(nextIr)
            ((System.nanoTime() - t0) / 1_000_000.0).let { ((it * 100.0).toInt()) / 100.0 }
        }

        val currentState = _uiState.value
        val nextV1 = if (isRevision && currentState.v1Ir != null) {
            currentState.v2Ir?.takeIf { nextIr.version > it.version } ?: currentState.v1Ir
        } else {
            nextIr
        }
        val nextV2 = if (isRevision && currentState.v1Ir != null) nextIr else null
        val diff = if (nextV2 != null) BoardDiffEngine.diff(nextV1, nextV2) else null

        val stage4StartNs = System.nanoTime()
        val sqlVerification = if (nextIr.sqlDdl.isNotBlank()) {
            withContext(Dispatchers.IO) {
                NativeSqliteVerifier.verify(nextIr.sqlDdl, nextIr.sampleQuerySql)
            }
        } else {
            null
        }
        val compiledDossier = examFlagManager.compileExamDossier(nextIr, "")
        val stage4Ms = sqlVerification?.executionMs
            ?: (((System.nanoTime() - stage4StartNs) / 1_000_000.0).let { ((it * 100.0).toInt()) / 100.0 })

        val initialBoolMap = LinkedHashMap<String, Boolean>()
        val initialNumMap = LinkedHashMap<String, Float>()
        nextIr.simulation?.controls?.forEach { ctrl ->
            if (ctrl.type == SimulationControlType.TOGGLE) {
                initialBoolMap[ctrl.id] = ctrl.defaultBool
            } else {
                initialNumMap[ctrl.id] = ctrl.defaultNum
            }
        }
        val initialSandbox = WhatIfSimulator.evaluate(nextIr, initialBoolMap, initialNumMap)

        _uiState.update { state ->
            state.copy(
                v1Ir = nextV1,
                v2Ir = nextV2,
                currentIr = nextIr,
                diffResult = diff,
                stepRun = StepRunEngine.createInitial(nextIr, state.branchCondition),
                isAutoStepping = false,
                sandboxBoolValues = initialBoolMap,
                sandboxNumValues = initialNumMap,
                sandboxEval = initialSandbox,
                sqlResult = sqlVerification,
                isVerifyingSql = false,
                isCapturing = false,
                isCompiling = false,
                compileError = null,
                compiledWithAutoCrop = if (isRevision) state.compiledWithAutoCrop else usedAutoCrop,
                selectedNodeId = if (isRevision) state.selectedNodeId else null,
                isCloudFailover = result.engineMode == CompilerEngineMode.CLOUD_FAILOVER_ML_KIT,
                compileLatencyMs = result.latencyMs,
                opticsOrMlKitMs = result.opticsOrMlKitMs,
                graphIrMs = result.graphIrMs,
                linterMs = linterMs,
                sqliteOrExamMs = stage4Ms,
                activeFlagDossier = compiledDossier,
                lastEngineMode = result.engineMode,
                activeEngineBadge = result.engineBadge,
                cloudBytesTransferred = if (result.engineMode == CompilerEngineMode.LIVE_VISION) {
                    state.cloudBytesTransferred + result.cloudBytesTransferred
                } else {
                    0L
                },
                activeTab = if (navigateToCompile) AppTab.COMPILE else state.activeTab,
            )
        }
        refreshTelemetry()
    }

    fun renameNode(nodeId: String, newLabel: String) {
        val trimmed = newLabel.trim()
        if (trimmed.isEmpty()) return

        val state = _uiState.value
        val baseIr = state.currentIr ?: return

        val updatedNodes = baseIr.nodes.map { node ->
            if (node.id == nodeId) node.copy(label = trimmed) else node
        }
        val draftIr = baseIr.copy(nodes = updatedNodes)

        val t0 = System.nanoTime()
        val reconciledDiagnostics = GraphLinter.reconcileOnClientEdit(draftIr)
        val linterMs = ((System.nanoTime() - t0) / 1_000_000.0).let {
            ((it * 100.0).toInt()) / 100.0
        }
        val updatedIr = draftIr.copy(diagnostics = reconciledDiagnostics)

        val nextV1 = if (state.v2Ir == null || updatedIr.version == state.v1Ir?.version) {
            updatedIr
        } else {
            state.v1Ir
        }
        val nextV2 = if (state.v2Ir != null && updatedIr.version == state.v2Ir.version) {
            updatedIr
        } else {
            state.v2Ir
        }
        val nextDiff = if (nextV1 != null && nextV2 != null) {
            BoardDiffEngine.diff(nextV1, nextV2)
        } else {
            null
        }

        val updatedTrace = state.stepRun.trace.map { item ->
            if (item.nodeId == nodeId) item.copy(nodeLabel = trimmed) else item
        }

        _uiState.update {
            it.copy(
                v1Ir = nextV1,
                v2Ir = nextV2,
                currentIr = updatedIr,
                diffResult = nextDiff,
                stepRun = state.stepRun.copy(trace = updatedTrace),
                linterMs = linterMs,
            )
        }
    }

    fun toggleBranchCondition(branchTrue: Boolean) {
        _uiState.update { state ->
            state.copy(
                branchCondition = branchTrue,
                stepRun = state.stepRun.copy(branchCondition = branchTrue),
            )
        }
    }

    fun runStepSimulation() {
        val current = _uiState.value
        val ir = current.currentIr ?: return
        if (current.isAutoStepping) {
            stepJob?.cancel()
            _uiState.update { it.copy(isAutoStepping = false) }
            return
        }

        if (current.stepRun.status != StepRunStatus.RUNNING) {
            _uiState.update {
                it.copy(
                    stepRun = StepRunEngine.createInitial(ir, it.branchCondition),
                )
            }
        }

        _uiState.update { it.copy(isAutoStepping = true) }
        stepJob?.cancel()
        stepJob = viewModelScope.launch {
            while (isActive) {
                delay(650L)
                val snapshot = _uiState.value
                val snapIr = snapshot.currentIr ?: break
                if (!snapshot.isAutoStepping || snapshot.stepRun.status != StepRunStatus.RUNNING) {
                    _uiState.update { it.copy(isAutoStepping = false) }
                    break
                }
                val nextStep = StepRunEngine.advance(snapIr, snapshot.stepRun)
                val keepRunning = nextStep.status == StepRunStatus.RUNNING
                _uiState.update {
                    it.copy(
                        stepRun = nextStep,
                        isAutoStepping = keepRunning,
                    )
                }
                if (!keepRunning) break
            }
        }
    }

    fun stepNext() {
        stepJob?.cancel()
        _uiState.update { state ->
            val ir = state.currentIr ?: return@update state
            val next = StepRunEngine.advance(ir, state.stepRun)
            state.copy(stepRun = next, isAutoStepping = false)
        }
    }

    fun resetStepSimulation() {
        stepJob?.cancel()
        _uiState.update { state ->
            val ir = state.currentIr ?: return@update state
            state.copy(
                isAutoStepping = false,
                stepRun = StepRunEngine.createInitial(ir, state.branchCondition),
            )
        }
    }

    fun verifySqlOnDevice() {
        val ir = _uiState.value.currentIr ?: return
        val sql = ir.sqlDdl
        if (sql.isBlank()) return
        _uiState.update { it.copy(isVerifyingSql = true) }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                NativeSqliteVerifier.verify(sql, ir.sampleQuerySql)
            }
            _uiState.update {
                it.copy(
                    sqlResult = result,
                    sqliteOrExamMs = result.executionMs,
                    isVerifyingSql = false,
                )
            }
            refreshTelemetry()
        }
    }

    fun openFlagExamSheet() {
        val state = _uiState.value
        val ir = state.currentIr ?: return
        val targetId = ExamFlagManager.boardSignatureId(ir)
        val existing = state.flaggedExams.firstOrNull { it.id == targetId }
        val note = existing?.professorNote ?: ""
        val examDate = existing?.examTimestamp ?: defaultExamTimestampMillis()
        val leadDays = existing?.leadDays ?: 3
        val dossier = examFlagManager.compileExamDossier(ir, note)
        _uiState.update {
            it.copy(
                showFlagExamSheet = true,
                activeFlagDossier = dossier,
                professorNoteDraft = note,
                examDateMillisDraft = examDate,
                leadDaysDraft = leadDays,
                examStatusBanner = null,
            )
        }
    }

    fun closeFlagExamSheet() {
        if (activeSpeechTarget == SpeechTarget.PROFESSOR_NOTE && _uiState.value.isListening) {
            stopListeningInternal(clearError = false)
        }
        _uiState.update { it.copy(showFlagExamSheet = false) }
    }

    fun updateProfessorNote(note: String) {
        _uiState.update { state ->
            val dossier = state.currentIr?.let { ir ->
                examFlagManager.compileExamDossier(ir, note)
            } ?: state.activeFlagDossier
            state.copy(
                professorNoteDraft = note,
                activeFlagDossier = dossier,
            )
        }
    }

    fun updateExamDateMillis(millis: Long) {
        _uiState.update { it.copy(examDateMillisDraft = millis) }
    }

    fun updateLeadDays(days: Int) {
        _uiState.update { it.copy(leadDaysDraft = days.coerceIn(1, 14)) }
    }

    fun saveAndScheduleFlaggedExam() {
        val state = _uiState.value
        val ir = state.currentIr ?: return
        val note = state.professorNoteDraft
        val examMillis = state.examDateMillisDraft
        val leadDays = state.leadDaysDraft

        viewModelScope.launch {
            val t0 = System.nanoTime()
            val saved = examFlagManager.saveAndScheduleExam(
                ir = ir,
                professorNote = note,
                examTimestamp = examMillis,
                leadDays = leadDays,
            )
            val allExams = examFlagManager.listFlaggedExams()
            val elapsedMs = ((System.nanoTime() - t0) / 1_000_000.0).let {
                ((it * 100.0).toInt()) / 100.0
            }
            _uiState.update {
                it.copy(
                    flaggedExams = allExams,
                    sqliteOrExamMs = elapsedMs,
                    showFlagExamSheet = false,
                    selectedVaultExamId = saved.id,
                    examStatusBanner = "Saved to SQLite Exam Vault · Recall alert set (${saved.leadDays}d before)",
                )
            }
        }
    }

    fun previewRecallAlert5s() {
        val state = _uiState.value
        val ir = state.currentIr ?: return
        val dossier = examFlagManager.schedulePreviewRecallAlert5s(
            ir = ir,
            professorNote = state.professorNoteDraft,
            leadDays = state.leadDaysDraft,
        )
        _uiState.update {
            it.copy(
                activeFlagDossier = dossier,
                examStatusBanner = "Preview Recall Alert armed (5s) for \"${dossier.title}\" — watch notification shade!",
            )
        }
    }

    fun openExamVault(selectedExamId: String? = null) {
        refreshFlaggedExams()
        _uiState.update {
            it.copy(
                showExamVaultSheet = true,
                selectedVaultExamId = selectedExamId ?: it.selectedVaultExamId,
            )
        }
    }

    fun openExamVaultForNotification(examId: String) {
        viewModelScope.launch {
            val saved = examFlagManager.listFlaggedExams()
            _uiState.update {
                it.copy(
                    flaggedExams = saved,
                    showExamVaultSheet = true,
                    selectedVaultExamId = examId,
                )
            }
        }
    }

    fun closeExamVault() {
        _uiState.update { it.copy(showExamVaultSheet = false) }
    }

    fun selectVaultExam(examId: String?) {
        _uiState.update { it.copy(selectedVaultExamId = examId) }
    }

    fun deleteFlaggedExam(examId: String) {
        viewModelScope.launch {
            examFlagManager.deleteFlaggedExam(examId)
            val saved = examFlagManager.listFlaggedExams()
            _uiState.update {
                it.copy(
                    flaggedExams = saved,
                    selectedVaultExamId = if (it.selectedVaultExamId == examId) null else it.selectedVaultExamId,
                )
            }
        }
    }

    fun clearExamStatusBanner() {
        _uiState.update { it.copy(examStatusBanner = null) }
    }

    fun updateSandboxToggle(controlId: String, enabled: Boolean) {
        _uiState.update { state ->
            val ir = state.currentIr ?: return@update state
            val nextBools = state.sandboxBoolValues + (controlId to enabled)
            state.copy(
                sandboxBoolValues = nextBools,
                sandboxEval = WhatIfSimulator.evaluate(ir, nextBools, state.sandboxNumValues),
            )
        }
    }

    fun updateSandboxSlider(controlId: String, value: Float) {
        _uiState.update { state ->
            val ir = state.currentIr ?: return@update state
            val nextNums = state.sandboxNumValues + (controlId to value)
            state.copy(
                sandboxNumValues = nextNums,
                sandboxEval = WhatIfSimulator.evaluate(ir, state.sandboxBoolValues, nextNums),
            )
        }
    }

    fun resetSandboxControls() {
        _uiState.update { state ->
            val ir = state.currentIr ?: return@update state
            val boolMap = LinkedHashMap<String, Boolean>()
            val numMap = LinkedHashMap<String, Float>()
            ir.simulation?.controls?.forEach { ctrl ->
                if (ctrl.type == SimulationControlType.TOGGLE) {
                    boolMap[ctrl.id] = ctrl.defaultBool
                } else {
                    numMap[ctrl.id] = ctrl.defaultNum
                }
            }
            state.copy(
                sandboxBoolValues = boolMap,
                sandboxNumValues = numMap,
                sandboxEval = WhatIfSimulator.evaluate(ir, boolMap, numMap),
            )
        }
    }

    override fun onCleared() {
        super.onCleared()
        stepJob?.cancel()
        scanTickerJob?.cancel()
        speechRecognizer?.destroy()
        speechRecognizer = null
        captureExecutor.shutdown()
    }
}
