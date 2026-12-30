package com.xconflictionx.weatherwatcher

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.xconflictionx.weatherwatcher.storm.ui.StormTrackerScreen
import com.xconflictionx.weatherwatcher.storm.ui.StormViewModel
import com.xconflictionx.weatherwatcher.ui.AlertsScreen
import com.xconflictionx.weatherwatcher.ui.SettingsScreen
import com.xconflictionx.weatherwatcher.ui.WeatherViewModel
import com.xconflictionx.weatherwatcher.ui.theme.WeatherWatcherTheme
import com.xconflictionx.weatherwatcher.util.NotificationHelper
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {

    private lateinit var viewModel: WeatherViewModel
    private lateinit var stormViewModel: StormViewModel
    private val pendingRoute = MutableStateFlow<String?>(null)

    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val locationGranted = permissions[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
                permissions[Manifest.permission.ACCESS_COARSE_LOCATION] == true

        if (locationGranted) {
            viewModel.detectCurrentLocation()
            if (::stormViewModel.isInitialized) {
                stormViewModel.onLocationPermissionResult()
            }
        }
        if (::stormViewModel.isInitialized) {
            stormViewModel.startBackgroundMonitorIfEnabled()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        pendingRoute.value = intent?.getStringExtra(NotificationHelper.EXTRA_OPEN_ROUTE)

        setContent {
            viewModel = viewModel()
            stormViewModel = viewModel()
            val themeMode by viewModel.appTheme.collectAsState()
            val location by viewModel.location.collectAsState()
            val stormState by stormViewModel.stormState.collectAsStateWithLifecycle()
            val deepLinkRoute by pendingRoute.collectAsState()

            val primaryAssessment = stormState.assessments.firstOrNull()
            val stormTier = primaryAssessment?.tier ?: stormState.health.maxTier
            val stormBadge = primaryAssessment?.badge

            val prefs = remember { getSharedPreferences("weather_prefs", MODE_PRIVATE) }
            var showOnboarding by remember { mutableStateOf(!prefs.getBoolean("onboarding_completed", false)) }

            fun launchCorePermissions() {
                val permissionsToRequest = mutableListOf<String>()
                permissionsToRequest.add(Manifest.permission.ACCESS_FINE_LOCATION)
                permissionsToRequest.add(Manifest.permission.ACCESS_COARSE_LOCATION)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    val status = androidx.core.content.ContextCompat.checkSelfPermission(
                        this@MainActivity,
                        Manifest.permission.POST_NOTIFICATIONS
                    )
                    if (status != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                        permissionsToRequest.add(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
                if (permissionsToRequest.isNotEmpty()) {
                    requestPermissionLauncher.launch(permissionsToRequest.toTypedArray())
                } else {
                    stormViewModel.startBackgroundMonitorIfEnabled()
                }
            }

            // If onboarding already completed, keep background monitor running
            LaunchedEffect(showOnboarding) {
                if (!showOnboarding) {
                    stormViewModel.startBackgroundMonitorIfEnabled()
                }
            }

            WeatherWatcherTheme(themeMode = themeMode) {
                if (showOnboarding) {
                    AlertDialog(
                        onDismissRequest = {
                            prefs.edit().putBoolean("onboarding_completed", true).apply()
                            showOnboarding = false
                        },
                        icon = {
                            Icon(
                                imageVector = Icons.Rounded.Shield,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(36.dp)
                            )
                        },
                        title = {
                            Text(
                                text = "Welcome to Weather Watcher",
                                fontWeight = FontWeight.Bold
                            )
                        },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(
                                    text = "Let's get you set up in one tap so you receive accurate local forecasts, severe storm warnings, and local safety alerts (including boil-water advisories).",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                Row(
                                    verticalAlignment = Alignment.Top,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(Icons.Rounded.LocationOn, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Text(
                                        text = "Location Access: Used to fetch your local weather, radar, and nearby emergency alerts. Optional background location is only used if you enable 24/7 storm monitoring in Settings.",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                                Row(
                                    verticalAlignment = Alignment.Top,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(Icons.Rounded.NotificationsActive, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Text(
                                        text = "Notifications: Used to alert you immediately when severe weather or local safety advisories are issued.",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }
                        },
                        confirmButton = {
                            Button(
                                onClick = {
                                    prefs.edit().putBoolean("onboarding_completed", true).apply()
                                    showOnboarding = false
                                    launchCorePermissions()
                                },
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("Allow & Get Started")
                            }
                        },
                        dismissButton = {
                            TextButton(
                                onClick = {
                                    prefs.edit().putBoolean("onboarding_completed", true).apply()
                                    showOnboarding = false
                                }
                            ) {
                                Text("Later")
                            }
                        }
                    )
                }
                val navController = rememberNavController()

                LaunchedEffect(deepLinkRoute) {
                    val target = deepLinkRoute
                    if (!target.isNullOrBlank()) {
                        if (navController.currentDestination?.route != target) {
                            navController.navigate(target) {
                                launchSingleTop = true
                            }
                        }
                        pendingRoute.value = null
                    }
                }

                NavHost(navController = navController, startDestination = "alerts") {
                    composable("alerts") {
                        AlertsScreen(
                            viewModel = viewModel,
                            stormThreatTier = stormTier,
                            stormBadgeLabel = stormBadge,
                            onNavigateToStormTracker = {
                                if (navController.currentDestination?.route != "storm_tracker") {
                                    navController.navigate("storm_tracker") {
                                        launchSingleTop = true
                                    }
                                }
                            },
                            onNavigateToSettings = {
                                if (navController.currentDestination?.route != "settings") {
                                    navController.navigate("settings") {
                                        launchSingleTop = true
                                    }
                                }
                            }
                        )
                    }
                    composable("storm_tracker") {
                        StormTrackerScreen(
                            vm = stormViewModel,
                            onNavigateBack = {
                                if (navController.currentDestination?.route == "storm_tracker") {
                                    navController.popBackStack()
                                }
                            },
                            onNavigateToSettings = {
                                if (navController.currentDestination?.route != "settings") {
                                    navController.navigate("settings") {
                                        launchSingleTop = true
                                    }
                                }
                            }
                        )
                    }
                    composable("settings") {
                        SettingsScreen(
                            viewModel = viewModel,
                            stormViewModel = stormViewModel,
                            onNavigateBack = {
                                if (navController.currentDestination?.route == "settings") {
                                    navController.popBackStack()
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra(NotificationHelper.EXTRA_OPEN_ROUTE)?.let {
            pendingRoute.value = it
        }
    }

    override fun onStart() {
        super.onStart()
        val app = application as WeatherWatcherApp
        app.stormEngine.setForegroundUi(true)
        app.stormLocationTracker.setHighPowerMode(true)
    }

    override fun onStop() {
        super.onStop()
        val app = application as WeatherWatcherApp
        app.stormEngine.setForegroundUi(false)
        app.stormLocationTracker.setHighPowerMode(false)
    }
}
