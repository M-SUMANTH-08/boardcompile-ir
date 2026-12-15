package com.iqoo.boardcompile.ui.screens

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageCapture
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CompareArrows
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.rounded.AirplanemodeActive
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.iqoo.boardcompile.core.camera.AutoBoardCropper
import com.iqoo.boardcompile.core.compiler.BoardDiffResult
import com.iqoo.boardcompile.core.compiler.DiagnosticSeverity
import com.iqoo.boardcompile.core.compiler.EdgeCondition
import com.iqoo.boardcompile.core.compiler.GraphDiagnostic
import com.iqoo.boardcompile.core.compiler.GraphDomain
import com.iqoo.boardcompile.core.compiler.GraphIR
import com.iqoo.boardcompile.core.compiler.GraphNode
import com.iqoo.boardcompile.core.compiler.NodeType
import com.iqoo.boardcompile.core.compiler.NormalizedBBox
import com.iqoo.boardcompile.core.compiler.SandboxNodeStatus
import com.iqoo.boardcompile.core.compiler.SimulationControlType
import com.iqoo.boardcompile.core.compiler.StepRunStatus
import com.iqoo.boardcompile.core.compiler.WhatIfSimulator
import com.iqoo.boardcompile.core.compiler.hasWorkflowGraph
import com.iqoo.boardcompile.core.exam.ExamFlagManager
import com.iqoo.boardcompile.core.vision.CompilerEngineMode
import com.iqoo.boardcompile.core.vision.UniversalBoardCompiler
import com.iqoo.boardcompile.ui.components.CameraCaptureView
import com.iqoo.boardcompile.ui.components.EmeraldScanBeamOverlay
import com.iqoo.boardcompile.ui.components.ExamVaultBottomSheet
import com.iqoo.boardcompile.ui.components.FlagExamBottomSheet
import com.iqoo.boardcompile.ui.theme.OriginAmberTint
import com.iqoo.boardcompile.ui.theme.OriginAmberWarn
import com.iqoo.boardcompile.ui.theme.OriginCanvas
import com.iqoo.boardcompile.ui.theme.OriginCard
import com.iqoo.boardcompile.ui.theme.OriginHairline
import com.iqoo.boardcompile.ui.theme.OriginNavyPrimary
import com.iqoo.boardcompile.ui.theme.OriginRedBug
import com.iqoo.boardcompile.ui.theme.OriginRedTint
import com.iqoo.boardcompile.ui.theme.OriginTealActive
import com.iqoo.boardcompile.ui.theme.OriginTealTint
import com.iqoo.boardcompile.ui.theme.OriginTealVerified
import com.iqoo.boardcompile.ui.theme.OriginTextPrimary
import com.iqoo.boardcompile.ui.theme.OriginTextSecondary
import com.iqoo.boardcompile.viewmodel.AppTab
import com.iqoo.boardcompile.viewmodel.BoardCompileUiState
import com.iqoo.boardcompile.viewmodel.BoardCompileViewModel
import com.iqoo.boardcompile.viewmodel.SpeechTarget
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

@Composable
fun BoardCompileApp(
    viewModel: BoardCompileViewModel,
    hasCameraPermission: Boolean,
    hasAudioPermission: Boolean,
    hasNotificationPermission: Boolean,
    onRequestPermissions: () -> Unit,
    onRequestNotificationPermission: ((Boolean) -> Unit) -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var imageCaptureRef by remember { mutableStateOf<ImageCapture?>(null) }
    var showEndpointDialog by remember { mutableStateOf(false) }
    var draftEndpointUrl by remember(state.apiBaseUrl) { mutableStateOf(state.apiBaseUrl) }

    val galleryPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            viewModel.compileFromGallery(uri)
        }
    }

    if (showEndpointDialog) {
        AlertDialog(
            onDismissRequest = { showEndpointDialog = false },
            containerColor = OriginCard,
            title = {
                Text(
                    text = "Backend Endpoint URL",
                    color = OriginTextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Configure the Next.js /api/compile host. Zero API keys are stored in this APK.",
                        color = OriginTextSecondary,
                        fontSize = 12.sp,
                    )
                    OutlinedTextField(
                        value = draftEndpointUrl,
                        onValueChange = { draftEndpointUrl = it },
                        singleLine = true,
                        label = { Text("API Base URL") },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = OriginNavyPrimary,
                            unfocusedBorderColor = OriginHairline,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TextButton(
                        onClick = {
                            draftEndpointUrl = UniversalBoardCompiler.DEFAULT_API_BASE_URL
                        },
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = "Reset to ${UniversalBoardCompiler.DEFAULT_API_BASE_URL}",
                            color = OriginTealVerified,
                            fontSize = 11.sp,
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.updateApiBaseUrl(draftEndpointUrl)
                        showEndpointDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = OriginNavyPrimary,
                        contentColor = Color.White,
                    ),
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showEndpointDialog = false }) {
                    Text("Cancel", color = OriginTextSecondary)
                }
            },
        )
    }

    val errorWarnCount = remember(state.currentIr) {
        state.currentIr?.diagnostics?.count {
            it.severity == DiagnosticSeverity.ERROR || it.severity == DiagnosticSeverity.WARNING
        } ?: 0
    }

    if (state.showFlagExamSheet && state.activeFlagDossier != null) {
        val activeDossier = state.activeFlagDossier!!
        FlagExamBottomSheet(
            dossier = activeDossier,
            professorNote = state.professorNoteDraft,
            examDateMillis = state.examDateMillisDraft,
            leadDays = state.leadDaysDraft,
            isListeningForNote = state.isListening && state.speechTarget == SpeechTarget.PROFESSOR_NOTE,
            hasAudioPermission = hasAudioPermission,
            hasNotificationPermission = hasNotificationPermission,
            statusBanner = state.examStatusBanner,
            onProfessorNoteChange = viewModel::updateProfessorNote,
            onToggleNoteMic = {
                if (state.isListening) {
                    viewModel.stopListening()
                } else if (hasAudioPermission) {
                    viewModel.startListening(SpeechTarget.PROFESSOR_NOTE)
                } else {
                    onRequestPermissions()
                }
            },
            onExamDateSelected = viewModel::updateExamDateMillis,
            onLeadDaysSelected = viewModel::updateLeadDays,
            onPreviewAlert5s = {
                onRequestNotificationPermission {
                    viewModel.previewRecallAlert5s()
                }
            },
            onSaveAndSchedule = {
                onRequestNotificationPermission {
                    viewModel.saveAndScheduleFlaggedExam()
                }
            },
            onDismiss = viewModel::closeFlagExamSheet,
        )
    }

    if (state.showExamVaultSheet) {
        ExamVaultBottomSheet(
            flaggedExams = state.flaggedExams,
            selectedExamId = state.selectedVaultExamId,
            onSelectExam = viewModel::selectVaultExam,
            onDeleteExam = viewModel::deleteFlaggedExam,
            onDismiss = viewModel::closeExamVault,
        )
    }

    Scaffold(
        containerColor = OriginCanvas,
        topBar = {
            OriginIslandHeader(
                state = state,
                errorWarnCount = errorWarnCount,
                onToggleOfflineMode = {
                    viewModel.setOfflineOnlyMode(!state.offlineOnlyMode)
                },
                onOpenExamVault = { viewModel.openExamVault() },
                onOpenEndpointSettings = {
                    draftEndpointUrl = state.apiBaseUrl
                    showEndpointDialog = true
                },
            )
        },
        bottomBar = {
            OriginBottomBar(
                activeTab = state.activeTab,
                findingCount = errorWarnCount,
                onSelectTab = viewModel::selectTab,
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(OriginCanvas),
        ) {
            when (state.activeTab) {
                AppTab.CAPTURE -> CaptureTabScreen(
                    state = state,
                    hasCameraPermission = hasCameraPermission,
                    hasAudioPermission = hasAudioPermission,
                    onRequestPermissions = onRequestPermissions,
                    onSetZoomRatio = viewModel::setZoomRatio,
                    onZoomRangeReported = viewModel::onCameraZoomReported,
                    onFlashUnitAvailable = viewModel::onFlashUnitAvailable,
                    onImageCaptureReady = { imageCaptureRef = it },
                    onToggleTorch = viewModel::toggleTorch,
                    onToggleOfflineMode = {
                        viewModel.setOfflineOnlyMode(!state.offlineOnlyMode)
                    },
                    onToggleAutoCrop = viewModel::toggleAutoCrop,
                    onTranscriptChange = viewModel::updateTranscript,
                    onToggleListening = {
                        if (state.isListening) {
                            viewModel.stopListening()
                        } else if (hasAudioPermission) {
                            viewModel.startListening()
                        } else {
                            onRequestPermissions()
                        }
                    },
                    onSnapAndCompile = { viewModel.snapAndCompile(imageCaptureRef) },
                    onPickGallery = {
                        galleryPicker.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                        )
                    },
                    onRetryLive = { viewModel.retryLastCapturedImage(forceOffline = false) },
                    onRunOfflineMlKit = { viewModel.retryLastCapturedImage(forceOffline = true) },
                )

                AppTab.COMPILE -> CompileTabScreen(
                    state = state,
                    hasAudioPermission = hasAudioPermission,
                    onRequestPermissions = onRequestPermissions,
                    onToggleArOverlay = viewModel::toggleArOverlay,
                    onToggleAutoCrop = viewModel::toggleAutoCrop,
                    onSelectNode = viewModel::selectNode,
                    onUpdateSandboxToggle = viewModel::updateSandboxToggle,
                    onUpdateSandboxSlider = viewModel::updateSandboxSlider,
                    onResetSandbox = viewModel::resetSandboxControls,
                    onOpenFlagSheet = {
                        viewModel.openFlagExamSheet()
                        if (!hasNotificationPermission) {
                            onRequestNotificationPermission { }
                        }
                    },
                    onDismissExamBanner = viewModel::clearExamStatusBanner,
                    onRenameNode = viewModel::renameNode,
                    onTranscriptChange = viewModel::updateTranscript,
                    onToggleListening = {
                        if (state.isListening) {
                            viewModel.stopListening()
                        } else if (hasAudioPermission) {
                            viewModel.startListening()
                        } else {
                            onRequestPermissions()
                        }
                    },
                    onApplyEdit = { viewModel.applyVoiceOrTextEdit() },
                    onToggleBranch = viewModel::toggleBranchCondition,
                    onStepRun = viewModel::runStepSimulation,
                    onStepNext = viewModel::stepNext,
                    onStepReset = viewModel::resetStepSimulation,
                    onVerifySql = viewModel::verifySqlOnDevice,
                    onGoToCapture = { viewModel.selectTab(AppTab.CAPTURE) },
                )

                AppTab.BOARD_DIFF -> BoardDiffTabScreen(
                    state = state,
                    hasAudioPermission = hasAudioPermission,
                    onRequestPermissions = onRequestPermissions,
                    onTranscriptChange = viewModel::updateTranscript,
                    onToggleListening = {
                        if (state.isListening) {
                            viewModel.stopListening()
                        } else if (hasAudioPermission) {
                            viewModel.startListening()
                        } else {
                            onRequestPermissions()
                        }
                    },
                    onApplyEdit = { viewModel.applyVoiceOrTextEdit() },
                    onGoToCapture = { viewModel.selectTab(AppTab.CAPTURE) },
                )

                AppTab.SILICON -> SiliconTabScreen(
                    state = state,
                    onRefreshTelemetry = viewModel::refreshTelemetry,
                )
            }
        }
    }
}

