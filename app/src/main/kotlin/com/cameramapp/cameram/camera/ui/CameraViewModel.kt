package com.cameramapp.cameram.camera.ui

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cameramapp.cameram.camera.engine.Camera2Manager
import com.cameramapp.cameram.camera.model.Camera2Compliance
import com.cameramapp.cameram.camera.model.CameraMode
import com.cameramapp.cameram.camera.model.CaptureTimer
import com.cameramapp.cameram.camera.model.ColorEffect
import com.cameramapp.cameram.camera.model.DetectedFace
import com.cameramapp.cameram.camera.model.FlashMode
import com.cameramapp.cameram.camera.model.FocusMode
import com.cameramapp.cameram.camera.model.FrameRate
import com.cameramapp.cameram.camera.model.OutputFormat
import com.cameramapp.cameram.camera.model.ScenarioMode
import com.cameramapp.cameram.camera.model.ShutterSpeed
import com.cameramapp.cameram.camera.model.VideoResolution
import com.cameramapp.cameram.camera.model.WhiteBalanceMode
import com.cameramapp.cameram.watermark.LocationProvider
import com.cameramapp.cameram.watermark.WatermarkColor
import com.cameramapp.cameram.watermark.WatermarkPosition
import com.cameramapp.cameram.watermark.WatermarkSettings
import com.cameramapp.cameram.watermark.WatermarkStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class ActiveControlTab {
    NONE,
    ISO,
    SHUTTER,
    FOCUS,
    WHITE_BALANCE,
    EXPOSURE_COMPENSATION,
    SCENARIO,
    EFFECT,
    TIMER
}

data class CameraUiState(
    val cameraMode: CameraMode = CameraMode.PHOTO,
    val outputFormat: OutputFormat = OutputFormat.JPEG,
    val iso: Int = 0, // 0 = Auto
    val shutterSpeed: ShutterSpeed = ShutterSpeed.AUTO,
    val focusMode: FocusMode = FocusMode.AUTO,
    val manualFocusDistance: Float = 0.0f, // 0.0 (infinity) to 1.0 (macro)
    val zoomRatio: Float = 1.0f,
    val whiteBalance: WhiteBalanceMode = WhiteBalanceMode.AUTO,
    val exposureCompensation: Int = 0, // -6 to +6 in half-stop steps
    val scenarioMode: ScenarioMode = ScenarioMode.AUTO,
    val colorEffect: ColorEffect = ColorEffect.NONE,
    val captureTimer: CaptureTimer = CaptureTimer.OFF,
    val timerCountdown: Int? = null,
    val videoResolution: VideoResolution = VideoResolution.HD_1080P,
    val videoFrameRate: FrameRate = FrameRate.FPS_30,
    val videoLockExposure: Boolean = false,
    val videoLockFocus: Boolean = false,
    val isRecordingVideo: Boolean = false,
    val videoDurationMs: Long = 0L,
    val burstProgress: Pair<Int, Int>? = null, // (current, total)
    val faceDetectionEnabled: Boolean = false,
    val detectedFaces: List<DetectedFace> = emptyList(),
    val compliance: Camera2Compliance? = null,
    val lastCapturedUri: Uri? = null,
    val userMessage: String? = null,
    val activeControlTab: ActiveControlTab = ActiveControlTab.NONE,
    val flashMode: FlashMode = FlashMode.OFF,
    val isCapturing: Boolean = false,
    val watermark: WatermarkSettings = WatermarkSettings(),
    val watermarkLocation: String? = null,
    val locationPermissionGranted: Boolean = false
)

class CameraViewModel : ViewModel() {

    private val _uiState = MutableStateFlow(CameraUiState())
    val uiState: StateFlow<CameraUiState> = _uiState.asStateFlow()

    private var countdownJob: Job? = null
    var cameraManager: Camera2Manager? = null
        private set

    private var appContext: Context? = null
    private var watermarkStore: WatermarkStore? = null
    private var locationProvider: LocationProvider? = null

