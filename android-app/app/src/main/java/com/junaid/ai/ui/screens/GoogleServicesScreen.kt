package com.junaid.ai.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Today
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.junaid.ai.ui.JunaidViewModel
import com.junaid.ai.ui.theme.StonicEmerald
import com.junaid.ai.ui.theme.StonicEmeraldBright
import com.junaid.ai.ui.theme.StonicObsidian
import com.junaid.ai.ui.theme.StonicSurface
import com.junaid.ai.ui.theme.StonicTextMuted
import com.junaid.ai.ui.theme.StonicTextPrimary

private data class GoogleServiceItem(
    val name: String,
    val packageName: String,
    val icon: ImageVector,
    val authNote: String,
    val actionLabel: String
)

/**
 * Real Google Services Hub.
 * - Uses official Android Intents and PackageManager visibility checks.
 * - Honest about auth status: never claims cloud OAuth is connected when not configured.
 */
@Composable
fun GoogleServicesScreen(
    vm: JunaidViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var searchQuery by remember { mutableStateOf("") }
    var contactQuery by remember { mutableStateOf("") }
    var contactMatches by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var feedback by remember { mutableStateOf<String?>(null) }

    var hasContactsPerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
        )
    }

    val contactsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasContactsPerm = granted
        feedback = if (granted) "Contacts permission granted." else "Contacts permission denied. Enable in App Settings to look up contacts."
    }

    val services = remember {
        listOf(
            GoogleServiceItem("Google Search", "com.google.android.googlequicksearchbox", Icons.Default.Search, "Ready via Android Intent", "Open Search"),
            GoogleServiceItem("YouTube", "com.google.android.youtube", Icons.Default.PlayCircle, "Native App Search Ready", "Open YouTube"),
            GoogleServiceItem("Gmail", "com.google.android.gm", Icons.Default.Email, "App Launch Only · OAuth Not Configured", "Open Gmail"),
            GoogleServiceItem("Google Maps", "com.google.android.apps.maps", Icons.Default.Map, "Native Navigation Ready", "Open Maps"),
            GoogleServiceItem("Google Calendar", "com.google.android.calendar", Icons.Default.Today, "App Launch Only · OAuth Not Configured", "Open Calendar"),
            GoogleServiceItem("Google Drive", "com.google.android.apps.docs", Icons.Default.Folder, "App Launch Only · OAuth Not Configured", "Open Drive"),
            GoogleServiceItem("Google Photos", "com.google.android.apps.photos", Icons.Default.PhotoLibrary, "App Launch Only · OAuth Not Configured", "Open Photos"),
            GoogleServiceItem("Google Contacts", "com.google.android.contacts", Icons.Default.Contacts, "Local Lookup Needs Permission", "Open Contacts")
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(StonicObsidian)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ScreenTopBar(
            title = "Google Services",
            subtitle = "Official App Intents & Local Lookup",
            onBack = onBack
        )

        Surface(
            shape = RoundedCornerShape(12.dp),
            color = Color(0xFF1F140A),
            border = BorderStroke(1.dp, Color(0x66F59E0B))
        ) {
            Text(
                text = "Cloud OAuth (Gmail/Calendar/Drive/Photos API sync) is not configured in this standalone APK. Installed Google apps launch directly via official Android Intents, and Contacts lookup runs locally on your phone after permission.",
                color = Color(0xFFFDE68A),
                fontSize = 11.5.sp,
                lineHeight = 16.sp,
                modifier = Modifier.padding(12.dp)
            )
        }

        // Quick Search & Launch Bar (Google Search / YouTube / Maps)
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = StonicSurface,
            border = BorderStroke(1.dp, StonicEmerald.copy(alpha = 0.35f))
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Quick Search", color = StonicTextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("e.g. MrBeast, Sopore Kashmir, Weather", color = StonicTextMuted.copy(alpha = 0.55f), fontSize = 13.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = StonicEmeraldBright,
                        unfocusedBorderColor = StonicEmerald.copy(alpha = 0.35f),
                        focusedTextColor = StonicTextPrimary,
                        unfocusedTextColor = StonicTextPrimary
                    )
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            val ok = vm.appControl.openGoogleSearch(searchQuery)
                            feedback = if (ok) "Launched Google Search." else "Could not open Google Search."
                        },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = StonicEmerald, contentColor = Color(0xFF031009))
                    ) {
                        Text("Google", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = {
                            val ok = vm.appControl.openYouTubeSearch(searchQuery)
                            feedback = if (ok) "Opened YouTube search." else "YouTube app not installed."
                        },
                        modifier = Modifier.weight(1f),
                        border = BorderStroke(1.dp, Color(0x88EF4444))
                    ) {
                        Text("YouTube", color = Color(0xFFFCA5A5), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                    OutlinedButton(
                        onClick = {
                            val q = searchQuery.trim()
                            if (q.isNotEmpty()) {
                                vm.deviceActions.openMapsNavigation(q)
                                feedback = "Opened Maps for $q."
                            } else {
                                vm.appControl.openAppByName("Maps")
                                feedback = "Opened Google Maps."
                            }
                        },
                        modifier = Modifier.weight(1f),
                        border = BorderStroke(1.dp, StonicEmerald.copy(alpha = 0.5f))
                    ) {
                        Text("Maps", color = StonicEmeraldBright, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        // Real Contact Lookup & Confirmed Calling
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = StonicSurface,
            border = BorderStroke(1.dp, StonicEmerald.copy(alpha = 0.35f))
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Contacts & Quick Call", color = StonicTextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    if (!hasContactsPerm) {
                        OutlinedButton(onClick = { contactsLauncher.launch(Manifest.permission.READ_CONTACTS) }) {
                            Text("Allow", fontSize = 11.sp, color = StonicEmeraldBright)
                        }
                    }
                }
                OutlinedTextField(
                    value = contactQuery,
                    onValueChange = { contactQuery = it },
                    placeholder = { Text("Name or relation (behan, sister, bhai, mom)", color = StonicTextMuted.copy(alpha = 0.55f), fontSize = 12.5.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = StonicEmeraldBright,
                        unfocusedBorderColor = StonicEmerald.copy(alpha = 0.35f),
                        focusedTextColor = StonicTextPrimary,
                        unfocusedTextColor = StonicTextPrimary
                    )
                )
                Button(
                    onClick = {
                        if (!hasContactsPerm) {
                            contactsLauncher.launch(Manifest.permission.READ_CONTACTS)
                        } else {
                            val list = vm.deviceActions.lookupContacts(contactQuery, limit = 5)
                            contactMatches = list
                            feedback = if (list.isEmpty()) "No matching contact found for '$contactQuery'." else "Found ${list.size} contact(s)."
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = StonicEmerald, contentColor = Color(0xFF031009))
                ) {
                    Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(6.dp))
                    Text("Find Contact", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }

                contactMatches.forEach { (name, number) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(name, color = StonicTextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            Text(number, color = StonicTextMuted.copy(alpha = 0.8f), fontSize = 11.5.sp)
                        }
                        OutlinedButton(
                            onClick = {
                                vm.deviceActions.openDialerWithNumber(number)
                                feedback = "Opened dialer for $name."
                            },
                            border = BorderStroke(1.dp, StonicEmerald.copy(alpha = 0.55f))
                        ) {
                            Icon(Icons.Default.Call, contentDescription = null, tint = StonicEmeraldBright, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.size(4.dp))
                            Text("Dial", color = StonicEmeraldBright, fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        if (!feedback.isNullOrBlank()) {
            Text(
                text = feedback.orEmpty(),
                color = StonicEmeraldBright,
                fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }

        // Google App Cards with honest installed & auth status
        services.forEach { svc ->
            val installed = remember(svc.packageName) { vm.appControl.isPackageInstalled(svc.packageName) }
            val statusText = when {
                svc.name == "Google Contacts" && !hasContactsPerm -> "Permission Needed · ${if (installed) "App Installed" else "Not Installed"}"
                installed -> "Installed · ${svc.authNote}"
                else -> "App Not Installed on Device"
            }
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = StonicSurface,
                border = BorderStroke(1.dp, if (installed) StonicEmerald.copy(alpha = 0.35f) else Color(0x33F59E0B))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = svc.icon,
                        contentDescription = null,
                        tint = if (installed) StonicEmeraldBright else Color(0xFFFBBF24),
                        modifier = Modifier.size(26.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(svc.name, color = StonicTextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Text(statusText, color = StonicTextMuted.copy(alpha = 0.78f), fontSize = 11.sp)
                    }
                    OutlinedButton(
                        onClick = {
                            val ok = vm.appControl.openAppByName(svc.name)
                            feedback = if (ok) "Opened ${svc.name}." else "${svc.name} is not installed or cannot be launched."
                        },
                        border = BorderStroke(1.dp, StonicEmerald.copy(alpha = 0.5f))
                    ) {
                        Text("Open", color = StonicEmeraldBright, fontSize = 12.sp)
                    }
                }
            }
        }

        // Quick Android System Settings Controls
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = StonicSurface,
            border = BorderStroke(1.dp, StonicEmerald.copy(alpha = 0.3f))
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Quick Phone Settings", color = StonicTextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { vm.appControl.openSystemSetting("wifi") }, modifier = Modifier.weight(1f)) {
                        Text("Wi-Fi", fontSize = 11.5.sp, color = StonicTextPrimary)
                    }
                    OutlinedButton(onClick = { vm.appControl.openSystemSetting("bluetooth") }, modifier = Modifier.weight(1f)) {
                        Text("Bluetooth", fontSize = 11.5.sp, color = StonicTextPrimary)
                    }
                    OutlinedButton(onClick = { vm.appControl.openSystemSetting("display") }, modifier = Modifier.weight(1f)) {
                        Text("Display", fontSize = 11.5.sp, color = StonicTextPrimary)
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { vm.appControl.openSystemSetting("sound") }, modifier = Modifier.weight(1f)) {
                        Text("Sound", fontSize = 11.5.sp, color = StonicTextPrimary)
                    }
                    OutlinedButton(onClick = { vm.appControl.openSystemSetting("battery") }, modifier = Modifier.weight(1f)) {
                        Text("Battery", fontSize = 11.5.sp, color = StonicTextPrimary)
                    }
                    OutlinedButton(onClick = { vm.appControl.openAppByName("Play Store") }, modifier = Modifier.weight(1f)) {
                        Text("Play Store", fontSize = 11.5.sp, color = StonicTextPrimary)
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            val ok = vm.appControl.openGmailCompose()
                            feedback = if (ok) "Opened Gmail compose." else "Gmail app not installed."
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("New Email", fontSize = 11.5.sp, color = StonicEmeraldBright)
                    }
                    OutlinedButton(
                        onClick = {
                            val ok = vm.appControl.openCalendarAddEvent(title = searchQuery.trim())
                            feedback = if (ok) "Opened Calendar event creator." else "Calendar app not installed."
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Add Event", fontSize = 11.5.sp, color = StonicEmeraldBright)
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            val ok = vm.appControl.setFlashlight(true)
                            feedback = if (ok) "Flashlight turned ON." else "Flashlight unavailable."
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Torch ON", fontSize = 11.5.sp, color = StonicTextPrimary)
                    }
                    OutlinedButton(
                        onClick = {
                            val ok = vm.appControl.setFlashlight(false)
                            feedback = if (ok) "Flashlight turned OFF." else "Flashlight unavailable."
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Torch OFF", fontSize = 11.5.sp, color = StonicTextPrimary)
                    }
                    OutlinedButton(
                        onClick = {
                            vm.appControl.adjustMediaVolume(true)
                            feedback = "Volume raised."
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Vol +", fontSize = 11.5.sp, color = StonicTextPrimary)
                    }
                    OutlinedButton(
                        onClick = {
                            vm.appControl.adjustMediaVolume(false)
                            feedback = "Volume lowered."
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Vol -", fontSize = 11.5.sp, color = StonicTextPrimary)
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(10.dp))
    }
}
