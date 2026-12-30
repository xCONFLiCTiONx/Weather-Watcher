package com.xconflictionx.weatherwatcher.ui

import android.app.TimePickerDialog
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.xconflictionx.weatherwatcher.storm.ui.StormViewModel
import com.xconflictionx.weatherwatcher.util.NotificationChannelMeta
import com.xconflictionx.weatherwatcher.util.NotificationHelper

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: WeatherViewModel,
    stormViewModel: StormViewModel,
    onNavigateBack: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    
    val location by viewModel.location.collectAsState()
    val appTheme by viewModel.appTheme.collectAsState()
    val appUnits by viewModel.appUnits.collectAsState()
    val selectedAlerts by viewModel.selectedAlerts.collectAsState()
    val allHazardTypes by viewModel.allHazardTypes.collectAsState()
    val dailyReportEnabled by viewModel.dailyReportEnabled.collectAsState()
    val dailyReportTime by viewModel.dailyReportTime.collectAsState()
    val rainAlertEnabled by viewModel.rainAlertEnabled.collectAsState()
    val trackWeatherEnabled by viewModel.trackWeatherEnabled.collectAsState()
    val locationUpdatesEnabled by viewModel.locationUpdatesEnabled.collectAsState()
    val regionalSafetyEnabled by viewModel.regionalSafetyEnabled.collectAsState()
    val infrastructureAlertsEnabled by viewModel.infrastructureAlertsEnabled.collectAsState()
    val localFeeds by viewModel.localFeeds.collectAsState()
    val isIgnoringBatteryOptimizations by viewModel.isIgnoringBatteryOptimizations.collectAsState()
    val consoleLogs by viewModel.consoleLogs.collectAsState()
    val serviceStatuses by viewModel.serviceStatuses.collectAsState()

    val masterNotificationsEnabled by viewModel.masterNotificationsEnabled.collectAsState()
    val inAppChannelStates by viewModel.inAppChannelStates.collectAsState()
    val systemChannelStates by viewModel.systemChannelStates.collectAsState()
    val systemNotificationsEnabled by viewModel.systemNotificationsEnabled.collectAsState()
    val stormState by stormViewModel.stormState.collectAsStateWithLifecycle()
    val stormSettings = stormState.settings

    var selectedHazardInfo by remember { mutableStateOf<String?>(null) }
    var locationInput by remember { mutableStateOf(location) }
    LaunchedEffect(location) { if (location.isNotBlank() && locationInput.isBlank()) locationInput = location }

    var notificationPermissionGranted by remember { 
        mutableStateOf(
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                androidx.core.content.ContextCompat.checkSelfPermission(
                    context,
                    android.Manifest.permission.POST_NOTIFICATIONS
                ) == android.content.pm.PackageManager.PERMISSION_GRANTED
            } else true
        )
    }
    var foregroundLocationGranted by remember {
        mutableStateOf(
            androidx.core.content.ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.ACCESS_FINE_LOCATION
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        )
    }
    var backgroundLocationGranted by remember { 
        mutableStateOf(
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                androidx.core.content.ContextCompat.checkSelfPermission(
                    context,
                    android.Manifest.permission.ACCESS_BACKGROUND_LOCATION
                ) == android.content.pm.PackageManager.PERMISSION_GRANTED
            } else true
        )
    }
    var searchQuery by remember { mutableStateOf("") }
    var consoleExpanded by remember { mutableStateOf(false) }

    fun checkPermissions() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            notificationPermissionGranted = androidx.core.content.ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.POST_NOTIFICATIONS
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        }
        
        foregroundLocationGranted = androidx.core.content.ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.ACCESS_FINE_LOCATION
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED

        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            backgroundLocationGranted = androidx.core.content.ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.ACCESS_BACKGROUND_LOCATION
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        }
    }

    LaunchedEffect(Unit) {
        checkPermissions()
        viewModel.refreshNotificationChannelStates()
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.updateBatteryOptimizationStatus()
                checkPermissions()
                viewModel.refreshNotificationChannelStates()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        checkPermissions()
        if (permissions[android.Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            permissions[android.Manifest.permission.ACCESS_COARSE_LOCATION] == true
        ) {
            viewModel.detectCurrentLocation()
        }
    }

    val backgroundLocationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        backgroundLocationGranted = isGranted
        if (isGranted) {
            viewModel.detectCurrentLocation()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(vertical = 12.dp)
        ) {
            // 1. System Permissions
            val showPermissions = !isIgnoringBatteryOptimizations || !foregroundLocationGranted || !backgroundLocationGranted || !notificationPermissionGranted
            if (showPermissions) {
                item {
                    SettingsSection(title = "System Permissions", icon = Icons.Default.AdminPanelSettings) {
                        PermissionCards(
                            isIgnoringBattery = isIgnoringBatteryOptimizations,
                            fgLocationGranted = foregroundLocationGranted,
                            bgLocationGranted = backgroundLocationGranted,
                            notificationGranted = notificationPermissionGranted,
                            onBatteryClick = { viewModel.openBatteryOptimizationSettings(context) },
                            onLocationClick = {
                                if (!foregroundLocationGranted) {
                                    permissionLauncher.launch(
                                        arrayOf(
                                            android.Manifest.permission.ACCESS_FINE_LOCATION,
                                            android.Manifest.permission.ACCESS_COARSE_LOCATION
                                        )
                                    )
                                } else if (!backgroundLocationGranted && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                                    backgroundLocationLauncher.launch(android.Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                                }
                            },
                            onNotificationClick = { viewModel.openAppNotificationSettings(context) }
                        )
                    }
                }
                item { HorizontalDivider() }
            }

            // 2. Service Status
            item {
                SettingsSection(title = "Service Status", icon = Icons.Default.CloudSync) {
                    ServiceStatusDashboard(
                        statuses = serviceStatuses,
                        infraEnabled = infrastructureAlertsEnabled,
                        regionalEnabled = regionalSafetyEnabled
                    )
                }
            }

            item { HorizontalDivider() }

            // 3. Appearance
            item {
                SettingsSection(title = "Appearance", icon = Icons.Default.Palette) {
                    ThemeSelection(appTheme) { viewModel.updateTheme(it) }
                }
            }

            item { HorizontalDivider() }

            // 4. Units
            item {
                SettingsSection(title = "Measurement Units", icon = Icons.Default.Straighten) {
                    UnitSelection(appUnits) { viewModel.updateUnits(it) }
                }
            }

            item { HorizontalDivider() }

            // 5. Location
            item {
                SettingsSection(title = "Location (US Only)", icon = Icons.Default.Map) {
                    LocationInputRow(
                        locationInput,
                        onValueChange = { locationInput = it },
                        onDetectClick = {
                            permissionLauncher.launch(
                                arrayOf(
                                    android.Manifest.permission.ACCESS_FINE_LOCATION,
                                    android.Manifest.permission.ACCESS_COARSE_LOCATION
                                )
                            )
                        },
                        onSaveClick = { viewModel.saveSettings(locationInput) }
                    )
                }
            }

            item { HorizontalDivider() }

            // 6. Unified Notification Control Center (In-App + Phone System Settings)
            item {
                SettingsSection(title = "Notification Control Center", icon = Icons.Default.NotificationsActive) {
                    NotificationControlCenter(
                        masterEnabled = masterNotificationsEnabled,
                        systemEnabled = systemNotificationsEnabled,
                        inAppStates = inAppChannelStates,
                        systemStates = systemChannelStates,
                        dailyReportEnabled = dailyReportEnabled,
                        dailyReportTime = dailyReportTime,
                        stormBackgroundMonitor = stormSettings.backgroundMonitorEnabled,
                        stormMinTier = stormSettings.minAlertTier,
                        onMasterToggle = { viewModel.updateMasterNotificationsEnabled(it) },
                        onChannelToggle = { channelId, enabled ->
                            viewModel.updateChannelEnabled(channelId, enabled)
                        },
                        onStormMonitorToggle = { enabled ->
                            stormViewModel.updateSettings { it.copy(backgroundMonitorEnabled = enabled) }
                        },
                        onStormMinTierChange = { tier ->
                            stormViewModel.updateSettings { it.copy(minAlertTier = tier) }
                        },
                        onDailyReportTimeClick = { h, m ->
                            TimePickerDialog(context, { _, h2, m2 -> viewModel.updateDailyReportTime(h2, m2) }, h, m, false).show()
                        },
                        onOpenAppNotificationSettings = { viewModel.openAppNotificationSettings(context) },
                        onOpenChannelSettings = { channelId -> viewModel.openChannelNotificationSettings(context, channelId) },
                        onSendTestNotification = {
                            val sent = viewModel.sendTestNotification(NotificationHelper.CHANNEL_STORM_WARNING)
                            if (!sent) {
                                viewModel.openAppNotificationSettings(context)
                            }
                        }
                    )
                }
            }

            item { HorizontalDivider() }

            // 6b. Storm Tracker Engine & Radar Preferences
            item {
                SettingsSection(title = "Storm Tracker & Radar", icon = Icons.Default.Radar) {
                    StormTrackerSettingsCard(
                        followGpsEnabled = stormSettings.followGpsEnabled,
                        quietBroadRotation = stormSettings.quietBroadRotation,
                        coverageMode = stormSettings.coverageMode,
                        onFollowGpsToggle = { on -> stormViewModel.updateSettings { it.copy(followGpsEnabled = on) } },
                        onQuietRotationToggle = { on -> stormViewModel.updateSettings { it.copy(quietBroadRotation = on) } },
                        onCoverageModeChange = { mode -> stormViewModel.updateSettings { it.copy(coverageMode = mode) } }
                    )
                }
            }

            item { HorizontalDivider() }

            // 7. Local Alerts
            item {
                SettingsSection(title = "Local Alerts & Safety", icon = Icons.Default.GppGood) {
                    LocalSafetyToggles(
                        regionalSafetyEnabled,
                        infrastructureAlertsEnabled,
                        localFeeds,
                        onRegionalToggle = { viewModel.updateRegionalSafetyEnabled(it) },
                        onInfraToggle = { viewModel.updateInfrastructureAlertsEnabled(it) }
                    )
                }
            }

            item { HorizontalDivider() }

            // 8. Hazard Selection (ULTRA OPTIMIZED)
            item {
                Text(
                    text = "Hazard Selection",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.ExtraBold
                )
            }

            item {
                HazardSelectionHeader(
                    searchQuery,
                    onSearchChange = { searchQuery = it },
                    onSelectAll = { viewModel.selectAllAlerts() },
                    onClearAll = { viewModel.clearAllAlerts() }
                )
            }

            val filteredHazards = allHazardTypes
                .filter { it.contains(searchQuery, ignoreCase = true) }
                .sorted()

            val groupedHazards = run {
                val groups = linkedMapOf<String, MutableList<String>>(
                    "Severe Storms & Tornado" to mutableListOf(),
                    "Flood & Water" to mutableListOf(),
                    "Winter & Cold" to mutableListOf(),
                    "Wind, Heat & Fire" to mutableListOf(),
                    "Civil & Local Safety" to mutableListOf(),
                    "Marine & Other" to mutableListOf()
                )
                filteredHazards.forEach { h ->
                    val low = h.lowercase()
                    when {
                        low.contains("tornado") || low.contains("thunderstorm") || low.contains("storm") || low.contains("squall") ->
                            groups["Severe Storms & Tornado"]!!.add(h)
                        low.contains("flood") || low.contains("tsunami") || low.contains("hydro") || low.contains("water") || low.contains("boil") ->
                            groups["Flood & Water"]!!.add(h)
                        low.contains("snow") || low.contains("blizzard") || low.contains("winter") || low.contains("ice") || low.contains("freeze") || low.contains("frost") || low.contains("cold") || low.contains("chill") ->
                            groups["Winter & Cold"]!!.add(h)
                        low.contains("wind") || low.contains("heat") || low.contains("fire") || low.contains("red flag") || low.contains("dust") || low.contains("smoke") || low.contains("fog") || low.contains("air quality") ->
                            groups["Wind, Heat & Fire"]!!.add(h)
                        low.contains("civil") || low.contains("emergency") || low.contains("amber") || low.contains("evacuation") || low.contains("shelter") || low.contains("law") || low.contains("911") || low.contains("hazard") || low.contains("nuclear") || low.contains("radiological") ->
                            groups["Civil & Local Safety"]!!.add(h)
                        else -> groups["Marine & Other"]!!.add(h)
                    }
                }
                groups.filterValues { it.isNotEmpty() }
            }

            groupedHazards.forEach { (categoryName, hazards) ->
                item(key = "cat_$categoryName") {
                    var expanded by remember(searchQuery) { mutableStateOf(searchQuery.isNotBlank()) }
                    val selectedCount = hazards.count { h ->
                        !selectedAlerts.contains("__NONE__") && (selectedAlerts.isEmpty() || selectedAlerts.contains(h))
                    }
                    OutlinedCard(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.outlinedCardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                        )
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { expanded = !expanded }
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = categoryName,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f)
                                )
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    shape = RoundedCornerShape(999.dp)
                                ) {
                                    Text(
                                        text = "$selectedCount/${hazards.size}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(6.dp))
                                Icon(
                                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                    contentDescription = if (expanded) "Collapse" else "Expand",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            if (expanded) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    hazards.chunked(2).forEach { rowItems ->
                                        Row(modifier = Modifier.fillMaxWidth()) {
                                            rowItems.forEach { hazardId ->
                                                val isChecked = !selectedAlerts.contains("__NONE__") && (selectedAlerts.isEmpty() || selectedAlerts.contains(hazardId))
                                                Row(
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .clickable { viewModel.toggleAlert(hazardId) }
                                                        .padding(vertical = 2.dp, horizontal = 2.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Checkbox(
                                                        checked = isChecked,
                                                        onCheckedChange = { viewModel.toggleAlert(hazardId) },
                                                        modifier = Modifier.size(34.dp)
                                                    )
                                                    Text(
                                                        text = hazardId,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        maxLines = 2,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier
                                                            .weight(1f)
                                                            .clickable { selectedHazardInfo = hazardId }
                                                    )
                                                }
                                            }
                                            if (rowItems.size == 1) Spacer(modifier = Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            
            if (allHazardTypes.isEmpty()) {
                item {
                    Text(
                        text = "Loading hazard types...",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(8.dp)
                    )
                }
            }

            item { HorizontalDivider() }

            // 9. System Console
            item {
                SettingsSection(title = "System Console", icon = Icons.Default.Terminal) {
                    ConsoleCard(
                        consoleExpanded,
                        consoleLogs,
                        onToggleExpand = { consoleExpanded = !consoleExpanded },
                        onClearLogs = { com.xconflictionx.weatherwatcher.util.ConsoleManager.clear() }
                    )
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("NWS Service Active", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
            }
            
            item { Spacer(modifier = Modifier.height(40.dp)) }
        }

        if (selectedHazardInfo != null) {
            HazardDetailDialog(selectedHazardInfo!!, selectedAlerts, onToggle = { viewModel.toggleAlert(it) }, onDismiss = { selectedHazardInfo = null })
        }
    }
}

@Composable
fun PermissionCards(
    isIgnoringBattery: Boolean,
    fgLocationGranted: Boolean,
    bgLocationGranted: Boolean,
    notificationGranted: Boolean,
    onBatteryClick: () -> Unit,
    onLocationClick: () -> Unit,
    onNotificationClick: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!isIgnoringBattery) {
            OutlinedCard(
                onClick = onBatteryClick,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.outlinedCardColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.1f)
                )
            ) {
                Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(imageVector = Icons.Default.BatteryAlert, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                    Spacer(modifier = Modifier.width(16.dp))
                    Column {
                        Text(text = "Battery: Optimized (Restricted)", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                        Text(text = "Phone may sleep app. Tap to change to 'Don't Optimize'.", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }

        if (!fgLocationGranted || !bgLocationGranted) {
            val title = if (!fgLocationGranted) "Location: Disabled" else "Location: While using only"
            val sub = if (!fgLocationGranted) "Tap to grant basic location access." else "Tap to change to 'Allow all the time' for 24/7 monitoring."
            
            OutlinedCard(
                onClick = onLocationClick,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.outlinedCardColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.1f)
                )
            ) {
                Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(imageVector = Icons.Default.GpsOff, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                    Spacer(modifier = Modifier.width(16.dp))
                    Column {
                        Text(text = title, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                        Text(text = sub, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }

        if (!notificationGranted) {
            OutlinedCard(
                onClick = onNotificationClick,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.outlinedCardColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.1f)
                )
            ) {
                Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(imageVector = Icons.Default.NotificationsOff, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                    Spacer(modifier = Modifier.width(16.dp))
                    Column {
                        Text(text = "Notifications: Disabled", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                        Text(text = "Tap to enable in Phone Notification Settings.", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}

@Composable
fun ServiceStatusDashboard(
    statuses: Map<String, Boolean>, 
    infraEnabled: Boolean, 
    regionalEnabled: Boolean
) {
    OutlinedCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp), shape = RoundedCornerShape(12.dp)) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val services = listOf(
                "NWS Forecasts",
                "NWS Severe Alerts",
                "Regional Safety",
                "Open-Meteo (AQI/Sun)",
                "Community Infrastructure"
            )
            
            services.forEach { service ->
                val isEnabled = when (service) {
                    "Community Infrastructure" -> infraEnabled
                    "Regional Safety" -> regionalEnabled
                    else -> true
                }
                
                val isConnected = statuses[service] ?: true
                
                val statusLabel = when {
                    !isEnabled -> "Disabled"
                    isConnected -> "Connected"
                    else -> "Failed"
                }
                
                val statusColor = when {
                    !isEnabled -> Color.Gray
                    isConnected -> Color(0xFF4CAF50)
                    else -> Color(0xFFF44336)
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(text = service, style = MaterialTheme.typography.bodyMedium)
                    Surface(color = statusColor.copy(alpha = 0.1f), shape = RoundedCornerShape(8.dp)) {
                        Row(modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(modifier = Modifier.size(8.dp).background(statusColor, androidx.compose.foundation.shape.CircleShape))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(text = statusLabel, style = MaterialTheme.typography.labelSmall, color = statusColor, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ThemeSelection(current: String, onSelect: (String) -> Unit) {
    val themeOptions = listOf("system" to "System Default", "light" to "Standard (Light)", "dark" to "Dark Mode")
    Column(Modifier.selectableGroup()) {
        themeOptions.forEach { (id, label) ->
            Row(Modifier.fillMaxWidth().height(48.dp).selectable(selected = (current == id), onClick = { onSelect(id) }, role = Role.RadioButton).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = (current == id), onClick = null)
                Text(text = label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 16.dp))
            }
        }
    }
}

@Composable
fun UnitSelection(current: String, onSelect: (String) -> Unit) {
    val unitOptions = listOf("imperial" to "Fahrenheit (°F)", "metric" to "Celsius (°C)")
    Column(Modifier.selectableGroup()) {
        unitOptions.forEach { (id, label) ->
            Row(Modifier.fillMaxWidth().height(48.dp).selectable(selected = (current == id), onClick = { onSelect(id) }, role = Role.RadioButton).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = (current == id), onClick = null)
                Text(text = label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 16.dp))
            }
        }
    }
}

@Composable
fun LocationInputRow(input: String, onValueChange: (String) -> Unit, onDetectClick: () -> Unit, onSaveClick: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(value = input, onValueChange = onValueChange, label = { Text("City or Zip Code") }, modifier = Modifier.weight(1f), singleLine = true, shape = RoundedCornerShape(12.dp))
            IconButton(onClick = onDetectClick, colors = IconButtonDefaults.iconButtonColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                Icon(Icons.Default.LocationOn, contentDescription = "Detect")
            }
        }
        Button(onClick = onSaveClick, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) { Text("Save & Update Weather") }
    }
}

@Composable
fun NotificationControlCenter(
    masterEnabled: Boolean,
    systemEnabled: Boolean,
    inAppStates: Map<String, Boolean>,
    systemStates: Map<String, Boolean>,
    dailyReportEnabled: Boolean,
    dailyReportTime: Pair<Int, Int>,
    stormBackgroundMonitor: Boolean,
    stormMinTier: Int,
    onMasterToggle: (Boolean) -> Unit,
    onChannelToggle: (String, Boolean) -> Unit,
    onStormMonitorToggle: (Boolean) -> Unit,
    onStormMinTierChange: (Int) -> Unit,
    onDailyReportTimeClick: (Int, Int) -> Unit,
    onOpenAppNotificationSettings: () -> Unit,
    onOpenChannelSettings: (String) -> Unit,
    onSendTestNotification: () -> Unit
) {
    val weatherChannels = remember {
        NotificationHelper.ALL_CHANNELS.filter { it.groupId == NotificationHelper.GROUP_WEATHER_WATCHER }
    }
    val stormChannels = remember {
        NotificationHelper.ALL_CHANNELS.filter { it.groupId == NotificationHelper.GROUP_STORM_TRACKER }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Master Switch & Phone Notification Settings shortcut
        OutlinedCard(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            shape = RoundedCornerShape(14.dp)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Allow App Notifications", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(
                            if (masterEnabled) "All enabled categories below can send alerts."
                            else "All in-app alerts are paused.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(checked = masterEnabled, onCheckedChange = onMasterToggle)
                }

                if (!systemEnabled) {
                    Surface(
                        onClick = onOpenAppNotificationSettings,
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.25f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.NotificationsOff, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                            Text(
                                "Blocked in Phone Settings — tap to enable.",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.error,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onOpenAppNotificationSettings,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Phone Settings", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
                    }
                    FilledTonalButton(
                        onClick = onSendTestNotification,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Default.NotificationsActive, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Test Alert", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }

        // Group 1: Weather Watcher Channels
        Text(
            text = "WEATHER WATCHER ALERTS",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
        )
        OutlinedCard(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            shape = RoundedCornerShape(14.dp)
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                weatherChannels.forEachIndexed { idx, meta ->
                    val inAppOn = inAppStates[meta.id] ?: true
                    val systemOn = systemStates[meta.id] ?: true
                    NotificationChannelRow(
                        meta = meta,
                        checked = inAppOn,
                        masterEnabled = masterEnabled,
                        systemChannelEnabled = systemOn && systemEnabled,
                        onCheckedChange = { onChannelToggle(meta.id, it) },
                        onOpenSystemChannel = { onOpenChannelSettings(meta.id) }
                    )
                    if (meta.id == NotificationHelper.CHANNEL_DAILY_ID && dailyReportEnabled && masterEnabled) {
                        val (h, m) = dailyReportTime
                        OutlinedCard(
                            onClick = { onDailyReportTimeClick(h, m) },
                            modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 4.dp),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp).fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Daily Reporting Time", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    text = String.format(java.util.Locale.US, "%02d:%02d %s", if (h == 0 || h == 12) 12 else h % 12, m, if (h < 12) "AM" else "PM"),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                    if (idx < weatherChannels.lastIndex) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    }
                }
            }
        }

        // Group 2: Storm Tracker Channels
        Text(
            text = "STORM TRACKER & RADAR ALERTS",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
        )
        OutlinedCard(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            shape = RoundedCornerShape(14.dp)
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                stormChannels.forEachIndexed { idx, meta ->
                    val isMonitor = meta.id == NotificationHelper.CHANNEL_STORM_MONITOR
                    val inAppOn = if (isMonitor) stormBackgroundMonitor else (inAppStates[meta.id] ?: true)
                    val systemOn = systemStates[meta.id] ?: true
                    NotificationChannelRow(
                        meta = meta,
                        checked = inAppOn,
                        masterEnabled = if (isMonitor) true else masterEnabled,
                        systemChannelEnabled = systemOn && systemEnabled,
                        onCheckedChange = { on ->
                            if (isMonitor) onStormMonitorToggle(on) else onChannelToggle(meta.id, on)
                        },
                        onOpenSystemChannel = { onOpenChannelSettings(meta.id) }
                    )
                    if (idx < stormChannels.lastIndex) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                Text(
                    text = "Minimum Auto-Alert Threat Tier",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(1 to "T1 Watch", 2 to "T2 Severe", 3 to "T3 Shelter", 4 to "T4 EF3+").forEach { (tier, label) ->
                        FilterChip(
                            selected = stormMinTier == tier,
                            onClick = { onStormMinTierChange(tier) },
                            label = { Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NotificationChannelRow(
    meta: NotificationChannelMeta,
    checked: Boolean,
    masterEnabled: Boolean,
    systemChannelEnabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    onOpenSystemChannel: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = meta.name,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (masterEnabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = meta.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (!systemChannelEnabled) {
                Text(
                    text = "Muted in Phone Settings · Tap tune icon to enable",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 2.dp).clickable(onClick = onOpenSystemChannel)
                )
            }
        }
        IconButton(
            onClick = onOpenSystemChannel,
            modifier = Modifier.size(36.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Tune,
                contentDescription = "Phone notification settings for ${meta.name}",
                tint = if (!systemChannelEnabled) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
        }
        Switch(
            checked = checked && masterEnabled,
            enabled = masterEnabled,
            onCheckedChange = onCheckedChange
        )
    }
}

@Composable
fun StormTrackerSettingsCard(
    followGpsEnabled: Boolean,
    quietBroadRotation: Boolean,
    coverageMode: String,
    onFollowGpsToggle: (Boolean) -> Unit,
    onQuietRotationToggle: (Boolean) -> Unit,
    onCoverageModeChange: (String) -> Unit
) {
    OutlinedCard(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Follow My Location (Live GPS)", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "Auto-updates storm CPA/ETA & nearest NEXRAD radar as you travel.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = followGpsEnabled, onCheckedChange = onFollowGpsToggle)
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Filter Weak Rotation Noise", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "Quiets broad meso 1–3 and storms passing cleanly away.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = quietBroadRotation, onCheckedChange = onQuietRotationToggle)
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Radar & NWS Coverage", style = MaterialTheme.typography.bodyLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("regional" to "Regional Corridor", "us" to "Entire US").forEach { (code, label) ->
                        FilterChip(
                            selected = coverageMode == code,
                            onClick = { onCoverageModeChange(code) },
                            label = { Text(label) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun LocalSafetyToggles(regionalEnabled: Boolean, infraEnabled: Boolean, feeds: List<com.xconflictionx.weatherwatcher.data.ArcgisItem>, onRegionalToggle: (Boolean) -> Unit, onInfraToggle: (Boolean) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Column(modifier = Modifier.weight(1f)) { Text("Regional Safety", style = MaterialTheme.typography.bodyLarge); Text("FEMA & State safety alerts.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            Switch(checked = regionalEnabled, onCheckedChange = onRegionalToggle)
        }
        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Column(modifier = Modifier.weight(1f)) { Text("Community Infrastructure", style = MaterialTheme.typography.bodyLarge); Text("Local road and utility updates.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            Switch(checked = infraEnabled, onCheckedChange = onInfraToggle)
        }
        if (infraEnabled && feeds.isNotEmpty()) {
            feeds.forEach { feed ->
                Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Link, contentDescription = null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.secondary)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(text = feed.title, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
fun HazardSelectionHeader(query: String, onSearchChange: (String) -> Unit, onSelectAll: () -> Unit, onClearAll: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(value = query, onValueChange = onSearchChange, label = { Text("Search Hazards") }, modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp), leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) }, singleLine = true, shape = RoundedCornerShape(12.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(
                onClick = onSelectAll,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)
            ) { Text("Select All") }
            TextButton(
                onClick = onClearAll,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)
            ) { Text("Clear All") }
        }
    }
}

@Composable
fun ConsoleCard(expanded: Boolean, logs: List<com.xconflictionx.weatherwatcher.util.LogEntry>, onToggleExpand: () -> Unit, onClearLogs: () -> Unit) {
    OutlinedCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp), shape = RoundedCornerShape(12.dp)) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Live Debug Logs", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Row {
                    IconButton(onClick = onClearLogs) { Icon(Icons.Default.DeleteSweep, contentDescription = "Clear", modifier = Modifier.size(20.dp)) }
                    IconButton(onClick = onToggleExpand) { Icon(imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, contentDescription = "Toggle") }
                }
            }
            if (expanded) {
                if (logs.isEmpty()) {
                    Text("No system errors recorded.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f), modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp), textAlign = TextAlign.Center)
                } else {
                    Column(modifier = Modifier.fillMaxWidth().heightIn(max = 300.dp).verticalScroll(rememberScrollState()).background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f), RoundedCornerShape(8.dp)).padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        logs.forEach { ConsoleEntryItem(it) }
                    }
                }
            } else {
                Text(text = "${logs.size} logs recorded. Tap expand to view.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun ConsoleEntryItem(entry: com.xconflictionx.weatherwatcher.util.LogEntry) {
    var detailExpanded by remember { mutableStateOf(false) }
    val clipboardManager = androidx.compose.ui.platform.LocalClipboardManager.current
    val timeStr = java.time.Instant.ofEpochMilli(entry.timestamp).atZone(java.time.ZoneId.systemDefault()).format(java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss"))

    Column(modifier = Modifier.fillMaxWidth().clickable { if (entry.error != null) detailExpanded = !detailExpanded }.padding(4.dp)) {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Row(modifier = Modifier.weight(1f)) {
                Text(text = "[$timeStr]", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.width(8.dp))
                Text(text = "${entry.tag}: ${entry.message}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = { val fullText = "[$timeStr] ${entry.tag}: ${entry.message}\n\n${entry.error ?: ""}"; clipboardManager.setText(androidx.compose.ui.text.AnnotatedString(fullText)) }, modifier = Modifier.size(24.dp)) {
                Icon(imageVector = Icons.Default.ContentCopy, contentDescription = "Copy", modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
            }
        }
        if (detailExpanded && entry.error != null) {
            Surface(modifier = Modifier.padding(top = 4.dp, start = 8.dp), color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.4f), shape = RoundedCornerShape(4.dp)) {
                Text(text = entry.error, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.padding(8.dp), fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, maxLines = 10, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
fun HazardDetailDialog(name: String, selected: Set<String>, onToggle: (String) -> Unit, onDismiss: () -> Unit) {
    val isEnabled = !selected.contains("__NONE__") && (selected.isEmpty() || selected.contains(name))
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(name, fontWeight = FontWeight.Bold) },
        text = { Text("Detailed information for $name alerts. You will receive real-time notifications when this hazard is active.", style = MaterialTheme.typography.bodyMedium) },
        confirmButton = { 
            Button(
                onClick = { if (!isEnabled) onToggle(name); onDismiss() },
                colors = ButtonDefaults.buttonColors(contentColor = Color.White)
            ) { Text("Enable") } 
        },
        dismissButton = { 
            TextButton(
                onClick = { if (isEnabled) onToggle(name); onDismiss() },
                colors = ButtonDefaults.textButtonColors(contentColor = Color.White)
            ) { Text("Disable") } 
        }
    )
}

@Composable
fun SettingsSection(title: String, icon: ImageVector, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
            Spacer(modifier = Modifier.width(12.dp))
            Text(text = title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.ExtraBold)
        }
        content()
    }
}
