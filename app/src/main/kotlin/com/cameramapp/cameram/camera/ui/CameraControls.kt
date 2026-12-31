package com.cameramapp.cameram.camera.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cameramapp.cameram.camera.model.CaptureTimer
import com.cameramapp.cameram.camera.model.ColorEffect
import com.cameramapp.cameram.camera.model.FocusMode
import com.cameramapp.cameram.camera.model.FrameRate
import com.cameramapp.cameram.camera.model.ScenarioMode
import com.cameramapp.cameram.camera.model.ShutterSpeed
import com.cameramapp.cameram.camera.model.VideoResolution
import com.cameramapp.cameram.camera.model.WhiteBalanceMode
import com.cameramapp.cameram.ui.theme.Accent
import com.cameramapp.cameram.ui.theme.Hairline
import com.cameramapp.cameram.ui.theme.Panel
import com.cameramapp.cameram.ui.theme.PanelRaised
import com.cameramapp.cameram.ui.theme.TextPrimary
import com.cameramapp.cameram.ui.theme.TextSecondary
import com.cameramapp.cameram.ui.theme.TextTertiary
import java.util.Locale
import kotlin.math.abs

private data class ControlItem(
    val tab: ActiveControlTab,
    val label: String,
    val value: String,
    val customized: Boolean
)

@Composable
fun OptionPill(
    text: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = if (selected) Color.White else PanelRaised,
        modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { onClick() }
    ) {
        Text(
            text = text,
            color = if (selected) Color.Black else TextPrimary,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
        )
    }
}

@Composable
private fun PanelHeader(title: String, value: String? = null) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = title, color = TextSecondary, fontSize = 12.sp)
        if (value != null) {
            Text(text = value, color = Accent, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun HintText(text: String) {
    Text(
        text = text,
        color = TextTertiary,
        fontSize = 11.sp,
        modifier = Modifier.padding(bottom = 8.dp)
    )
}

@Composable
private fun OptionRow(
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        labels.forEachIndexed { index, label ->
            OptionPill(text = label, selected = index == selectedIndex) { onSelect(index) }
        }
    }
}

// -------------------------------------------------------------------------
// Pro control strip
// -------------------------------------------------------------------------

@Composable
fun ManualControlsRibbon(viewModel: CameraViewModel, uiState: CameraUiState) {
    val evText = if (uiState.exposureCompensation == 0) {
        "0.0"
    } else {
        String.format(Locale.US, "%+.1f", uiState.exposureCompensation * 0.5f)
    }
    val items = listOf(
        ControlItem(ActiveControlTab.ISO, "ISO", if (uiState.iso == 0) "自动" else "${uiState.iso}", uiState.iso != 0),
        ControlItem(ActiveControlTab.SHUTTER, "快门", uiState.shutterSpeed.label, uiState.shutterSpeed != ShutterSpeed.AUTO),
        ControlItem(ActiveControlTab.EXPOSURE_COMPENSATION, "EV", evText, uiState.exposureCompensation != 0),
        ControlItem(ActiveControlTab.WHITE_BALANCE, "白平衡", uiState.whiteBalance.displayName, uiState.whiteBalance != WhiteBalanceMode.AUTO),
        ControlItem(ActiveControlTab.FOCUS, "对焦", if (uiState.focusMode == FocusMode.AUTO) "AF" else "MF", uiState.focusMode == FocusMode.MANUAL),
        ControlItem(ActiveControlTab.SCENARIO, "场景", uiState.scenarioMode.displayName, uiState.scenarioMode != ScenarioMode.AUTO),
        ControlItem(ActiveControlTab.EFFECT, "滤镜", uiState.colorEffect.displayName, uiState.colorEffect != ColorEffect.NONE),
        ControlItem(ActiveControlTab.TIMER, "定时", uiState.captureTimer.displayName, uiState.captureTimer != CaptureTimer.OFF)
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        items.forEach { item ->
            val selected = uiState.activeControlTab == item.tab
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .width(68.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { viewModel.setActiveControlTab(item.tab) }
                    .padding(vertical = 8.dp)
            ) {
                Text(
                    text = item.value,
                    color = if (item.customized) Accent else Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = item.label,
                    color = TextTertiary,
                    fontSize = 10.sp,
                    letterSpacing = 0.5.sp
                )
                Spacer(Modifier.height(5.dp))
                Box(
                    modifier = Modifier
                        .size(width = 14.dp, height = 2.dp)
                        .clip(RoundedCornerShape(1.dp))
                        .background(if (selected) Accent else Color.Transparent)
                )
            }
        }
    }
}

// -------------------------------------------------------------------------
// Expanded control panels
// -------------------------------------------------------------------------

@Composable
fun ActiveControlPanel(viewModel: CameraViewModel, uiState: CameraUiState) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Panel)
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        when (uiState.activeControlTab) {
            ActiveControlTab.ISO -> IsoPanel(viewModel, uiState)
            ActiveControlTab.SHUTTER -> ShutterPanel(viewModel, uiState)
            ActiveControlTab.FOCUS -> FocusPanel(viewModel, uiState)
            ActiveControlTab.WHITE_BALANCE -> WhiteBalancePanel(viewModel, uiState)
            ActiveControlTab.EXPOSURE_COMPENSATION -> EvPanel(viewModel, uiState)
            ActiveControlTab.SCENARIO -> ScenarioPanel(viewModel, uiState)
            ActiveControlTab.EFFECT -> EffectPanel(viewModel, uiState)
            ActiveControlTab.TIMER -> TimerPanel(viewModel, uiState)
            ActiveControlTab.NONE -> Unit
        }
    }
}