    /**
     * Binds Android dependencies. Kept out of the constructor so the ViewModel
     * stays unit-testable without a Context.
     */
    fun attach(context: Context) {
        if (appContext != null) return
        val app = context.applicationContext
        appContext = app
        val store = WatermarkStore(app)
        watermarkStore = store
        locationProvider = LocationProvider(app)
        val loaded = store.load()
        _uiState.update { it.copy(watermark = loaded) }
        cameraManager?.let { manager ->
            manager.watermarkStore = store
            manager.locationProvider = locationProvider
            manager.watermarkSettings = loaded
        }
        refreshLocationPermission()
    }

    fun setCameraManagerInstance(manager: Camera2Manager) {
        cameraManager = manager
        manager.watermarkStore = watermarkStore
        manager.locationProvider = locationProvider
        manager.watermarkSettings = _uiState.value.watermark

        manager.onFaceDetected = { faces ->
            _uiState.update { it.copy(detectedFaces = faces) }
        }
        manager.onHardwareComplianceDetected = { comp ->
            _uiState.update { it.copy(compliance = comp) }
        }
        manager.onMediaSaved = { uri, msg ->
            _uiState.update { it.copy(lastCapturedUri = uri, userMessage = msg) }
        }
        manager.onError = { errorMsg ->
            _uiState.update { it.copy(userMessage = errorMsg) }
        }
        manager.onRecordingStatusChanged = { isRecording, durationMs ->
            _uiState.update {
                it.copy(isRecordingVideo = isRecording, videoDurationMs = durationMs)
            }
        }
        manager.onCaptureStateChanged = { capturing ->
            _uiState.update { it.copy(isCapturing = capturing) }
        }
        applyCurrentSettingsToCamera()
    }

    private fun applyCurrentSettingsToCamera() {
        val s = _uiState.value
        val manager = cameraManager ?: return
        manager.setFlashMode(s.flashMode)
        manager.applyManualSettings(
            iso = s.iso,
            shutterSpeed = s.shutterSpeed,
            focusMode = s.focusMode,
            manualFocusDistance = s.manualFocusDistance,
            whiteBalanceMode = s.whiteBalance,
            exposureCompensation = s.exposureCompensation,
            scenarioMode = s.scenarioMode,
            colorEffect = s.colorEffect,
            faceDetectionEnabled = s.faceDetectionEnabled,
            zoomRatio = s.zoomRatio,
            videoLockExposure = s.videoLockExposure,
            videoLockFocus = s.videoLockFocus
        )
    }

    // ---------------------------------------------------------------------
    // Capture settings
    // ---------------------------------------------------------------------

    fun setCameraMode(mode: CameraMode) {
        val s = _uiState.value
        if (s.cameraMode == CameraMode.VIDEO && mode != CameraMode.VIDEO && s.isRecordingVideo) {
            cameraManager?.stopVideoRecording()
        }
        _uiState.update { it.copy(cameraMode = mode, activeControlTab = ActiveControlTab.NONE) }
    }

    fun setOutputFormat(format: OutputFormat) {
        if (format.isRaw && _uiState.value.compliance?.supportsRaw == false) {
            _uiState.update { it.copy(userMessage = "当前设备不支持 RAW 拍摄") }
            return
        }
        _uiState.update { it.copy(outputFormat = format) }
    }

    fun cycleOutputFormat() {
        val next = when (_uiState.value.outputFormat) {
            OutputFormat.JPEG -> OutputFormat.RAW_DNG
            OutputFormat.RAW_DNG -> OutputFormat.RAW_PLUS_JPEG
            OutputFormat.RAW_PLUS_JPEG -> OutputFormat.JPEG
        }
        setOutputFormat(next)
    }

    fun setIso(iso: Int) {
        _uiState.update { it.copy(iso = iso) }
        applyCurrentSettingsToCamera()
    }

    fun setShutterSpeed(speed: ShutterSpeed) {
        _uiState.update { it.copy(shutterSpeed = speed) }
        applyCurrentSettingsToCamera()
    }

    fun setFocusMode(mode: FocusMode) {
        _uiState.update { it.copy(focusMode = mode) }
        applyCurrentSettingsToCamera()
    }

    fun setManualFocusDistance(distance: Float) {
        _uiState.update { it.copy(manualFocusDistance = distance, focusMode = FocusMode.MANUAL) }
        applyCurrentSettingsToCamera()
    }

