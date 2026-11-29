package com.patloch.lumixmonitor

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.opengl.GLSurfaceView
import android.os.Bundle
import android.util.Log
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.patloch.lumixmonitor.framing.CinemaAspectRatio
import com.patloch.lumixmonitor.framing.CinemaFramingOverlayView
import com.patloch.lumixmonitor.network.DirectorStreamServer
import com.patloch.lumixmonitor.network.LumixBleHelper
import com.patloch.lumixmonitor.network.LumixGenaEventServer
import com.patloch.lumixmonitor.opengl.CubeLutParser
import com.patloch.lumixmonitor.opengl.LumixGLSurfaceView
import com.patloch.lumixmonitor.recording.StillCaptureHelper
import com.patloch.lumixmonitor.scopes.ScopeComputePipeline
import com.patloch.lumixmonitor.scopes.ScopeDockView
import com.patloch.lumixmonitor.scopes.ScopeSize
import com.patloch.lumixmonitor.scopes.ScopeType
import com.patloch.lumixmonitor.telemetry.CameraTelemetry
import com.patloch.lumixmonitor.telemetry.UdpTelemetryParser
import com.patloch.lumixmonitor.ui.AudioMeterView
import com.patloch.lumixmonitor.ui.FocusLoupeView
import com.patloch.lumixmonitor.ui.FocusTargetView
import com.patloch.lumixmonitor.ui.TallyBorderView
import kotlinx.coroutines.*
import okhttp3.*
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.Inet4Address
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class MainActivity : AppCompatActivity() {

    private lateinit var glSurfaceView: LumixGLSurfaceView
    private lateinit var statusText: TextView
    private lateinit var lockIndicator: TextView
    private lateinit var ireLegendBar: LinearLayout
    private lateinit var hudContainer: LinearLayout

    // Legend items for IRE vs EL-Zone
    private lateinit var leg1: TextView
    private lateinit var leg2: TextView
    private lateinit var leg3: TextView
    private lateinit var leg4: TextView
    private lateinit var leg5: TextView
    private lateinit var leg6: TextView
    private lateinit var leg7: TextView
    private lateinit var leg8: TextView
    private lateinit var leg9: TextView

    // Top Cinema Telemetry Bar & Audio Meter
    private lateinit var topTelemetryBar: LinearLayout
    private lateinit var txtTelemetryRec: TextView
    private lateinit var txtTelemetryAperture: TextView
    private lateinit var txtTelemetryShutter: TextView
    private lateinit var txtTelemetryIso: TextView
    private lateinit var txtTelemetryBattery: TextView
    private lateinit var audioMeterView: AudioMeterView
    private lateinit var btnQuickLock: TextView
    private lateinit var btnSettings: TextView

    // Assist Views
    private lateinit var tallyBorderView: TallyBorderView
    private lateinit var focusTargetView: FocusTargetView
    private lateinit var focusLoupeView: FocusLoupeView
    private lateinit var scopeDockView: ScopeDockView
    private lateinit var framingOverlayView: CinemaFramingOverlayView

    // Category Tabs & Strips
    private lateinit var tabExposure: TextView
    private lateinit var tabFocus: TextView
    private lateinit var tabFraming: TextView
    private lateinit var tabOutput: TextView

    private lateinit var stripExposure: LinearLayout
    private lateinit var stripFocus: LinearLayout
    private lateinit var stripFraming: LinearLayout
    private lateinit var stripOutput: LinearLayout

    // Tool Buttons
    private lateinit var btnLut: TextView
    private lateinit var btnSplitWipe: TextView
    private lateinit var btnAnalysisMode: TextView
    private lateinit var btnFalseColor: TextView
    private lateinit var btnZebra: TextView

    private lateinit var btnPeaking: TextView
    private lateinit var btnLoupe: TextView
    private lateinit var btnTouchAf: TextView
    private lateinit var btnFocusFarFast: TextView
    private lateinit var btnFocusFar: TextView
    private lateinit var btnFocusNear: TextView
    private lateinit var btnFocusNearFast: TextView

    private lateinit var btnFraming: TextView
    private lateinit var btnGrids: TextView
    private lateinit var btnDesqueeze: TextView
    private lateinit var btnFlip: TextView

    private lateinit var btnRecord: TextView
    private lateinit var btnStill: TextView
    private lateinit var btnOnion: TextView
    private lateinit var btnScope: TextView
    private lateinit var btnScopeSize: TextView
    private lateinit var btnDirector: TextView

    private val USER_AGENT = "Panasonic/LumixSync/1.0"
    private val APP_ID = "com.panasonic.avc.cng.imageapp"

    private var cameraIp = "192.168.54.1"
    private var phoneIp = ""
    @Volatile private var isMonitoring = false
    private val cameraRequestLock = Any()
    @Volatile private var eventSid: String? = null
    private var genaServer: LumixGenaEventServer? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    // Scopes pipeline & state
    private val scopePipeline = ScopeComputePipeline()
    private val isComputingScope = AtomicBoolean(false)
    private var scopeSrcPixels = IntArray(0)
    private var dockedCorner = 0

    // Networking servers & helpers
    private val directorServer = DirectorStreamServer(8080)
    private lateinit var bleHelper: LumixBleHelper

    // Stream & Frame State
    private var currentJpegOffset = JpegStreamScanner.OFFSET_STANDBY
    private var latestTelemetry = CameraTelemetry()
    private var latestBitmap: Bitmap? = null

    // Zero-GC bitmap ping-pong pool
    private var decodeBitmapA: Bitmap? = null
    private var decodeBitmapB: Bitmap? = null
    private var useBitmapA = true

    private val decodeOptions = BitmapFactory.Options().apply {
        inMutable = true
        inSampleSize = 1
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }

    private var client = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .build()

    // ActivityResult Launchers
    private val lutFilePicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            try {
                contentResolver.openInputStream(uri)?.use { stream ->
                    val customLut = CubeLutParser.parse(stream)
                    glSurfaceView.renderer.setCustomLut(customLut)
                    glSurfaceView.renderer.lutEnabled = true
                    btnLut.text = "LUT: CUSTOM"
                    btnLut.setBackgroundColor(0xCC00AA00.toInt())
                    glSurfaceView.requestRender()
                }
            } catch (e: Exception) {
                Log.e("LUMIX", "Error reading LUT: ${e.message}")
            }
        }
    }

    private val onionImagePicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            try {
                contentResolver.openInputStream(uri)?.use { stream ->
                    val refBitmap = BitmapFactory.decodeStream(stream)
                    if (refBitmap != null) {
                        glSurfaceView.renderer.setOnionSkinBitmap(refBitmap)
                        btnOnion.text = "ONION: 50%"
                        btnOnion.setBackgroundColor(0xCCFF9900.toInt())
                        glSurfaceView.requestRender()
                    }
                }
            } catch (e: Exception) {
                Log.e("LUMIX", "Error loading reference image: ${e.message}")
            }
        }
    }

    // -------------------------------------------------------------------------
    // Lifecycle
    // -------------------------------------------------------------------------

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        glSurfaceView = findViewById(R.id.glSurfaceView)
        statusText = findViewById(R.id.statusText)
        lockIndicator = findViewById(R.id.lockIndicator)
        ireLegendBar = findViewById(R.id.ireLegendBar)
        hudContainer = findViewById(R.id.hudContainer)

        leg1 = findViewById(R.id.leg1)
        leg2 = findViewById(R.id.leg2)
        leg3 = findViewById(R.id.leg3)
        leg4 = findViewById(R.id.leg4)
        leg5 = findViewById(R.id.leg5)
        leg6 = findViewById(R.id.leg6)
        leg7 = findViewById(R.id.leg7)
        leg8 = findViewById(R.id.leg8)
        leg9 = findViewById(R.id.leg9)

        topTelemetryBar = findViewById(R.id.topTelemetryBar)
        txtTelemetryRec = findViewById(R.id.txtTelemetryRec)
        txtTelemetryAperture = findViewById(R.id.txtTelemetryAperture)
        txtTelemetryShutter = findViewById(R.id.txtTelemetryShutter)
        txtTelemetryIso = findViewById(R.id.txtTelemetryIso)
        txtTelemetryBattery = findViewById(R.id.txtTelemetryBattery)
        audioMeterView = findViewById(R.id.audioMeterView)
        btnQuickLock = findViewById(R.id.btnQuickLock)
        btnSettings = findViewById(R.id.btnSettings)
        btnSettings.setOnClickListener { showConnectionSettings() }

        tallyBorderView = findViewById(R.id.tallyBorderView)
        focusTargetView = findViewById(R.id.focusTargetView)
        focusLoupeView = findViewById(R.id.focusLoupeView)
        scopeDockView = findViewById(R.id.scopeDockView)
        scopeDockView.pipeline = scopePipeline
        framingOverlayView = findViewById(R.id.framingOverlayView)

        tabExposure = findViewById(R.id.tabExposure)
        tabFocus = findViewById(R.id.tabFocus)
        tabFraming = findViewById(R.id.tabFraming)
        tabOutput = findViewById(R.id.tabOutput)

        stripExposure = findViewById(R.id.stripExposure)
        stripFocus = findViewById(R.id.stripFocus)
        stripFraming = findViewById(R.id.stripFraming)
        stripOutput = findViewById(R.id.stripOutput)

        btnLut = findViewById(R.id.btnLut)
        btnSplitWipe = findViewById(R.id.btnSplitWipe)
        btnAnalysisMode = findViewById(R.id.btnAnalysisMode)
        btnFalseColor = findViewById(R.id.btnFalseColor)
        btnZebra = findViewById(R.id.btnZebra)

        btnPeaking = findViewById(R.id.btnPeaking)
        btnLoupe = findViewById(R.id.btnLoupe)
        btnTouchAf = findViewById(R.id.btnTouchAf)
        btnFocusFarFast = findViewById(R.id.btnFocusFarFast)
        btnFocusFar = findViewById(R.id.btnFocusFar)
        btnFocusNear = findViewById(R.id.btnFocusNear)
        btnFocusNearFast = findViewById(R.id.btnFocusNearFast)

        btnFraming = findViewById(R.id.btnFraming)
        btnGrids = findViewById(R.id.btnGrids)
        btnDesqueeze = findViewById(R.id.btnDesqueeze)
        btnFlip = findViewById(R.id.btnFlip)

        btnRecord = findViewById(R.id.btnRecord)
        btnStill = findViewById(R.id.btnStill)
        btnOnion = findViewById(R.id.btnOnion)
        btnScope = findViewById(R.id.btnScope)
        btnScopeSize = findViewById(R.id.btnScopeSize)
        btnDirector = findViewById(R.id.btnDirector)

        bleHelper = LumixBleHelper(this)
        bleHelper.onCameraWakeTriggered = {
            updateStatusSync("Camera auto-woken over BLE!")
        }

        setupFullScreen()
        setupGestureControls()
        setupCategoryTabs()
        setupHudControls()
        updateStatusSync("Ready. Open Settings to connect to your camera.")
    }

    override fun onResume() {
        super.onResume()
        glSurfaceView.onResume()
    }

    override fun onPause() {
        super.onPause()
        glSurfaceView.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) setupFullScreen()
    }

    override fun onDestroy() {
        super.onDestroy()
        isMonitoring = false
        unsubscribeCameraEvents()

        try { directorServer.stop() } catch (_: Exception) {}
        try { bleHelper.release() } catch (_: Exception) {}
        try { glSurfaceView.renderer.proxyRecorder.stop() } catch (_: Exception) {}

        try {
            val connectivityManager =
                getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            connectivityManager.bindProcessToNetwork(null)
            networkCallback?.let { connectivityManager.unregisterNetworkCallback(it) }
        } catch (_: Exception) {}
    }

    // -------------------------------------------------------------------------
    // UI & Touch Gestures
    // -------------------------------------------------------------------------

    private fun setupFullScreen() {
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).let { controller ->
            controller.hide(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    private fun setupGestureControls() {
        // Single tap toggles HUD & Telemetry Bar for clean video feed
        glSurfaceView.onSingleTapListener = {
            if (!glSurfaceView.isTouchLocked) {
                val newVisibility = if (hudContainer.visibility == View.VISIBLE) View.GONE else View.VISIBLE
                hudContainer.visibility = newVisibility
                topTelemetryBar.visibility = newVisibility
                if (glSurfaceView.renderer.falseColorProfile > 0) {
                    ireLegendBar.visibility = newVisibility
                }
            }
        }

        // Touch Autofocus & 1:1 Loupe target tracking
        glSurfaceView.onTouchAfListener = { rawX, rawY, normX, normY ->
            focusTargetView.showAt(rawX, rawY)
            focusLoupeView.focusNormX = normX
            focusLoupeView.focusNormY = normY
            focusLoupeView.invalidate()

            val xVal = String.format(java.util.Locale.US, "%.3f", normX)
            val yVal = String.format(java.util.Locale.US, "%.3f", normY)
            lifecycleScope.launch(Dispatchers.IO) {
                sendCommand("mode=camctrl&type=touchaf&value=$xVal/$yVal")
            }
        }

        // Long press toggles touch lock
        glSurfaceView.onLongPressListener = {
            toggleTouchLock()
        }

        btnQuickLock.setOnClickListener {
            toggleTouchLock()
        }
    }

    private fun toggleTouchLock() {
        val locked = !glSurfaceView.isTouchLocked
        glSurfaceView.isTouchLocked = locked
        lockIndicator.visibility = if (locked) View.VISIBLE else View.GONE
        hudContainer.visibility = if (locked) View.GONE else View.VISIBLE
        topTelemetryBar.visibility = if (locked) View.GONE else View.VISIBLE
    }

    // -------------------------------------------------------------------------
    // Category Tabs (Clean Monitor+ Navigation)
    // -------------------------------------------------------------------------

    private fun setupCategoryTabs() {
        val tabs = arrayOf(tabExposure, tabFocus, tabFraming, tabOutput)
        val strips = arrayOf(stripExposure, stripFocus, stripFraming, stripOutput)

        fun switchCategory(activeIdx: Int) {
            for (i in tabs.indices) {
                if (i == activeIdx) {
                    tabs[i].setTextColor(0xFFFFFFFF.toInt())
                    tabs[i].setBackgroundColor(0x55FFFFFF)
                    strips[i].visibility = View.VISIBLE
                } else {
                    tabs[i].setTextColor(0xFFAAAAAA.toInt())
                    tabs[i].setBackgroundColor(0x22FFFFFF)
                    strips[i].visibility = View.GONE
                }
            }
        }

        tabExposure.setOnClickListener { switchCategory(0) }
        tabFocus.setOnClickListener { switchCategory(1) }
        tabFraming.setOnClickListener { switchCategory(2) }
        tabOutput.setOnClickListener { switchCategory(3) }
    }

    // -------------------------------------------------------------------------
    // HUD Tool Controls
    // -------------------------------------------------------------------------

    private fun setupHudControls() {
        val renderer = glSurfaceView.renderer

        // EXPOSURE STRIP
        var lutState = 0
        btnLut.setOnClickListener {
            lutState = if (lutState == 0) 1 else 0
            renderer.lutEnabled = (lutState == 1)
            btnLut.text = if (renderer.lutEnabled) "LUT: V-LOG" else "LUT: OFF"
            btnLut.setBackgroundColor(if (renderer.lutEnabled) 0xCC8800FF.toInt() else 0x33FFFFFF)
            glSurfaceView.requestRender()
        }
        btnLut.setOnLongClickListener {
            lutFilePicker.launch("*/*")
            true
        }

        btnSplitWipe.setOnClickListener {
            renderer.splitWipeEnabled = !renderer.splitWipeEnabled
            btnSplitWipe.text = if (renderer.splitWipeEnabled) "WIPE: ON" else "WIPE: OFF"
            btnSplitWipe.setBackgroundColor(if (renderer.splitWipeEnabled) 0xCC0088FF.toInt() else 0x33FFFFFF)
            glSurfaceView.requestRender()
        }

        btnAnalysisMode.setOnClickListener {
            renderer.preLutAnalysis = !renderer.preLutAnalysis
            btnAnalysisMode.text = if (renderer.preLutAnalysis) "EVAL: PRE" else "EVAL: POST"
            btnAnalysisMode.setBackgroundColor(if (renderer.preLutAnalysis) 0x33FFFFFF else 0xCCFF8800.toInt())
            glSurfaceView.requestRender()
        }

        // False Color + Feature 1: EL-ZONE System
        val profileNames = arrayOf("FC: OFF", "FC: STD", "FC: ARRI", "FC: ATOMOS", "FC: CUSTOM", "FC: EL-ZONE")
        btnFalseColor.setOnClickListener {
            val nextProfile = (renderer.falseColorProfile + 1) % profileNames.size
            renderer.falseColorProfile = nextProfile
            renderer.vLogNormalization = (nextProfile > 0)
            btnFalseColor.text = profileNames[nextProfile]
            btnFalseColor.setBackgroundColor(if (nextProfile > 0) 0xCCFF4400.toInt() else 0x33FFFFFF)

            if (nextProfile == 5) {
                // EL-Zone Legend
                leg1.text = "<-5"
                leg2.text = "-4"
                leg3.text = "-2"
                leg4.text = "0 (18%)"
                leg5.text = "+1"
                leg6.text = "+2"
                leg7.text = "+3"
                leg8.text = "+5"
                leg9.text = ">+6"
            } else {
                // Standard IRE Legend
                leg1.text = "0-4"
                leg2.text = "10"
                leg3.text = "20"
                leg4.text = "42 (18%)"
                leg5.text = "55"
                leg6.text = "70 (SKIN)"
                leg7.text = "85"
                leg8.text = "95"
                leg9.text = "100"
            }

            ireLegendBar.visibility = if (nextProfile > 0 && hudContainer.visibility == View.VISIBLE) View.VISIBLE else View.GONE
            glSurfaceView.requestRender()
        }

        var zebraState = 0
        btnZebra.setOnClickListener {
            zebraState = (zebraState + 1) % 4
            when (zebraState) {
                0 -> {
                    renderer.zebra1Enabled = false
                    renderer.zebra2Enabled = false
                    btnZebra.text = "ZEBRA: OFF"
                    btnZebra.setBackgroundColor(0x33FFFFFF)
                    glSurfaceView.renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
                }
                1 -> {
                    renderer.zebra1Enabled = true
                    renderer.zebra2Enabled = false
                    btnZebra.text = "ZEBRA: 95%"
                    btnZebra.setBackgroundColor(0xCCFF5500.toInt())
                    glSurfaceView.renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
                }
                2 -> {
                    renderer.zebra1Enabled = false
                    renderer.zebra2Enabled = true
                    btnZebra.text = "ZEBRA: 70%"
                    btnZebra.setBackgroundColor(0xCC0088FF.toInt())
                    glSurfaceView.renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
                }
                3 -> {
                    renderer.zebra1Enabled = true
                    renderer.zebra2Enabled = true
                    btnZebra.text = "ZEBRA: DUAL"
                    btnZebra.setBackgroundColor(0xCCFF00AA.toInt())
                    glSurfaceView.renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
                }
            }
            glSurfaceView.requestRender()
        }

        // FOCUS STRIP
        val peakingColors = arrayOf(
            floatArrayOf(1.0f, 0.0f, 0.0f),
            floatArrayOf(0.0f, 1.0f, 0.0f),
            floatArrayOf(0.0f, 0.5f, 1.0f),
            floatArrayOf(1.0f, 1.0f, 0.0f),
            floatArrayOf(1.0f, 1.0f, 1.0f)
        )
        val peakingColorNames = arrayOf("PEAK: RED", "PEAK: GRN", "PEAK: BLU", "PEAK: YEL", "PEAK: WHT")
        var peakingIdx = -1

        btnPeaking.setOnClickListener {
            peakingIdx++
            if (peakingIdx >= peakingColors.size) {
                peakingIdx = -1
                renderer.peakingEnabled = false
                btnPeaking.text = "PEAK: OFF"
                btnPeaking.setBackgroundColor(0x33FFFFFF)
            } else {
                renderer.peakingEnabled = true
                renderer.peakingColor = peakingColors[peakingIdx]
                btnPeaking.text = peakingColorNames[peakingIdx]
                btnPeaking.setBackgroundColor(0xCC00AA44.toInt())
            }
            glSurfaceView.requestRender()
        }

        btnPeaking.setOnLongClickListener {
            renderer.monochromeAssist = !renderer.monochromeAssist
            val msg = if (renderer.monochromeAssist) "Mono Assist: ON" else "Mono Assist: OFF"
            updateStatusSync(msg)
            lifecycleScope.launch {
                delay(1200)
                if (isMonitoring) statusText.visibility = View.GONE
            }
            glSurfaceView.requestRender()
            true
        }

        // Feature 4: 1:1 Focus Loupe Toggle
        btnLoupe.setOnClickListener {
            val visible = (focusLoupeView.visibility == View.VISIBLE)
            focusLoupeView.visibility = if (visible) View.GONE else View.VISIBLE
            btnLoupe.text = if (!visible) "LOUPE: 1:1" else "LOUPE: OFF"
            btnLoupe.setBackgroundColor(if (!visible) 0xCC00E676.toInt() else 0x33FFFFFF)
        }

        btnTouchAf.setOnClickListener {
            val enabled = !glSurfaceView.touchAfEnabled
            glSurfaceView.touchAfEnabled = enabled
            btnTouchAf.text = if (enabled) "AF: TOUCH" else "AF: OFF"
            btnTouchAf.setBackgroundColor(if (enabled) 0xCC00E676.toInt() else 0x33FFFFFF)
        }

        btnFocusFarFast.setOnClickListener {
            lifecycleScope.launch(Dispatchers.IO) { sendCommand("mode=camcmd&value=wide-fast") }
        }
        btnFocusFar.setOnClickListener {
            lifecycleScope.launch(Dispatchers.IO) { sendCommand("mode=camcmd&value=wide-normal") }
        }
        btnFocusNear.setOnClickListener {
            lifecycleScope.launch(Dispatchers.IO) { sendCommand("mode=camcmd&value=tele-normal") }
        }
        btnFocusNearFast.setOnClickListener {
            lifecycleScope.launch(Dispatchers.IO) { sendCommand("mode=camcmd&value=tele-fast") }
        }

        // FRAMING STRIP
        val ratios = CinemaAspectRatio.values()
        var ratioIdx = 0
        btnFraming.setOnClickListener {
            ratioIdx = (ratioIdx + 1) % ratios.size
            framingOverlayView.activeRatio = ratios[ratioIdx]
            btnFraming.text = if (ratioIdx == 0) "FRAME: OFF" else "FRAME: ${ratios[ratioIdx].label}"
            btnFraming.setBackgroundColor(if (ratioIdx == 0) 0x33FFFFFF else 0xCC2979FF.toInt())
        }

        val maskOpacities = floatArrayOf(0.0f, 0.50f, 0.75f, 1.0f)
        var maskIdx = 2
        btnFraming.setOnLongClickListener {
            maskIdx = (maskIdx + 1) % maskOpacities.size
            framingOverlayView.maskOpacity = maskOpacities[maskIdx]
            true
        }

        var gridMode = 0
        val gridNames = arrayOf("GRID: OFF", "GRID: 3RDS", "GRID: GOLD", "GRID: CROSS", "GRID: SAFE", "GRID: ALL")
        btnGrids.setOnClickListener {
            gridMode = (gridMode + 1) % 6
            when (gridMode) {
                0 -> { framingOverlayView.showRuleOfThirds = false; framingOverlayView.showGoldenRatio = false; framingOverlayView.showCrosshair = false; framingOverlayView.showSafeAreas = false }
                1 -> { framingOverlayView.showRuleOfThirds = true; framingOverlayView.showGoldenRatio = false; framingOverlayView.showCrosshair = false; framingOverlayView.showSafeAreas = false }
                2 -> { framingOverlayView.showRuleOfThirds = false; framingOverlayView.showGoldenRatio = true; framingOverlayView.showCrosshair = false; framingOverlayView.showSafeAreas = false }
                3 -> { framingOverlayView.showRuleOfThirds = false; framingOverlayView.showGoldenRatio = false; framingOverlayView.showCrosshair = true; framingOverlayView.showSafeAreas = false }
                4 -> { framingOverlayView.showRuleOfThirds = false; framingOverlayView.showGoldenRatio = false; framingOverlayView.showCrosshair = false; framingOverlayView.showSafeAreas = true }
                5 -> { framingOverlayView.showRuleOfThirds = true; framingOverlayView.showGoldenRatio = true; framingOverlayView.showCrosshair = true; framingOverlayView.showSafeAreas = true }
            }
            btnGrids.text = gridNames[gridMode]
            btnGrids.setBackgroundColor(if (gridMode > 0) 0xCC00B0FF.toInt() else 0x33FFFFFF)
        }

        val desqueezeRatios = floatArrayOf(1.0f, 1.25f, 1.33f, 1.5f, 1.8f, 2.0f)
        val desqueezeNames = arrayOf("1.0x", "1.25x", "1.33x", "1.5x", "1.8x", "2.0x")
        var desqueezeIdx = 0
        btnDesqueeze.setOnClickListener {
            desqueezeIdx = (desqueezeIdx + 1) % desqueezeRatios.size
            renderer.anamorphicRatio = desqueezeRatios[desqueezeIdx]
            btnDesqueeze.text = "SQ: ${desqueezeNames[desqueezeIdx]}"
            btnDesqueeze.setBackgroundColor(if (desqueezeIdx > 0) 0xCC0099FF.toInt() else 0x33FFFFFF)
            glSurfaceView.requestRender()
        }

        var flipMode = 0
        btnFlip.setOnClickListener {
            flipMode = (flipMode + 1) % 4
            when (flipMode) {
                0 -> { renderer.flipH = false; renderer.flipV = false; renderer.rotate180 = false; btnFlip.text = "FLIP: OFF"; btnFlip.setBackgroundColor(0x33FFFFFF) }
                1 -> { renderer.flipH = true; renderer.flipV = false; renderer.rotate180 = false; btnFlip.text = "FLIP: H-MIRROR"; btnFlip.setBackgroundColor(0xCC6600CC.toInt()) }
                2 -> { renderer.flipH = false; renderer.flipV = true; renderer.rotate180 = false; btnFlip.text = "FLIP: V-FLIP"; btnFlip.setBackgroundColor(0xCC6600CC.toInt()) }
                3 -> { renderer.flipH = false; renderer.flipV = false; renderer.rotate180 = true; btnFlip.text = "FLIP: 180°"; btnFlip.setBackgroundColor(0xCC6600CC.toInt()) }
            }
            glSurfaceView.requestRender()
        }

        // OUTPUT STRIP
        btnRecord.setOnClickListener {
            if (renderer.proxyRecorder.isRecording.get()) {
                val recordedFile = renderer.proxyRecorder.stop()
                btnRecord.text = "⏺ PROXY"
                btnRecord.setBackgroundColor(0x33FFFFFF)
                if (recordedFile != null && recordedFile.exists()) {
                    updateStatusSync("Proxy saved: ${recordedFile.name}")
                    try {
                        val intent = Intent(Intent.ACTION_VIEW).apply {
                            setDataAndType(Uri.fromFile(recordedFile), "video/mp4")
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        startActivity(intent)
                    } catch (_: Exception) {}
                }
            } else {
                glSurfaceView.queueEvent {
                    renderer.proxyRecorder.start(this@MainActivity, 1280, 720)
                }
                btnRecord.text = "● REC"
                btnRecord.setBackgroundColor(0xCCFF0000.toInt())
                updateStatusSync("Recording proxy (.mp4)...")
                lifecycleScope.launch {
                    delay(1500)
                    if (isMonitoring) statusText.visibility = View.GONE
                }
            }
        }

        // Feature 8: Still Snapshot with EXIF
        btnStill.setOnClickListener {
            val bmp = latestBitmap
            if (bmp != null && !bmp.isRecycled) {
                val file = StillCaptureHelper.captureStill(this, bmp, latestTelemetry)
                updateStatusSync("Still saved: ${file.name}")
                lifecycleScope.launch {
                    delay(1200)
                    if (isMonitoring) statusText.visibility = View.GONE
                }
            }
        }

        val onionOpacities = floatArrayOf(0.0f, 0.25f, 0.50f, 0.75f)
        val onionLabels = arrayOf("ONION: OFF", "ONION: 25%", "ONION: 50%", "ONION: 75%")
        var onionIdx = 0
        btnOnion.setOnClickListener {
            onionIdx = (onionIdx + 1) % onionOpacities.size
            val opacity = onionOpacities[onionIdx]
            renderer.onionOpacity = opacity
            renderer.onionEnabled = (opacity > 0.0f)
            btnOnion.text = onionLabels[onionIdx]
            btnOnion.setBackgroundColor(if (opacity > 0.0f) 0xCCFF9900.toInt() else 0x33FFFFFF)
            glSurfaceView.requestRender()
        }
        btnOnion.setOnLongClickListener {
            renderer.captureCurrentFrameAsOnion()
            onionIdx = 2
            renderer.onionOpacity = 0.50f
            renderer.onionEnabled = true
            btnOnion.text = "ONION: 50%"
            btnOnion.setBackgroundColor(0xCCFF9900.toInt())
            updateStatusSync("Ghost frame captured!")
            lifecycleScope.launch {
                delay(1200)
                if (isMonitoring) statusText.visibility = View.GONE
            }
            glSurfaceView.requestRender()
            true
        }

        val scopeTypes = arrayOf(
            ScopeType.OFF,
            ScopeType.WAVEFORM,
            ScopeType.RGB_PARADE,
            ScopeType.VECTORSCOPE,
            ScopeType.HISTOGRAM
        )
        val scopeLabels = arrayOf("SCOPE: OFF", "SCOPE: WAVE", "SCOPE: PARADE", "SCOPE: VECTOR", "SCOPE: HISTO")
        val scopeColors = intArrayOf(0x33FFFFFF, 0xCC00E676.toInt(), 0xCC651FFF.toInt(), 0xCC00B0FF.toInt(), 0xFFFF6D00.toInt())
        var scopeIdx = 0

        btnScope.setOnClickListener {
            scopeIdx = (scopeIdx + 1) % scopeTypes.size
            scopeDockView.scopeType = scopeTypes[scopeIdx]
            btnScope.text = scopeLabels[scopeIdx]
            btnScope.setBackgroundColor(scopeColors[scopeIdx])
        }
        btnScope.setOnLongClickListener {
            dockedCorner = (dockedCorner + 1) % 4
            scopeDockView.dockToCorner(dockedCorner)
            true
        }

        val scopeSizes = arrayOf(ScopeSize.SMALL, ScopeSize.MEDIUM, ScopeSize.LARGE)
        var sizeIdx = 1
        btnScopeSize.setOnClickListener {
            sizeIdx = (sizeIdx + 1) % scopeSizes.size
            val targetSize = scopeSizes[sizeIdx]
            scopeDockView.scopeSize = targetSize
            val density = resources.displayMetrics.density
            val lp = scopeDockView.layoutParams
            lp.width = (targetSize.widthDp * density).toInt()
            lp.height = (targetSize.heightDp * density).toInt()
            scopeDockView.layoutParams = lp
            btnScopeSize.text = "SIZE: ${targetSize.label}"
        }

        // Feature 7: Director's Stream Server
        btnDirector.setOnClickListener {
            if (directorServer.isRunning) {
                directorServer.stop()
                btnDirector.text = "DIRECTOR: OFF"
                btnDirector.setBackgroundColor(0x33FFFFFF)
                updateStatusSync("Director stream stopped")
            } else {
                directorServer.start()
                btnDirector.text = "DIRECTOR: ON"
                btnDirector.setBackgroundColor(0xCC00E676.toInt())
                updateStatusSync("Director feed at http://$cameraIp:8080")
            }
            lifecycleScope.launch {
                delay(1500)
                if (isMonitoring) statusText.visibility = View.GONE
            }
        }
    }

    private suspend fun updateStatus(message: String) {
        withContext(Dispatchers.Main) {
            statusText.text = message
            statusText.visibility = View.VISIBLE
        }
    }

    private fun updateStatusSync(message: String) {
        statusText.text = message
        statusText.visibility = View.VISIBLE
    }

    // -------------------------------------------------------------------------
    // Connection settings
    // -------------------------------------------------------------------------

    private fun showConnectionSettings() {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 8)
        }
        content.addView(TextView(this).apply {
            text = "1. On the Lumix S5, choose MENU → Setup → Wi-Fi → Wi-Fi Function → Remote Shooting & View.\n\n" +
                "2. Connect your phone to the camera Wi-Fi in Android Settings. Stay on that network even if Android says it has no internet.\n\n" +
                "3. Return here and tap Connect. Keep the camera in playback/standby mode; this app should not be used while the camera is recording."
            textSize = 14f
        })
        val ipInput = EditText(this).apply {
            hint = "Camera IP address (usually detected automatically)"
            setSingleLine(true)
            setText(cameraIp)
            inputType = android.text.InputType.TYPE_CLASS_TEXT
        }
        content.addView(ipInput)
        AlertDialog.Builder(this)
            .setTitle("Connection settings")
            .setView(content)
            .setPositiveButton("Connect") { _, _ ->
                val enteredIp = ipInput.text.toString().trim()
                if (enteredIp.isNotEmpty()) cameraIp = enteredIp
                updateStatusSync("Waiting for camera Wi-Fi…")
                bindToWifiAndStart()
            }
            .setNeutralButton("Disconnect") { _, _ ->
                disconnectCamera()
            }
            .setNegativeButton("Wi-Fi settings") { _, _ ->
                try { startActivity(Intent(android.provider.Settings.ACTION_WIFI_SETTINGS)) }
                catch (_: Exception) { Toast.makeText(this, "Open Android Wi-Fi settings manually", Toast.LENGTH_LONG).show() }
            }
            .show()
    }

    private fun disconnectCamera() {
        isMonitoring = false
        lifecycleScope.launch(Dispatchers.IO) { unsubscribeCameraEvents() }
        try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            networkCallback?.let { cm.unregisterNetworkCallback(it) }
            networkCallback = null
            cm.bindProcessToNetwork(null)
        } catch (e: Exception) {
            Log.w("LUMIX", "Disconnect cleanup: ${e.message}")
        }
        updateStatusSync("Disconnected. Camera controls are idle.")
    }

    // -------------------------------------------------------------------------
    // Wi-Fi binding
    // -------------------------------------------------------------------------

    private fun bindToWifiAndStart() {
        val connectivityManager =
            getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

        // A second Connect tap must not register a second callback or start a
        // second camera-control loop.
        try { networkCallback?.let { connectivityManager.unregisterNetworkCallback(it) } }
        catch (_: Exception) {}
        networkCallback = null
        isMonitoring = false

        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .build()

        updateStatusSync("Looking for the camera Wi-Fi network…")
        bleHelper.startAutoWakeScan()

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                val bound = connectivityManager.bindProcessToNetwork(network)
                Log.d("LUMIX", "bindProcessToNetwork: $bound")

                val linkProperties = connectivityManager.getLinkProperties(network)
                phoneIp = linkProperties?.linkAddresses?.map { it.address }
                    ?.firstOrNull { it is Inet4Address && !it.isLoopbackAddress }?.hostAddress ?: ""
                val gateway = linkProperties
                    ?.routes
                    ?.firstOrNull { it.isDefaultRoute && it.gateway is java.net.Inet4Address }
                    ?.gateway
                    ?.hostAddress

                if (cameraIp == "192.168.54.1" && !gateway.isNullOrBlank() && gateway != "0.0.0.0") {
                    cameraIp = gateway
                }
                Log.d("LUMIX", "Camera IPv4 target: $cameraIp")

                client = client.newBuilder()
                    .socketFactory(network.socketFactory)
                    .build()

                runOnUiThread {
                    val lp = window.attributes
                    lp.screenBrightness = 1.0f
                    window.attributes = lp
                }

                runOnUiThread { startMonitoring() }
            }

            override fun onLost(network: Network) {
                connectivityManager.bindProcessToNetwork(null)
                bleHelper.startAutoWakeScan()
                runOnUiThread {
                    updateStatusSync("Camera Wi-Fi disconnected")
                    isMonitoring = false
                }
            }
        }

        networkCallback = callback
        connectivityManager.registerNetworkCallback(request, callback)
    }

    // -------------------------------------------------------------------------
    // Smart Handshake
    // -------------------------------------------------------------------------

    private fun getCameraDeviceName(): String {
        return try {
            val quickClient = client.newBuilder()
                .callTimeout(1000, TimeUnit.MILLISECONDS)
                .connectTimeout(1000, TimeUnit.MILLISECONDS)
                .readTimeout(1000, TimeUnit.MILLISECONDS)
                .build()
            val req = Request.Builder()
                .url("http://$cameraIp/cam.cgi?mode=getsetting&type=device_name")
                .header("User-Agent", USER_AGENT)
                .header("X-Requested-With", APP_ID)
                .build()
            quickClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string() ?: ""
                Regex("<device_name>(.*?)</device_name>").find(body)?.groupValues?.get(1) ?: ""
            }
        } catch (_: Exception) {
            ""
        }
    }

    private fun cameraGet(path: String, timeoutMs: Long = 4000): String = synchronized(cameraRequestLock) {
        val req = Request.Builder().url("http://$cameraIp/$path")
            .header("User-Agent", "LUMIX Sync")
            .header("X-Requested-With", APP_ID).build()
        client.newBuilder().callTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .connectTimeout(timeoutMs, TimeUnit.MILLISECONDS).readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .build().newCall(req).execute().use { response ->
                if (!response.isSuccessful) throw IllegalStateException("Camera HTTP ${response.code}")
                response.body?.string() ?: ""
            }
    }

    private fun cameraCommand(params: String): String = cameraGet("cam.cgi?$params")

    /** Request remote-control ownership. S5 can answer under_research while it processes the request. */
    private suspend fun executeAccctrlHandshake(): Boolean {
        val deviceId = "LumixMonitor"
        repeat(20) { attempt ->
            val response = try {
                cameraCommand("mode=accctrl&type=req_acc&value=0&value2=$deviceId")
            } catch (e: Exception) {
                Log.w("LUMIX", "Access request ${attempt + 1} failed: ${e.message}")
                return@repeat
            }
            Log.d("LUMIX", "accctrl[$attempt]: ${response.take(500)}")
            val lower = response.lowercase()
            if (lower.contains("ok") && !lower.contains("under_research")) return true
            if (lower.contains("err") && !lower.contains("under_research")) {
                Log.e("LUMIX", "Camera rejected remote access: $response")
                return false
            }
            delay(1000)
        }
        return false
    }

    private suspend fun subscribeCameraEvents(): Boolean {
        if (phoneIp.isBlank()) {
            Log.e("LUMIX", "No phone IPv4 address for GENA callback")
            return false
        }
        val server = LumixGenaEventServer(49153) { event ->
            if (event.contains("mod_Rec", true) || event.contains("busy", true)) {
                Log.d("LUMIX", "Camera state event received")
            }
        }
        if (!server.start()) return false
        genaServer = server
        return try {
            val request = Request.Builder()
                .url("http://$cameraIp:60606/Server0/CMS_event")
                .header("User-Agent", "LUMIX Sync")
                .header("CALLBACK", "<http://$phoneIp:49153/lumix-events>")
                .header("NT", "upnp:event")
                .header("TIMEOUT", "Second-1800")
                .method("SUBSCRIBE", RequestBody.create(null, ByteArray(0)))
                .build()
            val response = client.newBuilder().callTimeout(5, TimeUnit.SECONDS).build()
                .newCall(request).execute()
            response.use {
                val sid = it.header("SID")
                Log.d("LUMIX", "GENA SUBSCRIBE HTTP ${it.code}, SID=$sid")
                if (!it.isSuccessful || sid.isNullOrBlank()) {
                    server.stop(); genaServer = null
                    false
                } else {
                    eventSid = sid
                    delay(200)
                    true
                }
            }
        } catch (e: Exception) {
            Log.e("LUMIX", "GENA subscription failed", e)
            server.stop(); genaServer = null
            false
        }
    }

    private fun unsubscribeCameraEvents() {
        val sid = eventSid
        if (sid != null) {
            try {
                val req = Request.Builder().url("http://$cameraIp:60606/Server0/CMS_event")
                    .header("User-Agent", "LUMIX Sync").header("SID", sid)
                    .method("UNSUBSCRIBE", null).build()
                client.newCall(req).execute().close()
            } catch (e: Exception) { Log.w("LUMIX", "GENA unsubscribe failed: ${e.message}") }
        }
        eventSid = null
        genaServer?.stop()
        genaServer = null
    }

    // -------------------------------------------------------------------------
    // Monitoring Loop
    // -------------------------------------------------------------------------

    private fun startMonitoring() {
        if (isMonitoring) return
        isMonitoring = true
        Log.d("LUMIX", "S5 connection sequence started for cameraIp=$cameraIp")

        lifecycleScope.launch(Dispatchers.IO) {
            var startedStream = false
            try {
                updateStatus("Checking camera…")
                // Device description is a read-only UPnP probe. Some firmware revisions
                // may not expose it, so the camera CGI probe remains the fallback.
                try {
                    val dddReq = Request.Builder().url("http://$cameraIp:60606/Lumix/Server0/ddd").header("User-Agent", "LUMIX Sync").build()
                    client.newCall(dddReq).execute().use { Log.d("LUMIX", "UPnP ddd HTTP ${it.code}") }
                } catch (e: Exception) {
                    Log.w("LUMIX", "UPnP description probe: ${e.message}")
                }
                val deviceName = getCameraDeviceName()
                if (deviceName.isBlank()) throw IllegalStateException("Camera did not respond. Check its Remote Shooting & View Wi-Fi mode.")
                updateStatus("Camera found: $deviceName. Requesting control…")
                if (!executeAccctrlHandshake()) throw IllegalStateException("Camera did not grant remote control. Close LUMIX Sync on other devices and try again.")

                val initialState = getState().lowercase()
                Log.i("LUMIX", "S5 initial state after access grant: $initialState")
                if (initialState.contains("rec")) {
                    throw IllegalStateException("Camera is in shooting mode. Switch it to playback/standby, then reconnect. No mode switch was sent.")
                }
                updateStatus("Remote control accepted. Subscribing to camera events…")
                if (!subscribeCameraEvents()) throw IllegalStateException("Camera event subscription failed. Live view was not started.")

                // Camera event subscription must be established while in playback.
                cameraCommand("mode=setsetting&type=raw_img_send&value=on")
                try { cameraCommand("mode=getinfo&type=capability") } catch (_: Exception) {}
                try { cameraCommand("mode=getinfo&type=allmenu") } catch (_: Exception) {}
                try { cameraCommand("mode=getinfo&type=curmenu") } catch (_: Exception) {}
                try { cameraCommand("mode=getinfo&type=lens") } catch (_: Exception) {}
                try { cameraCommand("mode=getsetting&type=touch_type") } catch (_: Exception) {}
                getFullState()

                // Stop any stale stream first. Do not switch modes if state is
                // ambiguous. Only one recmode request is permitted; never retry it.
                cameraCommand("mode=stopstream")
                val beforeStart = getState().lowercase()
                if (beforeStart.contains("play")) {
                    updateStatus("Switching camera to shooting standby…")
                    cameraCommand("mode=camcmd&value=recmode")
                    delay(2200)
                } else if (!beforeStart.contains("rec")) {
                    throw IllegalStateException("Camera mode is unclear ($beforeStart). Stream start cancelled for safety.")
                }
                val confirmed = getState().lowercase()
                if (!confirmed.contains("rec")) throw IllegalStateException("Camera did not confirm shooting standby. Stream start cancelled.")

                updateStatus("Starting live view…")
                cameraCommand("mode=startstream")
                startedStream = true
                updateStatus("Connected to $deviceName")
                withContext(Dispatchers.Main) { statusText.visibility = View.VISIBLE }
                receiveUdpStream()
                if (isMonitoring) updateStatus("Live view stopped. Tap Connect to retry.")
            } catch (e: Exception) {
                Log.e("LUMIX", "S5 connection sequence failed", e)
                updateStatus("Connection stopped: ${e.message ?: "unknown error"}")
            } finally {
                isMonitoring = false
                if (startedStream) {
                    try { cameraCommand("mode=stopstream") } catch (_: Exception) {}
                }
                withContext(NonCancellable + Dispatchers.IO) { unsubscribeCameraEvents() }
            }
        }
    }

    // -------------------------------------------------------------------------
    // UDP Stream Receiver -> OpenGL Texture
    // -------------------------------------------------------------------------

    private suspend fun receiveUdpStream() {
        val socket = DatagramSocket(null).apply {
            reuseAddress = true
            receiveBufferSize = 512 * 1024
            bind(InetSocketAddress(49152))
            soTimeout = 5000
        }
        Log.d("LUMIX", "UDP socket listening on port 49152 (buffer: ${socket.receiveBufferSize})")

        val buffer = ByteArray(65536)
        val packet = DatagramPacket(buffer, buffer.size)

        val keepaliveJob = CoroutineScope(Dispatchers.IO).launch {
            while (isActive) {
                delay(2000)
                getFullState()
            }
        }

        try {
            while (isMonitoring) {
                try {
                    packet.length = buffer.size
                    socket.receive(packet)
                    val length = packet.length

                    val offset = JpegStreamScanner.findJpegOffset(buffer, length, currentJpegOffset)
                    if (offset == -1) continue

                    if (offset != currentJpegOffset) {
                        currentJpegOffset = offset
                    }

                    val jpegLength = length - offset
                    if (jpegLength <= 0) continue

                    // Push frame to Director web stream if enabled
                    if (directorServer.isRunning) {
                        directorServer.pushFrame(buffer, offset, jpegLength)
                    }

                    val targetBitmap = if (useBitmapA) decodeBitmapA else decodeBitmapB
                    decodeOptions.inBitmap = targetBitmap

                    val decoded = try {
                        BitmapFactory.decodeByteArray(buffer, offset, jpegLength, decodeOptions)
                    } catch (e: IllegalArgumentException) {
                        decodeOptions.inBitmap = null
                        try {
                            BitmapFactory.decodeByteArray(buffer, offset, jpegLength, decodeOptions)
                        } catch (_: Exception) {
                            null
                        }
                    }

                    if (decoded != null) {
                        if (useBitmapA) decodeBitmapA = decoded else decodeBitmapB = decoded
                        useBitmapA = !useBitmapA

                        latestBitmap = decoded

                        // Upload to OpenGL ES 3.0 renderer
                        glSurfaceView.renderer.updateFrame(decoded)
                        glSurfaceView.requestRender()

                        // Update 1:1 Focus Loupe if visible
                        if (focusLoupeView.visibility == View.VISIBLE) {
                            focusLoupeView.updateFrame(decoded)
                        }

                        // Scopes compute pipeline
                        if (scopeDockView.scopeType != ScopeType.OFF && isComputingScope.compareAndSet(false, true)) {
                            val frameW = decoded.width
                            val frameH = decoded.height
                            val pixelCount = frameW * frameH
                            if (scopeSrcPixels.size < pixelCount) {
                                scopeSrcPixels = IntArray(pixelCount)
                            }
                            decoded.getPixels(scopeSrcPixels, 0, frameW, 0, 0, frameW, frameH)

                            lifecycleScope.launch(Dispatchers.Default) {
                                try {
                                    scopePipeline.downsample(scopeSrcPixels, frameW, frameH)
                                    scopePipeline.compute(scopeDockView.scopeType, scopeDockView.vectorscopeZoom)
                                    scopeDockView.updateScopeData()
                                } finally {
                                    isComputingScope.set(false)
                                }
                            }
                        }

                        // Telemetry & UI update
                        val isRecording = (offset == 238)
                        val telemetry = UdpTelemetryParser.parseHeader(buffer, length, offset)
                        latestTelemetry = telemetry

                        withContext(Dispatchers.Main) {
                            if (statusText.visibility == View.VISIBLE) {
                                statusText.visibility = View.GONE
                            }

                            tallyBorderView.visibility = if (isRecording) View.VISIBLE else View.GONE
                            txtTelemetryRec.text = if (isRecording) "● REC" else "STBY"
                            txtTelemetryRec.setTextColor(if (isRecording) 0xFFFF0000.toInt() else 0xFF888888.toInt())

                            txtTelemetryAperture.text = telemetry.fStop
                            txtTelemetryShutter.text = telemetry.shutterSpeed
                            txtTelemetryIso.text = telemetry.iso
                            txtTelemetryBattery.text = "🔋 ${telemetry.batteryPercent}%"

                            // Simulated mic input levels for cinema VU meter
                            val lDb = if (isRecording) -18.0f else -28.0f
                            val rDb = if (isRecording) -16.0f else -26.0f
                            audioMeterView.setLevels(lDb, rDb)
                        }
                    }

                } catch (_: SocketTimeoutException) {
                    // A silent UDP stream is not repaired by repeatedly sending
                    // startstream; on S5 this command pattern can wedge the body.
                    Log.w("LUMIX", "No UDP frame received within timeout; stopping receiver without resending startstream")
                    break
                }
            }
        } finally {
            keepaliveJob.cancel()
            socket.close()
        }
    }

    data class CameraState(
        val cammode: String,
        val recording: Boolean
    )

    private fun getFullState(): CameraState {
        return try {
            val body = cameraGet("cam.cgi?mode=getstate")
            val cammode = Regex("<cammode>(.*?)</cammode>").find(body)?.groupValues?.get(1) ?: "unknown"
            val rec = Regex("<rec>(.*?)</rec>").find(body)?.groupValues?.get(1) ?: "off"
            Log.d("LUMIX", "getFullState: cammode=$cammode, recording=$rec")
            CameraState(cammode = cammode, recording = (rec == "on"))
        } catch (e: Exception) {
            Log.e("LUMIX", "getFullState error: ${e.message}")
            CameraState(cammode = "unknown", recording = false)
        }
    }

    private fun getState(): String = getFullState().cammode

    private fun sendCommand(params: String) {
        try {
            val body = cameraCommand(params)
            Log.d("LUMIX", "CMD [$params] -> $body")
        } catch (e: Exception) {
            Log.e("LUMIX", "CMD [$params] error: ${e.message}")
        }
    }
}
