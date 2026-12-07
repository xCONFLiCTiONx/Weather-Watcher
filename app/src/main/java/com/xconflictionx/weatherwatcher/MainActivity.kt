package com.xconflictionx.weatherwatcher

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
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

            // Robust check for permissions on launch
            LaunchedEffect(Unit) {
                val permissionsToRequest = mutableListOf<String>()

                if (location.isBlank() || location == "New York") {
                    permissionsToRequest.add(Manifest.permission.ACCESS_FINE_LOCATION)
                    permissionsToRequest.add(Manifest.permission.ACCESS_COARSE_LOCATION)
                }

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

            WeatherWatcherTheme(themeMode = themeMode) {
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