    fun setZoomRatio(zoom: Float) {
        val max = _uiState.value.compliance?.maxDigitalZoom?.coerceAtLeast(1f) ?: 8f
        val clamped = zoom.coerceIn(1f, max)
        _uiState.update { it.copy(zoomRatio = clamped) }
        applyCurrentSettingsToCamera()
    }

    fun setWhiteBalance(wb: WhiteBalanceMode) {
        _uiState.update { it.copy(whiteBalance = wb) }
        applyCurrentSettingsToCamera()
    }

    fun setExposureCompensation(ev: Int) {
        _uiState.update { it.copy(exposureCompensation = ev) }
        applyCurrentSettingsToCamera()
    }

    fun setScenarioMode(scene: ScenarioMode) {
        _uiState.update { it.copy(scenarioMode = scene) }
        applyCurrentSettingsToCamera()
    }

    fun setColorEffect(effect: ColorEffect) {
        _uiState.update { it.copy(colorEffect = effect) }
        applyCurrentSettingsToCamera()
    }

    fun setCaptureTimer(timer: CaptureTimer) {
        _uiState.update { it.copy(captureTimer = timer) }
    }

    fun setFlashMode(mode: FlashMode) {
        _uiState.update { it.copy(flashMode = mode) }
        applyCurrentSettingsToCamera()
    }

    fun cycleFlashMode() {
        val next = when (_uiState.value.flashMode) {
            FlashMode.OFF -> FlashMode.AUTO
            FlashMode.AUTO -> FlashMode.ON
            FlashMode.ON -> FlashMode.OFF
        }
        setFlashMode(next)
    }

    fun setVideoResolution(res: VideoResolution) {
        _uiState.update { it.copy(videoResolution = res) }
        cameraManager?.setVideoConfig(res, _uiState.value.videoFrameRate)
        applyCurrentSettingsToCamera()
    }

    fun setVideoFrameRate(fps: FrameRate) {
        _uiState.update { it.copy(videoFrameRate = fps) }
        cameraManager?.setVideoConfig(_uiState.value.videoResolution, fps)
        applyCurrentSettingsToCamera()
    }

    fun toggleVideoLockExposure() {
        _uiState.update { it.copy(videoLockExposure = !it.videoLockExposure) }
        applyCurrentSettingsToCamera()
    }

    fun toggleVideoLockFocus() {
        _uiState.update { it.copy(videoLockFocus = !it.videoLockFocus) }
        applyCurrentSettingsToCamera()
    }

    fun toggleFaceDetection() {
        val s = _uiState.value
        if (!s.faceDetectionEnabled && s.compliance?.supportsFaceDetection == false) {
            _uiState.update { it.copy(userMessage = "当前设备不支持人脸检测") }
            return
        }
        val next = !s.faceDetectionEnabled
        _uiState.update {
            it.copy(
                faceDetectionEnabled = next,
                detectedFaces = if (next) it.detectedFaces else emptyList()
            )
        }
        applyCurrentSettingsToCamera()
    }

    fun setActiveControlTab(tab: ActiveControlTab) {
        _uiState.update {
            it.copy(activeControlTab = if (it.activeControlTab == tab) ActiveControlTab.NONE else tab)
        }
    }

    fun dismissUserMessage() {
        _uiState.update { it.copy(userMessage = null) }
    }

    // ---------------------------------------------------------------------
    // Watermark
    // ---------------------------------------------------------------------

    private fun updateWatermark(transform: (WatermarkSettings) -> WatermarkSettings) {
        val next = transform(_uiState.value.watermark)
        _uiState.update { it.copy(watermark = next) }
        watermarkStore?.save(next)
        cameraManager?.watermarkSettings = next
    }

    fun toggleWatermark() {
        val next = !_uiState.value.watermark.enabled
        updateWatermark { it.copy(enabled = next) }
        if (next && _uiState.value.watermark.showLocation) refreshWatermarkLocation()
    }

    fun setWatermarkEnabled(enabled: Boolean) {
        updateWatermark { it.copy(enabled = enabled) }
        if (enabled && _uiState.value.watermark.showLocation) refreshWatermarkLocation()
    }

