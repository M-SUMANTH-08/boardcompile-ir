package com.iqoo.boardcompile

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.iqoo.boardcompile.core.exam.ExamFlagManager
import com.iqoo.boardcompile.ui.screens.BoardCompileApp
import com.iqoo.boardcompile.ui.theme.BoardCompileTheme
import com.iqoo.boardcompile.viewmodel.BoardCompileViewModel

class MainActivity : ComponentActivity() {
    private var pendingNotificationExamIdState by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ExamFlagManager.createNotificationChannel(this)
        pendingNotificationExamIdState = intent?.getStringExtra(ExamFlagManager.EXTRA_EXAM_ID)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(
                AndroidColor.TRANSPARENT,
                AndroidColor.TRANSPARENT,
            ),
            navigationBarStyle = SystemBarStyle.light(
                AndroidColor.TRANSPARENT,
                AndroidColor.TRANSPARENT,
            ),
        )
        setContent {
            BoardCompileTheme {
                val context = LocalContext.current
                val viewModel: BoardCompileViewModel = viewModel()

                var hasCameraPermission by remember {
                    mutableStateOf(
                        ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.CAMERA,
                        ) == PackageManager.PERMISSION_GRANTED,
                    )
                }
                var hasAudioPermission by remember {
                    mutableStateOf(
                        ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.RECORD_AUDIO,
                        ) == PackageManager.PERMISSION_GRANTED,
                    )
                }
                var hasNotificationPermission by remember {
                    mutableStateOf(
                        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                            ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.POST_NOTIFICATIONS,
                            ) == PackageManager.PERMISSION_GRANTED,
                    )
                }

                var pendingNotificationCallback by remember {
                    mutableStateOf<((Boolean) -> Unit)?>(null)
                }

                val permissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestMultiplePermissions(),
                ) { grants ->
                    hasCameraPermission = grants[Manifest.permission.CAMERA]
                        ?: (ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.CAMERA,
                        ) == PackageManager.PERMISSION_GRANTED)
                    hasAudioPermission = grants[Manifest.permission.RECORD_AUDIO]
                        ?: (ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.RECORD_AUDIO,
                        ) == PackageManager.PERMISSION_GRANTED)
                }

                val notificationPermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission(),
                ) { granted ->
                    hasNotificationPermission = granted ||
                        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
                    pendingNotificationCallback?.invoke(hasNotificationPermission)
                    pendingNotificationCallback = null
                }

                LaunchedEffect(Unit) {
                    val needed = buildList {
                        if (!hasCameraPermission) add(Manifest.permission.CAMERA)
                        if (!hasAudioPermission) add(Manifest.permission.RECORD_AUDIO)
                    }
                    if (needed.isNotEmpty()) {
                        permissionLauncher.launch(needed.toTypedArray())
                    }
                }

                LaunchedEffect(pendingNotificationExamIdState) {
                    val targetExamId = pendingNotificationExamIdState
                    if (!targetExamId.isNullOrBlank()) {
                        viewModel.openExamVaultForNotification(targetExamId)
                        pendingNotificationExamIdState = null
                    }
                }

                BoardCompileApp(
                    viewModel = viewModel,
                    hasCameraPermission = hasCameraPermission,
                    hasAudioPermission = hasAudioPermission,
                    hasNotificationPermission = hasNotificationPermission,
                    onRequestPermissions = {
                        permissionLauncher.launch(
                            arrayOf(
                                Manifest.permission.CAMERA,
                                Manifest.permission.RECORD_AUDIO,
                            ),
                        )
                    },
                    onRequestNotificationPermission = { afterResult ->
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotificationPermission) {
                            pendingNotificationCallback = afterResult
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            afterResult(true)
                        }
                    },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val examId = intent.getStringExtra(ExamFlagManager.EXTRA_EXAM_ID)
        if (!examId.isNullOrBlank()) {
            pendingNotificationExamIdState = examId
        }
    }
}
