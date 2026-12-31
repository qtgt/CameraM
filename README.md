# CameraM

**English** | [简体中文](#简体中文)

A manual camera app for Android built on Camera2 + CameraX. It gives you real manual exposure and focus control, genuine RAW (DNG) capture, 4K video, face detection, and a built-in photo watermark (timestamp · location · custom text · custom logo).

---

## What's new in v1.1

### Bug fixes

- **RAW (DNG) capture was fake.** The old code created an empty MediaStore entry and wrote no pixels. RAW is now captured through a real Camera2 session with `ImageReader` + `DngCreator`, honoring ISO, shutter, focus, white balance, scene/effect and zoom. Devices without RAW support fall back to a normal JPEG with a clear message instead of producing a 0-byte file.
- **`RAW_DNG` also saved a JPEG.** Format handling is now exclusive: `JPEG`, `RAW`, `RAW + JPEG`.
- **Video settings were ignored.** Resolution (1080P / 4K) and frame rate (24 / 30 / 60 fps) now rebuild the recorder and request a supported `AE_TARGET_FPS_RANGE`; AE/AF lock now actually locks exposure and focus using the latest capture result.
- **Face detection never produced results.** The request option was set but results were never read. Faces are now read from `CaptureResult.STATISTICS_FACES` and mapped to the viewfinder (rotation + front-camera mirror + aspect crop) instead of the old hard-coded `2000px` math.
- **Burst mode raced.** Frames were fired without waiting and the result list was mutated from several threads. Burst now captures sequentially, awaits each frame, stamps and saves each one, and reports accurate progress.
- **Broken zoom mapping.** "Magnification assist" was passed to `setLinearZoom` (1x → 0, 2x/4x → 1.0). Zoom now uses `setZoomRatio` clamped to the device maximum and is applied consistently to RAW captures too.
- **Scene "Macro" used the barcode scene mode.** Camera2 has no macro scene mode; macro is now applied as `CONTROL_AF_MODE_MACRO`.
- **Manual exposure edge cases.** ISO and shutter are clamped to the sensor ranges; setting only ISO or only shutter no longer leaves the other value at zero; scene mode is disabled while manual exposure is active.
- **Audio permission was mandatory.** Camera is now the only required permission. Video records muted if microphone access is denied, and location is optional for the watermark.
- **Storage handling.** Output goes through MediaStore on Android 10+ (with `IS_PENDING`) and the public DCIM folder + media scanner on older versions. Removed the unused `READ_MEDIA_*` permissions.
- **Camera hand-over safety.** RAW capture releases CameraX, opens Camera2 with retries for `CAMERA_IN_USE`, has a timeout, and always rebinds CameraX afterwards.
- **Light theme on a dark camera UI** replaced with a dark launch theme and edge-to-edge system bars.
- **Dead template code removed** (Navigation3 scaffold, sample repository) and the broken `androidTest` that did not compile.

### Watermark (new)

- Toggle watermark on/off from the viewfinder or the settings sheet.
- Elements: **date & time** (`2026.12.31  15:30`), **location** (reverse-geocoded place name, coordinates as fallback), **custom text**, and a **custom logo** picked from the gallery (scaled and stored privately as PNG).
- Style: four corners, white or black ink, live preview in the sheet and on the viewfinder using the same renderer as the saved photo.
- Watermark is burned into JPEG pixels; GPS coordinates and capture time are also written to EXIF.
- Settings persist in `SharedPreferences`.

### Redesigned camera UI

- Neutral black/white palette with a single warm accent; removed the neon cyan/amber chips, emoji labels, permanent hardware badge and card-heavy panels.
- Clean top bar (watermark, format, flash, face detection), minimal pro-control strip, flat option rows, real shutter ring, last-photo thumbnail that opens the gallery, and a settings bottom sheet that also holds hardware capabilities.

---

## Features

| Area | Details |
| --- | --- |
| Manual controls | ISO, shutter speed (1/8000 s – 30 s), manual focus with distance slider and 1x/2x/4x zoom assist, white balance presets, EV ±3 EV, scene modes, color effects |
| Output | JPEG, RAW (DNG), RAW + JPEG |
| Capture modes | Photo, 5-frame burst, 3/5/10 s self-timer, face detection |
| Video | 1080P / 4K, 24/30/60 fps target, AE lock, AF lock, optional audio |
| Watermark | Time, location, custom text, custom logo, position, ink color |
| Hardware check | Camera2 level, RAW, manual sensor, face detection, ISO / shutter ranges |

---

## Build

Requirements: JDK 17, Android SDK Platform 36, Build-Tools 36.0.0.

```bash
./gradlew :app:assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk

./gradlew :app:testDebugUnitTest
```

The Gradle wrapper downloads Gradle from the Tencent Cloud mirror. If you prefer the official distribution, edit `gradle/wrapper/gradle-wrapper.properties`.

## Project structure

```
app/src/main/kotlin/com/cameramapp/cameram/
├── MainActivity.kt                 # permissions + edge-to-edge host
├── camera/
│   ├── engine/Camera2Manager.kt    # CameraX + Camera2 interop, RAW session, watermark pipeline
│   ├── model/CameraModels.kt       # enums, compliance, detected face
│   └── ui/                         # CameraScreen, controls, watermark sheet, ViewModel
├── ui/theme/                       # neutral camera palette + dark Material 3 theme
└── watermark/
    ├── WatermarkSettings.kt        # settings model
    ├── WatermarkStore.kt           # SharedPreferences + logo storage
    ├── WatermarkRenderer.kt        # draws onto photos and preview layers
    └── LocationProvider.kt         # last-known fix, single update, reverse geocoding
```

## Permissions

- `CAMERA` — required.
- `RECORD_AUDIO` — optional, only for video sound.
- `ACCESS_FINE_LOCATION` / `ACCESS_COARSE_LOCATION` — optional, only for the watermark location line.
- `WRITE_EXTERNAL_STORAGE` (API ≤ 28 only) — saving to DCIM on older Android.

## Known limitations

- RAW capture hands the camera from CameraX to Camera2 for the shot, so the viewfinder freezes for roughly a second.
- The watermark is burned into JPEG photos only; DNG files and videos are not watermarked.
- Location names come from the system `Geocoder`; offline or without a geocoder the watermark shows coordinates.
- The project builds and its unit tests pass in this environment; camera behaviour still needs a check on a physical device.

## Push to GitHub

```bash
cd GitHub/CameraM
git remote add origin https://github.com/<your-account>/CameraM.git
git branch -M main
git push -u origin main
```

---

## 简体中文

**CameraM** 是一款基于 Camera2 + CameraX 的 Android 手动相机：支持真正的手动曝光与对焦、真实 RAW（DNG）拍摄、4K 录像、人脸检测，以及内置照片水印（时间 · 地点 · 自定义文字 · 自定义 Logo）。

### v1.1 更新内容

#### 修复的问题

- **RAW（DNG）拍摄是假的**：旧代码只创建了一个空的媒体库条目，没有写入任何像素。现在通过独立的 Camera2 会话 + `ImageReader` + `DngCreator` 真实拍摄 RAW，并正确应用 ISO、快门、对焦、白平衡、场景、色彩效果与变焦；设备不支持 RAW 时回退为普通 JPEG 并给出提示，不再生成 0 字节文件。
- **选择 `RAW_DNG` 仍会保存 JPEG**：现在 `JPEG`、`RAW`、`RAW + JPEG` 三种格式互斥。
- **录像参数不生效**：分辨率（1080P / 4K）与帧率（24 / 30 / 60 fps）现在会重建 Recorder 并请求设备支持的 `AE_TARGET_FPS_RANGE`；AE / AF 锁定会根据最新一帧拍摄结果真正锁定曝光与对焦。
- **人脸检测没有结果**：以前只设置了请求参数，从未读取结果。现在从 `CaptureResult.STATISTICS_FACES` 读取人脸，并按旋转、前置镜像、预览裁切映射到取景框，替换掉原来写死的 `2000px` 换算。
- **连拍存在竞态**：以前连续触发拍摄不等待完成，且多线程修改结果列表。现在逐帧等待、逐张加水印保存，并准确显示进度。
- **变焦映射错误**：原来的“放大辅助”被传给 `setLinearZoom`（1x→0，2x/4x→1.0）。现在使用 `setZoomRatio` 并按设备最大变焦钳制，RAW 拍摄也同步生效。
- **微距场景误用了条码模式**：Camera2 没有微距场景模式，现改为 `CONTROL_AF_MODE_MACRO`。
- **手动曝光边界问题**：ISO 与快门按传感器范围钳制；只设置 ISO 或只设置快门时不会让另一个值保持为 0；手动曝光时自动关闭场景模式。
- **录音权限被强制要求**：现在只有相机权限是必需的；拒绝录音时录像静音，定位权限仅影响水印地点。
- **存储兼容**：Android 10+ 通过 MediaStore（带 `IS_PENDING`）写入，旧版本写入公共 DCIM 并触发媒体扫描；移除了无用的 `READ_MEDIA_*` 权限。
- **RAW 交接安全**：RAW 拍摄会释放 CameraX、带重试地打开 Camera2（处理 `CAMERA_IN_USE`）、设置超时，并在结束后一定重新绑定 CameraX。
- **深色相机界面配浅色启动主题**的问题已修复，改为深色主题 + 沉浸式系统栏。
- **清理模板死代码**（Navigation3 脚手架、示例仓库）以及无法编译的 `androidTest`。

#### 水印功能（新增）

- 可在取景框顶部按钮或设置面板中开关水印。
- 内容：**日期时间**（`2026.12.31  15:30`）、**地点**（逆地理编码地名，失败时回退为经纬度）、**自定义文字**、**自定义 Logo**（从相册选择，自动缩放并以 PNG 保存在应用私有目录）。
- 样式：四角位置、白色 / 黑色文字；面板预览与取景框预览复用同一套绘制代码，与成片一致。
- 水印会写入 JPEG 像素；拍摄时间与 GPS 坐标同时写入 EXIF。
- 设置通过 `SharedPreferences` 持久化。

#### 相机界面重做

- 中性黑白配色 + 单一暖色点缀，去掉霓虹青/琥珀色块、表情符号、常驻硬件标签和卡片堆叠。
- 顶部栏只保留水印、格式、闪光灯、人脸检测；底部为极简专业参数条、平铺选项行、真实快门环、可打开相册的最近照片缩略图，以及包含硬件信息的水印设置面板。

### 功能一览

| 模块 | 说明 |
| --- | --- |
| 手动控制 | ISO、快门速度（1/8000s – 30s）、手动对焦距离滑杆与 1x/2x/4x 放大辅助、白平衡预设、EV ±3 EV、场景模式、色彩效果 |
| 输出格式 | JPEG、RAW（DNG）、RAW + JPEG |
| 拍摄模式 | 拍照、5 张连拍、3/5/10 秒定时、人脸检测 |
| 录像 | 1080P / 4K、24/30/60 fps 目标帧率、AE 锁定、AF 锁定、可选录音 |
| 水印 | 时间、地点、自定义文字、自定义 Logo、位置、颜色 |
| 硬件检测 | Camera2 级别、RAW、手动传感器、人脸检测、ISO / 快门范围 |

### 构建

环境要求：JDK 17、Android SDK Platform 36、Build-Tools 36.0.0。

```bash
./gradlew :app:assembleDebug
# APK 输出：app/build/outputs/apk/debug/app-debug.apk

./gradlew :app:testDebugUnitTest
```

Gradle Wrapper 默认使用腾讯云镜像下载 Gradle，如需官方源请修改 `gradle/wrapper/gradle-wrapper.properties`。

### 权限说明

- `CAMERA`：必需。
- `RECORD_AUDIO`：可选，仅用于录像收音。
- `ACCESS_FINE_LOCATION` / `ACCESS_COARSE_LOCATION`：可选，仅用于水印地点。
- `WRITE_EXTERNAL_STORAGE`（仅 Android 9 及以下）：旧系统保存到 DCIM 所需。

### 已知限制

- RAW 拍摄需要把相机从 CameraX 临时交给 Camera2，取景画面会冻结约 1 秒。
- 水印只烧录到 JPEG 照片，DNG 与视频不会加水印。
- 地点名称依赖系统 `Geocoder`，离线或没有地理编码服务时显示经纬度。
- 当前环境已完成编译与单元测试，相机相关行为仍需在真机上验证。

### 推送到 GitHub

```bash
cd GitHub/CameraM
git remote add origin https://github.com/<你的账号>/CameraM.git
git branch -M main
git push -u origin main
```
