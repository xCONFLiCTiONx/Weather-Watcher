package com.xconflictionx.weatherwatcher.storm.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xconflictionx.weatherwatcher.storm.data.*
import com.xconflictionx.weatherwatcher.storm.service.GpsStatus
import com.xconflictionx.weatherwatcher.storm.ui.theme.*
import kotlin.math.roundToInt

@Composable
fun SectionHeader(text: String, trailing: String? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = text.uppercase(),
            color = OrangeAccent,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.8.sp
        )
        if (trailing != null) {
            Text(text = trailing, color = TextMuted, fontSize = 11.sp)
        }
    }
}

@Composable
fun BentoCard(
    modifier: Modifier = Modifier,
    accentBorder: Color = BorderColor,
    background: Color = CardSurface,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(background)
            .border(1.dp, accentBorder, RoundedCornerShape(12.dp))
            .padding(12.dp),
        content = content
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LayersSheetContent(
    state: StormState,
    ui: StormUiState,
    vm: StormViewModel,
    onClose: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight(0.82f)
            .background(DrawerBg)
            .padding(horizontal = 16.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("Radar & Overlays", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text(
                    "${state.health.trackedCells} storm cells · ${state.health.activeAlerts} NWS alerts",
                    color = TextMuted,
                    fontSize = 12.sp
                )
            }
            IconButton(onClick = onClose) {
                Icon(Icons.Rounded.Close, contentDescription = "Close", tint = TextMuted)
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp)
        ) {
            SectionHeader("Radar Mode")
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                RadarProduct.entries.forEach { prod ->
                    val selected = ui.radarProduct == prod
                    FilterChip(
                        selected = selected,
                        onClick = { vm.setRadarProduct(prod) },
                        label = { Text(prod.label, fontSize = 12.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = RaisedSurface,
                            labelColor = TextPrimary,
                            selectedContainerColor = OrangeContainer,
                            selectedLabelColor = OrangeBright
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = selected,
                            borderColor = BorderColor,
                            selectedBorderColor = OrangeAccent
                        )
                    )
                }
            }

            if (ui.radarProduct.isSingleSite) {
                SectionHeader("NEXRAD Station")
                val radars = remember(state.nearestRadars, state.regionalRadars) {
                    (state.nearestRadars + state.regionalRadars).distinctBy { it.id }
                }
                var expanded by remember { mutableStateOf(false) }
                val currentRadar = radars.firstOrNull { it.id == ui.radarSite }
                Box {
                    OutlinedButton(
                        onClick = { expanded = true },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.outlinedButtonColors(containerColor = RaisedSurface, contentColor = TextPrimary)
                    ) {
                        Text(
                            currentRadar?.let { "${it.id} — ${it.name}${it.distanceMi?.let { d -> " ($d mi)" } ?: ""}" } ?: ui.radarSite,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Icon(Icons.Rounded.ArrowDropDown, contentDescription = null)
                    }
                    DropdownMenu(
                        expanded = expanded,
                        onDismissRequest = { expanded = false },
                        modifier = Modifier.background(CardSurface)
                    ) {
                        radars.forEach { r ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        "${r.id} — ${r.name}${r.distanceMi?.let { d -> " ($d mi)" } ?: ""}",
                                        color = if (r.id == ui.radarSite) OrangeBright else TextPrimary
                                    )
                                },
                                onClick = {
                                    vm.setRadarSite(r.id)
                                    expanded = false
                                }
                            )
                        }
                    }
                }
            }

            SectionHeader("Map Overlays", "Tap to toggle")
            val ov = ui.overlays
            val overlayItems = listOf(
                Triple("Warnings", ov.warnings) { v: Boolean -> vm.updateOverlays { it.copy(warnings = v) } },
                Triple("Tornado Tracks", ov.tornadoes) { v: Boolean -> vm.updateOverlays { it.copy(tornadoes = v) } },
                Triple("Severe Cores", ov.severeCores) { v: Boolean -> vm.updateOverlays { it.copy(severeCores = v) } },
                Triple("Storm Cells", ov.cells) { v: Boolean -> vm.updateOverlays { it.copy(cells = v) } },
                Triple("Watches & MDs", ov.watches) { v: Boolean -> vm.updateOverlays { it.copy(watches = v) } },
                Triple("Spotter Reports", ov.lsr) { v: Boolean -> vm.updateOverlays { it.copy(lsr = v) } },
                Triple("Tornado Outlook", ov.outlookTorn) { v: Boolean -> vm.updateOverlays { it.copy(outlookTorn = v) } },
                Triple("Distance Rings", ov.rings) { v: Boolean -> vm.updateOverlays { it.copy(rings = v) } },
                Triple("Radar Sites", ov.radars) { v: Boolean -> vm.updateOverlays { it.copy(radars = v) } }
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                overlayItems.forEach { (label, on, setter) ->
                    FilterChip(
                        selected = on,
                        onClick = { setter(!on) },
                        label = { Text(label, fontSize = 12.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = RaisedSurface,
                            labelColor = TextMuted,
                            selectedContainerColor = OrangeContainer,
                            selectedLabelColor = OrangeBright
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = on,
                            borderColor = BorderColor,
                            selectedBorderColor = OrangeAccent
                        )
                    )
                }
            }

            SectionHeader("Map Style")
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                BasemapStyle.entries.forEach { style ->
                    val selected = ui.basemap == style
                    FilterChip(
                        selected = selected,
                        onClick = { vm.setBasemap(style) },
                        label = { Text(style.label, fontSize = 12.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = RaisedSurface,
                            labelColor = TextPrimary,
                            selectedContainerColor = OrangeContainer,
                            selectedLabelColor = OrangeBright
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = selected,
                            borderColor = BorderColor,
                            selectedBorderColor = OrangeAccent
                        )
                    )
                }
            }

            SectionHeader("Radar Opacity", "${(ui.radarOpacity * 100).roundToInt()}%")
            Slider(
                value = ui.radarOpacity,
                onValueChange = { vm.setRadarOpacity(it) },
                valueRange = 0.2f..1.0f,
                colors = SliderDefaults.colors(
                    thumbColor = OrangeAccent,
                    activeTrackColor = OrangeAccent,
                    inactiveTrackColor = BorderColor
                )
            )
        }
    }
}

