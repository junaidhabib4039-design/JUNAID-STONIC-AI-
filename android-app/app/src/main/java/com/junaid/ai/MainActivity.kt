package com.junaid.ai

import android.Manifest
import android.app.ActivityManager
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.core.view.WindowCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.junaid.ai.ui.JunaidViewModel
import com.junaid.ai.ui.screens.ChatScreen
import com.junaid.ai.ui.screens.DiagramWorkshopScreen
import com.junaid.ai.ui.screens.GoogleServicesScreen
import com.junaid.ai.ui.screens.HomeScreen
import com.junaid.ai.ui.screens.MemoryAndPreferencesScreen
import com.junaid.ai.ui.screens.ProductivityAndRemindersScreen
import com.junaid.ai.ui.screens.SettingsScreen
import com.junaid.ai.ui.screens.TwoDStudioScreen
import com.junaid.ai.ui.screens.VoiceScreen
import com.junaid.ai.ui.theme.JunaidTheme
import com.junaid.ai.ui.theme.StonicEmeraldBright
import com.junaid.ai.ui.theme.StonicMatteRed
import com.junaid.ai.ui.theme.StonicSurface
import com.junaid.ai.ui.theme.StonicTextMuted
import com.junaid.ai.ui.theme.StonicTextPrimary

class MainActivity : ComponentActivity() {

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ -> }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applySystemBarAppearance()
        requestCorePermissions()

        setContent {
            JunaidTheme {
                val vm: JunaidViewModel = viewModel()
                val navController = rememberNavController()
                var showExitDialog by remember { mutableStateOf(false) }

                NavHost(navController = navController, startDestination = "home") {
                    composable("home") {
                        BackHandler(enabled = true) {
                            showExitDialog = true
                        }
                        HomeScreen(vm = vm, onNavigate = { route -> navController.navigate(route) })
                    }
                    composable("voice") {
                        VoiceScreen(vm = vm, onBack = { navController.popBackStack() })
                    }
                    composable("chat") {
                        ChatScreen(vm = vm, onBack = { navController.popBackStack() })
                    }
                    composable("studio2d") {
                        TwoDStudioScreen(onBack = { navController.popBackStack() })
                    }
                    composable("google") {
                        GoogleServicesScreen(vm = vm, onBack = { navController.popBackStack() })
                    }
                    composable("diagrams") {
                        DiagramWorkshopScreen(vm = vm, onBack = { navController.popBackStack() })
                    }
                    composable("memory") {
                        MemoryAndPreferencesScreen(vm = vm, onBack = { navController.popBackStack() })
                    }
                    composable("productivity") {
                        ProductivityAndRemindersScreen(vm = vm, onBack = { navController.popBackStack() })
                    }
                    composable("settings") {
                        SettingsScreen(vm = vm, onBack = { navController.popBackStack() })
                    }
                }

                if (showExitDialog) {
                    AlertDialog(
                        onDismissRequest = { showExitDialog = false },
                        containerColor = StonicSurface,
                        title = {
                            Text(
                                text = "Exit JUNAID AI?",
                                color = StonicTextPrimary,
                                fontWeight = FontWeight.Bold
                            )
                        },
                        text = {
                            Text(
                                text = "Active voice and live sessions will stop cleanly before closing the app.",
                                color = StonicTextMuted
                            )
                        },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    showExitDialog = false
                                    vm.terminateAllActiveSessions()
                                    finish()
                                },
                                colors = ButtonDefaults.textButtonColors(contentColor = Color(0xFFFCA5A5))
                            ) {
                                Text("Exit", fontWeight = FontWeight.Bold)
                            }
                        },
                        dismissButton = {
                            TextButton(
                                onClick = { showExitDialog = false },
                                colors = ButtonDefaults.textButtonColors(contentColor = StonicEmeraldBright)
                            ) {
                                Text("Stay")
                            }
                        }
                    )
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun applySystemBarAppearance() {
        val matteRed = AndroidColor.parseColor("#24070B")
        window.statusBarColor = matteRed
        window.navigationBarColor = matteRed
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.isAppearanceLightStatusBars = false
        controller.isAppearanceLightNavigationBars = false

        runCatching {
            val taskDesc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                ActivityManager.TaskDescription("JUNAID AI", R.mipmap.ic_launcher, matteRed)
            } else {
                ActivityManager.TaskDescription("JUNAID AI", null, matteRed)
            }
            setTaskDescription(taskDesc)
        }
    }

    override fun onResume() {
        super.onResume()
        applySystemBarAppearance()
    }

    private fun requestCorePermissions() {
        val perms = mutableListOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.CAMERA,
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        permissionLauncher.launch(perms.toTypedArray())
    }
}
