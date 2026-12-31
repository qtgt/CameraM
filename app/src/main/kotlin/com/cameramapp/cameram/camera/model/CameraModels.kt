package com.cameramapp.cameram.camera.model

import android.graphics.RectF
import android.hardware.camera2.CameraMetadata
import androidx.camera.core.ImageCapture

enum class CameraMode(val title: String) {
    PHOTO("拍照"),
    VIDEO("录像"),
    BURST("连拍")
}

enum class OutputFormat(val extension: String, val displayName: String, val shortLabel: String) {
    JPEG("jpg", "JPEG", "JPEG"),
    RAW_DNG("dng", "RAW (DNG)", "RAW"),
    RAW_PLUS_JPEG("dng+jpg", "RAW + JPEG", "RAW+JPG");

    val isRaw: Boolean get() = this != JPEG
}

enum class FlashMode(val displayName: String, val imageCaptureMode: Int) {
    OFF("关闭", ImageCapture.FLASH_MODE_OFF),
    AUTO("自动", ImageCapture.FLASH_MODE_AUTO),
    ON("开启", ImageCapture.FLASH_MODE_ON)
}

enum class FocusMode(val displayName: String) {
    AUTO("自动对焦"),
    MANUAL("手动对焦")
}

enum class WhiteBalanceMode(val displayName: String, val awbMode: Int, val kelvinApprox: Int) {
    AUTO("自动", CameraMetadata.CONTROL_AWB_MODE_AUTO, 5000),
    DAYLIGHT("日光", CameraMetadata.CONTROL_AWB_MODE_DAYLIGHT, 5500),
    CLOUDY("阴天", CameraMetadata.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT, 6500),
    TUNGSTEN("钨丝灯", CameraMetadata.CONTROL_AWB_MODE_INCANDESCENT, 3200),
    FLUORESCENT("荧光灯", CameraMetadata.CONTROL_AWB_MODE_FLUORESCENT, 4000),
    SHADE("阴影", CameraMetadata.CONTROL_AWB_MODE_SHADE, 7500)
}

enum class ScenarioMode(val displayName: String, val sceneMode: Int) {
    AUTO("关闭", CameraMetadata.CONTROL_SCENE_MODE_DISABLED),
    PORTRAIT("人像", CameraMetadata.CONTROL_SCENE_MODE_PORTRAIT),
    LANDSCAPE("风景", CameraMetadata.CONTROL_SCENE_MODE_LANDSCAPE),
    NIGHT("夜景", CameraMetadata.CONTROL_SCENE_MODE_NIGHT),
    SPORTS("运动", CameraMetadata.CONTROL_SCENE_MODE_SPORTS),
    // Camera2 has no MACRO scene mode: macro is an AF mode (CONTROL_AF_MODE_MACRO),
    // handled explicitly in the capture engine.
    MACRO("微距", CameraMetadata.CONTROL_SCENE_MODE_DISABLED),
    SUNSET("日落", CameraMetadata.CONTROL_SCENE_MODE_SUNSET),
    CANDLELIGHT("烛光", CameraMetadata.CONTROL_SCENE_MODE_CANDLELIGHT)
}

enum class ColorEffect(val displayName: String, val effectMode: Int) {
    NONE("关闭", CameraMetadata.CONTROL_EFFECT_MODE_OFF),
    MONO("黑白", CameraMetadata.CONTROL_EFFECT_MODE_MONO),
    SEPIA("复古", CameraMetadata.CONTROL_EFFECT_MODE_SEPIA),
    NEGATIVE("负片", CameraMetadata.CONTROL_EFFECT_MODE_NEGATIVE),
    AQUA("水蓝", CameraMetadata.CONTROL_EFFECT_MODE_AQUA),
    SOLARIZE("曝光", CameraMetadata.CONTROL_EFFECT_MODE_SOLARIZE),
    POSTERIZE("海报", CameraMetadata.CONTROL_EFFECT_MODE_POSTERIZE)
}

enum class CaptureTimer(val seconds: Int, val displayName: String) {
    OFF(0, "关闭"),
    SEC_3(3, "3 秒"),
    SEC_5(5, "5 秒"),
    SEC_10(10, "10 秒")
}

enum class VideoResolution(val displayName: String, val width: Int, val height: Int) {
    HD_1080P("1080P", 1920, 1080),
    UHD_4K("4K", 3840, 2160)
}

enum class FrameRate(val fps: Int, val displayName: String) {
    FPS_24(24, "24 fps"),
    FPS_30(30, "30 fps"),
    FPS_60(60, "60 fps")
}

enum class ShutterSpeed(val exposureTimeNs: Long, val label: String) {
    AUTO(0L, "自动"),
    S_1_8000(125_000L, "1/8000"),
    S_1_4000(250_000L, "1/4000"),
    S_1_2000(500_000L, "1/2000"),
    S_1_1000(1_000_000L, "1/1000"),
    S_1_500(2_000_000L, "1/500"),
    S_1_250(4_000_000L, "1/250"),
    S_1_125(8_000_000L, "1/125"),
    S_1_60(16_666_667L, "1/60"),
    S_1_30(33_333_333L, "1/30"),
    S_1_15(66_666_667L, "1/15"),
    S_1_8(125_000_000L, "1/8"),
    S_1_4(250_000_000L, "1/4"),
    S_1_2(500_000_000L, "1/2"),
    S_1(1_000_000_000L, "1s"),
    S_2(2_000_000_000L, "2s"),
    S_4(4_000_000_000L, "4s"),
    S_8(8_000_000_000L, "8s"),
    S_15(15_000_000_000L, "15s"),
    S_30(30_000_000_000L, "30s")
}

/**
 * A face detected in the viewfinder. [bounds] is normalised (0..1) to the
 * preview viewport, already rotated upright and mirrored for the front camera.
 */
data class DetectedFace(
    val bounds: RectF,
    val score: Int
)

data class Camera2Compliance(
    val hardwareLevelName: String,
    val isFullOrBetter: Boolean,
    val supportsRaw: Boolean,
    val supportsManualSensor: Boolean,
    val supportsManualPostProcessing: Boolean,
    val supportsFaceDetection: Boolean,
    val maxIso: Int,
    val minIso: Int,
    val minExposureTimeNs: Long,
    val maxExposureTimeNs: Long,
    val minFocusDistance: Float,
    val maxDigitalZoom: Float = 1f
)