@Composable
private fun IsoPanel(viewModel: CameraViewModel, uiState: CameraUiState) {
    val comp = uiState.compliance
    PanelHeader("ISO 感光度", if (uiState.iso == 0) "自动" else "${uiState.iso}")
    if (comp != null && !comp.supportsManualSensor) {
        HintText("当前设备不支持手动曝光，仅可切换自动")
    }
    val values = remember(comp) {
        val list = mutableListOf(0)
        val candidates = listOf(50, 100, 200, 400, 800, 1600, 3200, 6400, 12800)
        candidates.filter { comp == null || (it >= comp.minIso && it <= comp.maxIso) }.forEach { list.add(it) }
        if (comp != null && comp.maxIso > 0 && list.none { it == comp.maxIso }) list.add(comp.maxIso)
        list.distinct().sorted()
    }
    val labels = values.map { if (it == 0) "自动" else "$it" }
    OptionRow(
        labels = labels,
        selectedIndex = values.indexOf(uiState.iso).coerceAtLeast(0),
        onSelect = { viewModel.setIso(values[it]) }
    )
}

@Composable
private fun ShutterPanel(viewModel: CameraViewModel, uiState: CameraUiState) {
    val comp = uiState.compliance
    PanelHeader("快门速度", uiState.shutterSpeed.label)
    if (comp != null && !comp.supportsManualSensor) {
        HintText("当前设备不支持手动曝光，仅可切换自动")
    }
    val speeds = remember(comp) {
        ShutterSpeed.values().filter { speed ->
            speed == ShutterSpeed.AUTO || comp == null ||
                    (speed.exposureTimeNs in comp.minExposureTimeNs..comp.maxExposureTimeNs)
        }
    }
    OptionRow(
        labels = speeds.map { it.label },
        selectedIndex = speeds.indexOf(uiState.shutterSpeed).coerceAtLeast(0),
        onSelect = { viewModel.setShutterSpeed(speeds[it]) }
    )
}

@Composable
private fun FocusPanel(viewModel: CameraViewModel, uiState: CameraUiState) {
    PanelHeader(
        "对焦",
        if (uiState.focusMode == FocusMode.MANUAL) {
            "MF ${(uiState.manualFocusDistance * 100).toInt()}%"
        } else {
            "AF"
        }
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OptionPill("自动", uiState.focusMode == FocusMode.AUTO) { viewModel.setFocusMode(FocusMode.AUTO) }
        OptionPill("手动", uiState.focusMode == FocusMode.MANUAL) { viewModel.setFocusMode(FocusMode.MANUAL) }
    }
    if (uiState.focusMode == FocusMode.MANUAL) {
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("∞", color = TextSecondary, fontSize = 12.sp)
            Slider(
                value = uiState.manualFocusDistance,
                onValueChange = { viewModel.setManualFocusDistance(it) },
                valueRange = 0f..1f,
                colors = SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = Color.White,
                    inactiveTrackColor = Hairline
                ),
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
            )
            Text("近", color = TextSecondary, fontSize = 12.sp)
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("放大辅助", color = TextTertiary, fontSize = 11.sp)
            listOf(1f, 2f, 4f).forEach { zoom ->
                OptionPill("${zoom.toInt()}x", abs(uiState.zoomRatio - zoom) < 0.05f) {
                    viewModel.setZoomRatio(zoom)
                }
            }
        }
    }
}

