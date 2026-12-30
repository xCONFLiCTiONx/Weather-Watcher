package com.xconflictionx.weatherwatcher.storm.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.xconflictionx.weatherwatcher.storm.data.RadarProduct
import com.xconflictionx.weatherwatcher.storm.ui.theme.*
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StormTrackerScreen(
    vm: StormViewModel,
    onNavigateBack: () -> Unit,
    onNavigateToSettings: () -> Unit
) {
    XStormTrackerTheme {
        val context = LocalContext.current
        val state by vm.stormState.collectAsStateWithLifecycle()
        val ui by vm.ui.collectAsStateWithLifecycle()
        val gps by vm.gpsStatus.collectAsStateWithLifecycle()
        val overlayPayloadJson by vm.overlayPayloadJson.collectAsStateWithLifecycle()

        val startupPermLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions()
        ) {
            vm.onLocationPermissionResult()
            vm.startBackgroundMonitorIfEnabled()
        }

        val bgLocationPermLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { granted ->
            vm.onLocationPermissionResult()
            if (granted) {
                vm.showBanner("Background GPS enabled — follows your location even with screen off.")
            } else {
                vm.showBanner("Select 'Allow all the time' in App Info -> Permissions for screen-off GPS.")
            }
        }

        LaunchedEffect(Unit) {
            val needed = mutableListOf<String>()
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                needed += Manifest.permission.ACCESS_FINE_LOCATION
                needed += Manifest.permission.ACCESS_COARSE_LOCATION
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                needed += Manifest.permission.POST_NOTIFICATIONS
            }
            if (needed.isNotEmpty()) {
                startupPermLauncher.launch(needed.toTypedArray())
            } else {
                vm.startBackgroundMonitorIfEnabled()
            }
        }

        val gpsPermLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions()
        ) { perms ->
            val granted = perms[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
                perms[Manifest.permission.ACCESS_COARSE_LOCATION] == true
            if (granted) {
                vm.onLocationPermissionResult()
                fetchBestLastLocation(context)?.let {
                    vm.applyGpsCoordinates(it.latitude, it.longitude)
                }
            } else {
                vm.showBanner("Precise GPS permission denied — use ZIP search or Pick on Map.")
            }
        }

        fun requestGps() {
            val hasFine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
            if (hasFine) {
                vm.onLocationPermissionResult()
                fetchBestLastLocation(context)?.let {
                    vm.applyGpsCoordinates(it.latitude, it.longitude)
                } ?: vm.showBanner("Acquiring high-accuracy GPS fix...")
            } else {
                gpsPermLauncher.launch(
                    arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
                )
            }
        }

        fun requestBackgroundGps() {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                bgLocationPermLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
            }
        }

        val selectedLoc = state.locations.firstOrNull { it.id == ui.selectedLocId } ?: state.locations.firstOrNull()
        val assessment = state.assessments.firstOrNull { it.locationId == selectedLoc?.id } ?: state.assessments.firstOrNull()
        val insight = state.insights.firstOrNull { it.locationId == selectedLoc?.id } ?: state.insights.firstOrNull()
        val localWx = selectedLoc?.let { state.localWeather[it.id] }
        val tier = assessment?.tier ?: 0
        val threatCount = (assessment?.activeThreats?.size ?: 0) + (assessment?.insideWarningCount ?: 0)
        val insightTrigCount = insight?.qualifyingTriggers?.size ?: 0

        Box(modifier = Modifier.fillMaxSize().background(AppBg)) {
            // 1) Full-Bleed Live Interactive Radar Map
            RadarMapView(
                modifier = Modifier.fillMaxSize(),
                overlayPayloadJson = overlayPayloadJson,
                radarProduct = ui.radarProduct,
                radarSite = ui.radarSite,
                radarOpacity = ui.radarOpacity,
                basemap = ui.basemap,
                overlays = ui.overlays,
                frameIdx = ui.frameIdx,
                playing = ui.playing,
                pickMapMode = ui.pickMapMode,
                cameraTarget = ui.cameraTarget,
                refreshSeq = ui.refreshSeq,
                onSwitchRadar = { vm.switchRadarToVelocity(it) },
                onMapPicked = { lat, lon -> vm.onMapPicked(lat, lon) }
            )

            // 2) Top-Left Back Button + Floating Status Pill + Degraded / Drill Strips
            Column(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Back to Weather Watcher Dashboard
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                Brush.verticalGradient(listOf(Color(0xE6252A36), Color(0xD9161922)))
                            )
                            .border(
                                1.dp,
                                Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.22f), Color.White.copy(alpha = 0.06f))),
                                RoundedCornerShape(14.dp)
                            )
                            .clickable(onClick = onNavigateBack),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back to Weather Watcher",
                            tint = TextPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                Brush.verticalGradient(listOf(Color(0xE6252A36), Color(0xD9161922)))
                            )
                            .border(
                                1.2.dp,
                                if (tier >= 2) Brush.verticalGradient(listOf(tierColor(tier), tierColor(tier).copy(alpha = 0.5f)))
                                else Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.22f), Color.White.copy(alpha = 0.06f))),
                                RoundedCornerShape(14.dp)
                            )
                            .clickable { vm.toggleSheet(ActiveSheet.INFO) }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(tierColor(tier))
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = selectedLoc?.name?.replace(Regex("""\s*\(.*?\)\s*"""), "")?.trim()?.ifBlank { selectedLoc.name }
                                        ?: "Tap to Add Location",
                                    color = TextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                val temp = localWx?.current?.tempF ?: assessment?.thermalContrast?.localTempF
                                if (temp != null) {
                                    Text(
                                        text = "${temp.roundToInt()}°F",
                                        color = OrangeBright,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                            val sub = when {
                                assessment == null -> "Standalone NOAA/NEXRAD · Add GPS"
                                tier == 0 -> localWx?.current?.text?.takeIf { it.isNotBlank() }?.let { "$it · All Clear" } ?: "All Clear · Live Radar"
                                assessment.primaryEtaMin != null -> "ETA ~${assessment.primaryEtaMin.roundToInt()} min · ${assessment.statusLabel}"
                                else -> assessment.statusLabel
                            }
                            Text(
                                text = sub,
                                color = TextMuted,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(tierContainer(tier))
                                .border(1.dp, tierColor(tier), RoundedCornerShape(999.dp))
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = if (tier == 0) "CLEAR" else (assessment?.badge ?: "CLEAR"),
                                color = tierColor(tier),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }

                // Urgent Shelter Card (ONLY visible on Tier 2-4!)
                if (assessment != null && tier >= 2) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(end = 66.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(tierContainer(tier).copy(alpha = 0.94f))
                            .border(1.2.dp, tierColor(tier), RoundedCornerShape(16.dp))
                            .clickable {
                                vm.selectTab(InfoTab.STORMS)
                                vm.openSheet(ActiveSheet.INFO)
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(Color(0x66000000))
                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    assessment.badge,
                                    color = Color.White,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                            assessment.primaryEtaMin?.let { eta ->
                                Text(
                                    text = "~${eta.roundToInt()}m ETA",
                                    color = Color(0xFFFDE68A),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                        }
                        Text(
                            text = assessment.statusLabel,
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = assessment.shelterAdvice,
                            color = Color(0xFFF1F5F9),
                            fontSize = 11.5.sp,
                            lineHeight = 15.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (state.drillActive != null) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(ExtremeContainer)
                            .border(1.dp, ExtremeMagenta, RoundedCornerShape(10.dp))
                            .clickable { vm.triggerDrill("clear") }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text("DRILL MODE ACTIVE (${state.drillActive}) · Tap to exit", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }

                if (state.health.degraded) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(DangerContainer)
                            .border(1.dp, DangerRed, RoundedCornerShape(10.dp))
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(
                            "Feed Degraded: ${state.health.degradedFeeds.joinToString(", ")}",
                            color = TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                if (ui.pickMapMode) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(OrangeContainer)
                            .border(1.dp, OrangeAccent, RoundedCornerShape(10.dp))
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text("Tap anywhere on map to place location pin", color = OrangeBright, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            // 3) Right-Edge Floating Action Rail (thumb-friendly on mobile)
            Column(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                RailButton(
                    icon = Icons.Rounded.Layers,
                    label = "Layers",
                    active = ui.activeSheet == ActiveSheet.LAYERS,
                    onClick = { vm.toggleSheet(ActiveSheet.LAYERS) }
                )
                RailButton(
                    icon = Icons.Rounded.Shield,
                    label = "Status",
                    active = ui.activeSheet == ActiveSheet.INFO,
                    badgeCount = threatCount,
                    onClick = { vm.toggleSheet(ActiveSheet.INFO) }
                )
                RailButton(
                    icon = Icons.Rounded.MyLocation,
                    label = if (gps.active && state.settings.followGpsEnabled) "GPS" else "Home",
                    active = gps.active && state.settings.followGpsEnabled,
                    onClick = { if (selectedLoc != null) vm.centerOnSelectedLocation() else requestGps() }
                )
                RailButton(
                    icon = Icons.Rounded.Insights,
                    label = "Insights",
                    active = ui.activeSheet == ActiveSheet.INSIGHTS,
                    badgeCount = insightTrigCount,
                    onClick = { vm.toggleSheet(ActiveSheet.INSIGHTS) }
                )
                RailButton(
                    icon = Icons.Rounded.NotificationsActive,
                    label = "Alerts",
                    active = false,
                    onClick = onNavigateToSettings
                )
            }

            // 4) Transient Status Banner
            ui.statusBanner?.let { msg ->
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = 78.dp, start = 16.dp, end = 16.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xF01A1A1E))
                        .border(1.dp, OrangeAccent, RoundedCornerShape(12.dp))
                        .padding(horizontal = 14.dp, vertical = 9.dp)
                ) {
                    Text(msg, color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
            }

            // 5) Bottom Floating Radar Playback + Compact Legend Dock
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 12.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(
                        Brush.verticalGradient(listOf(Color(0xEB272D3A), Color(0xE0171A23)))
                    )
                    .border(
                        1.dp,
                        Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.22f), Color.White.copy(alpha = 0.06f))),
                        RoundedCornerShape(22.dp)
                    )
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (ui.radarProduct == RadarProduct.CONUS_LOOP) {
                    IconButton(
                        onClick = { vm.togglePlayback() },
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(OrangeAccent)
                    ) {
                        Icon(
                            if (ui.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = "Play/Pause",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    // Custom Sleek Radar Timeline Scrubber
                    RadarTimelineScrubber(
                        frameIdx = ui.frameIdx,
                        maxFrame = 10,
                        onFrameChange = { vm.setFrame(it) },
                        modifier = Modifier
                            .weight(1f)
                            .height(34.dp)
                    )

                    val isLiveFrame = ui.frameIdx == 10
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(if (isLiveFrame) SuccessContainer else RaisedSurface)
                            .border(
                                1.dp,
                                if (isLiveFrame) SuccessGreen.copy(alpha = 0.6f) else BorderColor,
                                RoundedCornerShape(999.dp)
                            )
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (isLiveFrame) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(SuccessGreen)
                            )
                        }
                        Text(
                            text = StormViewModel.LOOP_LABELS[ui.frameIdx],
                            color = if (isLiveFrame) SuccessGreen else TextPrimary,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                } else {
                    Text(
                        text = if (ui.radarProduct.isSingleSite) "${ui.radarSite} · ${ui.radarProduct.label}" else ui.radarProduct.label,
                        color = OrangeBright,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(20.dp)
                        .background(BorderColor)
                )

                val (legLabel, legColors) = when (ui.radarProduct) {
                    RadarProduct.SITE_BVEL, RadarProduct.SITE_SRV -> "VEL" to listOf(Color(0xFF00FF00), Color(0xFF009900), Color(0xFF334155), Color(0xFFDC2626), Color(0xFFFF00CC))
                    RadarProduct.SITE_BDHC -> "DEBRIS" to listOf(Color(0xFF38BDF8), Color(0xFF22C55E), Color(0xFFFACC15), Color(0xFFEF4444), Color(0xFFD946EF))
                    RadarProduct.MRMS_TOPS -> "TOPS" to listOf(Color(0xFF0EA5E9), Color(0xFF22C55E), Color(0xFFEAB308), Color(0xFFEF4444), Color(0xFFD946EF))
                    else -> "dBZ" to listOf(Color(0xFF00E5FF), Color(0xFF22C55E), Color(0xFFFACC15), Color(0xFFF97316), Color(0xFFEF4444), Color(0xFFD946EF))
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(legLabel, color = TextMuted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    Box(
                        modifier = Modifier
                            .width(52.dp)
                            .height(7.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(Brush.horizontalGradient(legColors))
                    )
                }
            }

            // 6) Modal Bottom Sheets
            if (ui.activeSheet != ActiveSheet.NONE) {
                key(ui.activeSheet) {
                    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
                    ModalBottomSheet(
                        onDismissRequest = { vm.closeSheets() },
                        sheetState = sheetState,
                        containerColor = DrawerBg,
                        dragHandle = { BottomSheetDefaults.DragHandle(color = BorderColor) }
                    ) {
                        when (ui.activeSheet) {
                            ActiveSheet.LAYERS -> LayersSheetContent(state, ui, vm, onClose = { vm.closeSheets() })
                            ActiveSheet.INFO -> InfoSheetContent(
                                state = state,
                                ui = ui,
                                gps = gps,
                                vm = vm,
                                onRequestGps = ::requestGps,
                                onRequestBackgroundGps = ::requestBackgroundGps,
                                onClose = { vm.closeSheets() }
                            )
                            ActiveSheet.INSIGHTS -> InsightsSheetContent(
                                state = state,
                                ui = ui,
                                vm = vm,
                                onClose = { vm.closeSheets() }
                            )
                            ActiveSheet.NONE -> Unit
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RadarTimelineScrubber(
    frameIdx: Int,
    maxFrame: Int,
    onFrameChange: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val currentOnFrameChange by rememberUpdatedState(onFrameChange)
    Box(
        modifier = modifier
            .pointerInput(maxFrame) {
                detectTapGestures { offset ->
                    val frac = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                    currentOnFrameChange((frac * maxFrame).roundToInt())
                }
            }
            .pointerInput(maxFrame) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    val frac = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                    currentOnFrameChange((frac * maxFrame).roundToInt())
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val cy = h / 2f
            val pad = 10.dp.toPx()
            val trackW = (w - pad * 2f).coerceAtLeast(1f)
            val trackH = 5.dp.toPx()
            val frac = (frameIdx.toFloat() / maxFrame.toFloat()).coerceIn(0f, 1f)
            val thumbX = pad + trackW * frac

            // Inactive track
            drawRoundRect(
                color = Color(0xFF34343E),
                topLeft = Offset(pad, cy - trackH / 2f),
                size = Size(trackW, trackH),
                cornerRadius = CornerRadius(trackH / 2f, trackH / 2f)
            )

            // Active gradient track
            drawRoundRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(Color(0xFF005A9E), OrangeAccent, OrangeBright),
                    startX = pad,
                    endX = thumbX.coerceAtLeast(pad + 1f)
                ),
                topLeft = Offset(pad, cy - trackH / 2f),
                size = Size((thumbX - pad).coerceAtLeast(0f), trackH),
                cornerRadius = CornerRadius(trackH / 2f, trackH / 2f)
            )

            // Subtle frame tick marks
            for (i in 0..maxFrame) {
                val tx = pad + trackW * (i.toFloat() / maxFrame.toFloat())
                val passed = i <= frameIdx
                drawCircle(
                    color = if (passed) Color.White.copy(alpha = 0.55f) else Color(0xFF5A5A68),
                    radius = 1.4.dp.toPx(),
                    center = Offset(tx, cy)
                )
            }

            // Outer thumb glow
            drawCircle(
                color = OrangeAccent.copy(alpha = 0.30f),
                radius = 11.dp.toPx(),
                center = Offset(thumbX, cy)
            )
            // Crisp thumb ring + center
            drawCircle(
                color = Color.White,
                radius = 7.dp.toPx(),
                center = Offset(thumbX, cy)
            )
            drawCircle(
                color = OrangeAccent,
                radius = 4.5.dp.toPx(),
                center = Offset(thumbX, cy)
            )
        }
    }
}

@Composable
private fun RailButton(
    icon: ImageVector,
    label: String,
    active: Boolean,
    badgeCount: Int = 0,
    onClick: () -> Unit
) {
    Box {
        Column(
            modifier = Modifier
                .width(52.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(
                    if (active) Brush.verticalGradient(listOf(OrangeContainer, Color(0xE6091E36)))
                    else Brush.verticalGradient(listOf(Color(0xE6252A36), Color(0xD9161922)))
                )
                .border(
                    1.dp,
                    if (active) Brush.verticalGradient(listOf(OrangeBright, OrangeAccent))
                    else Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.22f), Color.White.copy(alpha = 0.06f))),
                    RoundedCornerShape(14.dp)
                )
                .clickable(onClick = onClick)
                .padding(vertical = 7.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Icon(icon, contentDescription = label, tint = if (active) OrangeBright else TextPrimary, modifier = Modifier.size(19.dp))
            Text(label, color = if (active) OrangeBright else TextMuted, fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
        if (badgeCount > 0) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 3.dp, y = (-3).dp)
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(DangerRed),
                contentAlignment = Alignment.Center
            ) {
                Text("$badgeCount", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold)
            }
        }
    }
}

@SuppressLint("MissingPermission")
private fun fetchBestLastLocation(context: Context): Location? {
    val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
    val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
    var best: Location? = null
    for (p in providers) {
        val loc = try { lm.getLastKnownLocation(p) } catch (_: Exception) { null } ?: continue
        if (best == null || loc.accuracy < best.accuracy) best = loc
    }
    return best
}