@Composable
fun InfoSheetContent(
    state: StormState,
    ui: StormUiState,
    gps: GpsStatus,
    vm: StormViewModel,
    onRequestGps: () -> Unit,
    onRequestBackgroundGps: () -> Unit,
    onClose: () -> Unit
) {
    val selectedLoc = state.locations.firstOrNull { it.id == ui.selectedLocId } ?: state.locations.firstOrNull()
    val assessment = state.assessments.firstOrNull { it.locationId == selectedLoc?.id } ?: state.assessments.firstOrNull()
    val localWx = selectedLoc?.let { state.localWeather[it.id] }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight(0.88f)
            .background(DrawerBg)
    ) {
        // Header with location selector & refresh
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            var locMenuOpen by remember { mutableStateOf(false) }
            Box(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(RaisedSurface)
                        .border(1.dp, BorderColor, RoundedCornerShape(10.dp))
                        .clickable { if (state.locations.isNotEmpty()) locMenuOpen = true else vm.selectTab(InfoTab.LOCATIONS) }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = selectedLoc?.name ?: "No Location Saved — Tap to Add",
                        color = TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(Icons.Rounded.ArrowDropDown, contentDescription = null, tint = TextMuted)
                }
                DropdownMenu(
                    expanded = locMenuOpen,
                    onDismissRequest = { locMenuOpen = false },
                    modifier = Modifier.background(CardSurface)
                ) {
                    state.locations.forEach { loc ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    "${if (loc.shelterType == "rv") "RV · " else ""}${loc.name}",
                                    color = if (loc.id == selectedLoc?.id) OrangeBright else TextPrimary
                                )
                            },
                            onClick = {
                                vm.selectLocation(loc.id)
                                locMenuOpen = false
                            }
                        )
                    }
                }
            }
            IconButton(onClick = { vm.forceRefresh() }) {
                Icon(Icons.Rounded.Refresh, contentDescription = "Refresh", tint = OrangeBright)
            }
            IconButton(onClick = onClose) {
                Icon(Icons.Rounded.Close, contentDescription = "Close", tint = TextMuted)
            }
        }

        // Segmented Tabs
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(AppBg)
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            InfoTab.entries.forEach { tab ->
                val active = ui.activeTab == tab
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (active) OrangeContainer else Color.Transparent)
                        .border(1.dp, if (active) OrangeAccent else Color.Transparent, RoundedCornerShape(8.dp))
                        .clickable { vm.selectTab(tab) }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = tab.label,
                        color = if (active) OrangeBright else TextMuted,
                        fontSize = 12.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                    )
                }
            }
        }

        HorizontalDivider(color = BorderColor, modifier = Modifier.padding(top = 6.dp))

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
        ) {
            when (ui.activeTab) {
                InfoTab.STORMS -> StormsTab(state, assessment, vm, onRequestGps)
                InfoTab.WARNINGS -> WarningsTab(state, assessment, vm)
                InfoTab.WEATHER -> WeatherTab(state, localWx, vm)
                InfoTab.LOCATIONS -> LocationsSettingsTab(state, ui, gps, vm, onRequestGps, onRequestBackgroundGps)
            }
        }
    }
}