    fun setWatermarkShowTime(show: Boolean) {
        updateWatermark { it.copy(showTime = show) }
    }

    fun setWatermarkShowLocation(show: Boolean) {
        updateWatermark { it.copy(showLocation = show) }
        if (show) refreshWatermarkLocation()
    }

    fun setWatermarkShowCustomText(show: Boolean) {
        updateWatermark { it.copy(showCustomText = show) }
    }

    fun setWatermarkCustomText(text: String) {
        updateWatermark { it.copy(customText = text.take(60)) }
    }

    fun setWatermarkPosition(position: WatermarkPosition) {
        updateWatermark { it.copy(position = position) }
    }

    fun setWatermarkColor(color: WatermarkColor) {
        updateWatermark { it.copy(color = color) }
    }

    fun pickWatermarkLogo(uri: Uri) {
        val store = watermarkStore ?: return
        viewModelScope.launch {
            val path = withContext(Dispatchers.IO) { store.importLogo(uri) }
            if (path != null) {
                updateWatermark { it.copy(logoPath = path) }
            } else {
                _uiState.update { it.copy(userMessage = "无法读取所选图片，请换一张") }
            }
        }
    }

    fun removeWatermarkLogo() {
        val current = _uiState.value.watermark.logoPath
        watermarkStore?.deleteLogo(current)
        updateWatermark { it.copy(logoPath = null) }
    }

    /** Blocking decode; call from a background dispatcher. */
    fun loadLogoBitmap(): Bitmap? {
        val path = _uiState.value.watermark.logoPath ?: return null
        return watermarkStore?.loadLogo(path)
    }

    fun refreshLocationPermission() {
        val provider = locationProvider ?: return
        val granted = provider.hasPermission()
        _uiState.update { it.copy(locationPermissionGranted = granted) }
        if (granted) {
            refreshWatermarkLocation()
        } else {
            _uiState.update { it.copy(watermarkLocation = null) }
        }
    }

    fun refreshWatermarkLocation() {
        val provider = locationProvider ?: return
        if (!provider.hasPermission()) {
            _uiState.update { it.copy(watermarkLocation = null) }
            return
        }
        viewModelScope.launch {
            val info = withContext(Dispatchers.IO) { provider.resolveLocation() }
            _uiState.update { it.copy(watermarkLocation = info?.label) }
        }
    }

    // ---------------------------------------------------------------------
    // Shutter
    // ---------------------------------------------------------------------

    fun triggerShutter() {
        val s = _uiState.value
        if (s.isCapturing) return
        val timerSec = s.captureTimer.seconds

        if (timerSec > 0 && s.cameraMode != CameraMode.VIDEO && countdownJob == null) {
            countdownJob = viewModelScope.launch {
                for (t in timerSec downTo 1) {
                    _uiState.update { it.copy(timerCountdown = t) }
                    delay(1000)
                }
                _uiState.update { it.copy(timerCountdown = null) }
                countdownJob = null
                executeAction()
            }
        } else {
            executeAction()
        }
    }

    private fun executeAction() {
        val s = _uiState.value
        when (s.cameraMode) {
            CameraMode.PHOTO -> {
                cameraManager?.capturePhoto(s.outputFormat) { uri ->
                    _uiState.update { it.copy(lastCapturedUri = uri) }
                }
            }
            CameraMode.BURST -> {
                cameraManager?.startBurstCapture(
                    burstCount = 5,
                    onProgress = { current, total ->
                        _uiState.update { it.copy(burstProgress = Pair(current, total)) }
                    },
                    onComplete = {
                        _uiState.update { it.copy(burstProgress = null) }
                    }
                )
            }
            CameraMode.VIDEO -> {
                if (s.isRecordingVideo) {
                    cameraManager?.stopVideoRecording()
                } else {
                    cameraManager?.startVideoRecording(
                        resolution = s.videoResolution,
                        frameRate = s.videoFrameRate,
                        lockExposure = s.videoLockExposure,
                        lockFocus = s.videoLockFocus,
                        onStarted = {
                            _uiState.update { it.copy(isRecordingVideo = true) }
                        }
                    )
                }
            }
        }
    }

    override fun onCleared() {
        countdownJob?.cancel()
        super.onCleared()
    }
}
