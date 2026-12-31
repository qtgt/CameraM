package com.cameramapp.cameram.camera

import com.cameramapp.cameram.camera.model.CameraMode
import com.cameramapp.cameram.camera.model.CaptureTimer
import com.cameramapp.cameram.camera.model.ColorEffect
import com.cameramapp.cameram.camera.model.FlashMode
import com.cameramapp.cameram.camera.model.FocusMode
import com.cameramapp.cameram.camera.model.FrameRate
import com.cameramapp.cameram.camera.model.OutputFormat
import com.cameramapp.cameram.camera.model.ScenarioMode
import com.cameramapp.cameram.camera.model.ShutterSpeed
import com.cameramapp.cameram.camera.model.VideoResolution
import com.cameramapp.cameram.camera.model.WhiteBalanceMode
import com.cameramapp.cameram.camera.ui.ActiveControlTab
import com.cameramapp.cameram.camera.ui.CameraViewModel
import com.cameramapp.cameram.watermark.WatermarkColor
import com.cameramapp.cameram.watermark.WatermarkPosition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class CameraViewModelTest {

    private lateinit var viewModel: CameraViewModel

    @Before
    fun setup() {
        viewModel = CameraViewModel()
    }

    @Test
    fun testInitialState() {
        val state = viewModel.uiState.value
        assertEquals(CameraMode.PHOTO, state.cameraMode)
        assertEquals(OutputFormat.JPEG, state.outputFormat)
        assertEquals(0, state.iso)
        assertEquals(ShutterSpeed.AUTO, state.shutterSpeed)
        assertEquals(FocusMode.AUTO, state.focusMode)
        assertEquals(WhiteBalanceMode.AUTO, state.whiteBalance)
        assertEquals(0, state.exposureCompensation)
        assertEquals(FlashMode.OFF, state.flashMode)
        assertTrue(state.watermark.enabled)
        assertTrue(state.watermark.showTime)
        assertTrue(state.watermark.showLocation)
    }

    @Test
    fun testManualIsoAndShutterUpdate() {
        viewModel.setIso(800)
        assertEquals(800, viewModel.uiState.value.iso)

        viewModel.setShutterSpeed(ShutterSpeed.S_1_1000)
        assertEquals(ShutterSpeed.S_1_1000, viewModel.uiState.value.shutterSpeed)
    }

    @Test
    fun testManualFocusAndZoom() {
        viewModel.setManualFocusDistance(0.75f)
        assertEquals(FocusMode.MANUAL, viewModel.uiState.value.focusMode)
        assertEquals(0.75f, viewModel.uiState.value.manualFocusDistance, 0.001f)

        viewModel.setZoomRatio(2.0f)
        assertEquals(2.0f, viewModel.uiState.value.zoomRatio, 0.001f)

        viewModel.setZoomRatio(0.1f)
        assertEquals(1.0f, viewModel.uiState.value.zoomRatio, 0.001f)
    }

    @Test
    fun testOutputFormatSwitching() {
        viewModel.setOutputFormat(OutputFormat.RAW_DNG)
        assertEquals(OutputFormat.RAW_DNG, viewModel.uiState.value.outputFormat)

        viewModel.cycleOutputFormat()
        assertEquals(OutputFormat.RAW_PLUS_JPEG, viewModel.uiState.value.outputFormat)

        viewModel.cycleOutputFormat()
        assertEquals(OutputFormat.JPEG, viewModel.uiState.value.outputFormat)
    }

    @Test
    fun testExposureCompensation() {
        viewModel.setExposureCompensation(2) // +1.0 EV
        assertEquals(2, viewModel.uiState.value.exposureCompensation)

        viewModel.setExposureCompensation(-4) // -2.0 EV
        assertEquals(-4, viewModel.uiState.value.exposureCompensation)
    }

    @Test
    fun testScenarioAndColorEffect() {
        viewModel.setScenarioMode(ScenarioMode.NIGHT)
        assertEquals(ScenarioMode.NIGHT, viewModel.uiState.value.scenarioMode)

        viewModel.setColorEffect(ColorEffect.MONO)
        assertEquals(ColorEffect.MONO, viewModel.uiState.value.colorEffect)
    }

    @Test
    fun testFlashCycles() {
        viewModel.cycleFlashMode()
        assertEquals(FlashMode.AUTO, viewModel.uiState.value.flashMode)
        viewModel.cycleFlashMode()
        assertEquals(FlashMode.ON, viewModel.uiState.value.flashMode)
        viewModel.cycleFlashMode()
        assertEquals(FlashMode.OFF, viewModel.uiState.value.flashMode)
    }

    @Test
    fun testVideoSettings() {
        viewModel.setCameraMode(CameraMode.VIDEO)
        assertEquals(CameraMode.VIDEO, viewModel.uiState.value.cameraMode)

        viewModel.setVideoResolution(VideoResolution.UHD_4K)
        assertEquals(VideoResolution.UHD_4K, viewModel.uiState.value.videoResolution)

        viewModel.setVideoFrameRate(FrameRate.FPS_60)
        assertEquals(FrameRate.FPS_60, viewModel.uiState.value.videoFrameRate)

        assertFalse(viewModel.uiState.value.videoLockExposure)
        viewModel.toggleVideoLockExposure()
        assertTrue(viewModel.uiState.value.videoLockExposure)

        assertFalse(viewModel.uiState.value.videoLockFocus)
        viewModel.toggleVideoLockFocus()
        assertTrue(viewModel.uiState.value.videoLockFocus)
    }

    @Test
    fun testFaceDetectionToggle() {
        assertFalse(viewModel.uiState.value.faceDetectionEnabled)
        viewModel.toggleFaceDetection()
        assertTrue(viewModel.uiState.value.faceDetectionEnabled)
    }

    @Test
    fun testWatermarkSettings() {
        viewModel.setWatermarkShowTime(false)
        assertFalse(viewModel.uiState.value.watermark.showTime)

        viewModel.setWatermarkCustomText("深圳 · 周末")
        assertEquals("深圳 · 周末", viewModel.uiState.value.watermark.customText)

        viewModel.setWatermarkPosition(WatermarkPosition.TOP_RIGHT)
        assertEquals(WatermarkPosition.TOP_RIGHT, viewModel.uiState.value.watermark.position)

        viewModel.setWatermarkColor(WatermarkColor.BLACK)
        assertEquals(WatermarkColor.BLACK, viewModel.uiState.value.watermark.color)

        viewModel.toggleWatermark()
        assertFalse(viewModel.uiState.value.watermark.enabled)
        assertTrue(viewModel.uiState.value.watermark.hasContent)
    }

    @Test
    fun testCaptureTimer() {
        viewModel.setCaptureTimer(CaptureTimer.SEC_3)
        assertEquals(CaptureTimer.SEC_3, viewModel.uiState.value.captureTimer)
    }

    @Test
    fun testActiveControlTabToggle() {
        viewModel.setActiveControlTab(ActiveControlTab.ISO)
        assertEquals(ActiveControlTab.ISO, viewModel.uiState.value.activeControlTab)

        viewModel.setActiveControlTab(ActiveControlTab.ISO)
        assertEquals(ActiveControlTab.NONE, viewModel.uiState.value.activeControlTab)
    }
}