@Composable
private fun StormsTab(
    state: StormState,
    assessment: LocationAssessment?,
    vm: StormViewModel,
    onRequestGps: () -> Unit
) {
    var showPassing by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (assessment == null) {
            BentoCard(accentBorder = OrangeAccent, background = OrangeContainer) {
                Text("Standalone Setup Required", color = OrangeBright, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Add your RV, house, or current GPS location so Weather Watcher can compute tornado CPA/ETA and shelter guidance directly on your phone — no xServer required.",
                    color = TextPrimary, fontSize = 13.sp
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onRequestGps,
                        colors = ButtonDefaults.buttonColors(containerColor = OrangeAccent, contentColor = AppBg)
                    ) {
                        Icon(Icons.Rounded.MyLocation, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Use My GPS", fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(onClick = { vm.selectTab(InfoTab.LOCATIONS) }) {
                        Text("Search ZIP / City", color = TextPrimary)
                    }
                }
            }
        } else {
            val tColor = tierColor(assessment.tier)
            val tBg = tierContainer(assessment.tier)
            BentoCard(accentBorder = tColor, background = tBg) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(tColor)
                            .padding(horizontal = 10.dp, vertical = 3.dp)
                    ) {
                        Text(assessment.badge, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
                    }
                    Text(assessment.shelterLabel, color = TextMuted, fontSize = 11.sp)
                }
                Spacer(Modifier.height(8.dp))
                Text(assessment.statusLabel, color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Text(assessment.shelterAdvice, color = TextPrimary, fontSize = 13.sp, lineHeight = 18.sp)
                Spacer(Modifier.height(10.dp))

                // 5-segment Tier Bar
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    val labels = listOf("Clear", "Watch", "Sturdy", "Shelter", "EF3-5")
                    labels.forEachIndexed { idx, lbl ->
                        val active = idx == assessment.tier
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (active) tierColor(idx) else Color(0x55121214))
                                .padding(vertical = 5.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                lbl,
                                color = if (active) Color.White else TextMuted,
                                fontSize = 10.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                    }
                }
            }

            if (assessment.reasons.isNotEmpty()) {
                assessment.reasons.forEach { reason ->
                    BentoCard(accentBorder = if (assessment.tier >= 3) DangerRed else InfoBlue) {
                        Text(reason, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }

            val torRegional = state.likelyCores.filter { it.kind == "tornado_core" || it.tvs == "TVS" }
            SectionHeader(
                "Active Tornado & Severe Threats",
                if (assessment.activeThreats.isNotEmpty()) "${assessment.activeThreats.size} approaching" else "${torRegional.size} regional"
            )

            if (assessment.activeThreats.isNotEmpty()) {
                assessment.activeThreats.forEach { t ->
                    val col = parseHexColor(t.intensity.colorHex, DangerRed)
                    BentoCard(
                        modifier = Modifier.clickable { vm.zoomTo(t.lat, t.lon, t.coreId) },
                        accentBorder = col
                    ) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(t.title, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.weight(1f))
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(col)
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(t.intensity.short, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        Spacer(Modifier.height(3.dp))
                        Text(t.verdict, color = OrangeBright, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            "${t.distanceMi} mi ${t.bearingCompass} · ${t.toCompass} @ ${t.speedMph ?: "?"} mph · CPA ${t.cpaMi} mi",
                            color = TextMuted, fontSize = 11.sp
                        )
                    }
                }
            } else if (torRegional.isNotEmpty()) {
                torRegional.take(6).forEach { c ->
                    val col = parseHexColor(c.intensity.colorHex, DangerRed)
                    BentoCard(
                        modifier = Modifier.clickable { vm.zoomTo(c.lat, c.lon, c.coreId) },
                        accentBorder = col
                    ) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(c.title, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.weight(1f))
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(col)
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(c.intensity.short, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        Spacer(Modifier.height(3.dp))
                        Text(
                            "${c.sourceBasis} · Moving ${c.toCompass} @ ${c.speedMph ?: "?"} mph",
                            color = TextMuted, fontSize = 11.sp
                        )
                        if (c.areaDesc.isNotBlank()) {
                            Text(c.areaDesc, color = TextSubtle, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            } else {
                BentoCard {
                    Text("No tornadoes or severe threats approaching your location.", color = TextMuted, fontSize = 13.sp)
                }
            }

            // Filtered / Passing Storms
            BentoCard(modifier = Modifier.clickable { showPassing = !showPassing }) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Filtered / Passing Storms (${assessment.suppressedNoiseCount})",
                        color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold
                    )
                    Icon(
                        if (showPassing) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null, tint = TextMuted
                    )
                }
                if (showPassing) {
                    Spacer(Modifier.height(8.dp))
                    if (assessment.passingStorms.isEmpty()) {
                        Text("Weak rotation & distant storms are automatically quieted.", color = TextMuted, fontSize = 12.sp)
                    } else {
                        assessment.passingStorms.forEach { p ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { vm.zoomTo(p.lat, p.lon) }
                                    .padding(vertical = 4.dp)
                            ) {
                                Text("${p.title} (${p.distanceMi} mi ${p.bearingCompass})", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                Text(p.verdict, color = TextMuted, fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        }

        // Built-in Drill & Alert Tester
        SectionHeader("Drill & Notification Test", state.drillActive ?: "LIVE")
        BentoCard {
            Text(
                "Test RV shelter tiers, map forecast cones, and phone/watch alarms safely without live storms.",
                color = TextMuted, fontSize = 12.sp
            )
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(
                    onClick = { vm.triggerDrill("ef1_laundromat") },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp)
                ) { Text("EF1 RV", fontSize = 11.sp, color = OrangeBright) }
                OutlinedButton(
                    onClick = { vm.triggerDrill("ef5_emergency") },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp)
                ) { Text("EF5 Emerg", fontSize = 11.sp, color = ExtremeMagenta) }
                OutlinedButton(
                    onClick = { vm.triggerDrill("passing_south") },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp)
                ) { Text("Pass S", fontSize = 11.sp, color = InfoBlue) }
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { vm.sendTestNotification() },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = RaisedSurface, contentColor = TextPrimary)
                ) { Text("Test Alert", fontSize = 12.sp) }
                if (state.drillActive != null) {
                    Button(
                        onClick = { vm.triggerDrill("clear") },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = SuccessContainer, contentColor = SuccessGreen)
                    ) { Text("Exit Drill", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                }
            }
        }

        val okFeeds = state.health.feeds.values.count { it.ok }
        val totalFeeds = state.health.feeds.size
        Text(
            "Direct NOAA/IEM feeds: $okFeeds/$totalFeeds healthy · 100% standalone",
            color = TextSubtle,
            fontSize = 11.sp,
            modifier = Modifier.padding(top = 4.dp, bottom = 16.dp)
        )
    }
}

@Composable
private fun WarningsTab(
    state: StormState,
    assessment: LocationAssessment?,
    vm: StormViewModel
) {
    val priorityAlerts = remember(state.alerts) { state.alerts.filter { it.isSeverePriority } }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (assessment != null) {
            item {
                val spc = assessment.spcOutlook
                BentoCard {
                    Text("SPC OUTLOOK FOR YOUR AREA", color = OrangeAccent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Text("Categorical: ${spc.categorical ?: "General / None"}", color = TextPrimary, fontSize = 13.sp)
                    Text(
                        "Tornado Risk: ${spc.tornado ?: "None"}${if (spc.significantTornado) " [EF2-EF5 HATCHED]" else ""}",
                        color = if (spc.significantTornado) ExtremeMagenta else TextPrimary,
                        fontSize = 13.sp
                    )
                    Text(
                        "Active Watches: ${if (assessment.activeWatches.isEmpty()) "None" else assessment.activeWatches.joinToString(", ")}",
                        color = TextMuted, fontSize = 12.sp
                    )
                }
            }
        }

        item { SectionHeader("Official NWS Warnings", "${priorityAlerts.size}") }
        if (priorityAlerts.isEmpty()) {
            item { BentoCard { Text("No active severe warnings in the monitored region.", color = TextMuted, fontSize = 13.sp) } }
        } else {
            items(priorityAlerts.take(30)) { al ->
                val col = when {
                    al.category.contains("tornado") -> DangerRed
                    al.category == "severe_warning" -> OrangeAccent
                    else -> InfoBlue
                }
                val zoomLat = al.motion?.lat ?: al.centroid?.lat
                val zoomLon = al.motion?.lon ?: al.centroid?.lon
                BentoCard(
                    modifier = if (zoomLat != null && zoomLon != null) Modifier.clickable { vm.zoomTo(zoomLat, zoomLon) } else Modifier,
                    accentBorder = col
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(al.event, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        val tag = al.tornadoDamageThreat ?: al.tornadoDetection ?: ""
                        if (tag.isNotEmpty()) Text(tag, color = col, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                    Text(al.areaDesc, color = TextMuted, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        item { SectionHeader("Spotter Reports (6h)", "${state.lsrReports.size}") }
        if (state.lsrReports.isEmpty()) {
            item { BentoCard { Text("No recent spotter reports.", color = TextMuted, fontSize = 13.sp) } }
        } else {
            items(state.lsrReports.take(25)) { r ->
                val col = if (r.category == "tornado") ExtremeMagenta else InfoBlue
                BentoCard(
                    modifier = Modifier.clickable { vm.zoomTo(r.lat, r.lon) },
                    accentBorder = col
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        val mag = if (!r.magnitude.isNullOrBlank()) " (${r.magnitude} ${r.unit})" else ""
                        Text("${r.typeName}$mag", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        r.ageMin?.let { Text("${it.roundToInt()}m ago", color = TextMuted, fontSize = 11.sp) }
                    }
                    Text(
                        "${r.city}, ${r.state} · ${r.remark.ifBlank { r.source }}",
                        color = TextMuted, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun WeatherTab(
    state: StormState,
    wx: LocalWeather?,
    vm: StormViewModel
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        val cur = wx?.current
        SectionHeader("Current Conditions", cur?.let { "${it.stationId} · ${wx.city}, ${wx.state}" } ?: "—")
        if (cur != null) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BentoCard(Modifier.weight(1f)) {
                    Text("TEMP", color = TextMuted, fontSize = 10.sp)
                    Text("${cur.tempF?.let { "${it}°F" } ?: "—"}", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
                BentoCard(Modifier.weight(1f)) {
                    Text("DEWPOINT", color = TextMuted, fontSize = 10.sp)
                    Text("${cur.dewpointF?.let { "${it}°F" } ?: "—"}", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BentoCard(Modifier.weight(1f)) {
                    Text("WIND", color = TextMuted, fontSize = 10.sp)
                    val gust = cur.gustMph?.let { "/${it.roundToInt()}" } ?: ""
                    Text("${cur.windMph?.roundToInt() ?: 0}$gust mph ${cur.windDirCompass}", color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }
                BentoCard(Modifier.weight(1f)) {
                    Text("PRESSURE", color = TextMuted, fontSize = 10.sp)
                    Text("${cur.pressureInhg?.let { "$it inHg" } ?: "—"}", color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }
            }
        } else {
            BentoCard { Text("Loading official NWS station observation...", color = TextMuted, fontSize = 13.sp) }
        }

        SectionHeader("NWS Forecast")
        val periods = wx?.forecastPeriods.orEmpty()
        if (periods.isEmpty()) {
            BentoCard { Text("Loading NWS forecast...", color = TextMuted, fontSize = 13.sp) }
        } else {
            periods.forEach { p ->
                BentoCard(accentBorder = InfoBlue) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(p.name, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Text("${p.temp ?: "—"}°${p.unit}", color = OrangeBright, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    }
                    Text("${p.shortForecast} · ${p.wind}", color = TextMuted, fontSize = 12.sp)
                }
            }
        }

        SectionHeader("Nearest NEXRAD Radars", "Tap for Velocity")
        state.nearestRadars.forEach { r ->
            BentoCard(
                modifier = Modifier.clickable { vm.switchRadarToVelocity(r.id) },
                accentBorder = OrangeAccent
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("${r.id} — ${r.name}", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    r.distanceMi?.let { Text("$it mi", color = TextMuted, fontSize = 12.sp) }
                }
                Text(
                    "0.5° Beam: ${r.beamHeightFt?.let { "%,d ft MSL".format(it) } ?: "—"} · Tap for Base Velocity",
                    color = OrangeBright, fontSize = 12.sp
                )
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun LocationsSettingsTab(
    state: StormState,
    ui: StormUiState,
    gps: GpsStatus,
    vm: StormViewModel,
    onRequestGps: () -> Unit,
    onRequestBackgroundGps: () -> Unit
) {
    val s = state.settings
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Live Accurate GPS Follow-Me Card
        BentoCard(accentBorder = if (gps.active && s.followGpsEnabled) SuccessGreen else OrangeAccent) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("FOLLOW MY LOCATION (ACCURATE GPS)", color = OrangeAccent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(2.dp))
                    val statusText = when {
                        !s.followGpsEnabled -> "Paused — using static pinned locations"
                        !gps.hasFinePermission -> "Precise GPS permission required"
                        gps.lat != null -> "Active · ±${gps.accuracyMeters?.roundToInt() ?: "?"} m (${gps.provider ?: "gps"})"
                        else -> "Acquiring high-accuracy GPS fix..."
                    }
                    Text(statusText, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Automatically updates your storm CPA/ETA & nearest NEXRAD radar as you travel.",
                        color = TextMuted, fontSize = 11.sp
                    )
                }
                Switch(
                    checked = s.followGpsEnabled,
                    onCheckedChange = { on ->
                        vm.updateSettings { it.copy(followGpsEnabled = on) }
                        if (on && !gps.hasFinePermission) onRequestGps()
                    },
                    colors = SwitchDefaults.colors(checkedThumbColor = AppBg, checkedTrackColor = SuccessGreen)
                )
            }
            if (s.followGpsEnabled && (!gps.hasFinePermission || !gps.hasBackgroundPermission)) {
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!gps.hasFinePermission) {
                        Button(
                            onClick = onRequestGps,
                            colors = ButtonDefaults.buttonColors(containerColor = OrangeAccent, contentColor = AppBg),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) { Text("Grant Precise GPS", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                    } else if (!gps.hasBackgroundPermission) {
                        OutlinedButton(
                            onClick = onRequestBackgroundGps,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) { Text("Allow Background GPS (All The Time)", fontSize = 12.sp, color = OrangeBright) }
                    }
                }
            }
        }
        BentoCard {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("MONITORED LOCATIONS", color = OrangeAccent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Button(
                    onClick = onRequestGps,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = OrangeContainer, contentColor = OrangeBright)
                ) {
                    Icon(Icons.Rounded.MyLocation, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("GPS", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.height(8.dp))

            state.locations.forEach { loc ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(RaisedSurface)
                        .border(1.dp, if (loc.isPrimary) SuccessGreen else BorderColor, RoundedCornerShape(8.dp))
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(loc.name, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Text(
                            "${loc.shelterType.uppercase()} · ${loc.primaryRadar} · ${"%.4f".format(loc.lat)}, ${"%.4f".format(loc.lon)}",
                            color = TextMuted, fontSize = 11.sp
                        )
                    }
                    TextButton(onClick = { vm.editLocation(loc) }) { Text("Edit", color = OrangeBright, fontSize = 12.sp) }
                    if (state.locations.size > 1) {
                        IconButton(onClick = { vm.deleteLocation(loc.id) }) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Delete", tint = DangerRed, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = ui.geocodeQuery,
                    onValueChange = { vm.updateGeocodeQuery(it) },
                    placeholder = { Text("Search ZIP or city...", fontSize = 13.sp) },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = { vm.searchGeocode() },
                    enabled = !ui.geocodeLoading,
                    colors = ButtonDefaults.buttonColors(containerColor = RaisedSurface, contentColor = OrangeBright)
                ) {
                    Text(if (ui.geocodeLoading) "..." else "Find")
                }
            }

            ui.geocodeResults.forEach { r ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(AppBg)
                        .clickable { vm.applyGeocodeResult(r) }
                        .padding(8.dp)
                ) {
                    Text(r.displayName, color = TextPrimary, fontSize = 12.sp, maxLines = 2)
                    Text("Nearest Radar: ${r.primaryRadar}", color = OrangeBright, fontSize = 11.sp)
                }
            }

            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = ui.editLocName,
                onValueChange = { vm.updateEditFields(name = it) },
                label = { Text("Location Name (e.g. Home RV, Laundromat)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = ui.editLocLat,
                    onValueChange = { vm.updateEditFields(lat = it) },
                    label = { Text("Latitude") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = ui.editLocLon,
                    onValueChange = { vm.updateEditFields(lon = it) },
                    label = { Text("Longitude") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(6.dp))

            // Shelter Profile Selector
            var shelterMenu by remember { mutableStateOf(false) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1.4f)) {
                    OutlinedButton(
                        onClick = { shelterMenu = true },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            StormConstants.SHELTER_PROFILES[ui.editLocShelter]?.label ?: ui.editLocShelter,
                            color = TextPrimary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(Icons.Rounded.ArrowDropDown, contentDescription = null, tint = TextMuted)
                    }
                    DropdownMenu(expanded = shelterMenu, onDismissRequest = { shelterMenu = false }, modifier = Modifier.background(CardSurface)) {
                        StormConstants.SHELTER_PROFILES.values.forEach { prof ->
                            DropdownMenuItem(
                                text = { Text(prof.label, color = TextPrimary) },
                                onClick = {
                                    vm.updateEditFields(shelter = prof.id)
                                    shelterMenu = false
                                }
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = ui.editLocRadar,
                    onValueChange = { vm.updateEditFields(radar = it.uppercase().take(4)) },
                    label = { Text("Radar") },
                    singleLine = true,
                    modifier = Modifier.weight(0.8f)
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = ui.editLocPrimary,
                    onCheckedChange = { vm.updateEditFields(primary = it) },
                    colors = CheckboxDefaults.colors(checkedColor = OrangeAccent, checkmarkColor = AppBg)
                )
                Text("Primary monitored location", color = TextPrimary, fontSize = 13.sp)
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = { vm.saveEditedLocation() },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = OrangeAccent, contentColor = AppBg)
                ) {
                    Text("Save Location", fontWeight = FontWeight.Bold)
                }
                OutlinedButton(
                    onClick = { vm.startPickOnMap() },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Pick on Map", color = TextPrimary)
                }
            }
        }

        // Coverage & Standalone Background Monitoring Settings
        val ctx = LocalContext.current
        val pm = remember(ctx) { ctx.getSystemService(Context.POWER_SERVICE) as PowerManager }
        var isBatteryExempt by remember { mutableStateOf(pm.isIgnoringBatteryOptimizations(ctx.packageName)) }

        BentoCard(accentBorder = if (isBatteryExempt) SuccessGreen else OrangeAccent) {
            Text("BATTERY OPTIMIZATION (GALAXY / 24/7)", color = OrangeAccent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text(
                if (isBatteryExempt) "Unrestricted — Exempt from battery sleep"
                else "Restricted — Phone may pause background alerts",
                color = if (isBatteryExempt) SuccessGreen else TextPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                "Adaptive mode sleeps on clear days (3–5m checks) and wakes to 45s live tracking when storms form.",
                color = TextMuted, fontSize = 11.sp
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!isBatteryExempt) {
                    Button(
                        onClick = {
                            try {
                                val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                                    data = Uri.parse("package:${ctx.packageName}")
                                }
                                ctx.startActivity(intent)
                            } catch (_: Exception) {
                                val fallback = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                                ctx.startActivity(fallback)
                            }
                            isBatteryExempt = pm.isIgnoringBatteryOptimizations(ctx.packageName)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = OrangeAccent, contentColor = AppBg),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) { Text("Allow Unrestricted", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                }
                OutlinedButton(
                    onClick = {
                        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                            data = Uri.parse("package:${ctx.packageName}")
                        }
                        ctx.startActivity(intent)
                    },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) { Text("Galaxy Battery Settings", fontSize = 12.sp, color = TextPrimary) }
            }
        }

        BentoCard {
            Text("STANDALONE ENGINE & ALERTS", color = OrangeAccent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("24/7 Background Storm Monitor", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text("Polls NOAA/NEXRAD directly even when screen is off or home power is out.", color = TextMuted, fontSize = 11.sp)
                }
                Switch(
                    checked = s.backgroundMonitorEnabled,
                    onCheckedChange = { on -> vm.updateSettings { it.copy(backgroundMonitorEnabled = on) } },
                    colors = SwitchDefaults.colors(checkedThumbColor = AppBg, checkedTrackColor = OrangeAccent)
                )
            }

            HorizontalDivider(color = BorderColor, modifier = Modifier.padding(vertical = 8.dp))

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Filter Weak Rotation Noise", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text("Quiets broad meso 1–3 and storms passing cleanly away.", color = TextMuted, fontSize = 11.sp)
                }
                Switch(
                    checked = s.quietBroadRotation,
                    onCheckedChange = { on -> vm.updateSettings { it.copy(quietBroadRotation = on) } },
                    colors = SwitchDefaults.colors(checkedThumbColor = AppBg, checkedTrackColor = OrangeAccent)
                )
            }

            HorizontalDivider(color = BorderColor, modifier = Modifier.padding(vertical = 8.dp))

            Text("Radar & NWS Coverage", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("regional" to "Regional Corridor", "us" to "Entire US").forEach { (code, lbl) ->
                    val sel = s.coverageMode == code
                    FilterChip(
                        selected = sel,
                        onClick = { vm.updateSettings { it.copy(coverageMode = code) } },
                        label = { Text(lbl, fontSize = 12.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = RaisedSurface,
                            labelColor = TextMuted,
                            selectedContainerColor = OrangeContainer,
                            selectedLabelColor = OrangeBright
                        )
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            Text("Minimum Notification Tier", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(1 to "T1 Watch", 2 to "T2 RV", 3 to "T3 Shelter", 4 to "T4 EF3+").forEach { (t, lbl) ->
                    val sel = s.minAlertTier == t
                    FilterChip(
                        selected = sel,
                        onClick = { vm.updateSettings { it.copy(minAlertTier = t) } },
                        label = { Text(lbl, fontSize = 11.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = RaisedSurface,
                            labelColor = TextMuted,
                            selectedContainerColor = OrangeContainer,
                            selectedLabelColor = OrangeBright
                        )
                    )
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

private fun parseHexColor(hex: String, fallback: Color): Color {
    return try {
        Color(android.graphics.Color.parseColor(hex))
    } catch (_: Exception) {
        fallback
    }
}
