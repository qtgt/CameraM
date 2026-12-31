package com.cameramapp.cameram.camera.ui

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cameramapp.cameram.camera.model.Camera2Compliance
import com.cameramapp.cameram.ui.theme.Accent
import com.cameramapp.cameram.ui.theme.Hairline
import com.cameramapp.cameram.ui.theme.Panel
import com.cameramapp.cameram.ui.theme.PanelRaised
import com.cameramapp.cameram.ui.theme.TextPrimary
import com.cameramapp.cameram.ui.theme.TextSecondary
import com.cameramapp.cameram.ui.theme.TextTertiary
import com.cameramapp.cameram.watermark.WatermarkColor
import com.cameramapp.cameram.watermark.WatermarkPosition
import com.cameramapp.cameram.watermark.WatermarkRenderer
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WatermarkSheet(
    viewModel: CameraViewModel,
    uiState: CameraUiState,
    logoBitmap: Bitmap?,
    onDismiss: () -> Unit,
    onRequestLocationPermission: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val logoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) viewModel.pickWatermarkLogo(uri)
    }
    val previewTime by produceState(
        initialValue = WatermarkRenderer.formatTime(),
        key1 = uiState.watermark.enabled
    ) {
        while (true) {
            value = WatermarkRenderer.formatTime()
            delay(15_000)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Panel,
        contentColor = TextPrimary,
        dragHandle = { BottomSheetDefaults.DragHandle(color = Hairline) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
                .navigationBarsPadding()
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        text = "拍摄水印",
                        color = TextPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "时间 · 地点 · 自定义文字 · Logo",
                        color = TextTertiary,
                        fontSize = 12.sp
                    )
                }
                Switch(
                    checked = uiState.watermark.enabled,
                    onCheckedChange = viewModel::setWatermarkEnabled,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.Black,
                        checkedTrackColor = Accent,
                        uncheckedThumbColor = TextSecondary,
                        uncheckedTrackColor = PanelRaised
                    )
                )
            }

            Spacer(Modifier.height(16.dp))

            // Live preview rendered by the same code path as the saved photo
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(Color(0xFF4B505A), Color(0xFF2A2D33), Color(0xFF15171A))
                        )
                    )
            ) {
                if (uiState.watermark.enabled && uiState.watermark.hasContent) {
                    WatermarkLayer(
                        settings = uiState.watermark,
                        timeText = previewTime,
                        locationText = uiState.watermarkLocation,
                        logo = logoBitmap,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Text(
                        text = if (uiState.watermark.enabled) "请至少开启一项水印内容" else "水印已关闭",
                        color = TextTertiary,
                        fontSize = 12.sp,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = "预览效果与实际成片一致，水印会写入照片像素",
                color = TextTertiary,
                fontSize = 11.sp
            )

            SectionLabel("内容")

            ToggleRow(
                title = "日期与时间",
                subtitle = "格式 2026.12.31  15:30",
                checked = uiState.watermark.showTime,
                onCheckedChange = viewModel::setWatermarkShowTime
            )

            ToggleRow(
                title = "地点",
                subtitle = when {
                    !uiState.watermark.showLocation -> "已关闭"
                    !uiState.locationPermissionGranted -> "未授予定位权限，无法获取地点"
                    uiState.watermarkLocation != null -> uiState.watermarkLocation!!
                    else -> "正在获取当前位置…"
                },
                checked = uiState.watermark.showLocation,
                onCheckedChange = viewModel::setWatermarkShowLocation,
                trailing = if (uiState.watermark.showLocation && !uiState.locationPermissionGranted) {
                    {
                        TextButton(onClick = onRequestLocationPermission) {
                            Text("授权", color = Accent, fontSize = 13.sp)
                        }
                    }
                } else {
                    null
                }
            )

            ToggleRow(
                title = "自定义文字",
                subtitle = "显示在时间与地点下方，最多 60 字",
                checked = uiState.watermark.showCustomText,
                onCheckedChange = viewModel::setWatermarkShowCustomText
            )

            if (uiState.watermark.showCustomText) {
                OutlinedTextField(
                    value = uiState.watermark.customText,
                    onValueChange = viewModel::setWatermarkCustomText,
                    placeholder = { Text("例如：深圳 · 周末散步", color = TextTertiary, fontSize = 13.sp) },
                    singleLine = true,
                    shape = RoundedCornerShape(8.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Accent,
                        unfocusedBorderColor = Hairline,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        cursorColor = Accent
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, bottom = 8.dp)
                )
            }

            SectionLabel("Logo")

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(PanelRaised),
                    contentAlignment = Alignment.Center
                ) {
                    if (logoBitmap != null) {
                        Image(
                            bitmap = logoBitmap.asImageBitmap(),
                            contentDescription = "自定义 Logo",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(6.dp)
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.AddPhotoAlternate,
                            contentDescription = null,
                            tint = TextTertiary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (logoBitmap != null) "已添加 Logo" else "未添加 Logo",
                        color = TextPrimary,
                        fontSize = 14.sp
                    )
                    Text(
                        text = "建议使用透明底 PNG",
                        color = TextTertiary,
                        fontSize = 11.sp
                    )
                }
                TextButton(onClick = { logoPicker.launch("image/*") }) {
                    Text(if (logoBitmap != null) "更换" else "选择", color = Accent, fontSize = 13.sp)
                }
                if (logoBitmap != null) {
                    TextButton(onClick = viewModel::removeWatermarkLogo) {
                        Text("移除", color = TextSecondary, fontSize = 13.sp)
                    }
                }
            }

            SectionLabel("样式")

            LabeledRow("位置") {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    WatermarkPosition.values().forEach { position ->
                        OptionPill(position.label, uiState.watermark.position == position) {
                            viewModel.setWatermarkPosition(position)
                        }
                    }
                }
            }

            LabeledRow("颜色") {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    WatermarkColor.values().forEach { color ->
                        OptionPill(color.label, uiState.watermark.color == color) {
                            viewModel.setWatermarkColor(color)
                        }
                    }
                }
            }

            SectionLabel("相机硬件")
            HardwareSection(compliance = uiState.compliance)
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        color = TextSecondary,
        fontSize = 12.sp,
        letterSpacing = 0.5.sp,
        modifier = Modifier.padding(top = 20.dp, bottom = 6.dp)
    )
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    trailing: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = CheckboxDefaults.colors(
                checkedColor = Accent,
                uncheckedColor = TextTertiary,
                checkmarkColor = Color.Black
            )
        )
        Spacer(Modifier.width(4.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, color = TextPrimary, fontSize = 14.sp)
            Text(text = subtitle, color = TextTertiary, fontSize = 11.sp)
        }
        trailing?.invoke()
    }
}