@Composable
private fun OriginIslandHeader(
    state: BoardCompileUiState,
    errorWarnCount: Int,
    onToggleOfflineMode: () -> Unit,
    onOpenExamVault: () -> Unit,
    onOpenEndpointSettings: () -> Unit,
) {
    val ir = state.currentIr
    val (islandLabel, dotColor) = when {
        state.isListening -> "Listening..." to Color(0xFF14B8A6)
        state.isCapturing -> "Capturing & Cropping..." to Color(0xFF14B8A6)
        state.isCompiling -> state.scanPhaseLabel to Color(0xFF14B8A6)
        state.compileError != null -> "Compile Error" to OriginRedBug
        ir != null && state.isCloudFailover ->
            "Cloud Busy · ML Kit · ${ir.domain.displayLabel}" to OriginAmberWarn
        ir != null && errorWarnCount > 0 ->
            "$errorWarnCount Finding(s) · ${ir.domain.displayLabel}" to OriginRedBug
        ir != null -> "Compiled · ${ir.domain.displayLabel}" to Color(0xFF10B981)
        else -> "Ready · Point & Snap" to Color(0xFF94A3B8)
    }

    val animatedDot by animateColorAsState(targetValue = dotColor, label = "islandDot")
    val effectiveOffline =
        state.offlineOnlyMode || state.telemetry.isAirplaneMode || !state.telemetry.isNetworkConnected

    Surface(color = OriginCard, tonalElevation = 0.dp) {
        Column(modifier = Modifier.fillMaxWidth().statusBarsPadding()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(OriginNavyPrimary),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Memory,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(15.dp),
                        )
                    }

                    // Origin Island Capsule
                    Row(
                        modifier = Modifier
                            .animateContentSize()
                            .clip(CircleShape)
                            .background(OriginNavyPrimary)
                            .padding(horizontal = 11.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(animatedDot),
                        )
                        Text(
                            text = islandLabel,
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    val savedCount = state.flaggedExams.size
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (savedCount > 0) OriginTealTint else OriginCanvas)
                            .border(
                                1.dp,
                                if (savedCount > 0) OriginTealVerified.copy(alpha = 0.35f) else OriginHairline,
                                CircleShape,
                            )
                            .clickable { onOpenExamVault() }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Bookmarks,
                            contentDescription = "Open Exam Vault",
                            tint = if (savedCount > 0) OriginTealVerified else OriginNavyPrimary,
                            modifier = Modifier.size(12.dp),
                        )
                        Text(
                            text = if (savedCount > 0) "Vault $savedCount" else "Vault",
                            color = if (savedCount > 0) OriginTealVerified else OriginNavyPrimary,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }

                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (effectiveOffline) OriginTealTint else OriginCanvas)
                            .border(
                                1.dp,
                                if (effectiveOffline) OriginTealVerified.copy(alpha = 0.35f) else OriginHairline,
                                CircleShape,
                            )
                            .clickable { onToggleOfflineMode() }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = when {
                                state.telemetry.isAirplaneMode -> Icons.Rounded.AirplanemodeActive
                                effectiveOffline -> Icons.Rounded.WifiOff
                                else -> Icons.Rounded.Cloud
                            },
                            contentDescription = null,
                            tint = if (effectiveOffline) OriginTealVerified else OriginNavyPrimary,
                            modifier = Modifier.size(12.dp),
                        )
                        Text(
                            text = if (effectiveOffline) "ML Kit" else "Live",
                            color = if (effectiveOffline) OriginTealVerified else OriginNavyPrimary,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }

                    IconButton(
                        onClick = onOpenEndpointSettings,
                        modifier = Modifier.size(28.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = "Backend Endpoint Settings",
                            tint = OriginTextSecondary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
            HorizontalDivider(thickness = 1.dp, color = OriginHairline)
        }
    }
}

@Composable
private fun OriginBottomBar(
    activeTab: AppTab,
    findingCount: Int,
    onSelectTab: (AppTab) -> Unit,
) {
    Surface(color = OriginCard) {
        Column {
            HorizontalDivider(thickness = 1.dp, color = OriginHairline)
            NavigationBar(containerColor = OriginCard, tonalElevation = 0.dp) {
                val itemColors = NavigationBarItemDefaults.colors(
                    selectedIconColor = OriginNavyPrimary,
                    selectedTextColor = OriginNavyPrimary,
                    indicatorColor = OriginNavyPrimary.copy(alpha = 0.1f),
                    unselectedIconColor = OriginTextSecondary,
                    unselectedTextColor = OriginTextSecondary,
                )

                NavigationBarItem(
                    selected = activeTab == AppTab.CAPTURE,
                    onClick = { onSelectTab(AppTab.CAPTURE) },
                    icon = { Icon(Icons.Rounded.CameraAlt, contentDescription = "Capture") },
                    label = { Text("Capture", fontSize = 11.sp) },
                    colors = itemColors,
                )

                NavigationBarItem(
                    selected = activeTab == AppTab.COMPILE,
                    onClick = { onSelectTab(AppTab.COMPILE) },
                    icon = {
                        BadgedBox(
                            badge = {
                                if (findingCount > 0) {
                                    Badge(
                                        containerColor = OriginRedBug,
                                        contentColor = Color.White,
                                    ) {
                                        Text(findingCount.toString(), fontSize = 9.sp)
                                    }
                                }
                            },
                        ) {
                            Icon(Icons.Rounded.Code, contentDescription = "Compile")
                        }
                    },
                    label = { Text("Compile", fontSize = 11.sp) },
                    colors = itemColors,
                )

                NavigationBarItem(
                    selected = activeTab == AppTab.BOARD_DIFF,
                    onClick = { onSelectTab(AppTab.BOARD_DIFF) },
                    icon = {
                        Icon(
                            Icons.AutoMirrored.Rounded.CompareArrows,
                            contentDescription = "BoardDiff",
                        )
                    },
                    label = { Text("BoardDiff", fontSize = 11.sp) },
                    colors = itemColors,
                )

                NavigationBarItem(
                    selected = activeTab == AppTab.SILICON,
                    onClick = { onSelectTab(AppTab.SILICON) },
                    icon = { Icon(Icons.Rounded.Memory, contentDescription = "Silicon") },
                    label = { Text("Silicon", fontSize = 11.sp) },
                    colors = itemColors,
                )
            }
        }
    }
}

