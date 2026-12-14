package com.xconflictionx.weatherwatcher.storm.ui

import android.annotation.SuppressLint
import android.graphics.Color
import android.util.Log
import android.view.ViewGroup
import android.webkit.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewAssetLoader
import com.xconflictionx.weatherwatcher.storm.data.BasemapStyle
import com.xconflictionx.weatherwatcher.storm.data.OverlayVisibility
import com.xconflictionx.weatherwatcher.storm.data.RadarProduct
import org.json.JSONObject

class RadarMapBridge(
    private val onReadyCb: () -> Unit,
    private val onSwitchRadarCb: (String) -> Unit,
    private val onMapPickedCb: (Double, Double) -> Unit
) {
    @JavascriptInterface
    fun onMapReady() {
        onReadyCb()
    }

    @JavascriptInterface
    fun onSwitchRadar(radarId: String) {
        onSwitchRadarCb(radarId)
    }

    @JavascriptInterface
    fun onMapPicked(lat: Double, lon: Double) {
        onMapPickedCb(lat, lon)
    }
}

data class CameraTarget(val lat: Double, val lon: Double, val zoom: Int = 9, val seq: Long = System.nanoTime())

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun RadarMapView(
    modifier: Modifier = Modifier,
    overlayPayloadJson: String,
    radarProduct: RadarProduct,
    radarSite: String,
    radarOpacity: Float,
    basemap: BasemapStyle,
    overlays: OverlayVisibility,
    frameIdx: Int,
    playing: Boolean,
    pickMapMode: Boolean,
    cameraTarget: CameraTarget?,
    refreshSeq: Int,
    onSwitchRadar: (String) -> Unit,
    onMapPicked: (Double, Double) -> Unit
) {
    var mapReady by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    val currentSwitchRadar by rememberUpdatedState(onSwitchRadar)
    val currentMapPicked by rememberUpdatedState(onMapPicked)

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            val assetLoader = WebViewAssetLoader.Builder()
                .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(ctx))
                .build()

            WebView(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                setBackgroundColor(Color.parseColor("#121214"))
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.loadsImagesAutomatically = true
                settings.blockNetworkImage = false
                settings.useWideViewPort = true
                settings.loadWithOverviewMode = true
                settings.cacheMode = WebSettings.LOAD_DEFAULT
                settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE

                webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                        return assetLoader.shouldInterceptRequest(request.url)
                    }
                }
                webChromeClient = object : WebChromeClient() {
                    override fun onConsoleMessage(cm: ConsoleMessage): Boolean {
                        Log.d("xStormMap", "${cm.message()} (${cm.sourceId()}:${cm.lineNumber()})")
                        return true
                    }
                }

                addJavascriptInterface(
                    RadarMapBridge(
                        onReadyCb = { post { mapReady = true } },
                        onSwitchRadarCb = { rid -> post { currentSwitchRadar(rid) } },
                        onMapPickedCb = { lat, lon -> post { currentMapPicked(lat, lon) } }
                    ),
                    "AndroidBridge"
                )
                loadUrl("https://appassets.androidplatform.net/assets/radar_map.html")
                webViewRef = this
            }
        }
    )

    // Sync radar product / site / opacity
    LaunchedEffect(mapReady, radarProduct, radarSite, radarOpacity) {
        if (!mapReady) return@LaunchedEffect
        webViewRef?.evaluateJavascript(
            "window.xStorm && window.xStorm.setRadar(${JSONObject.quote(radarProduct.code)}, ${JSONObject.quote(radarSite)}, $radarOpacity);",
            null
        )
    }

    // Sync basemap
    LaunchedEffect(mapReady, basemap) {
        if (!mapReady) return@LaunchedEffect
        webViewRef?.evaluateJavascript(
            "window.xStorm && window.xStorm.setBasemap(${JSONObject.quote(basemap.code)});",
            null
        )
    }

    // Sync loop frame
    LaunchedEffect(mapReady, frameIdx) {
        if (!mapReady) return@LaunchedEffect
        webViewRef?.evaluateJavascript(
            "window.xStorm && window.xStorm.setFrame($frameIdx);",
            null
        )
    }

    // Preload history loop tiles lazily only when user starts playback
    LaunchedEffect(mapReady, playing) {
        if (!mapReady || !playing) return@LaunchedEffect
        webViewRef?.evaluateJavascript(
            "window.xStorm && window.xStorm.preloadLoop && window.xStorm.preloadLoop();",
            null
        )
    }

    // Sync overlay visibility toggles
    LaunchedEffect(mapReady, overlays) {
        if (!mapReady) return@LaunchedEffect
        val ovJson = JSONObject().apply {
            put("warnings", overlays.warnings)
            put("tornadoes", overlays.tornadoes)
            put("temps", overlays.temps)
            put("winter", overlays.winter)
            put("severeCores", overlays.severeCores)
            put("cells", overlays.cells)
            put("watches", overlays.watches)
            put("lsr", overlays.lsr)
            put("outlookTorn", overlays.outlookTorn)
            put("rings", overlays.rings)
            put("radars", overlays.radars)
        }.toString()
        webViewRef?.evaluateJavascript(
            "window.xStorm && window.xStorm.setOverlays($ovJson);",
            null
        )
    }

    // Sync pick-on-map mode
    LaunchedEffect(mapReady, pickMapMode) {
        if (!mapReady) return@LaunchedEffect
        webViewRef?.evaluateJavascript(
            "window.xStorm && window.xStorm.setPickMode($pickMapMode);",
            null
        )
    }

    // Sync camera target
    LaunchedEffect(mapReady, cameraTarget) {
        if (!mapReady || cameraTarget == null) return@LaunchedEffect
        webViewRef?.evaluateJavascript(
            "window.xStorm && window.xStorm.setView(${cameraTarget.lat}, ${cameraTarget.lon}, ${cameraTarget.zoom});",
            null
        )
    }

    // Force radar tile cache bust
    LaunchedEffect(mapReady, refreshSeq) {
        if (!mapReady || refreshSeq == 0) return@LaunchedEffect
        webViewRef?.evaluateJavascript("window.xStorm && window.xStorm.refreshRadar();", null)
    }

    // Push storm data JSON
    LaunchedEffect(mapReady, overlayPayloadJson) {
        if (!mapReady) return@LaunchedEffect
        webViewRef?.evaluateJavascript(
            "window.xStorm && window.xStorm.updateData(${JSONObject.quote(overlayPayloadJson)});",
            null
        )
    }
}
