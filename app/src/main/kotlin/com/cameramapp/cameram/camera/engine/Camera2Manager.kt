package com.cameramapp.cameram.camera.engine

import android.Manifest
import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.RectF
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureFailure
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.DngCreator
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.Face
import android.location.Location
import android.media.Image
import android.media.ImageReader
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import android.util.Range
import android.util.Size
import android.view.Surface
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.LifecycleOwner
import com.cameramapp.cameram.camera.model.Camera2Compliance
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
import com.cameramapp.cameram.watermark.LocationInfo
import com.cameramapp.cameram.watermark.LocationProvider
import com.cameramapp.cameram.watermark.WatermarkRenderer
import com.cameramapp.cameram.watermark.WatermarkSettings
import com.cameramapp.cameram.watermark.WatermarkStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

/**
 * Camera engine.
 *
 * Preview, JPEG capture and video run on CameraX; manual controls, face
 * detection and AE/AF locks are applied through the Camera2 interop layer.
 * RAW (DNG) capture needs a real Camera2 session, so the camera is briefly
 * handed over to Camera2 for that shot and then given back to CameraX.
 */
class Camera2Manager(
    private val context: Context,
    private val coroutineScope: kotlinx.coroutines.CoroutineScope
) {
    private val TAG = "Camera2Manager"
    private val mainHandler = Handler(Looper.getMainLooper())

    private var cameraProvider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var preview: Preview? = null
    private var imageCapture: ImageCapture? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var currentRecording: Recording? = null

    private val cameraExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private var currentCameraLens = CameraSelector.LENS_FACING_BACK

    private var backgroundThread: HandlerThread? = null
    private var backgroundHandler: Handler? = null
    private var lifecycleOwner: LifecycleOwner? = null
    private var previewView: PreviewView? = null
    private var stopped = false

    @Volatile
    private var latestResult: TotalCaptureResult? = null
    private var complianceCache: Camera2Compliance? = null

    // Face detection mapping state
    private var sensorOrientation = 90
    private var activeArray = Rect(0, 0, 4000, 3000)
    private var lastFaces: List<DetectedFace> = emptyList()
    private var lastFaceDispatch = 0L

    // Current settings snapshot
    private var settings = ManualSettings()
    private var flashMode = FlashMode.OFF
    private var videoResolution = VideoResolution.HD_1080P
    private var videoFrameRate = FrameRate.FPS_30
    private var faceDetectionEnabled = false

    private val isCapturing = AtomicBoolean(false)

    // Watermark dependencies (injected by the ViewModel)
    var watermarkSettings: WatermarkSettings = WatermarkSettings()
    var watermarkStore: WatermarkStore? = null
    var locationProvider: LocationProvider? = null

    // Callbacks
    var onFaceDetected: ((List<DetectedFace>) -> Unit)? = null
    var onHardwareComplianceDetected: ((Camera2Compliance) -> Unit)? = null
    var onMediaSaved: ((Uri, String) -> Unit)? = null
    var onError: ((String) -> Unit)? = null
    var onRecordingStatusChanged: ((Boolean, Long) -> Unit)? = null
    var onCaptureStateChanged: ((Boolean) -> Unit)? = null

    private data class ManualSettings(
        val iso: Int = 0,
        val shutterSpeed: ShutterSpeed = ShutterSpeed.AUTO,
        val focusMode: FocusMode = FocusMode.AUTO,
        val manualFocusDistance: Float = 0f,
        val whiteBalanceMode: WhiteBalanceMode = WhiteBalanceMode.AUTO,
        val exposureCompensation: Int = 0,
        val scenarioMode: ScenarioMode = ScenarioMode.AUTO,
        val colorEffect: ColorEffect = ColorEffect.NONE,
        val zoomRatio: Float = 1f,
        val videoLockExposure: Boolean = false,
        val videoLockFocus: Boolean = false
    )

    init {
        startBackgroundThread()
    }

    private fun startBackgroundThread() {
        backgroundThread = HandlerThread("Camera2Background").apply {
            start()
            backgroundHandler = Handler(looper)
        }
    }

    fun stopBackgroundThread() {
        if (stopped) return
        stopped = true
        try {
            currentRecording?.stop()
        } catch (e: Exception) {
            Log.w(TAG, "Stop recording on release failed", e)
        }
        currentRecording = null
        try {
            cameraProvider?.unbindAll()
        } catch (e: Exception) {
            Log.w(TAG, "Unbind on release failed", e)
        }
        camera = null
        preview = null
        imageCapture = null
        videoCapture = null
        backgroundThread?.quitSafely()
        try {
            backgroundThread?.join(500)
        } catch (e: InterruptedException) {
            Log.e(TAG, "Error stopping background thread", e)
        }
        backgroundThread = null
        backgroundHandler = null
        lifecycleOwner = null
        previewView = null
        cameraExecutor.shutdown()
    }

    // ---------------------------------------------------------------------
    // Hardware inspection
    // ---------------------------------------------------------------------

    private fun fallbackCompliance() = Camera2Compliance(
        hardwareLevelName = "UNKNOWN",
        isFullOrBetter = false,
        supportsRaw = false,
        supportsManualSensor = false,
        supportsManualPostProcessing = false,
        supportsFaceDetection = false,
        maxIso = 3200,
        minIso = 100,
        minExposureTimeNs = 100_000L,
        maxExposureTimeNs = 1_000_000_000L,
        minFocusDistance = 10f,
        maxDigitalZoom = 1f
    )

    private fun complianceFor(chars: CameraCharacteristics): Camera2Compliance {
        val hardwareLevel = chars.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)
        val levelName = when (hardwareLevel) {
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY -> "LEGACY"
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "LIMITED"
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "FULL"
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "LEVEL_3"
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL -> "EXTERNAL"
            else -> "UNKNOWN"
        }
        val isFullOrBetter = hardwareLevel == CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL ||
                hardwareLevel == CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3

        val capabilities = chars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: intArrayOf()
        val supportsRaw = capabilities.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW)
        val supportsManualSensor = capabilities.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR)
        val supportsManualPostProcessing = capabilities.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_POST_PROCESSING)

        val faceModes = chars.get(CameraCharacteristics.STATISTICS_INFO_AVAILABLE_FACE_DETECT_MODES) ?: intArrayOf()
        val supportsFaceDetection = faceModes.contains(CameraCharacteristics.STATISTICS_FACE_DETECT_MODE_SIMPLE) ||
                faceModes.contains(CameraCharacteristics.STATISTICS_FACE_DETECT_MODE_FULL)

        val isoRange = chars.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
        val exposureRange = chars.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
        val minFocusDistance = chars.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f
        val maxDigitalZoom = chars.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM) ?: 1f

        return Camera2Compliance(
            hardwareLevelName = levelName,
            isFullOrBetter = isFullOrBetter,
            supportsRaw = supportsRaw,
            supportsManualSensor = supportsManualSensor,
            supportsManualPostProcessing = supportsManualPostProcessing,
            supportsFaceDetection = supportsFaceDetection,
            maxIso = isoRange?.upper ?: 3200,
            minIso = isoRange?.lower ?: 100,
            minExposureTimeNs = exposureRange?.lower ?: 100_000L,
            maxExposureTimeNs = exposureRange?.upper ?: 1_000_000_000L,
            minFocusDistance = minFocusDistance,
            maxDigitalZoom = maxDigitalZoom
        )
    }

    fun checkHardwareCompliance(): Camera2Compliance {
        val compliance = try {
            val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val cameraId = getCameraIdForLens(cameraManager, currentCameraLens)
                ?: cameraManager.cameraIdList.firstOrNull() ?: "0"
            complianceFor(cameraManager.getCameraCharacteristics(cameraId))
        } catch (e: Exception) {
            Log.e(TAG, "Failed to inspect hardware compliance", e)
            fallbackCompliance()
        }
        complianceCache = compliance
        onHardwareComplianceDetected?.invoke(compliance)
        return compliance
    }

    private fun getCameraIdForLens(cameraManager: CameraManager, lensFacing: Int): String? {
        val targetFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK) {
            CameraCharacteristics.LENS_FACING_BACK
        } else {
            CameraCharacteristics.LENS_FACING_FRONT
        }
        for (id in cameraManager.cameraIdList) {
            val chars = cameraManager.getCameraCharacteristics(id)
            if (chars.get(CameraCharacteristics.LENS_FACING) == targetFacing) return id
        }
        return null
    }

    // ---------------------------------------------------------------------
    // Binding
    // ---------------------------------------------------------------------

    private val previewCaptureCallback = object : CameraCaptureSession.CaptureCallback() {
        override fun onCaptureCompleted(
            session: CameraCaptureSession,
            request: CaptureRequest,
            result: TotalCaptureResult
        ) {
            latestResult = result
            if (!faceDetectionEnabled) return
            val now = SystemClock.uptimeMillis()
            if (now - lastFaceDispatch < 100L) return
            val mapped = mapFacesToViewport(result.get(CaptureResult.STATISTICS_FACES))
            if (mapped != lastFaces) {
                lastFaces = mapped
                lastFaceDispatch = now
                mainHandler.post { onFaceDetected?.invoke(mapped) }
            }
        }
    }

    fun bindCamera(
        lifecycleOwner: LifecycleOwner,
        previewView: PreviewView,
        onInitialized: () -> Unit = {}
    ) {
        this.lifecycleOwner = lifecycleOwner
        this.previewView = previewView
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        cameraProviderFuture.addListener({
            try {
                cameraProvider = cameraProviderFuture.get()
                bindUseCases()
                onInitialized()
            } catch (e: Exception) {
                Log.e(TAG, "Use case binding failed", e)
                onError?.invoke("相机初始化失败: ${e.localizedMessage}")
            }
        }, ContextCompat.getMainExecutor(context))
    }

    private fun bindUseCases() {
        val provider = cameraProvider ?: return
        val owner = lifecycleOwner ?: return
        val pv = previewView ?: return

        val selector = CameraSelector.Builder()
            .requireLensFacing(currentCameraLens)
            .build()
        if (!provider.hasCamera(selector)) {
            onError?.invoke("当前设备没有可用的摄像头")
            return
        }

        val previewBuilder = Preview.Builder()
        Camera2Interop.Extender(previewBuilder).setSessionCaptureCallback(previewCaptureCallback)
        preview = previewBuilder.build().also {
            it.surfaceProvider = pv.surfaceProvider
        }

        imageCapture = ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
            .setJpegQuality(95)
            .setFlashMode(flashMode.imageCaptureMode)
            .setTargetRotation(Surface.ROTATION_0)
            .build()

        val recorder = buildRecorder()
        val videoBuilder = VideoCapture.Builder(recorder)
        pickFpsRange(videoFrameRate.fps)?.let { range ->
            Camera2Interop.Extender(videoBuilder)
                .setCaptureRequestOption(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, range)
        }
        videoCapture = videoBuilder.build()

        provider.unbindAll()
        camera = provider.bindToLifecycle(owner, selector, preview, imageCapture, videoCapture)

        latestResult = null
        lastFaces = emptyList()
        lastFaceDispatch = 0L
        readCameraGeometry()
        complianceCache = null
        val compliance = checkHardwareCompliance()
        complianceCache = compliance
        applyToCamera()
    }

    private fun readCameraGeometry() {
        val cam = camera ?: return
        try {
            val info = Camera2CameraInfo.from(cam.cameraInfo)
            sensorOrientation = info.getCameraCharacteristic(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
            activeArray = info.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
                ?: Rect(0, 0, 4000, 3000)
        } catch (e: Exception) {
            Log.w(TAG, "Unable to read camera geometry: ${e.message}")
        }
    }

    private fun buildRecorder(): Recorder {
        val qualities = when (videoResolution) {
            VideoResolution.UHD_4K -> listOf(Quality.UHD, Quality.FHD, Quality.HD, Quality.SD)
            VideoResolution.HD_1080P -> listOf(Quality.FHD, Quality.HD, Quality.SD)
        }
        val selector = QualitySelector.fromOrderedList(
            qualities,
            FallbackStrategy.lowerQualityOrHigherThan(Quality.SD)
        )
        return Recorder.Builder()
            .setQualitySelector(selector)
            .setExecutor(cameraExecutor)
            .build()
    }

    private fun pickFpsRange(desiredFps: Int): Range<Int>? {
        return try {
            val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val cameraId = getCameraIdForLens(cameraManager, currentCameraLens) ?: return null
            val chars = cameraManager.getCameraCharacteristics(cameraId)
            val ranges = chars.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
                ?: return null
            ranges.firstOrNull { it.lower == desiredFps && it.upper == desiredFps }
                ?: ranges.filter { it.upper == desiredFps }.minByOrNull { it.upper - it.lower }
                ?: ranges.filter { it.lower <= desiredFps && it.upper >= desiredFps }
                    .minByOrNull { it.upper - it.lower }
                ?: ranges.maxByOrNull { it.upper }
        } catch (e: Exception) {
            null
        }
    }

    fun switchCamera(lifecycleOwner: LifecycleOwner, previewView: PreviewView) {
        if (isCapturing.get()) {
            onError?.invoke("拍摄中，请稍候")
            return
        }
        if (currentRecording != null) {
            stopVideoRecording()
            onError?.invoke("已停止录像")
        }
        currentCameraLens = if (currentCameraLens == CameraSelector.LENS_FACING_BACK) {
            CameraSelector.LENS_FACING_FRONT
        } else {
            CameraSelector.LENS_FACING_BACK
        }
        this.lifecycleOwner = lifecycleOwner
        this.previewView = previewView
        latestResult = null
        lastFaces = emptyList()
        onFaceDetected?.invoke(emptyList())
        if (cameraProvider != null) {
            try {
                bindUseCases()
            } catch (e: Exception) {
                Log.e(TAG, "Camera switch failed", e)
                onError?.invoke("切换摄像头失败: ${e.localizedMessage}")
            }
        } else {
            bindCamera(lifecycleOwner, previewView)
        }
    }

    // ---------------------------------------------------------------------
    // Manual controls
    // ---------------------------------------------------------------------

    fun applyManualSettings(
        iso: Int,
        shutterSpeed: ShutterSpeed,
        focusMode: FocusMode,
        manualFocusDistance: Float,
        whiteBalanceMode: WhiteBalanceMode,
        exposureCompensation: Int,
        scenarioMode: ScenarioMode,
        colorEffect: ColorEffect,
        faceDetectionEnabled: Boolean,
        zoomRatio: Float,
        videoLockExposure: Boolean,
        videoLockFocus: Boolean
    ) {
        settings = ManualSettings(
            iso = iso,
            shutterSpeed = shutterSpeed,
            focusMode = focusMode,
            manualFocusDistance = manualFocusDistance,
            whiteBalanceMode = whiteBalanceMode,
            exposureCompensation = exposureCompensation,
            scenarioMode = scenarioMode,
            colorEffect = colorEffect,
            zoomRatio = zoomRatio,
            videoLockExposure = videoLockExposure,
            videoLockFocus = videoLockFocus
        )
        val wasEnabled = this.faceDetectionEnabled
        this.faceDetectionEnabled = faceDetectionEnabled
        if (!faceDetectionEnabled && (wasEnabled || lastFaces.isNotEmpty())) {
            lastFaces = emptyList()
            onFaceDetected?.invoke(emptyList())
        }
        applyToCamera()
    }

    fun setFlashMode(mode: FlashMode) {
        flashMode = mode
        try {
            imageCapture?.flashMode = mode.imageCaptureMode
        } catch (e: Exception) {
            Log.w(TAG, "Setting flash mode failed: ${e.message}")
        }
    }

    fun setVideoConfig(resolution: VideoResolution, frameRate: FrameRate) {
        if (videoResolution == resolution && videoFrameRate == frameRate) return
        if (currentRecording != null) {
            onError?.invoke("录制中无法切换视频规格")
            return
        }
        videoResolution = resolution
        videoFrameRate = frameRate
        if (cameraProvider != null && lifecycleOwner != null && previewView != null) {
            try {
                bindUseCases()
            } catch (e: Exception) {
                Log.e(TAG, "Video config rebind failed", e)
            }
        }
    }

    private fun applyToCamera() {
        val camera = this.camera ?: return
        val comp = complianceCache ?: checkHardwareCompliance()
        val s = settings
        val latest = latestResult

        try {
            imageCapture?.flashMode = flashMode.imageCaptureMode
        } catch (e: Exception) {
            // camera not bound yet
        }

        val control = Camera2CameraControl.from(camera.cameraControl)
        val options = CaptureRequestOptions.Builder()

        // 1. Zoom
        val maxZoom = (camera.cameraInfo.zoomState.value?.maxZoomRatio ?: comp.maxDigitalZoom)
            .coerceAtLeast(1f)
        try {
            camera.cameraControl.setZoomRatio(s.zoomRatio.coerceIn(1f, maxZoom))
        } catch (e: Exception) {
            Log.w(TAG, "Zoom failed: ${e.message}")
        }

        // 2. Exposure: manual ISO / shutter, video AE lock, or auto + EV
        val manualExposure = s.iso > 0 || s.shutterSpeed != ShutterSpeed.AUTO
        if (manualExposure) {
            options.setCaptureRequestOption(
                CaptureRequest.CONTROL_AE_MODE,
                CameraMetadata.CONTROL_AE_MODE_OFF
            )
            val iso = (if (s.iso > 0) s.iso else comp.minIso.coerceAtLeast(100))
                .coerceIn(comp.minIso, comp.maxIso)
            val exposure = (if (s.shutterSpeed != ShutterSpeed.AUTO) s.shutterSpeed.exposureTimeNs else 16_666_667L)
                .coerceIn(comp.minExposureTimeNs, comp.maxExposureTimeNs)
            options.setCaptureRequestOption(CaptureRequest.SENSOR_SENSITIVITY, iso)
            options.setCaptureRequestOption(CaptureRequest.SENSOR_EXPOSURE_TIME, exposure)
        } else if (s.videoLockExposure && latest != null) {
            options.setCaptureRequestOption(
                CaptureRequest.CONTROL_AE_MODE,
                CameraMetadata.CONTROL_AE_MODE_OFF
            )
            val iso = (latest.get(CaptureResult.SENSOR_SENSITIVITY) ?: comp.minIso.coerceAtLeast(100))
                .coerceIn(comp.minIso, comp.maxIso)
            val exposure = (latest.get(CaptureResult.SENSOR_EXPOSURE_TIME) ?: 16_666_667L)
                .coerceIn(comp.minExposureTimeNs, comp.maxExposureTimeNs)
            options.setCaptureRequestOption(CaptureRequest.SENSOR_SENSITIVITY, iso)
            options.setCaptureRequestOption(CaptureRequest.SENSOR_EXPOSURE_TIME, exposure)
        } else {
            options.setCaptureRequestOption(
                CaptureRequest.CONTROL_AE_MODE,
                CameraMetadata.CONTROL_AE_MODE_ON
            )
            try {
                camera.cameraControl.setExposureCompensationIndex(s.exposureCompensation)
            } catch (e: Exception) {
                Log.w(TAG, "EV shift failed: ${e.message}")
            }
        }

        // 3. Focus: manual distance, video AF lock, macro, or continuous AF
        when {
            s.focusMode == FocusMode.MANUAL -> {
                options.setCaptureRequestOption(
                    CaptureRequest.CONTROL_AF_MODE,
                    CameraMetadata.CONTROL_AF_MODE_OFF
                )
                val maxDiopters = if (comp.minFocusDistance > 0f) comp.minFocusDistance else 10f
                options.setCaptureRequestOption(
                    CaptureRequest.LENS_FOCUS_DISTANCE,
                    s.manualFocusDistance.coerceIn(0f, 1f) * maxDiopters
                )
            }
            s.videoLockFocus && latest != null -> {
                options.setCaptureRequestOption(
                    CaptureRequest.CONTROL_AF_MODE,
                    CameraMetadata.CONTROL_AF_MODE_OFF
                )
                options.setCaptureRequestOption(
                    CaptureRequest.LENS_FOCUS_DISTANCE,
                    latest.get(CaptureResult.LENS_FOCUS_DISTANCE) ?: 0f
                )
            }
            s.scenarioMode == ScenarioMode.MACRO -> {
                options.setCaptureRequestOption(
                    CaptureRequest.CONTROL_AF_MODE,
                    CameraMetadata.CONTROL_AF_MODE_MACRO
                )
            }
            else -> {
                options.setCaptureRequestOption(
                    CaptureRequest.CONTROL_AF_MODE,
                    CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE
                )
            }
        }

        // 4. White balance
        options.setCaptureRequestOption(CaptureRequest.CONTROL_AWB_MODE, s.whiteBalanceMode.awbMode)

        // 5. Scene mode (not valid together with manual exposure or macro AF)
        if (s.scenarioMode != ScenarioMode.AUTO && s.scenarioMode != ScenarioMode.MACRO && !manualExposure) {
            options.setCaptureRequestOption(
                CaptureRequest.CONTROL_MODE,
                CameraMetadata.CONTROL_MODE_USE_SCENE_MODE
            )
            options.setCaptureRequestOption(
                CaptureRequest.CONTROL_SCENE_MODE,
                s.scenarioMode.sceneMode
            )
        } else {
            options.setCaptureRequestOption(
                CaptureRequest.CONTROL_MODE,
                CameraMetadata.CONTROL_MODE_AUTO
            )
        }

        // 6. Color effect
        options.setCaptureRequestOption(CaptureRequest.CONTROL_EFFECT_MODE, s.colorEffect.effectMode)

        // 7. Face detection
        val faceMode = if (faceDetectionEnabled && comp.supportsFaceDetection) {
            CameraMetadata.STATISTICS_FACE_DETECT_MODE_SIMPLE
        } else {
            CameraMetadata.STATISTICS_FACE_DETECT_MODE_OFF
        }
        options.setCaptureRequestOption(CaptureRequest.STATISTICS_FACE_DETECT_MODE, faceMode)

        try {
            control.setCaptureRequestOptions(options.build())
        } catch (e: Exception) {
            Log.e(TAG, "Failed applying manual settings", e)
        }
    }

    // ---------------------------------------------------------------------
    // Photo capture
    // ---------------------------------------------------------------------

    private fun beginCapture(): Boolean {
        if (!isCapturing.compareAndSet(false, true)) {
            onError?.invoke("正在拍摄，请稍候")
            return false
        }
        onCaptureStateChanged?.invoke(true)
        return true
    }

    private fun finishCapture() {
        isCapturing.set(false)
        onCaptureStateChanged?.invoke(false)
    }

    fun capturePhoto(format: OutputFormat, onSuccess: (Uri) -> Unit) {
        if (!beginCapture()) return
        val captureTimeMs = System.currentTimeMillis()
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(captureTimeMs))
        val fileName = "IMG_CameraM_$stamp"
        when (format) {
            OutputFormat.JPEG -> captureJpegWithWatermark(fileName, captureTimeMs, onSuccess)
            OutputFormat.RAW_DNG -> captureRawDngCamera2(fileName, false, captureTimeMs, onSuccess)
            OutputFormat.RAW_PLUS_JPEG -> captureRawDngCamera2(fileName, true, captureTimeMs, onSuccess)
        }
    }

    private fun captureJpegWithWatermark(
        fileName: String,
        captureTimeMs: Long,
        onSuccess: (Uri) -> Unit
    ) {
        val imageCapture = this.imageCapture
        if (imageCapture == null) {
            finishCapture()
            onError?.invoke("相机尚未就绪")
            return
        }
        val tempFile = File(context.cacheDir, "capture_${captureTimeMs}.jpg")
        val outputOptions = ImageCapture.OutputFileOptions.Builder(tempFile).build()

        try {
            imageCapture.takePicture(
                outputOptions,
                cameraExecutor,
                object : ImageCapture.OnImageSavedCallback {
                    override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                        coroutineScope.launch {
                            try {
                                val uri = processAndSaveJpeg(tempFile, fileName, captureTimeMs, null)
                                finishCapture()
                                onMediaSaved?.invoke(uri, "已保存 $fileName.jpg")
                                onSuccess(uri)
                            } catch (e: Exception) {
                                Log.e(TAG, "Saving photo failed", e)
                                tempFile.delete()
                                finishCapture()
                                onError?.invoke("保存失败: ${e.message}")
                            }
                        }
                    }

                    override fun onError(exception: ImageCaptureException) {
                        Log.e(TAG, "Capture error: ${exception.message}", exception)
                        tempFile.delete()
                        coroutineScope.launch {
                            finishCapture()
                            onError?.invoke("拍摄失败: ${exception.message}")
                        }
                    }
                }
            )
        } catch (e: Exception) {
            tempFile.delete()
            finishCapture()
            onError?.invoke("拍摄失败: ${e.message}")
        }
    }

    private suspend fun captureToFile(tempFile: File): Boolean = suspendCancellableCoroutine { cont ->
        val imageCapture = this.imageCapture
        if (imageCapture == null) {
            cont.resume(false)
            return@suspendCancellableCoroutine
        }
        val options = ImageCapture.OutputFileOptions.Builder(tempFile).build()
        try {
            imageCapture.takePicture(options, cameraExecutor, object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    if (cont.isActive) cont.resume(true)
                }

                override fun onError(exception: ImageCaptureException) {
                    Log.e(TAG, "Frame capture error: ${exception.message}", exception)
                    if (cont.isActive) cont.resume(false)
                }
            })
        } catch (e: Exception) {
            if (cont.isActive) cont.resume(false)
        }
    }

    fun startBurstCapture(
        burstCount: Int = 5,
        intervalMs: Long = 180L,
        onProgress: (Int, Int) -> Unit,
        onComplete: (List<Uri>) -> Unit
    ) {
        if (currentRecording != null) {
            onError?.invoke("录像时无法连拍")
            return
        }
        if (!beginCapture()) return

        coroutineScope.launch {
            val uris = ArrayList<Uri>(burstCount)
            val baseTime = System.currentTimeMillis()
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(baseTime))
            val wm = watermarkSettings
            val preLocation = if (wm.enabled && wm.hasContent && wm.showLocation) {
                withContext(Dispatchers.IO) { locationProvider?.resolveLocation() }
            } else {
                null
            }
            try {
                for (i in 1..burstCount) {
                    val temp = File(context.cacheDir, "burst_${baseTime}_$i.jpg")
                    val saved = captureToFile(temp)
                    if (saved) {
                        try {
                            val uri = processAndSaveJpeg(temp, "IMG_CameraM_${stamp}_$i", baseTime + i, preLocation)
                            uris.add(uri)
                        } catch (e: Exception) {
                            Log.e(TAG, "Burst frame save failed", e)
                            temp.delete()
                        }
                    } else {
                        temp.delete()
                    }
                    onProgress(i, burstCount)
                    if (i < burstCount) delay(intervalMs)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Burst failed", e)
                onError?.invoke("连拍中断: ${e.message}")
            }
            finishCapture()
            if (uris.isNotEmpty()) {
                onMediaSaved?.invoke(uris.last(), "连拍完成，共 ${uris.size} 张")
            } else {
                onError?.invoke("连拍失败")
            }
            onComplete(uris)
        }
    }

    // ---------------------------------------------------------------------
    // RAW (DNG) capture through a dedicated Camera2 session
    // ---------------------------------------------------------------------

    @SuppressLint("MissingPermission")
    private fun captureRawDngCamera2(
        fileName: String,
        alsoSaveJpeg: Boolean,
        captureTimeMs: Long,
        onSuccess: (Uri) -> Unit
    ) {
        if (currentRecording != null) {
            finishCapture()
            onError?.invoke("录像时无法拍摄 RAW")
            return
        }
        val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val cameraId = getCameraIdForLens(cameraManager, currentCameraLens)
        if (cameraId == null) {
            finishCapture()
            onError?.invoke("未找到可用的摄像头")
            return
        }
        val chars: CameraCharacteristics
        val compliance: Camera2Compliance
        val rawSizes: Array<Size>?
        try {
            chars = cameraManager.getCameraCharacteristics(cameraId)
            compliance = complianceFor(chars)
            rawSizes = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                ?.getOutputSizes(ImageFormat.RAW_SENSOR)
        } catch (e: Exception) {
            finishCapture()
            onError?.invoke("无法读取相机 RAW 能力: ${e.message}")
            return
        }

        if (!compliance.supportsRaw || rawSizes.isNullOrEmpty()) {
            // Never write an empty .dng: fall back to a normal JPEG shot.
            onError?.invoke("当前设备不支持 RAW，已改拍 JPEG")
            captureJpegWithWatermark(fileName, captureTimeMs, onSuccess)
            return
        }

        val rawSize = rawSizes.maxByOrNull { it.width.toLong() * it.height }!!
        val jpegSizes = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            ?.getOutputSizes(ImageFormat.JPEG)
        val sortedJpeg = jpegSizes?.sortedByDescending { it.width.toLong() * it.height }
        val jpegSize = sortedJpeg?.firstOrNull { it.width.toLong() * it.height <= 16_000_000L }
            ?: sortedJpeg?.lastOrNull()

        // Hand the camera over from CameraX to Camera2 for this capture.
        cameraProvider?.unbindAll()
        camera = null
        preview = null
        imageCapture = null
        videoCapture = null
        latestResult = null

        RawCapture(
            fileName = fileName,
            alsoSaveJpeg = alsoSaveJpeg,
            captureTimeMs = captureTimeMs,
            cameraId = cameraId,
            chars = chars,
            rawSize = rawSize,
            jpegSize = jpegSize,
            compliance = compliance,
            onSuccess = onSuccess
        ).start()
    }

    private inner class RawCapture(
        private val fileName: String,
        private val alsoSaveJpeg: Boolean,
        private val captureTimeMs: Long,
        private val cameraId: String,
        private val chars: CameraCharacteristics,
        rawSize: Size,
        jpegSize: Size?,
        private val compliance: Camera2Compliance,
        private val onSuccess: (Uri) -> Unit
    ) {
        private val rawReader = ImageReader.newInstance(rawSize.width, rawSize.height, ImageFormat.RAW_SENSOR, 2)
        private val jpegReader: ImageReader? =
            if (alsoSaveJpeg && jpegSize != null) {
                ImageReader.newInstance(jpegSize.width, jpegSize.height, ImageFormat.JPEG, 2)
            } else {
                null
            }
        private val rawTemp = File(context.cacheDir, "raw_${captureTimeMs}.dng")
        private val jpegTemp = File(context.cacheDir, "raw_${captureTimeMs}.jpg")
        private var device: CameraDevice? = null
        private var session: CameraCaptureSession? = null
        private var totalResult: TotalCaptureResult? = null
        private var pendingRaw: Image? = null
        private var rawReady = false
        private var jpegReady = jpegReader == null
        private var finished = false
        private var errorMessage: String? = null
        private val timeoutRunnable = Runnable { finish(false, "RAW 拍摄超时") }

        fun start() {
            rawReader.setOnImageAvailableListener({ reader ->
                val image = try {
                    reader.acquireNextImage()
                } catch (e: Exception) {
                    null
                } ?: return@setOnImageAvailableListener
                pendingRaw = image
                writeRawIfPossible()
            }, backgroundHandler)

            jpegReader?.setOnImageAvailableListener({ reader ->
                val image = try {
                    reader.acquireNextImage()
                } catch (e: Exception) {
                    null
                } ?: return@setOnImageAvailableListener
                try {
                    val buffer = image.planes[0].buffer
                    val bytes = ByteArray(buffer.remaining())
                    buffer.get(bytes)
                    jpegTemp.writeBytes(bytes)
                } catch (e: Exception) {
                    errorMessage = "JPEG 数据读取失败: ${e.message}"
                } finally {
                    image.close()
                }
                jpegReady = true
                checkDone()
            }, backgroundHandler)

            backgroundHandler?.postDelayed(timeoutRunnable, RAW_TIMEOUT_MS)
            openDevice(0)
        }

        private fun openDevice(attempt: Int) {
            if (finished) return
            val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            try {
                cameraManager.openCamera(cameraId, object : CameraDevice.StateCallback() {
                    override fun onOpened(camera: CameraDevice) {
                        if (finished) {
                            camera.close()
                            return
                        }
                        device = camera
                        createSession()
                    }

                    override fun onDisconnected(camera: CameraDevice) {
                        camera.close()
                        finish(false, "相机连接中断")
                    }

                    override fun onError(camera: CameraDevice, error: Int) {
                        camera.close()
                        if (error == CameraDevice.StateCallback.ERROR_CAMERA_IN_USE && attempt < 20) {
                            backgroundHandler?.postDelayed({ openDevice(attempt + 1) }, 100)
                        } else {
                            finish(false, "无法打开相机 (code=$error)")
                        }
                    }
                }, backgroundHandler)
            } catch (e: SecurityException) {
                finish(false, "缺少相机权限")
            } catch (e: CameraAccessException) {
                if (attempt < 20) {
                    backgroundHandler?.postDelayed({ openDevice(attempt + 1) }, 100)
                } else {
                    finish(false, "无法打开相机: ${e.message}")
                }
            } catch (e: Exception) {
                finish(false, "无法打开相机: ${e.message}")
            }
        }

        @Suppress("DEPRECATION")
        private fun createSession() {
            val dev = device ?: return
            val surfaces = ArrayList<Surface>(2)
            surfaces.add(rawReader.surface)
            jpegReader?.let { surfaces.add(it.surface) }
            try {
                dev.createCaptureSession(surfaces, object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(session: CameraCaptureSession) {
                        this@RawCapture.session = session
                        if (finished) return
                        issueCapture()
                    }

                    override fun onConfigureFailed(session: CameraCaptureSession) {
                        finish(false, "无法创建 RAW 拍摄会话")
                    }
                }, backgroundHandler)
            } catch (e: Exception) {
                finish(false, "无法创建 RAW 拍摄会话: ${e.message}")
            }
        }

        private fun issueCapture() {
            val dev = device ?: return
            val s = session ?: return
            try {
                val builder = dev.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE)
                builder.addTarget(rawReader.surface)
                jpegReader?.let { builder.addTarget(it.surface) }
                applyRawRequestSettings(builder, chars, compliance)
                s.capture(builder.build(), object : CameraCaptureSession.CaptureCallback() {
                    override fun onCaptureCompleted(
                        session: CameraCaptureSession,
                        request: CaptureRequest,
                        result: TotalCaptureResult
                    ) {
                        totalResult = result
                        writeRawIfPossible()
                    }

                    override fun onCaptureFailed(
                        session: CameraCaptureSession,
                        request: CaptureRequest,
                        failure: CaptureFailure
                    ) {
                        finish(false, "拍摄失败 (reason=${failure.reason})")
                    }
                }, backgroundHandler)
            } catch (e: Exception) {
                finish(false, "拍摄请求失败: ${e.message}")
            }
        }

        private fun writeRawIfPossible() {
            val image = pendingRaw ?: return
            val result = totalResult ?: return
            pendingRaw = null
            try {
                val dng = DngCreator(chars, result)
                try {
                    dng.setOrientation(dngOrientation(chars))
                    dng.setDescription("CameraM RAW")
                    locationProvider?.lastKnownLocation()?.let { loc ->
                        dng.setLocation(Location(loc))
                    }
                    FileOutputStream(rawTemp).use { out -> dng.writeImage(out, image) }
                } finally {
                    dng.close()
                }
            } catch (e: Exception) {
                Log.e(TAG, "DNG write failed", e)
                errorMessage = "DNG 写入失败: ${e.message}"
                rawTemp.delete()
            } finally {
                image.close()
            }
            rawReady = true
            checkDone()
        }

        private fun checkDone() {
            if (finished) return
            if (rawReady && jpegReady) {
                if (rawTemp.exists() && rawTemp.length() > 0) {
                    finish(true, null)
                } else {
                    finish(false, errorMessage ?: "RAW 拍摄失败")
                }
            }
        }

        private fun finish(success: Boolean, message: String?) {
            if (finished) return
            finished = true
            backgroundHandler?.removeCallbacks(timeoutRunnable)
            pendingRaw?.let { runCatching { it.close() } }
            pendingRaw = null

            val hasRaw = success && rawTemp.exists() && rawTemp.length() > 0
            val hasJpeg = success && jpegTemp.exists() && jpegTemp.length() > 0
            val failureMessage = if (success) null else (message ?: errorMessage ?: "RAW 拍摄失败")
            closeQuietly()
            if (!hasRaw && !hasJpeg) {
                rawTemp.delete()
                jpegTemp.delete()
            }

            mainHandler.post {
                rebindCameraX()
                if (!hasRaw && !hasJpeg) {
                    finishCapture()
                    onError?.invoke(failureMessage ?: "拍摄失败")
                    return@post
                }
                coroutineScope.launch {
                    val result = withContext(Dispatchers.IO) {
                        val saved = ArrayList<Pair<Uri, String>>(2)
                        var saveError: String? = null
                        if (hasRaw) {
                            try {
                                val uri = saveFileToGallery(rawTemp, "$fileName.dng", "image/x-adobe-dng", "CameraM")
                                saved.add(uri to "RAW 已保存 $fileName.dng")
                            } catch (e: Exception) {
                                Log.e(TAG, "Saving DNG failed", e)
                                saveError = "DNG 保存失败: ${e.message}"
                            }
                            rawTemp.delete()
                        }
                        if (hasJpeg) {
                            try {
                                val uri = processAndSaveJpeg(jpegTemp, fileName, captureTimeMs, null)
                                saved.add(uri to "JPEG 已保存 $fileName.jpg")
                            } catch (e: Exception) {
                                Log.e(TAG, "Saving RAW JPEG failed", e)
                                saveError = "JPEG 保存失败: ${e.message}"
                            }
                            jpegTemp.delete()
                        }
                        saved to saveError
                    }
                    finishCapture()
                    val saved = result.first
                    saved.forEach { (uri, msg) -> onMediaSaved?.invoke(uri, msg) }
                    val firstUri = saved.firstOrNull()?.first
                    if (firstUri != null) {
                        onSuccess(firstUri)
                    } else {
                        onError?.invoke(result.second ?: failureMessage ?: "保存失败")
                    }
                }
            }
        }

        private fun closeQuietly() {
            try {
                session?.close()
            } catch (e: Exception) {
                // ignore
            }
            session = null
            try {
                device?.close()
            } catch (e: Exception) {
                // ignore
            }
            device = null
            try {
                rawReader.close()
            } catch (e: Exception) {
                // ignore
            }
            try {
                jpegReader?.close()
            } catch (e: Exception) {
                // ignore
            }
        }
    }

    private fun rebindCameraX() {
        if (lifecycleOwner == null || previewView == null || cameraProvider == null) return
        try {
            bindUseCases()
        } catch (e: Exception) {
            Log.e(TAG, "Rebind after RAW capture failed", e)
            onError?.invoke("相机恢复失败: ${e.message}")
        }
    }

    private fun applyRawRequestSettings(
        builder: CaptureRequest.Builder,
        chars: CameraCharacteristics,
        compliance: Camera2Compliance
    ) {
        val s = settings
        builder.set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO)

        // Zoom: crop the active array exactly like the preview does
        val active = chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
        if (active != null) {
            val maxZoom = (chars.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM) ?: 1f)
                .coerceAtLeast(1f)
            val zoom = s.zoomRatio.coerceIn(1f, maxZoom)
            if (zoom > 1.001f) {
                val cropW = (active.width() / zoom).toInt().coerceAtLeast(1)
                val cropH = (active.height() / zoom).toInt().coerceAtLeast(1)
                val left = active.centerX() - cropW / 2
                val top = active.centerY() - cropH / 2
                builder.set(
                    CaptureRequest.SCALER_CROP_REGION,
                    Rect(left, top, left + cropW, top + cropH)
                )
            }
        }

        // Exposure
        val manualExposure = s.iso > 0 || s.shutterSpeed != ShutterSpeed.AUTO
        if (manualExposure) {
            builder.set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF)
            val iso = (if (s.iso > 0) s.iso else compliance.minIso.coerceAtLeast(100))
                .coerceIn(compliance.minIso, compliance.maxIso)
            val exposure = (if (s.shutterSpeed != ShutterSpeed.AUTO) s.shutterSpeed.exposureTimeNs else 16_666_667L)
                .coerceIn(compliance.minExposureTimeNs, compliance.maxExposureTimeNs)
            builder.set(CaptureRequest.SENSOR_SENSITIVITY, iso)
            builder.set(CaptureRequest.SENSOR_EXPOSURE_TIME, exposure)
        } else {
            builder.set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_ON)
            chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)?.let { range ->
                builder.set(
                    CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION,
                    s.exposureCompensation.coerceIn(range.lower, range.upper)
                )
            }
        }

        // Focus
        when {
            s.focusMode == FocusMode.MANUAL -> {
                builder.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_OFF)
                val maxDiopters = if (compliance.minFocusDistance > 0f) compliance.minFocusDistance else 10f
                builder.set(
                    CaptureRequest.LENS_FOCUS_DISTANCE,
                    s.manualFocusDistance.coerceIn(0f, 1f) * maxDiopters
                )
            }
            s.scenarioMode == ScenarioMode.MACRO -> {
                builder.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_MACRO)
            }
            else -> {
                builder.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
            }
        }

        // White balance / scene / effect
        builder.set(CaptureRequest.CONTROL_AWB_MODE, s.whiteBalanceMode.awbMode)
        if (s.scenarioMode != ScenarioMode.AUTO && s.scenarioMode != ScenarioMode.MACRO && !manualExposure) {
            builder.set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_USE_SCENE_MODE)
            builder.set(CaptureRequest.CONTROL_SCENE_MODE, s.scenarioMode.sceneMode)
        }
        builder.set(CaptureRequest.CONTROL_EFFECT_MODE, s.colorEffect.effectMode)

        // JPEG output (only used when a JPEG surface is attached)
        builder.set(CaptureRequest.JPEG_QUALITY, 95.toByte())
        builder.set(
            CaptureRequest.JPEG_ORIENTATION,
            chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0
        )
    }

    private fun dngOrientation(chars: CameraCharacteristics): Int {
        return when (chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0) {
            90 -> ExifInterface.ORIENTATION_ROTATE_90
            180 -> ExifInterface.ORIENTATION_ROTATE_180
            270 -> ExifInterface.ORIENTATION_ROTATE_270
            else -> ExifInterface.ORIENTATION_NORMAL
        }
    }

    // ---------------------------------------------------------------------
    // Video
    // ---------------------------------------------------------------------

    private fun hasAudioPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    fun startVideoRecording(
        resolution: VideoResolution,
        frameRate: FrameRate,
        lockExposure: Boolean,
        lockFocus: Boolean,
        onStarted: () -> Unit
    ) {
        val videoCapture = this.videoCapture
        if (videoCapture == null) {
            onError?.invoke("录像不可用")
            return
        }
        if (currentRecording != null) {
            stopVideoRecording()
            return
        }
        if (isCapturing.get()) {
            onError?.invoke("正在拍摄照片，请稍候")
            return
        }

        val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val fileName = "VID_CameraM_${resolution.displayName}_$timeStamp.mp4"
        val contentValues = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.RELATIVE_PATH, "DCIM/CameraM")
            }
        }
        val outputOptions = MediaStoreOutputOptions.Builder(
            context.contentResolver,
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        ).setContentValues(contentValues).build()

        try {
            var pending = videoCapture.output.prepareRecording(context, outputOptions)
            if (hasAudioPermission()) pending = pending.withAudioEnabled()
            currentRecording = pending.start(ContextCompat.getMainExecutor(context)) { event ->
                when (event) {
                    is VideoRecordEvent.Start -> {
                        onStarted()
                        onRecordingStatusChanged?.invoke(true, 0L)
                    }
                    is VideoRecordEvent.Status -> {
                        val durationMs = event.recordingStats.recordedDurationNanos / 1_000_000
                        onRecordingStatusChanged?.invoke(true, durationMs)
                    }
                    is VideoRecordEvent.Finalize -> {
                        currentRecording = null
                        onRecordingStatusChanged?.invoke(false, 0L)
                        if (event.hasError()) {
                            onError?.invoke("录像失败 (code=${event.error})")
                        } else {
                            onMediaSaved?.invoke(event.outputResults.outputUri, "已保存 $fileName")
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Video start failed", e)
            currentRecording = null
            onRecordingStatusChanged?.invoke(false, 0L)
            onError?.invoke("无法开始录像: ${e.message}")
        }
    }

    fun stopVideoRecording() {
        val recording = currentRecording ?: return
        currentRecording = null
        try {
            recording.stop()
        } catch (e: Exception) {
            Log.w(TAG, "Stop recording failed: ${e.message}")
        }
        onRecordingStatusChanged?.invoke(false, 0L)
    }

    // ---------------------------------------------------------------------
    // JPEG post-processing (watermark + EXIF) and gallery storage
    // ---------------------------------------------------------------------

    private suspend fun processAndSaveJpeg(
        tempFile: File,
        fileName: String,
        captureTimeMs: Long,
        preResolvedLocation: LocationInfo?
    ): Uri = withContext(Dispatchers.IO) {
        var finalFile = tempFile
        var reencoded = false
        var locationInfo: LocationInfo? = null
        val wm = watermarkSettings
        val shouldStamp = wm.enabled && wm.hasContent

        if (shouldStamp) {
            if (wm.showLocation) {
                locationInfo = preResolvedLocation ?: locationProvider?.resolveLocation()
            }
            val logo = if (wm.logoPath != null) watermarkStore?.loadLogo(wm.logoPath) else null
            try {
                val source = decodeUprightBitmap(tempFile)
                val stamped = WatermarkRenderer.applyToBitmap(
                    bitmap = source,
                    settings = wm,
                    timeText = WatermarkRenderer.formatTime(captureTimeMs),
                    locationText = locationInfo?.label,
                    logo = logo
                )
                logo?.recycle()
                val out = File(tempFile.parentFile, tempFile.nameWithoutExtension + "_wm.jpg")
                val ok = FileOutputStream(out).use { stream ->
                    stamped.compress(Bitmap.CompressFormat.JPEG, 92, stream)
                }
                stamped.recycle()
                if (ok && out.exists() && out.length() > 0) {
                    finalFile = out
                    reencoded = true
                } else {
                    out.delete()
                }
            } catch (e: Throwable) {
                // OutOfMemoryError included: never lose the photo because stamping failed.
                Log.e(TAG, "Watermark rendering failed, saving original", e)
            }
        }

        writeExif(finalFile, captureTimeMs, locationInfo, reencoded)
        val uri = saveFileToGallery(finalFile, "$fileName.jpg", "image/jpeg", "CameraM")
        if (finalFile !== tempFile) finalFile.delete()
        tempFile.delete()
        uri
    }

    private fun decodeUprightBitmap(file: File): Bitmap {
        val orientation = try {
            ExifInterface(file.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        } catch (e: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }
        val options = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inMutable = true
        }
        val decoded = BitmapFactory.decodeFile(file.absolutePath, options)
            ?: throw IOException("无法解码照片")
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
        }
        if (matrix.isIdentity) return decoded
        val rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        if (rotated !== decoded) decoded.recycle()
        return rotated
    }

    private fun writeExif(
        file: File,
        captureTimeMs: Long,
        locationInfo: LocationInfo?,
        orientationNormal: Boolean
    ) {
        try {
            val exif = ExifInterface(file.absolutePath)
            val stamp = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).format(Date(captureTimeMs))
            exif.setAttribute(ExifInterface.TAG_DATETIME, stamp)
            exif.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, stamp)
            exif.setAttribute(ExifInterface.TAG_MAKE, "CameraM")
            exif.setAttribute(
                ExifInterface.TAG_MODEL,
                "${Build.MANUFACTURER} ${Build.MODEL}".trim()
            )
            exif.setAttribute(ExifInterface.TAG_SOFTWARE, "CameraM 1.1")
            if (orientationNormal) {
                exif.setAttribute(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL.toString()
                )
            }
            if (locationInfo != null) {
                exif.setLatLong(locationInfo.latitude, locationInfo.longitude)
            }
            exif.saveAttributes()
        } catch (e: Exception) {
            Log.w(TAG, "EXIF update failed: ${e.message}")
        }
    }

    private fun saveFileToGallery(
        source: File,
        displayName: String,
        mimeType: String,
        subDir: String
    ): Uri {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.Images.Media.RELATIVE_PATH, "DCIM/$subDir")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            val uri = context.contentResolver.insert(collection, values)
                ?: throw IOException("无法创建媒体库条目")
            try {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    source.inputStream().use { input -> input.copyTo(out) }
                } ?: throw IOException("无法写入媒体库")
                val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
                context.contentResolver.update(uri, done, null, null)
            } catch (e: Exception) {
                runCatching { context.contentResolver.delete(uri, null, null) }
                throw e
            }
            return uri
        } else {
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM),
                subDir
            ).apply { mkdirs() }
            val dest = File(dir, displayName)
            source.inputStream().use { input ->
                dest.outputStream().use { output -> input.copyTo(output) }
            }
            android.media.MediaScannerConnection.scanFile(
                context, arrayOf(dest.absolutePath), arrayOf(mimeType), null
            )
            return Uri.fromFile(dest)
        }
    }

    // ---------------------------------------------------------------------
    // Face mapping
    // ---------------------------------------------------------------------

    private fun mapFacesToViewport(faces: Array<Face>?): List<DetectedFace> {
        if (faces == null || faces.isEmpty()) return emptyList()
        val view = previewView ?: return emptyList()
        val viewW = view.width.toFloat()
        val viewH = view.height.toFloat()
        if (viewW <= 0f || viewH <= 0f) return emptyList()

        val res = try {
            preview?.resolutionInfo?.resolution
        } catch (e: Exception) {
            null
        }
        val imgW: Float
        val imgH: Float
        if (res != null) {
            imgW = minOf(res.width, res.height).toFloat()
            imgH = maxOf(res.width, res.height).toFloat()
        } else {
            imgW = 3f
            imgH = 4f
        }
        val imgAspect = imgW / imgH
        val viewAspect = viewW / viewH
        val dispW: Float
        val dispH: Float
        val offX: Float
        val offY: Float
        if (viewAspect > imgAspect) {
            dispW = viewW
            dispH = viewW / imgAspect
            offX = 0f
            offY = (viewH - dispH) / 2f
        } else {
            dispH = viewH
            dispW = viewH * imgAspect
            offX = (viewW - dispW) / 2f
            offY = 0f
        }

        val result = ArrayList<DetectedFace>(faces.size)
        for (face in faces) {
            val r = face.bounds
            val left = (r.left - activeArray.left).toFloat() / activeArray.width()
            val right = (r.right - activeArray.left).toFloat() / activeArray.width()
            val top = (r.top - activeArray.top).toFloat() / activeArray.height()
            val bottom = (r.bottom - activeArray.top).toFloat() / activeArray.height()

            val uL: Float
            val uT: Float
            val uR: Float
            val uB: Float
            when (sensorOrientation) {
                90 -> {
                    uL = 1f - bottom
                    uR = 1f - top
                    uT = left
                    uB = right
                }
                180 -> {
                    uL = 1f - right
                    uR = 1f - left
                    uT = 1f - bottom
                    uB = 1f - top
                }
                270 -> {
                    uL = top
                    uR = bottom
                    uT = 1f - right
                    uB = 1f - left
                }
                else -> {
                    uL = left
                    uR = right
                    uT = top
                    uB = bottom
                }
            }
            var fl = uL
            var fr = uR
            if (currentCameraLens == CameraSelector.LENS_FACING_FRONT) {
                val mirroredLeft = 1f - fr
                fr = 1f - fl
                fl = mirroredLeft
            }
            val normLeft = ((offX + fl * dispW) / viewW).coerceIn(0f, 1f)
            val normRight = ((offX + fr * dispW) / viewW).coerceIn(0f, 1f)
            val normTop = ((offY + uT * dispH) / viewH).coerceIn(0f, 1f)
            val normBottom = ((offY + uB * dispH) / viewH).coerceIn(0f, 1f)
            result.add(
                DetectedFace(
                    bounds = RectF(normLeft, normTop, normRight, normBottom),
                    score = face.score
                )
            )
        }
        return result
    }

    companion object {
        private const val RAW_TIMEOUT_MS = 10_000L
    }
}