@Composable
private fun CaptureTabScreen(
    state: BoardCompileUiState,
    hasCameraPermission: Boolean,
    hasAudioPermission: Boolean,
    onRequestPermissions: () -> Unit,
    onSetZoomRatio: (Float) -> Unit,
    onZoomRangeReported: (Float, Float, Float) -> Unit,
    onFlashUnitAvailable: (Boolean) -> Unit,
    onImageCaptureReady: (ImageCapture?) -> Unit,
    onToggleTorch: () -> Unit,
    onToggleOfflineMode: () -> Unit,
    onToggleAutoCrop: () -> Unit,
    onTranscriptChange: (String) -> Unit,
    onToggleListening: () -> Unit,
    onSnapAndCompile: () -> Unit,
    onPickGallery: () -> Unit,
    onRetryLive: () -> Unit,
    onRunOfflineMlKit: () -> Unit,
) {
    val isBusy = state.isCapturing || state.isCompiling
    val effectiveOffline =
        state.offlineOnlyMode || state.telemetry.isAirplaneMode || !state.telemetry.isNetworkConnected

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        OriginCardBox {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Whiteboard Viewfinder",
                        color = OriginTextPrimary,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp,
                    )
                    Text(
                        text = "Tap to focus · Pinch or select ${"%.1f".format(state.appliedZoomRatio)}x",
                        color = OriginTextSecondary,
                        fontSize = 11.sp,
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    // 1x / 2x / 3x Zoom Pills
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(OriginCanvas)
                            .border(1.dp, OriginHairline, CircleShape)
                            .padding(2.dp),
                    ) {
                        listOf(1.0f to "1x", 2.0f to "2x", 3.0f to "3x").forEach { (ratio, label) ->
                            val selected = abs(state.zoomRatio - ratio) < 0.35f
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(if (selected) OriginNavyPrimary else Color.Transparent)
                                    .clickable { onSetZoomRatio(ratio) }
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                            ) {
                                Text(
                                    text = label,
                                    color = if (selected) Color.White else OriginTextSecondary,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }

                    // Torch toggle for dim rooms
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(if (state.torchEnabled) OriginTealTint else OriginCanvas)
                            .border(
                                1.dp,
                                if (state.torchEnabled) OriginTealVerified else OriginHairline,
                                CircleShape,
                            )
                            .clickable(enabled = state.hasFlashUnit) { onToggleTorch() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (state.torchEnabled) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff,
                            contentDescription = "Toggle Torch",
                            tint = when {
                                !state.hasFlashUnit -> OriginTextSecondary.copy(alpha = 0.4f)
                                state.torchEnabled -> OriginTealVerified
                                else -> OriginNavyPrimary
                            },
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            val activeScanBitmap = if (isBusy) state.scanningPreviewBitmap else null

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(4f / 4.2f),
            ) {
                CameraCaptureView(
                    hasCameraPermission = hasCameraPermission,
                    zoomRatio = state.zoomRatio,
                    torchEnabled = state.torchEnabled,
                    isScanning = isBusy && activeScanBitmap == null,
                    scanPhaseLabel = if (state.isCapturing) "Capturing photo..." else state.scanPhaseLabel,
                    onRequestCameraPermission = onRequestPermissions,
                    onZoomChangeRequest = onSetZoomRatio,
                    onZoomRangeReported = onZoomRangeReported,
                    onFlashUnitAvailable = onFlashUnitAvailable,
                    onImageCaptureReady = onImageCaptureReady,
                    modifier = Modifier.fillMaxSize(),
                )

                if (activeScanBitmap != null) {
                    Image(
                        bitmap = activeScanBitmap.asImageBitmap(),
                        contentDescription = "Scanning selected or snapped board",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color(0xFF0F172A)),
                    )
                    EmeraldScanBeamOverlay(
                        visible = true,
                        phaseLabel = state.scanPhaseLabel,
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(16.dp)),
                    )
                }

                // Engine status pill overlaid neatly at top-left inside viewfinder
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(10.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.55f))
                        .clickable { onToggleOfflineMode() }
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = if (effectiveOffline) "Offline ML Kit OCR" else "Online Live Vision",
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                // Auto-Crop ON / Full Frame pill chip at top-right inside viewfinder
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(10.dp)
                        .clip(CircleShape)
                        .background(
                            if (state.autoCropEnabled) {
                                OriginTealVerified.copy(alpha = 0.9f)
                            } else {
                                Color.Black.copy(alpha = 0.55f)
                            },
                        )
                        .clickable { onToggleAutoCrop() }
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Crop,
                        contentDescription = "Toggle Auto-Crop",
                        tint = Color.White,
                        modifier = Modifier.size(12.dp),
                    )
                    Text(
                        text = if (state.autoCropEnabled) "Auto-Crop: ON" else "Full Frame",
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Primary 1-tap button
            Button(
                onClick = onSnapAndCompile,
                enabled = hasCameraPermission && !isBusy,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = OriginNavyPrimary,
                    contentColor = Color.White,
                ),
                modifier = Modifier.fillMaxWidth().height(46.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.CameraAlt,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = when {
                        state.isCapturing -> "Capturing..."
                        state.isCompiling -> "Compiling Board..."
                        else -> "Snap & Compile"
                    },
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Secondary compact row: Gallery & Voice Override
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onPickGallery,
                    enabled = !isBusy,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PhotoLibrary,
                        contentDescription = null,
                        tint = OriginNavyPrimary,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Gallery",
                        color = OriginNavyPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                OutlinedButton(
                    onClick = onToggleListening,
                    enabled = !isBusy,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = if (state.isListening) OriginTealTint else OriginCard,
                        contentColor = if (state.isListening) OriginTealVerified else OriginNavyPrimary,
                    ),
                    modifier = Modifier.weight(1.2f),
                ) {
                    Icon(
                        imageVector = if (state.isListening) Icons.Rounded.Stop else Icons.Rounded.Mic,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = when {
                            state.isListening -> "Stop Mic"
                            hasAudioPermission -> "Voice Override"
                            else -> "Grant Mic"
                        },
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }

        // Optional Voice/Text Note before snapping
        OriginCardBox {
            Text(
                text = "Optional Voice / Text Context",
                color = OriginTextPrimary,
                fontWeight = FontWeight.SemiBold,
                fontSize = 12.sp,
            )
            Spacer(modifier = Modifier.height(6.dp))
            OutlinedTextField(
                value = state.transcript,
                onValueChange = onTranscriptChange,
                modifier = Modifier.fillMaxWidth(),
                minLines = 1,
                maxLines = 2,
                placeholder = {
                    Text(
                        text = "Speak or type extra instructions bundled with Snap or Gallery...",
                        fontSize = 11.sp,
                        color = OriginTextSecondary,
                    )
                },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = OriginNavyPrimary,
                    unfocusedBorderColor = OriginHairline,
                    focusedContainerColor = OriginCard,
                    unfocusedContainerColor = OriginCanvas,
                ),
                shape = RoundedCornerShape(10.dp),
            )
            if (state.interimTranscript.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Hearing: \"${state.interimTranscript}\"",
                    color = OriginTealVerified,
                    fontSize = 11.sp,
                )
            }
            state.speechError?.let { err ->
                Spacer(modifier = Modifier.height(4.dp))
                Text(text = err, color = OriginRedBug, fontSize = 11.sp)
            }
        }

        // Explicit Error Banner (never disguised as fake output)
        state.compileError?.let { err ->
            OriginCardBox(
                borderColor = OriginRedBug.copy(alpha = 0.4f),
                containerColor = OriginRedTint,
            ) {
                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Error,
                        contentDescription = null,
                        tint = OriginRedBug,
                        modifier = Modifier.size(18.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Compilation Failed",
                            color = Color(0xFF991B1B),
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.sp,
                        )
                        Text(
                            text = err,
                            color = Color(0xFF7F1D1D),
                            fontSize = 11.sp,
                        )
                    }
                }
                if (state.capturedImage != null && !isBusy) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onRetryLive,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = OriginRedBug,
                                contentColor = Color.White,
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Text("Retry Live", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        }
                        OutlinedButton(
                            onClick = onRunOfflineMlKit,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Text(
                                "Use Offline ML Kit",
                                color = OriginNavyPrimary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CompileTabScreen(
    state: BoardCompileUiState,
    hasAudioPermission: Boolean,
    onRequestPermissions: () -> Unit,
    onToggleArOverlay: () -> Unit,
    onToggleAutoCrop: () -> Unit,
    onSelectNode: (String?) -> Unit,
    onUpdateSandboxToggle: (String, Boolean) -> Unit,
    onUpdateSandboxSlider: (String, Float) -> Unit,
    onResetSandbox: () -> Unit,
    onOpenFlagSheet: () -> Unit,
    onDismissExamBanner: () -> Unit,
    onRenameNode: (String, String) -> Unit,
    onTranscriptChange: (String) -> Unit,
    onToggleListening: () -> Unit,
    onApplyEdit: () -> Unit,
    onToggleBranch: (Boolean) -> Unit,
    onStepRun: () -> Unit,
    onStepNext: () -> Unit,
    onStepReset: () -> Unit,
    onVerifySql: () -> Unit,
    onGoToCapture: () -> Unit,
) {
    val ir = state.currentIr
    if (ir == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            contentAlignment = Alignment.Center,
        ) {
            OriginCardBox {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CameraAlt,
                        contentDescription = null,
                        tint = OriginNavyPrimary,
                        modifier = Modifier.size(34.dp),
                    )
                    Text(
                        text = "Ready — Point & Snap Any Board",
                        color = OriginTextPrimary,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp,
                    )
                    Text(
                        text = "Zero static diagrams are preloaded. Snap a whiteboard or pick a photo from Gallery to extract its universal GraphIR across Biology, Business, Software, Databases, or Math.",
                        color = OriginTextSecondary,
                        fontSize = 12.sp,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Button(
                        onClick = onGoToCapture,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = OriginNavyPrimary,
                            contentColor = Color.White,
                        ),
                    ) {
                        Text("Open Scanner", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
        return
    }

    var editingNode by remember { mutableStateOf<GraphNode?>(null) }
    var draftNodeName by remember { mutableStateOf("") }

    editingNode?.let { node ->
        AlertDialog(
            onDismissRequest = { editingNode = null },
            containerColor = OriginCard,
            title = {
                Text(
                    text = "Rename Node (${node.id})",
                    color = OriginTextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            },
            text = {
                OutlinedTextField(
                    value = draftNodeName,
                    onValueChange = { draftNodeName = it },
                    singleLine = true,
                    label = { Text("Node label") },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = OriginNavyPrimary,
                        unfocusedBorderColor = OriginHairline,
                    ),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onRenameNode(node.id, draftNodeName)
                        editingNode = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = OriginNavyPrimary,
                        contentColor = Color.White,
                    ),
                ) {
                    Text("Save & Re-Lint")
                }
            },
            dismissButton = {
                TextButton(onClick = { editingNode = null }) {
                    Text("Cancel", color = OriginTextSecondary)
                }
            },
        )
    }

    val showWorkflowGraph = remember(ir) { hasWorkflowGraph(ir) }
    val isFormulaDomain = ir.domain == GraphDomain.MATH ||
        ir.domain == GraphDomain.PHYSICS ||
        ir.domain == GraphDomain.ENGINEERING
    val isEquationSheetLayout = isFormulaDomain || !showWorkflowGraph

    val capturedBoardArSection: @Composable () -> Unit = {
        state.capturedImage?.let { captured ->
            val showCropped = state.autoCropEnabled && captured.trimmedPercent > 0
            val activeBitmap = if (showCropped) captured.croppedBitmap else captured.originalBitmap

            OriginCardBox {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Captured Board & AR Overlay",
                            color = OriginTextPrimary,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                        )
                        Text(
                            text = if (showCropped) {
                                "Auto-Cropped · Trimmed ${captured.trimmedPercent}% · ${activeBitmap.width}×${activeBitmap.height}"
                            } else {
                                "Full Frame · ${activeBitmap.width}×${activeBitmap.height} · Tap box to inspect"
                            },
                            color = OriginTextSecondary,
                            fontSize = 11.sp,
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (captured.trimmedPercent > 0) {
                            Row(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(if (state.autoCropEnabled) OriginTealTint else OriginCanvas)
                                    .border(
                                        1.dp,
                                        if (state.autoCropEnabled) OriginTealVerified.copy(alpha = 0.35f) else OriginHairline,
                                        CircleShape,
                                    )
                                    .clickable { onToggleAutoCrop() }
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Crop,
                                    contentDescription = "Toggle Auto-Crop",
                                    tint = if (state.autoCropEnabled) OriginTealVerified else OriginNavyPrimary,
                                    modifier = Modifier.size(12.dp),
                                )
                                Text(
                                    text = if (state.autoCropEnabled) {
                                        "Trimmed ${captured.trimmedPercent}%"
                                    } else {
                                        "Full Frame"
                                    },
                                    color = if (state.autoCropEnabled) OriginTealVerified else OriginNavyPrimary,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }

                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(if (state.arOverlayEnabled) OriginTealTint else OriginCanvas)
                                .border(
                                    1.dp,
                                    if (state.arOverlayEnabled) OriginTealVerified.copy(alpha = 0.35f) else OriginHairline,
                                    CircleShape,
                                )
                                .clickable { onToggleArOverlay() }
                                .padding(horizontal = 9.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = if (state.arOverlayEnabled) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                                contentDescription = "Toggle AR Overlay",
                                tint = if (state.arOverlayEnabled) OriginTealVerified else OriginTextSecondary,
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = "AR",
                                color = if (state.arOverlayEnabled) OriginTealVerified else OriginTextSecondary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Box(modifier = Modifier.fillMaxWidth()) {
                    Crossfade(
                        targetState = showCropped,
                        animationSpec = tween(durationMillis = 240),
                        label = "autoCropCrossfade",
                    ) { croppedMode ->
                        val bmp = if (croppedMode) captured.croppedBitmap else captured.originalBitmap
                        val regionMap = if (state.compiledWithAutoCrop && !croppedMode) {
                            captured.cropRegion
                        } else {
                            null
                        }
                        CapturedBoardArOverlay(
                            bitmap = bmp,
                            nodes = ir.nodes,
                            diagnostics = ir.diagnostics,
                            arEnabled = state.arOverlayEnabled,
                            selectedNodeId = state.selectedNodeId,
                            cropRegionToFull = regionMap,
                            onNodeSelected = { tappedNode ->
                                onSelectNode(tappedNode.id)
                            },
                        )
                    }

                    EmeraldScanBeamOverlay(
                        visible = state.isCompiling,
                        phaseLabel = state.scanPhaseLabel,
                        modifier = Modifier.matchParentSize(),
                    )
                }
            }
        }
    }

    // 2. Domain, Engine Badge, Flag Button, Title & Summary Card
    val domainFlagHeaderSection: @Composable () -> Unit = {
        val isFlaggedInVault = remember(ir, state.flaggedExams) {
            val sig = ExamFlagManager.boardSignatureId(ir)
            state.flaggedExams.any { it.id == sig }
        }
        OriginCardBox {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(OriginTealTint)
                            .border(1.dp, OriginTealVerified.copy(alpha = 0.3f), CircleShape)
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    ) {
                        Text(
                            text = ir.domain.name,
                            color = OriginTealVerified,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(OriginNavyPrimary)
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    ) {
                        Text(
                            text = "v${ir.version}",
                            color = Color.White,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (isFlaggedInVault) OriginTealTint else OriginCanvas)
                            .border(
                                1.dp,
                                if (isFlaggedInVault) OriginTealVerified.copy(alpha = 0.4f) else OriginHairline,
                                CircleShape,
                            )
                            .clickable { onOpenFlagSheet() }
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = if (isFlaggedInVault) Icons.Filled.Flag else Icons.Outlined.Flag,
                            contentDescription = "Flag for Exam Recall",
                            tint = if (isFlaggedInVault) OriginTealVerified else OriginNavyPrimary,
                            modifier = Modifier.size(12.dp),
                        )
                        Text(
                            text = if (isFlaggedInVault) "Flagged" else "Flag",
                            color = if (isFlaggedInVault) OriginTealVerified else OriginNavyPrimary,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }

                if (state.isCloudFailover) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(OriginAmberTint)
                            .border(1.dp, OriginAmberWarn.copy(alpha = 0.4f), CircleShape)
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    ) {
                        Text(
                            text = state.activeEngineBadge,
                            color = Color(0xFF92400E),
                            fontSize = 9.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else {
                    Text(
                        text = state.activeEngineBadge,
                        color = if (state.lastEngineMode == CompilerEngineMode.OFFLINE_ML_KIT) OriginTealVerified else OriginTextSecondary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            state.selectedNodeId?.let { selId ->
                val selNode = ir.nodes.firstOrNull { it.id == selId }
                if (selNode != null) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(OriginNavyPrimary.copy(alpha = 0.08f))
                            .border(1.dp, OriginNavyPrimary.copy(alpha = 0.25f), CircleShape)
                            .clickable { onSelectNode(null) }
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Text(
                            text = "Focus: ${selNode.label}",
                            color = OriginNavyPrimary,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Clear Selection",
                            tint = OriginNavyPrimary,
                            modifier = Modifier.size(12.dp),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = ir.title,
                color = OriginTextPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
            )

            if (ir.summary.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = ir.summary,
                    color = OriginTextSecondary,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                )
            }

            if (ir.spokenOverrideApplied.isNotBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(OriginTealTint)
                        .border(1.dp, OriginTealVerified.copy(alpha = 0.25f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = "Applied Edit: ${ir.spokenOverrideApplied}",
                        color = OriginTealVerified,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }
    }

    // 3. Inline Voice / Text Edit Bar (vN -> vN+1)
    val voiceEditSection: @Composable () -> Unit = {
        OriginCardBox {
            Text(
                text = "Voice / Text Edit (v${ir.version} → v${ir.version + 1})",
                color = OriginTextPrimary,
                fontWeight = FontWeight.SemiBold,
                fontSize = 12.sp,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                IconButton(
                    onClick = {
                        if (state.isListening) {
                            onToggleListening()
                        } else if (hasAudioPermission) {
                            onToggleListening()
                        } else {
                            onRequestPermissions()
                        }
                    },
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (state.isListening) OriginTealVerified else OriginCanvas)
                        .border(1.dp, OriginHairline, RoundedCornerShape(10.dp)),
                ) {
                    Icon(
                        imageVector = if (state.isListening) Icons.Rounded.Stop else Icons.Rounded.Mic,
                        contentDescription = "Dictate edit",
                        tint = if (state.isListening) Color.White else OriginNavyPrimary,
                        modifier = Modifier.size(18.dp),
                    )
                }

                OutlinedTextField(
                    value = state.transcript,
                    onValueChange = onTranscriptChange,
                    singleLine = true,
                    placeholder = {
                        Text(
                            text = "e.g. Add Step 3 Regeneration of RuBP",
                            fontSize = 11.sp,
                            color = OriginTextSecondary,
                        )
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = OriginNavyPrimary,
                        unfocusedBorderColor = OriginHairline,
                        focusedContainerColor = OriginCard,
                        unfocusedContainerColor = OriginCanvas,
                    ),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f),
                )

                Button(
                    onClick = onApplyEdit,
                    enabled = state.transcript.isNotBlank() && !state.isCompiling,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = OriginNavyPrimary,
                        contentColor = Color.White,
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Send,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (state.isCompiling) "..." else "Apply",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            state.compileError?.let { err ->
                Spacer(modifier = Modifier.height(6.dp))
                Text(text = err, color = OriginRedBug, fontSize = 11.sp)
            }
        }
    }

    // 4. Diagnostics Card
    val diagnosticsSection: @Composable () -> Unit = {
        val errorCount = ir.diagnostics.count { it.severity == DiagnosticSeverity.ERROR }
        val warnCount = ir.diagnostics.count { it.severity == DiagnosticSeverity.WARNING }
        OriginCardBox(
            borderColor = when {
                errorCount > 0 -> OriginRedBug.copy(alpha = 0.35f)
                warnCount > 0 -> OriginAmberWarn.copy(alpha = 0.35f)
                else -> OriginTealVerified.copy(alpha = 0.35f)
            },
            containerColor = when {
                errorCount > 0 -> OriginRedTint
                warnCount > 0 -> OriginAmberTint
                else -> OriginTealTint
            },
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = when {
                            errorCount > 0 -> Icons.Rounded.Error
                            warnCount > 0 -> Icons.Rounded.Warning
                            else -> Icons.Rounded.CheckCircle
                        },
                        contentDescription = null,
                        tint = when {
                            errorCount > 0 -> OriginRedBug
                            warnCount > 0 -> OriginAmberWarn
                            else -> OriginTealVerified
                        },
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = if (ir.diagnostics.isEmpty()) {
                            "Verified Clean · 0 Issues"
                        } else {
                            "${ir.diagnostics.size} Diagnostic Finding(s)"
                        },
                        color = when {
                            errorCount > 0 -> Color(0xFF991B1B)
                            warnCount > 0 -> Color(0xFF92400E)
                            else -> OriginTealVerified
                        },
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp,
                    )
                }
            }

            if (ir.diagnostics.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ir.diagnostics.forEach { diag ->
                        val badgeColor = when (diag.severity) {
                            DiagnosticSeverity.ERROR -> OriginRedBug
                            DiagnosticSeverity.WARNING -> OriginAmberWarn
                            DiagnosticSeverity.INFO -> OriginNavyPrimary
                        }
                        val textColor = when (diag.severity) {
                            DiagnosticSeverity.ERROR -> Color(0xFF991B1B)
                            DiagnosticSeverity.WARNING -> Color(0xFF92400E)
                            DiagnosticSeverity.INFO -> OriginTextPrimary
                        }
                        val isFocusDiag = state.selectedNodeId != null && diag.nodeIds.contains(state.selectedNodeId)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (isFocusDiag) OriginNavyPrimary.copy(alpha = 0.05f) else OriginCard)
                                .border(
                                    width = if (isFocusDiag) 1.5.dp else 1.dp,
                                    color = if (isFocusDiag) OriginNavyPrimary else badgeColor.copy(alpha = 0.25f),
                                    shape = RoundedCornerShape(10.dp),
                                )
                                .padding(10.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = diag.code,
                                    color = badgeColor,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                                if (diag.nodeIds.isNotEmpty()) {
                                    Text(
                                        text = diag.nodeIds.joinToString(" ") { "#$it" },
                                        color = OriginTextSecondary,
                                        fontSize = 10.sp,
                                        fontFamily = FontFamily.Monospace,
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = diag.message,
                                color = textColor,
                                fontSize = 11.sp,
                                lineHeight = 16.sp,
                            )
                        }
                    }
                }
            }
        }
    }

    // 5+6. Domain-Adaptive Workflow Topology & Step-Run (hidden cleanly for equation sheets)
    val workflowSection: @Composable () -> Unit = {
        if (showWorkflowGraph) {
            OriginCardBox {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column {
                        Text(
                            text = "Compiled Graph Topology",
                            color = OriginTextPrimary,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                        )
                        Text(
                            text = "Tap any node to rename · ${ir.nodes.size} nodes, ${ir.edges.size} edges",
                            color = OriginTextSecondary,
                            fontSize = 11.sp,
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                LayeredGraphCanvas(
                    ir = ir,
                    activeNodeId = state.stepRun.currentNodeId,
                    selectedNodeId = state.selectedNodeId,
                    visitedNodeIds = state.stepRun.visitedNodeIds,
                    onNodeTapped = { node ->
                        onSelectNode(node.id)
                        editingNode = node
                        draftNodeName = node.label
                    },
                )

                Spacer(modifier = Modifier.height(8.dp))

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ir.nodes.forEach { node ->
                        val isActive = state.stepRun.currentNodeId == node.id
                        val isSelected = state.selectedNodeId == node.id
                        val sandboxStatus = state.sandboxEval?.nodeStatuses?.get(node.id)
                        val diagSeverity = ir.diagnostics
                            .filter { it.nodeIds.contains(node.id) }
                            .minByOrNull { it.severity.ordinal }
                            ?.severity
                        val chipBg = when {
                            isSelected -> OriginNavyPrimary.copy(alpha = 0.1f)
                            sandboxStatus == SandboxNodeStatus.STALLED -> OriginRedTint
                            sandboxStatus == SandboxNodeStatus.BOTTLENECK -> OriginAmberTint
                            isActive -> OriginTealActive
                            diagSeverity == DiagnosticSeverity.ERROR -> OriginRedTint
                            diagSeverity == DiagnosticSeverity.WARNING -> OriginAmberTint
                            else -> OriginCanvas
                        }
                        val chipBorder = when {
                            isSelected -> OriginNavyPrimary
                            sandboxStatus == SandboxNodeStatus.STALLED -> OriginRedBug
                            sandboxStatus == SandboxNodeStatus.BOTTLENECK -> OriginAmberWarn
                            isActive -> OriginTealVerified
                            diagSeverity == DiagnosticSeverity.ERROR -> OriginRedBug.copy(alpha = 0.45f)
                            diagSeverity == DiagnosticSeverity.WARNING -> OriginAmberWarn.copy(alpha = 0.45f)
                            else -> OriginHairline
                        }
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(chipBg)
                                .border(1.dp, chipBorder, CircleShape)
                                .clickable {
                                    editingNode = node
                                    draftNodeName = node.label
                                }
                                .padding(horizontal = 9.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = null,
                                tint = OriginNavyPrimary,
                                modifier = Modifier.size(11.dp),
                            )
                            Text(
                                text = node.label,
                                color = OriginTextPrimary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }
            }

            // 6. Collapsible Step-Run Walkthrough (Progressive Disclosure)
            val hasDecisions = ir.nodes.any { it.type == NodeType.DECISION }
            var stepRunExpanded by remember(ir.title, ir.version) {
                mutableStateOf(state.stepRun.trace.isNotEmpty())
            }
            OriginCardBox {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { stepRunExpanded = !stepRunExpanded },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Step-Run Simulator",
                            color = OriginTextPrimary,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                        )
                        Text(
                            text = state.stepRun.statusMessage,
                            color = if (state.stepRun.status == StepRunStatus.HALTED_LOOP ||
                                state.stepRun.status == StepRunStatus.ERROR
                            ) {
                                OriginRedBug
                            } else {
                                OriginTextSecondary
                            },
                            fontSize = 11.sp,
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = if (stepRunExpanded) "Hide" else "Run",
                            color = OriginNavyPrimary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Icon(
                            imageVector = if (stepRunExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = "Toggle Step-Run Simulator",
                            tint = OriginTextSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }

                AnimatedVisibility(visible = stepRunExpanded) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Spacer(modifier = Modifier.height(8.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Branch Policy:",
                                color = OriginTextSecondary,
                                fontSize = 11.sp,
                            )
                            Row(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(OriginCanvas)
                                    .border(1.dp, OriginHairline, CircleShape)
                                    .padding(2.dp),
                            ) {
                                listOf(
                                    true to (if (hasDecisions) "True" else "Path A"),
                                    false to (if (hasDecisions) "False" else "Path B"),
                                ).forEach { (isTrue, label) ->
                                    val selected = state.branchCondition == isTrue
                                    Box(
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(
                                                if (!selected) Color.Transparent
                                                else if (isTrue) OriginTealVerified
                                                else OriginNavyPrimary,
                                            )
                                            .clickable { onToggleBranch(isTrue) }
                                            .padding(horizontal = 9.dp, vertical = 4.dp),
                                    ) {
                                        Text(
                                            text = label,
                                            color = if (selected) Color.White else OriginTextSecondary,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Button(
                                onClick = onStepRun,
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (state.isAutoStepping) OriginTealVerified else OriginNavyPrimary,
                                    contentColor = Color.White,
                                ),
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(
                                    imageVector = if (state.isAutoStepping) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (state.isAutoStepping) "Pause" else "Step Run",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }

                            OutlinedButton(
                                onClick = onStepNext,
                                enabled = state.stepRun.status == StepRunStatus.RUNNING,
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.SkipNext,
                                    contentDescription = "Next Step",
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Next", fontSize = 12.sp)
                            }

                            IconButton(onClick = onStepReset) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = "Reset Step Run",
                                    tint = OriginTextSecondary,
                                )
                            }
                        }

                        if (state.stepRun.trace.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(OriginCanvas)
                                    .border(1.dp, OriginHairline, RoundedCornerShape(10.dp))
                                    .padding(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                state.stepRun.trace.takeLast(5).forEach { entry ->
                                    Text(
                                        text = "#${entry.step}  ${entry.note}",
                                        color = OriginTextPrimary,
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // 7. Formula & Derivation Solver Card (Math / Physics / Engineering / Equation sheets)
    val formulaSolverSection: @Composable () -> Unit = {
        if (isFormulaDomain || (!showWorkflowGraph && (ir.equations.isNotEmpty() || ir.nodes.isNotEmpty()))) {
            val errorNodeSet = remember(ir.diagnostics) {
                ir.diagnostics
                    .filter { it.severity == DiagnosticSeverity.ERROR }
                    .flatMap { it.nodeIds }
                    .toSet()
            }
            val parsedVars = remember(ir.nodes, ir.equations) {
                (ir.nodes.map { it.label } + ir.equations)
                    .filter { txt ->
                        Regex("""^[A-Za-z_][A-Za-z0-9_()\s]{0,16}\s*=\s*.+$""").matches(txt.trim())
                    }
                    .distinct()
                    .take(8)
            }

            OriginCardBox {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lightbulb,
                            contentDescription = null,
                            tint = OriginTealVerified,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "Formula & Derivation Solver",
                            color = OriginTextPrimary,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                        )
                    }
                    Text(
                        text = "${ir.equations.size} eq · ${ir.nodes.size} steps",
                        color = OriginTextSecondary,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                }

                if (ir.equations.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        ir.equations.forEachIndexed { idx, eq ->
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(OriginCanvas)
                                    .border(1.dp, OriginHairline, RoundedCornerShape(10.dp))
                                    .horizontalScroll(rememberScrollState())
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                            ) {
                                Text(
                                    text = "Eq ${idx + 1}: $eq",
                                    color = OriginNavyPrimary,
                                    fontSize = 12.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                }

                if (parsedVars.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Extracted Variables & Constants",
                        color = OriginTextSecondary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        parsedVars.forEach { vStr ->
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(OriginTealTint)
                                    .border(1.dp, OriginTealVerified.copy(alpha = 0.28f), RoundedCornerShape(8.dp))
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                            ) {
                                Text(
                                    text = vStr,
                                    color = OriginNavyPrimary,
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                    }
                }

                if (ir.nodes.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Step-by-Step Verification",
                        color = OriginTextSecondary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        ir.nodes.forEachIndexed { idx, node ->
                            val hasErr = errorNodeSet.contains(node.id)
                            val isSel = state.selectedNodeId == node.id
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        when {
                                            isSel -> OriginNavyPrimary.copy(alpha = 0.08f)
                                            hasErr -> OriginRedTint
                                            else -> OriginCanvas
                                        },
                                    )
                                    .border(
                                        1.dp,
                                        when {
                                            isSel -> OriginNavyPrimary
                                            hasErr -> OriginRedBug.copy(alpha = 0.35f)
                                            else -> OriginHairline
                                        },
                                        RoundedCornerShape(10.dp),
                                    )
                                    .clickable {
                                        onSelectNode(node.id)
                                        editingNode = node
                                        draftNodeName = node.label
                                    }
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = if (hasErr) Icons.Rounded.Error else Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = if (hasErr) OriginRedBug else OriginTealVerified,
                                    modifier = Modifier.size(14.dp),
                                )
                                Text(
                                    text = "${idx + 1}. ${node.label}",
                                    color = if (hasErr) Color(0xFF991B1B) else OriginTextPrimary,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.weight(1f),
                                )
                                Icon(
                                    imageVector = Icons.Rounded.Edit,
                                    contentDescription = "Edit step",
                                    tint = OriginTextSecondary,
                                    modifier = Modifier.size(12.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // 7b. Interactive What-If Sandbox Card (powered by /api/compile simulation object)
    val whatIfSandboxSection: @Composable () -> Unit = {
        val simSpec = ir.simulation
        val sandboxEval = state.sandboxEval
        if (simSpec != null && simSpec.controls.isNotEmpty() && sandboxEval != null) {
            OriginCardBox {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = null,
                            tint = OriginNavyPrimary,
                            modifier = Modifier.size(16.dp),
                        )
                        Column {
                            Text(
                                text = simSpec.title,
                                color = OriginTextPrimary,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp,
                            )
                            Text(
                                text = "Live parameter & causal What-If simulator",
                                color = OriginTextSecondary,
                                fontSize = 10.sp,
                            )
                        }
                    }

                    IconButton(
                        onClick = onResetSandbox,
                        modifier = Modifier.size(28.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Reset Sandbox",
                            tint = OriginNavyPrimary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }

                if (sandboxEval.liveMetrics.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        sandboxEval.liveMetrics.forEach { (metricName, metricVal) ->
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(OriginTealTint)
                                    .border(1.dp, OriginTealVerified.copy(alpha = 0.3f), RoundedCornerShape(10.dp))
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                            ) {
                                Text(
                                    text = metricName,
                                    color = OriginTextSecondary,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = metricVal,
                                    color = OriginNavyPrimary,
                                    fontSize = 14.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    sandboxEval.controlEvaluations.forEach { ctrlEval ->
                        val ctrl = ctrlEval.control
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(OriginCanvas)
                                .border(
                                    1.dp,
                                    when (ctrlEval.severity) {
                                        SandboxNodeStatus.STALLED -> OriginRedBug.copy(alpha = 0.4f)
                                        SandboxNodeStatus.BOTTLENECK -> OriginAmberWarn.copy(alpha = 0.45f)
                                        SandboxNodeStatus.ACTIVE -> OriginHairline
                                    },
                                    RoundedCornerShape(10.dp),
                                )
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = ctrl.label,
                                    color = OriginTextPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = ctrlEval.metricLabel,
                                    color = when (ctrlEval.severity) {
                                        SandboxNodeStatus.STALLED -> OriginRedBug
                                        SandboxNodeStatus.BOTTLENECK -> OriginAmberWarn
                                        SandboxNodeStatus.ACTIVE -> OriginTealVerified
                                    },
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                )
                            }

                            if (ctrl.type == SimulationControlType.TOGGLE) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = ctrl.impactSummary,
                                        color = OriginTextSecondary,
                                        fontSize = 10.sp,
                                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                                    )
                                    Switch(
                                        checked = ctrlEval.boolValue,
                                        onCheckedChange = { onUpdateSandboxToggle(ctrl.id, it) },
                                        colors = SwitchDefaults.colors(
                                            checkedThumbColor = Color.White,
                                            checkedTrackColor = OriginRedBug,
                                            uncheckedThumbColor = OriginNavyPrimary,
                                            uncheckedTrackColor = OriginCard,
                                        ),
                                    )
                                }
                            } else {
                                val minVal = ctrl.min ?: 0f
                                val maxVal = (ctrl.max ?: (minVal + 100f)).let { if (it > minVal) it else minVal + 100f }
                                Slider(
                                    value = ctrlEval.numValue.coerceIn(minVal, maxVal),
                                    onValueChange = { onUpdateSandboxSlider(ctrl.id, it) },
                                    valueRange = minVal..maxVal,
                                    colors = SliderDefaults.colors(
                                        thumbColor = OriginNavyPrimary,
                                        activeTrackColor = OriginTealVerified,
                                        inactiveTrackColor = OriginHairline,
                                    ),
                                )
                                if (ctrl.impactSummary.isNotBlank()) {
                                    Text(
                                        text = ctrl.impactSummary,
                                        color = OriginTextSecondary,
                                        fontSize = 10.sp,
                                    )
                                }
                            }
                        }
                    }
                }

                if (sandboxEval.alerts.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(OriginAmberTint)
                            .border(1.dp, OriginAmberWarn.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                            .padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        sandboxEval.alerts.forEach { alert ->
                            Text(
                                text = "• $alert",
                                color = Color(0xFF92400E),
                                fontSize = 10.sp,
                                lineHeight = 14.sp,
                            )
                        }
                    }
                }
            }
        }
    }

    // 7c. Key Takeaways Card (shown when non-empty and formula block didn't already consume standalone header)
    val takeawaysSection: @Composable () -> Unit = {
        if (ir.takeaways.isNotEmpty() || (!isFormulaDomain && showWorkflowGraph && ir.equations.isNotEmpty())) {
            OriginCardBox {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lightbulb,
                        contentDescription = null,
                        tint = OriginTealVerified,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = if (showWorkflowGraph && ir.equations.isNotEmpty()) {
                            "Equations & Key Takeaways"
                        } else {
                            "Key Takeaways"
                        },
                        color = OriginTextPrimary,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp,
                    )
                }

                if (showWorkflowGraph && ir.equations.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        ir.equations.forEachIndexed { idx, eq ->
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(OriginCanvas)
                                    .border(1.dp, OriginHairline, RoundedCornerShape(10.dp))
                                    .horizontalScroll(rememberScrollState())
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                            ) {
                                Text(
                                    text = "Eq ${idx + 1}: $eq",
                                    color = OriginNavyPrimary,
                                    fontSize = 12.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                    }
                }

                if (ir.takeaways.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        ir.takeaways.forEach { note ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(OriginCanvas)
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Info,
                                    contentDescription = null,
                                    tint = OriginTealVerified,
                                    modifier = Modifier.size(14.dp).padding(top = 2.dp),
                                )
                                Text(
                                    text = note,
                                    color = OriginTextPrimary,
                                    fontSize = 11.sp,
                                    lineHeight = 16.sp,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (!state.examStatusBanner.isNullOrBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(OriginTealTint)
                    .border(1.dp, OriginTealVerified.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.NotificationsActive,
                        contentDescription = null,
                        tint = OriginTealVerified,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = state.examStatusBanner,
                        color = OriginTealVerified,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                IconButton(
                    onClick = onDismissExamBanner,
                    modifier = Modifier.size(22.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Dismiss",
                        tint = OriginTealVerified,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }

        val isOfflineMathSheet = state.lastEngineMode != CompilerEngineMode.LIVE_VISION &&
            (ir.domain == GraphDomain.MATH ||
                ir.domain == GraphDomain.PHYSICS ||
                ir.domain == GraphDomain.ENGINEERING ||
                ir.diagnostics.any { it.code == "OFFLINE_MATH_PLAIN_TEXT" })

        if (isOfflineMathSheet) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(OriginAmberTint)
                    .border(1.dp, OriginAmberWarn.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Info,
                    contentDescription = null,
                    tint = Color(0xFF92400E),
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = UniversalBoardCompiler.OFFLINE_MATH_NOTICE,
                    color = Color(0xFF92400E),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    lineHeight = 16.sp,
                )
            }
        }

        // 0. 4-Stage Compiler Telemetry Strip
        val stage1Label = if (state.lastEngineMode == CompilerEngineMode.LIVE_VISION) {
            "1. Optics"
        } else {
            "1. ML Kit"
        }
        val stage1Ms = "${state.opticsOrMlKitMs ?: state.compileLatencyMs ?: 0}ms"
        val stage2Ms = "${state.graphIrMs ?: 1}ms"
        val stage3Ms = String.format(Locale.US, "%.1fms", state.linterMs ?: 0.0)
        val stage4Ms = String.format(Locale.US, "%.1fms", state.sqliteOrExamMs ?: 0.0)

        OriginCardBox {
            Text(
                text = "4-Stage Pipeline Telemetry",
                color = OriginTextSecondary,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf(
                    stage1Label to stage1Ms,
                    "2. GraphIR" to "$stage2Ms (${ir.nodes.size}n)",
                    "3. Linter" to stage3Ms,
                    "4. SQL/Exam" to stage4Ms,
                ).forEach { (stageName, timingText) ->
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(OriginCanvas)
                            .border(1.dp, OriginHairline, RoundedCornerShape(10.dp))
                            .padding(horizontal = 6.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = stageName,
                            color = OriginNavyPrimary,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = timingText,
                            color = OriginTealVerified,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        if (isEquationSheetLayout) {
            domainFlagHeaderSection()
            formulaSolverSection()
            whatIfSandboxSection()
            capturedBoardArSection()
            diagnosticsSection()
            voiceEditSection()
            takeawaysSection()
        } else {
            capturedBoardArSection()
            domainFlagHeaderSection()
            voiceEditSection()
            diagnosticsSection()
            workflowSection()
            whatIfSandboxSection()
            takeawaysSection()
        }

        // 8. Collapsible Native SQLite DDL Verifier (shown when sqlDdl is non-empty)
        if (ir.sqlDdl.isNotBlank()) {
            var sqlExpanded by remember(ir.title, ir.version) {
                mutableStateOf(state.sqlResult?.ok == false)
            }
            OriginCardBox {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { sqlExpanded = !sqlExpanded },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Native SQLite Verifier",
                            color = OriginTextPrimary,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                        )
                        val sqlStatusText = when (val res = state.sqlResult) {
                            null -> "Tap to inspect DDL & verify schema"
                            else -> if (res.ok) {
                                "Verified · ${res.tablesCreated.size} table(s) · ${res.executionMs} ms"
                            } else {
                                "Schema error · ${res.error ?: "check DDL"}"
                            }
                        }
                        Text(
                            text = sqlStatusText,
                            color = when (state.sqlResult?.ok) {
                                true -> OriginTealVerified
                                false -> OriginRedBug
                                null -> OriginTextSecondary
                            },
                            fontSize = 11.sp,
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Button(
                            onClick = {
                                sqlExpanded = true
                                onVerifySql()
                            },
                            enabled = !state.isVerifyingSql,
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = OriginTealVerified,
                                contentColor = Color.White,
                            ),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 5.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Storage,
                                contentDescription = null,
                                modifier = Modifier.size(13.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = if (state.isVerifyingSql) "Verifying..." else "Verify SQL",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }

                        Icon(
                            imageVector = if (sqlExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = "Toggle SQL DDL Details",
                            tint = OriginTextSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }

                AnimatedVisibility(visible = sqlExpanded) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Spacer(modifier = Modifier.height(8.dp))

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(OriginCanvas)
                                .border(1.dp, OriginHairline, RoundedCornerShape(10.dp))
                                .horizontalScroll(rememberScrollState())
                                .padding(10.dp),
                        ) {
                            Text(
                                text = ir.sqlDdl,
                                color = OriginTextPrimary,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                            )
                        }

                        state.sqlResult?.let { result ->
                            Spacer(modifier = Modifier.height(8.dp))
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (result.ok) OriginTealTint else OriginRedTint)
                                    .border(
                                        1.dp,
                                        if (result.ok) OriginTealVerified.copy(alpha = 0.35f) else OriginRedBug.copy(alpha = 0.35f),
                                        RoundedCornerShape(10.dp),
                                    )
                                    .padding(10.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = if (result.ok) {
                                            "SQLite Verified · ${result.tablesCreated.size} table(s)"
                                        } else {
                                            "SQLite Verification Failed"
                                        },
                                        color = if (result.ok) OriginTealVerified else Color(0xFF991B1B),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        text = "${result.executionMs} ms · ${result.statementsExecuted} stmts",
                                        color = OriginTextSecondary,
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace,
                                    )
                                }

                                if (result.ok) {
                                    result.tableDetails.forEach { tbl ->
                                        Text(
                                            text = "• ${tbl.name} (${tbl.columns.joinToString(", ")}) [${tbl.rowCount} rows]",
                                            color = OriginTextPrimary,
                                            fontSize = 11.sp,
                                            fontFamily = FontFamily.Monospace,
                                        )
                                    }

                                    if (result.queryColumns.isNotEmpty()) {
                                        Spacer(modifier = Modifier.height(6.dp))
                                        Text(
                                            text = "Sample Query Output (${result.queryRows.size} row(s)):",
                                            color = OriginNavyPrimary,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                        )
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .horizontalScroll(rememberScrollState()),
                                        ) {
                                            Column {
                                                Text(
                                                    text = result.queryColumns.joinToString(" | "),
                                                    color = OriginNavyPrimary,
                                                    fontSize = 10.sp,
                                                    fontFamily = FontFamily.Monospace,
                                                    fontWeight = FontWeight.Bold,
                                                )
                                                result.queryRows.forEach { row ->
                                                    Text(
                                                        text = row.joinToString(" | "),
                                                        color = OriginTextPrimary,
                                                        fontSize = 10.sp,
                                                        fontFamily = FontFamily.Monospace,
                                                    )
                                                }
                                            }
                                        }
                                    } else if (!result.queryError.isNullOrBlank()) {
                                        Text(
                                            text = "Query note: ${result.queryError}",
                                            color = Color(0xFF92400E),
                                            fontSize = 10.sp,
                                        )
                                    }
                                } else if (result.error != null) {
                                    Text(
                                        text = result.error,
                                        color = Color(0xFF991B1B),
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CapturedBoardArOverlay(
    bitmap: Bitmap,
    nodes: List<GraphNode>,
    diagnostics: List<GraphDiagnostic>,
    arEnabled: Boolean,
    selectedNodeId: String?,
    cropRegionToFull: NormalizedBBox?,
    onNodeSelected: (GraphNode) -> Unit,
) {
    val textMeasurer = rememberTextMeasurer()
    val aspect = (bitmap.width.toFloat() / bitmap.height.coerceAtLeast(1).toFloat())
        .coerceIn(0.6f, 1.8f)

    val resolvedBoxes = remember(nodes, cropRegionToFull) {
        nodes.mapNotNull { node ->
            val raw = node.bbox ?: return@mapNotNull null
            val projected = if (cropRegionToFull != null) {
                AutoBoardCropper.mapBBoxFromCropToFull(raw, cropRegionToFull)
            } else {
                raw
            }
            node to projected
        }
    }

    val severityMap = remember(diagnostics) {
        val map = HashMap<String, DiagnosticSeverity>()
        for (diag in diagnostics) {
            for (nodeId in diag.nodeIds) {
                val existing = map[nodeId]
                if (existing == null || diag.severity.ordinal < existing.ordinal) {
                    map[nodeId] = diag.severity
                }
            }
        }
        map
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 260.dp)
            .aspectRatio(aspect)
            .clip(RoundedCornerShape(12.dp))
            .background(OriginCanvas)
            .border(1.dp, OriginHairline, RoundedCornerShape(12.dp))
            .pointerInput(arEnabled, resolvedBoxes) {
                if (!arEnabled) return@pointerInput
                detectTapGestures { tap ->
                    val w = size.width.toFloat().coerceAtLeast(1f)
                    val h = size.height.toFloat().coerceAtLeast(1f)
                    val nx = tap.x / w
                    val ny = tap.y / h
                    // Pick smallest box containing tap for accurate overlapping hit-testing
                    val hit = resolvedBoxes
                        .filter { (_, box) ->
                            nx in (box.x - 0.02f)..(box.x + box.width + 0.02f) &&
                                ny in (box.y - 0.03f)..(box.y + box.height + 0.02f)
                        }
                        .minByOrNull { (_, box) -> box.width * box.height }
                    if (hit != null) {
                        onNodeSelected(hit.first)
                    }
                }
            },
    ) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = "Captured whiteboard photo",
            contentScale = ContentScale.FillBounds,
            modifier = Modifier.fillMaxSize(),
        )

        if (arEnabled) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                for ((node, bbox) in resolvedBoxes) {
                    val left = bbox.x * size.width
                    val top = bbox.y * size.height
                    val w = bbox.width * size.width
                    val h = bbox.height * size.height

                    val isSelected = selectedNodeId == node.id
                    val severity = severityMap[node.id]
                    val boxColor = when {
                        isSelected -> OriginNavyPrimary
                        severity == DiagnosticSeverity.ERROR -> OriginRedBug
                        severity == DiagnosticSeverity.WARNING -> OriginAmberWarn
                        else -> OriginTealVerified
                    }

                    drawRoundRect(
                        color = boxColor.copy(alpha = if (isSelected) 0.24f else 0.14f),
                        topLeft = Offset(left, top),
                        size = Size(w, h),
                        cornerRadius = CornerRadius(8f, 8f),
                    )
                    drawRoundRect(
                        color = boxColor,
                        topLeft = Offset(left, top),
                        size = Size(w, h),
                        cornerRadius = CornerRadius(8f, 8f),
                        style = Stroke(width = when {
                            isSelected -> 6f
                            severity != null -> 4f
                            else -> 2.5f
                        }),
                    )

                    val badgeLabel = node.label.take(18)
                    val measured = textMeasurer.measure(
                        text = badgeLabel,
                        style = TextStyle(
                            color = Color.White,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                    )
                    val pillW = measured.size.width + 12f
                    val pillH = measured.size.height + 6f
                    val pillX = left.coerceIn(2f, (size.width - pillW - 2f).coerceAtLeast(2f))
                    val pillY = (top - pillH - 2f).coerceAtLeast(2f)

                    drawRoundRect(
                        color = boxColor,
                        topLeft = Offset(pillX, pillY),
                        size = Size(pillW, pillH),
                        cornerRadius = CornerRadius(pillH / 2f, pillH / 2f),
                    )
                    drawText(
                        textLayoutResult = measured,
                        topLeft = Offset(pillX + 6f, pillY + 3f),
                    )
                }
            }
        }
    }
}

private data class LayeredNodeRect(
    val node: GraphNode,
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
)

@Composable
private fun LayeredGraphCanvas(
    ir: GraphIR,
    activeNodeId: String?,
    selectedNodeId: String?,
    visitedNodeIds: List<String>,
    onNodeTapped: (GraphNode) -> Unit,
) {
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current

    val severityMap = remember(ir.diagnostics) {
        val map = HashMap<String, DiagnosticSeverity>()
        for (diag in ir.diagnostics) {
            for (nodeId in diag.nodeIds) {
                val existing = map[nodeId]
                if (existing == null || diag.severity.ordinal < existing.ordinal) {
                    map[nodeId] = diag.severity
                }
            }
        }
        map
    }

    val layers = remember(ir.nodes, ir.edges) {
        computeTopologicalLayers(ir.nodes, ir.edges)
    }

    val layerCount = layers.size.coerceAtLeast(1)
    val maxCols = layers.maxOfOrNull { it.size }?.coerceAtLeast(1) ?: 1

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(OriginCanvas)
            .border(1.dp, OriginHairline, RoundedCornerShape(12.dp)),
    ) {
        val rowStepDp = 96.dp // Strictly >= 92.dp vertical spacing between rows
        val nodeWidthDp = 122.dp
        val nodeHeightDp = 46.dp
        val colStepDp = 140.dp
        val padDp = 20.dp

        val canvasWidthDp = maxOf(maxWidth, colStepDp * maxCols + padDp * 2)
        val canvasHeightDp = maxOf(220.dp, rowStepDp * layerCount + padDp * 2)

        val canvasWidthPx = with(density) { canvasWidthDp.toPx() }
        val nodeWidthPx = with(density) { nodeWidthDp.toPx() }
        val nodeHeightPx = with(density) { nodeHeightDp.toPx() }
        val rowStepPx = with(density) { rowStepDp.toPx() }
        val colStepPx = with(density) { colStepDp.toPx() }
        val padPx = with(density) { padDp.toPx() }

        val nodeRects = remember(layers, canvasWidthPx) {
            val map = LinkedHashMap<String, LayeredNodeRect>()
            layers.forEachIndexed { rowIdx, rowNodes ->
                val rowTotalW = rowNodes.size * nodeWidthPx +
                    (rowNodes.size - 1).coerceAtLeast(0) * (colStepPx - nodeWidthPx)
                val startX = ((canvasWidthPx - rowTotalW) * 0.5f).coerceAtLeast(padPx)
                val topY = padPx + rowIdx * rowStepPx
                rowNodes.forEachIndexed { colIdx, node ->
                    val leftX = startX + colIdx * colStepPx
                    map[node.id] = LayeredNodeRect(
                        node = node,
                        left = leftX,
                        top = topY,
                        width = nodeWidthPx,
                        height = nodeHeightPx,
                    )
                }
            }
            map
        }

        val edgePairCounts = remember(ir.edges) {
            ir.edges.groupingBy { setOf(it.from, it.to) }.eachCount()
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
        ) {
            Canvas(
                modifier = Modifier
                    .width(canvasWidthDp)
                    .height(canvasHeightDp)
                    .pointerInput(nodeRects) {
                        detectTapGestures { tap ->
                            val hit = nodeRects.values.lastOrNull { rect ->
                                tap.x in rect.left..(rect.left + rect.width) &&
                                    tap.y in rect.top..(rect.top + rect.height)
                            }
                            if (hit != null) {
                                onNodeTapped(hit.node)
                            }
                        }
                    },
            ) {
                val pairSeenIndex = HashMap<Set<String>, Int>()

                // 1. Draw directed edges with Bezier separation & pill-backed labels
                for (edge in ir.edges) {
                    val fromRect = nodeRects[edge.from] ?: continue
                    val toRect = nodeRects[edge.to] ?: continue

                    val pairKey = setOf(edge.from, edge.to)
                    val totalInPair = edgePairCounts[pairKey] ?: 1
                    val seenIdx = pairSeenIndex.getOrDefault(pairKey, 0)
                    pairSeenIndex[pairKey] = seenIdx + 1

                    val isSelfLoop = edge.from == edge.to
                    val startPt: Offset
                    val endPt: Offset
                    val ctrlPt: Offset

                    if (isSelfLoop) {
                        startPt = Offset(fromRect.left + fromRect.width, fromRect.top + fromRect.height * 0.3f)
                        endPt = Offset(fromRect.left + fromRect.width, fromRect.top + fromRect.height * 0.7f)
                        ctrlPt = Offset(fromRect.left + fromRect.width + 52.dp.toPx(), fromRect.top + fromRect.height * 0.5f)
                    } else {
                        val goingDown = toRect.top > fromRect.top + 4f
                        val sameRow = abs(toRect.top - fromRect.top) <= 4f

                        startPt = when {
                            sameRow && toRect.left > fromRect.left ->
                                Offset(fromRect.left + fromRect.width, fromRect.top + fromRect.height * 0.5f)
                            sameRow ->
                                Offset(fromRect.left, fromRect.top + fromRect.height * 0.5f)
                            goingDown ->
                                Offset(fromRect.left + fromRect.width * 0.5f, fromRect.top + fromRect.height)
                            else ->
                                Offset(fromRect.left + fromRect.width * 0.5f, fromRect.top)
                        }

                        endPt = when {
                            sameRow && toRect.left > fromRect.left ->
                                Offset(toRect.left, toRect.top + toRect.height * 0.5f)
                            sameRow ->
                                Offset(toRect.left + toRect.width, toRect.top + toRect.height * 0.5f)
                            goingDown ->
                                Offset(toRect.left + toRect.width * 0.5f, toRect.top)
                            else ->
                                Offset(toRect.left + toRect.width * 0.5f, toRect.top + toRect.height)
                        }

                        val midX = (startPt.x + endPt.x) * 0.5f
                        val midY = (startPt.y + endPt.y) * 0.5f
                        val dx = endPt.x - startPt.x
                        val dy = endPt.y - startPt.y
                        val dist = kotlin.math.hypot(dx.toDouble(), dy.toDouble()).toFloat().coerceAtLeast(1f)
                        val nx = -dy / dist
                        val ny = dx / dist

                        val curveOffset = when {
                            totalInPair > 1 -> (if (seenIdx % 2 == 0) 28.dp.toPx() else -28.dp.toPx())
                            !goingDown && !sameRow -> 34.dp.toPx()
                            else -> 0f
                        }
                        ctrlPt = Offset(midX + nx * curveOffset, midY + ny * curveOffset)
                    }

                    val edgeColor = when {
                        edge.condition == EdgeCondition.FALSE -> OriginRedBug
                        activeNodeId == edge.from -> OriginTealVerified
                        else -> Color(0xFF475569)
                    }

                    val path = Path().apply {
                        moveTo(startPt.x, startPt.y)
                        quadraticTo(ctrlPt.x, ctrlPt.y, endPt.x, endPt.y)
                    }
                    drawPath(path, color = edgeColor, style = Stroke(width = 2.2.dp.toPx()))
                    drawQuadArrowHead(ctrlPt, endPt, edgeColor)

                    val labelText = edge.label.trim().takeIf { it.isNotEmpty() }
                        ?: if (edge.condition != EdgeCondition.ALWAYS) edge.condition.name.lowercase() else null

                    if (labelText != null) {
                        val truncated = if (labelText.length > 18) "${labelText.take(15)}..." else labelText
                        val measured = textMeasurer.measure(
                            text = truncated,
                            style = TextStyle(
                                color = edgeColor,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                        )
                        // Quadratic Bezier point at t = 0.5: 0.25*P0 + 0.5*P1 + 0.25*P2
                        val labelCenterX = 0.25f * startPt.x + 0.5f * ctrlPt.x + 0.25f * endPt.x
                        val labelCenterY = 0.25f * startPt.y + 0.5f * ctrlPt.y + 0.25f * endPt.y
                        val pillW = measured.size.width + 12f
                        val pillH = measured.size.height + 6f
                        val pillX = (labelCenterX - pillW * 0.5f).coerceIn(4f, (size.width - pillW - 4f).coerceAtLeast(4f))
                        val pillY = (labelCenterY - pillH * 0.5f).coerceIn(4f, (size.height - pillH - 4f).coerceAtLeast(4f))

                        drawRoundRect(
                            color = OriginCard,
                            topLeft = Offset(pillX, pillY),
                            size = Size(pillW, pillH),
                            cornerRadius = CornerRadius(pillH * 0.5f, pillH * 0.5f),
                        )
                        drawRoundRect(
                            color = OriginHairline,
                            topLeft = Offset(pillX, pillY),
                            size = Size(pillW, pillH),
                            cornerRadius = CornerRadius(pillH * 0.5f, pillH * 0.5f),
                            style = Stroke(width = 1.dp.toPx()),
                        )
                        drawText(measured, topLeft = Offset(pillX + 6f, pillY + 3f))
                    }
                }

                // 2. Draw semantic node boxes
                for (rect in nodeRects.values) {
                    val node = rect.node
                    val isActive = activeNodeId == node.id
                    val isSelected = selectedNodeId == node.id
                    val isVisited = visitedNodeIds.contains(node.id)
                    val severity = severityMap[node.id]

                    val fill = when {
                        isActive -> OriginTealActive
                        isSelected -> OriginNavyPrimary.copy(alpha = 0.1f)
                        severity == DiagnosticSeverity.ERROR || node.type == NodeType.ERROR -> OriginRedTint
                        severity == DiagnosticSeverity.WARNING -> OriginAmberTint
                        isVisited -> OriginTealTint
                        else -> OriginCard
                    }
                    val stroke = when {
                        isSelected -> OriginNavyPrimary
                        isActive -> OriginTealVerified
                        severity == DiagnosticSeverity.ERROR || node.type == NodeType.ERROR -> OriginRedBug
                        severity == DiagnosticSeverity.WARNING -> OriginAmberWarn
                        else -> OriginNavyPrimary
                    }
                    val strokeW = when {
                        isSelected -> 3.6.dp.toPx()
                        isActive || severity != null -> 3.dp.toPx()
                        else -> 1.8.dp.toPx()
                    }

                    if (node.type == NodeType.DECISION) {
                        val cx = rect.left + rect.width * 0.5f
                        val cy = rect.top + rect.height * 0.5f
                        val diamond = Path().apply {
                            moveTo(cx, rect.top)
                            lineTo(rect.left + rect.width, cy)
                            lineTo(cx, rect.top + rect.height)
                            lineTo(rect.left, cy)
                            close()
                        }
                        drawPath(diamond, color = fill)
                        drawPath(diamond, color = stroke, style = Stroke(width = strokeW))
                    } else {
                        val radius = if (node.type == NodeType.START || node.type == NodeType.END) {
                            rect.height * 0.5f
                        } else {
                            12.dp.toPx()
                        }
                        drawRoundRect(
                            color = fill,
                            topLeft = Offset(rect.left, rect.top),
                            size = Size(rect.width, rect.height),
                            cornerRadius = CornerRadius(radius, radius),
                        )
                        drawRoundRect(
                            color = stroke,
                            topLeft = Offset(rect.left, rect.top),
                            size = Size(rect.width, rect.height),
                            cornerRadius = CornerRadius(radius, radius),
                            style = Stroke(width = strokeW),
                        )
                    }

                    val measured = textMeasurer.measure(
                        text = node.label,
                        style = TextStyle(
                            color = if (severity == DiagnosticSeverity.ERROR && !isActive) {
                                Color(0xFF991B1B)
                            } else {
                                OriginTextPrimary
                            },
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        constraints = androidx.compose.ui.unit.Constraints(
                            maxWidth = (rect.width - 14.dp.toPx()).toInt().coerceAtLeast(16),
                        ),
                    )
                    drawText(
                        textLayoutResult = measured,
                        topLeft = Offset(
                            rect.left + (rect.width - measured.size.width) * 0.5f,
                            rect.top + (rect.height - measured.size.height) * 0.5f,
                        ),
                    )
                }
            }
        }
    }
}

private fun computeTopologicalLayers(
    nodes: List<GraphNode>,
    edges: List<com.iqoo.boardcompile.core.compiler.GraphEdge>,
): List<List<GraphNode>> {
    if (nodes.isEmpty()) return emptyList()

    val nodeMap = nodes.associateBy { it.id }
    val adj = LinkedHashMap<String, MutableList<String>>()
    val inDegree = LinkedHashMap<String, Int>()

    nodes.forEach {
        adj[it.id] = mutableListOf()
        inDegree[it.id] = 0
    }
    edges.forEach { edge ->
        if (nodeMap.containsKey(edge.from) && nodeMap.containsKey(edge.to) && edge.from != edge.to) {
            if (!adj[edge.from]!!.contains(edge.to)) {
                adj[edge.from]!!.add(edge.to)
                inDegree[edge.to] = (inDegree[edge.to] ?: 0) + 1
            }
        }
    }

    val startRoots = nodes.filter { it.type == NodeType.START }.ifEmpty {
        nodes.filter { (inDegree[it.id] ?: 0) == 0 }.ifEmpty { listOf(nodes.first()) }
    }

    val layerOf = LinkedHashMap<String, Int>()
    val queue = ArrayDeque<String>()

    startRoots.forEach { root ->
        layerOf[root.id] = 0
        queue.addLast(root.id)
    }

    // BFS shortest-layer assignment handles cycles cleanly without infinite loops
    while (queue.isNotEmpty()) {
        val curr = queue.removeFirst()
        val currLayer = layerOf[curr] ?: 0
        for (next in adj[curr].orEmpty()) {
            if (!layerOf.containsKey(next)) {
                layerOf[next] = currLayer + 1
                queue.addLast(next)
            }
        }
    }

    // Assign any disconnected component nodes to subsequent layers
    var fallbackLayer = (layerOf.values.maxOrNull() ?: -1) + 1
    for (node in nodes) {
        if (!layerOf.containsKey(node.id)) {
            val compQueue = ArrayDeque<String>()
            layerOf[node.id] = fallbackLayer
            compQueue.addLast(node.id)
            while (compQueue.isNotEmpty()) {
                val curr = compQueue.removeFirst()
                val currLayer = layerOf[curr] ?: fallbackLayer
                for (next in adj[curr].orEmpty()) {
                    if (!layerOf.containsKey(next)) {
                        layerOf[next] = currLayer + 1
                        compQueue.addLast(next)
                    }
                }
            }
            fallbackLayer = (layerOf.values.maxOrNull() ?: fallbackLayer) + 1
        }
    }

    val maxLayer = layerOf.values.maxOrNull() ?: 0
    val rows = ArrayList<MutableList<GraphNode>>(maxLayer + 1)
    for (i in 0..maxLayer) rows.add(mutableListOf())
    for (node in nodes) {
        rows[layerOf[node.id] ?: 0].add(node)
    }
    return rows.filter { it.isNotEmpty() }
}

private fun DrawScope.drawQuadArrowHead(
    ctrl: Offset,
    end: Offset,
    color: Color,
) {
    val angle = atan2(end.y - ctrl.y, end.x - ctrl.x)
    val headLen = 11.dp.toPx()
    val spread = Math.PI / 6.0
    val arrow = Path().apply {
        moveTo(end.x, end.y)
        lineTo(
            end.x - (headLen * cos(angle - spread)).toFloat(),
            end.y - (headLen * sin(angle - spread)).toFloat(),
        )
        lineTo(
            end.x - (headLen * cos(angle + spread)).toFloat(),
            end.y - (headLen * sin(angle + spread)).toFloat(),
        )
        close()
    }
    drawPath(arrow, color = color)
}

@Composable
private fun BoardDiffTabScreen(
    state: BoardCompileUiState,
    hasAudioPermission: Boolean,
    onRequestPermissions: () -> Unit,
    onTranscriptChange: (String) -> Unit,
    onToggleListening: () -> Unit,
    onApplyEdit: () -> Unit,
    onGoToCapture: () -> Unit,
) {
    val v1 = state.v1Ir
    if (v1 == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            contentAlignment = Alignment.Center,
        ) {
            OriginCardBox {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.CompareArrows,
                        contentDescription = null,
                        tint = OriginNavyPrimary,
                        modifier = Modifier.size(34.dp),
                    )
                    Text(
                        text = "No Baseline Revision Yet",
                        color = OriginTextPrimary,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp,
                    )
                    Text(
                        text = "Snap or pick a whiteboard first to create v1, then apply a spoken or typed edit to view real structural diffs.",
                        color = OriginTextSecondary,
                        fontSize = 12.sp,
                    )
                    Button(
                        onClick = onGoToCapture,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = OriginNavyPrimary,
                            contentColor = Color.White,
                        ),
                    ) {
                        Text("Open Scanner", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
        return
    }

    val current = state.currentIr ?: v1

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        OriginCardBox {
            Text(
                text = "Structural BoardDiff",
                color = OriginTextPrimary,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
            )
            Text(
                text = if (state.diffResult != null) {
                    "Comparing v${state.diffResult.fromVersion} → v${state.diffResult.toVersion} (${current.title})"
                } else {
                    "Baseline v${v1.version} (${v1.title}) — apply an edit below for v${current.version + 1}"
                },
                color = OriginTextSecondary,
                fontSize = 11.sp,
            )

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                IconButton(
                    onClick = {
                        if (state.isListening) {
                            onToggleListening()
                        } else if (hasAudioPermission) {
                            onToggleListening()
                        } else {
                            onRequestPermissions()
                        }
                    },
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (state.isListening) OriginTealVerified else OriginCanvas)
                        .border(1.dp, OriginHairline, RoundedCornerShape(10.dp)),
                ) {
                    Icon(
                        imageVector = if (state.isListening) Icons.Rounded.Stop else Icons.Rounded.Mic,
                        contentDescription = "Dictate diff edit",
                        tint = if (state.isListening) Color.White else OriginNavyPrimary,
                        modifier = Modifier.size(18.dp),
                    )
                }

                OutlinedTextField(
                    value = state.transcript,
                    onValueChange = onTranscriptChange,
                    singleLine = true,
                    placeholder = {
                        Text(
                            text = "Edit v${current.version} to generate v${current.version + 1}...",
                            fontSize = 11.sp,
                            color = OriginTextSecondary,
                        )
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = OriginNavyPrimary,
                        unfocusedBorderColor = OriginHairline,
                        focusedContainerColor = OriginCard,
                        unfocusedContainerColor = OriginCanvas,
                    ),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f),
                )

                Button(
                    onClick = onApplyEdit,
                    enabled = state.transcript.isNotBlank() && !state.isCompiling,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = OriginNavyPrimary,
                        contentColor = Color.White,
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    Text(
                        text = if (state.isCompiling) "..." else "→ v${current.version + 1}",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            state.compileError?.let { err ->
                Spacer(modifier = Modifier.height(6.dp))
                Text(text = err, color = OriginRedBug, fontSize = 11.sp)
            }
        }

        val diff: BoardDiffResult? = state.diffResult
        if (diff == null) {
            OriginCardBox {
                Text(
                    text = "No v2 Revision Yet",
                    color = OriginTextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Apply a voice or text edit above (or on the Compile screen) to generate v2 and inspect real + added and − removed nodes and edges.",
                    color = OriginTextSecondary,
                    fontSize = 12.sp,
                )
            }
        } else {
            OriginCardBox {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Commit Summary (v${diff.fromVersion} → v${diff.toVersion})",
                        color = OriginTextPrimary,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "+${diff.addedNodes.size}N/+${diff.addedEdges.size}E",
                            color = OriginTealVerified,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "−${diff.removedNodes.size}N/−${diff.removedEdges.size}E",
                            color = OriginRedBug,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    diff.summaryLines.forEach { line ->
                        val isAdd = line.startsWith("+")
                        val isRemove = line.startsWith("−")
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(
                                    when {
                                        isAdd -> OriginTealTint
                                        isRemove -> OriginRedTint
                                        else -> OriginCanvas
                                    },
                                )
                                .border(
                                    1.dp,
                                    when {
                                        isAdd -> OriginTealVerified.copy(alpha = 0.3f)
                                        isRemove -> OriginRedBug.copy(alpha = 0.3f)
                                        else -> OriginHairline
                                    },
                                    RoundedCornerShape(8.dp),
                                )
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                        ) {
                            Text(
                                text = line,
                                color = when {
                                    isAdd -> OriginTealVerified
                                    isRemove -> Color(0xFF991B1B)
                                    else -> OriginTextPrimary
                                },
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SiliconTabScreen(
    state: BoardCompileUiState,
    onRefreshTelemetry: () -> Unit,
) {
    val activeEngineText = when (state.lastEngineMode) {
        CompilerEngineMode.LIVE_VISION -> "Live Vision"
        CompilerEngineMode.OFFLINE_ML_KIT -> "Offline ML Kit"
        CompilerEngineMode.CLOUD_FAILOVER_ML_KIT -> "Cloud Busy · ML Kit"
        null -> if (state.offlineOnlyMode || state.telemetry.isAirplaneMode) {
            "Offline ML Kit (Ready)"
        } else {
            "Live Vision (Ready)"
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        OriginCardBox {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Live Device & Compiler Telemetry",
                    color = OriginTextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                )
                IconButton(onClick = onRefreshTelemetry) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Refresh telemetry",
                        tint = OriginNavyPrimary,
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TelemetryMetricTile(
                    label = "Compiler Engine",
                    value = activeEngineText,
                    highlightTeal = state.lastEngineMode == CompilerEngineMode.OFFLINE_ML_KIT ||
                        state.lastEngineMode == CompilerEngineMode.CLOUD_FAILOVER_ML_KIT,
                    modifier = Modifier.weight(1f),
                )
                TelemetryMetricTile(
                    label = "Cloud Traffic",
                    value = "${state.cloudBytesTransferred} Bytes",
                    highlightTeal = state.cloudBytesTransferred == 0L,
                    modifier = Modifier.weight(1f),
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TelemetryMetricTile(
                    label = "Compile Latency",
                    value = state.compileLatencyMs?.let { "$it ms" } ?: "—",
                    highlightTeal = false,
                    modifier = Modifier.weight(1f),
                )
                TelemetryMetricTile(
                    label = "Native SQLite Verify",
                    value = state.sqlResult?.let { "${it.executionMs} ms" } ?: "—",
                    highlightTeal = state.sqlResult?.ok == true,
                    modifier = Modifier.weight(1f),
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TelemetryMetricTile(
                    label = "Airplane Mode",
                    value = if (state.telemetry.isAirplaneMode) "ON (Offline)" else "OFF",
                    highlightTeal = state.telemetry.isAirplaneMode,
                    modifier = Modifier.weight(1f),
                )
                TelemetryMetricTile(
                    label = "Thermal Status",
                    value = state.telemetry.thermalStatusLabel,
                    highlightTeal = state.telemetry.thermalLevel <= 1,
                    modifier = Modifier.weight(1f),
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TelemetryMetricTile(
                    label = "Device Free RAM",
                    value = "${state.telemetry.availRamMb} / ${state.telemetry.totalRamMb} MB",
                    highlightTeal = false,
                    modifier = Modifier.weight(1f),
                )
                TelemetryMetricTile(
                    label = "GraphLinter Pass",
                    value = state.linterMs?.let { "$it ms" } ?: "—",
                    highlightTeal = false,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        OriginCardBox(
            borderColor = OriginTealVerified.copy(alpha = 0.35f),
            containerColor = OriginTealTint,
        ) {
            Text(
                text = "Hybrid OriginOS 7 / iQOO 16 Architecture",
                color = OriginTealVerified,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "• CameraX MAXIMIZE_QUALITY capture + Tap-to-Focus + EXIF gallery pipeline\n" +
                    "• Online Live Vision via ${state.apiBaseUrl}/api/compile (zero keys in APK)\n" +
                    "• True Airplane Mode offline OCR via Google ML Kit Text Recognition (0 Bytes)\n" +
                    "• Domain-aware GraphLinter + native C-backed SQLiteDatabase.create(null)\n" +
                    "• API ${state.telemetry.androidApiLevel} live ActivityManager & PowerManager telemetry",
                color = OriginTextPrimary,
                fontSize = 12.sp,
                lineHeight = 18.sp,
            )
        }
    }
}

@Composable
private fun TelemetryMetricTile(
    label: String,
    value: String,
    highlightTeal: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (highlightTeal) OriginTealTint else OriginCanvas)
            .border(
                1.dp,
                if (highlightTeal) OriginTealVerified.copy(alpha = 0.3f) else OriginHairline,
                RoundedCornerShape(12.dp),
            )
            .padding(10.dp),
    ) {
        Text(
            text = label,
            color = OriginTextSecondary,
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium,
        )
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = value,
            color = if (highlightTeal) OriginTealVerified else OriginTextPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun OriginCardBox(
    borderColor: Color = OriginHairline,
    containerColor: Color = OriginCard,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(containerColor)
            .border(1.dp, borderColor, RoundedCornerShape(18.dp))
            .padding(14.dp),
    ) {
        content()
    }
}