@Composable
private fun LabeledRow(label: String, content: @Composable () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = TextPrimary,
            fontSize = 14.sp,
            modifier = Modifier.width(52.dp)
        )
        content()
    }
}

@Composable
private fun HardwareSection(compliance: Camera2Compliance?) {
    Column(modifier = Modifier.fillMaxWidth()) {
        if (compliance == null) {
            Text(text = "正在检测相机能力…", color = TextTertiary, fontSize = 12.sp)
            return@Column
        }
        HardwareRow("硬件级别", compliance.hardwareLevelName)
        HardwareRow("RAW (DNG)", if (compliance.supportsRaw) "支持" else "不支持")
        HardwareRow("手动传感器 (ISO / 快门)", if (compliance.supportsManualSensor) "支持" else "不支持")
        HardwareRow("人脸检测", if (compliance.supportsFaceDetection) "支持" else "不支持")
        HardwareRow("ISO 范围", "${compliance.minIso} – ${compliance.maxIso}")
        HardwareRow(
            "快门范围",
            "${formatExposure(compliance.minExposureTimeNs)} – ${formatExposure(compliance.maxExposureTimeNs)}"
        )
    }
}

@Composable
private fun HardwareRow(title: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text = title, color = TextTertiary, fontSize = 12.sp)
        Text(text = value, color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

private fun formatExposure(ns: Long): String {
    if (ns <= 0L) return "-"
    return if (ns >= 1_000_000_000L) {
        val seconds = ns / 1_000_000_000f
        if (seconds % 1f == 0f) "${seconds.toInt()}s" else String.format("%.1fs", seconds)
    } else {
        val denominator = (1_000_000_000.0 / ns).roundToInt().coerceAtLeast(1)
        "1/$denominator s"
    }
}