@Composable
private fun WhiteBalancePanel(viewModel: CameraViewModel, uiState: CameraUiState) {
    val modes = WhiteBalanceMode.values()
    PanelHeader("白平衡", "${uiState.whiteBalance.displayName} · ${uiState.whiteBalance.kelvinApprox}K")
    OptionRow(
        labels = modes.map { it.displayName },
        selectedIndex = modes.indexOf(uiState.whiteBalance),
        onSelect = { viewModel.setWhiteBalance(modes[it]) }
    )
}

@Composable
private fun EvPanel(viewModel: CameraViewModel, uiState: CameraUiState) {
    val ev = uiState.exposureCompensation * 0.5f
    val evText = String.format(Locale.US, "%+.1f EV", ev)
    PanelHeader("曝光补偿", evText)
    if (uiState.iso > 0 || uiState.shutterSpeed != ShutterSpeed.AUTO) {
        HintText("手动曝光模式下 EV 不生效")
    }
    Slider(
        value = uiState.exposureCompensation.toFloat(),
        onValueChange = { viewModel.setExposureCompensation(it.toInt()) },
        valueRange = -6f..6f,
        steps = 11,
        colors = SliderDefaults.colors(
            thumbColor = Color.White,
            activeTrackColor = Color.White,
            inactiveTrackColor = Hairline
        )
    )
}

@Composable
private fun ScenarioPanel(viewModel: CameraViewModel, uiState: CameraUiState) {
    val modes = ScenarioMode.values()
    PanelHeader("场景模式", uiState.scenarioMode.displayName)
    OptionRow(
        labels = modes.map { it.displayName },
        selectedIndex = modes.indexOf(uiState.scenarioMode),
        onSelect = { viewModel.setScenarioMode(modes[it]) }
    )
}

@Composable
private fun EffectPanel(viewModel: CameraViewModel, uiState: CameraUiState) {
    val effects = ColorEffect.values()
    PanelHeader("色彩效果", uiState.colorEffect.displayName)
    OptionRow(
        labels = effects.map { it.displayName },
        selectedIndex = effects.indexOf(uiState.colorEffect),
        onSelect = { viewModel.setColorEffect(effects[it]) }
    )
}

@Composable
private fun TimerPanel(viewModel: CameraViewModel, uiState: CameraUiState) {
    val timers = CaptureTimer.values()
    PanelHeader("定时拍摄", uiState.captureTimer.displayName)
    OptionRow(
        labels = timers.map { it.displayName },
        selectedIndex = timers.indexOf(uiState.captureTimer),
        onSelect = { viewModel.setCaptureTimer(timers[it]) }
    )
}

// -------------------------------------------------------------------------
// Video controls
// -------------------------------------------------------------------------

@Composable
private fun VideoPill(text: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = if (selected) Accent.copy(alpha = 0.16f) else PanelRaised,
        border = if (selected) BorderStroke(1.dp, Accent.copy(alpha = 0.6f)) else null,
        modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { onClick() }
    ) {
        Text(
            text = text,
            color = if (selected) Accent else TextPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
        )
    }
}

@Composable
fun VideoControlsBar(viewModel: CameraViewModel, uiState: CameraUiState) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        VideoPill(uiState.videoResolution.displayName, selected = false) {
            val next = if (uiState.videoResolution == VideoResolution.HD_1080P) {
                VideoResolution.UHD_4K
            } else {
                VideoResolution.HD_1080P
            }
            viewModel.setVideoResolution(next)
        }
        VideoPill(uiState.videoFrameRate.displayName, selected = false) {
            val next = when (uiState.videoFrameRate) {
                FrameRate.FPS_24 -> FrameRate.FPS_30
                FrameRate.FPS_30 -> FrameRate.FPS_60
                FrameRate.FPS_60 -> FrameRate.FPS_24
            }
            viewModel.setVideoFrameRate(next)
        }
        Spacer(Modifier.weight(1f))
        VideoPill("AE 锁定", selected = uiState.videoLockExposure) {
            viewModel.toggleVideoLockExposure()
        }
        VideoPill("AF 锁定", selected = uiState.videoLockFocus) {
            viewModel.toggleVideoLockFocus()
        }
    }
}
