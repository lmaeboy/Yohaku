package com.example.yomu.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.DownloadForOffline
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.yomu.data.ThemePreferences
import com.example.yomu.data.sync.ChapterUpdateScheduler
import com.example.yomu.theme.AppTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

import com.example.yomu.data.PreferencesManager
import androidx.compose.material3.Checkbox
import androidx.compose.foundation.clickable
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.TextField

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(themePreferences: ThemePreferences) {
    val context = LocalContext.current
    val prefsManager = remember { PreferencesManager(context) }
    
    val currentTheme by themePreferences.currentTheme.collectAsState()
    
    // We use states here so the checkboxes update instantly when clicked
    var mangadexEnabled by remember { mutableStateOf(prefsManager.isMangaDexEnabled) }
    var weebcentralEnabled by remember { mutableStateOf(prefsManager.isWeebCentralEnabled) }
    var titleLanguage by remember { mutableStateOf(prefsManager.titleLanguage) }
    var showAdultContent by remember { mutableStateOf(prefsManager.showAdultContent) }
    var languageDropdownExpanded by remember { mutableStateOf(false) }

    var notificationsEnabled by remember { mutableStateOf(prefsManager.areNotificationsEnabled) }
    var unreadRemindersEnabled by remember { mutableStateOf(prefsManager.areUnreadRemindersEnabled) }
    var reminderFrequencyHours by remember { mutableStateOf(prefsManager.reminderFrequencyHours) }
    var frequencyDropdownExpanded by remember { mutableStateOf(false) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    val reminderFrequencyOptions = listOf(
        2 to "Every 2 hours",
        4 to "Every 4 hours",
        8 to "Every 8 hours",
        12 to "Every 12 hours",
        24 to "Daily",
        72 to "Every 3 days",
        168 to "Weekly"
    )

    fun setNotificationsEnabled(enabled: Boolean) {
        notificationsEnabled = enabled
        prefsManager.areNotificationsEnabled = enabled
        if (!enabled) {
            NotificationManagerCompat.from(context).cancelAll()
        } else if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        ChapterUpdateScheduler.schedule(context, replace = true)
    }

    fun setUnreadRemindersEnabled(enabled: Boolean) {
        unreadRemindersEnabled = enabled
        prefsManager.areUnreadRemindersEnabled = enabled
        ChapterUpdateScheduler.schedule(context, replace = true)
    }

    val themeOptions = listOf(
        Triple(AppTheme.LIGHT, "Light", Icons.Default.LightMode),
        Triple(AppTheme.DARK, "Dark", Icons.Default.DarkMode),
        Triple(AppTheme.SYSTEM, "System", Icons.Default.PhoneAndroid)
    )

    Scaffold(
        topBar = {
            TopAppBar(title = { Text("Settings", fontWeight = FontWeight.Bold) })
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .padding(paddingValues)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            SettingsSectionLabel("APPEARANCE")
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                shape = RoundedCornerShape(20.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Default.Palette, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Column {
                            Text("App theme", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(
                                "Choose a comfortable reading environment.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Spacer(Modifier.height(16.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        themeOptions.forEach { (theme, label, icon) ->
                            FilterChip(
                                selected = currentTheme == theme,
                                onClick = { themePreferences.setTheme(theme) },
                                label = { Text(label) },
                                leadingIcon = { Icon(icon, contentDescription = null) }
                            )
                        }
                    }
                }
            }

            SettingsSectionLabel("SOURCES")
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                shape = RoundedCornerShape(20.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    ListItem(
                        headlineContent = { Text("MangaDex") },
                        trailingContent = {
                            Checkbox(
                                checked = mangadexEnabled,
                                onCheckedChange = { 
                                    mangadexEnabled = it
                                    prefsManager.isMangaDexEnabled = it
                                }
                            )
                        },
                        colors = androidx.compose.material3.ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                        modifier = Modifier.clickable { 
                            mangadexEnabled = !mangadexEnabled
                            prefsManager.isMangaDexEnabled = mangadexEnabled
                        }
                    )
                    androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    ListItem(
                        headlineContent = { Text("WeebCentral") },
                        trailingContent = {
                            Checkbox(
                                checked = weebcentralEnabled,
                                onCheckedChange = { 
                                    weebcentralEnabled = it
                                    prefsManager.isWeebCentralEnabled = it
                                }
                            )
                        },
                        colors = androidx.compose.material3.ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                        modifier = Modifier.clickable { 
                            weebcentralEnabled = !weebcentralEnabled
                            prefsManager.isWeebCentralEnabled = weebcentralEnabled
                        }
                    )
                }
            }



            SettingsSectionLabel("CONTENT")
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                shape = RoundedCornerShape(20.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    ListItem(
                        headlineContent = { Text("Title Language") },
                        supportingContent = {
                            Text("Preferred language for manga titles.")
                        },
                        trailingContent = {
                            ExposedDropdownMenuBox(
                                expanded = languageDropdownExpanded,
                                onExpandedChange = { languageDropdownExpanded = !languageDropdownExpanded }
                            ) {
                                TextField(
                                    value = titleLanguage,
                                    onValueChange = {},
                                    readOnly = true,
                                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = languageDropdownExpanded) },
                                    modifier = Modifier.menuAnchor().fillMaxWidth(0.5f),
                                    colors = ExposedDropdownMenuDefaults.textFieldColors(
                                        focusedContainerColor = androidx.compose.ui.graphics.Color.Transparent,
                                        unfocusedContainerColor = androidx.compose.ui.graphics.Color.Transparent
                                    )
                                )
                                ExposedDropdownMenu(
                                    expanded = languageDropdownExpanded,
                                    onDismissRequest = { languageDropdownExpanded = false }
                                ) {
                                    listOf("English", "Romaji").forEach { option ->
                                        DropdownMenuItem(
                                            text = { Text(option) },
                                            onClick = {
                                                titleLanguage = option
                                                prefsManager.titleLanguage = option
                                                languageDropdownExpanded = false
                                            }
                                        )
                                    }
                                }
                            }
                        },
                        colors = androidx.compose.material3.ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
                    )
                    androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    ListItem(
                        headlineContent = { Text("Show 18+ Adult Content") },
                        supportingContent = {
                            Text("Include explicit adult titles in search results and related series.")
                        },
                        trailingContent = {
                            androidx.compose.material3.Switch(
                                checked = showAdultContent,
                                onCheckedChange = { 
                                    showAdultContent = it
                                    prefsManager.showAdultContent = it
                                }
                            )
                        },
                        colors = androidx.compose.material3.ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                        modifier = Modifier.clickable { 
                            showAdultContent = !showAdultContent
                            prefsManager.showAdultContent = showAdultContent
                        }
                    )
                }
            }

            SettingsSectionLabel("NOTIFICATIONS")
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                shape = RoundedCornerShape(20.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    ListItem(
                        headlineContent = { Text("New Release Notifications") },
                        supportingContent = {
                            Text("Notify once when new chapters are released for library manga.")
                        },
                        trailingContent = {
                            androidx.compose.material3.Switch(
                                checked = notificationsEnabled,
                                onCheckedChange = { setNotificationsEnabled(it) }
                            )
                        },
                        colors = androidx.compose.material3.ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                        modifier = Modifier.clickable { setNotificationsEnabled(!notificationsEnabled) }
                    )
                    androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    val remindersControlEnabled = notificationsEnabled
                    ListItem(
                        headlineContent = {
                            Text(
                                "Unread Release Reminders",
                                modifier = Modifier.alpha(if (remindersControlEnabled) 1f else 0.5f)
                            )
                        },
                        supportingContent = {
                            Text(
                                "Periodically remind you about unviewed new chapters until you open the manga.",
                                modifier = Modifier.alpha(if (remindersControlEnabled) 1f else 0.5f)
                            )
                        },
                        trailingContent = {
                            androidx.compose.material3.Switch(
                                checked = unreadRemindersEnabled,
                                enabled = remindersControlEnabled,
                                onCheckedChange = { setUnreadRemindersEnabled(it) }
                            )
                        },
                        colors = androidx.compose.material3.ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                        modifier = Modifier.clickable(enabled = remindersControlEnabled) {
                            setUnreadRemindersEnabled(!unreadRemindersEnabled)
                        }
                    )
                    androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    val frequencyControlEnabled = notificationsEnabled && unreadRemindersEnabled
                    val selectedFrequencyLabel = reminderFrequencyOptions
                        .firstOrNull { it.first == reminderFrequencyHours }?.second
                        ?: "Every $reminderFrequencyHours hours"
                    ListItem(
                        headlineContent = {
                            Text(
                                "Reminder Frequency",
                                modifier = Modifier.alpha(if (frequencyControlEnabled) 1f else 0.5f)
                            )
                        },
                        supportingContent = {
                            Text(
                                "How often unread new chapter reminders are sent.",
                                modifier = Modifier.alpha(if (frequencyControlEnabled) 1f else 0.5f)
                            )
                        },
                        trailingContent = {
                            ExposedDropdownMenuBox(
                                expanded = frequencyDropdownExpanded && frequencyControlEnabled,
                                onExpandedChange = {
                                    if (frequencyControlEnabled) {
                                        frequencyDropdownExpanded = !frequencyDropdownExpanded
                                    }
                                },
                                modifier = Modifier.alpha(if (frequencyControlEnabled) 1f else 0.5f)
                            ) {
                                TextField(
                                    value = selectedFrequencyLabel,
                                    onValueChange = {},
                                    readOnly = true,
                                    enabled = frequencyControlEnabled,
                                    singleLine = true,
                                    trailingIcon = {
                                        ExposedDropdownMenuDefaults.TrailingIcon(
                                            expanded = frequencyDropdownExpanded && frequencyControlEnabled
                                        )
                                    },
                                    modifier = Modifier.menuAnchor().width(168.dp),
                                    colors = ExposedDropdownMenuDefaults.textFieldColors(
                                        focusedContainerColor = androidx.compose.ui.graphics.Color.Transparent,
                                        unfocusedContainerColor = androidx.compose.ui.graphics.Color.Transparent,
                                        disabledContainerColor = androidx.compose.ui.graphics.Color.Transparent
                                    )
                                )
                                ExposedDropdownMenu(
                                    expanded = frequencyDropdownExpanded && frequencyControlEnabled,
                                    onDismissRequest = { frequencyDropdownExpanded = false }
                                ) {
                                    reminderFrequencyOptions.forEach { (hours, label) ->
                                        DropdownMenuItem(
                                            text = { Text(label) },
                                            onClick = {
                                                reminderFrequencyHours = hours
                                                prefsManager.reminderFrequencyHours = hours
                                                frequencyDropdownExpanded = false
                                                ChapterUpdateScheduler.schedule(context, replace = true)
                                            }
                                        )
                                    }
                                }
                            }
                        },
                        colors = androidx.compose.material3.ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
                    )
                }
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SettingsSectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 4.dp)
    )
}
