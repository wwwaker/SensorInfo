# SensorInfo

[简体中文](#简体中文) · [English](#english)

## 简体中文

SensorInfo 是一款 Android 和 iOS 数据采集应用。Android 支持 6.0 及以上版本，iOS 支持 16 及以上版本。当前版本为 **v1.1**。

### 功能

- 选择要记录的数据来源，并配置采样频率。可采集运动与姿态、气压、定位、设备电量，以及 Android 上可用的周边 Wi‑Fi 信息。
- 在采集终端查看实时读数。Android 支持前台和后台采集，iOS 支持前台采集，并可选择依赖定位服务的后台采集。
- 将记录保存在应用本机目录。传感器记录采用兼容的 33 列 TSV 格式；可在应用中预览、导出或分享记录，并删除文件。
- 使用摄像头录制视频。录像保存在应用本机目录，可预览、导出、分享或删除。
- Android 界面可切换简体中文和英语。

### iOS 受系统 API 限制的功能

- iOS 普通应用无法读取环境光、环境温度传感器数据，也无法扫描周边 Wi‑Fi 接入点。兼容格式中的对应传感器列填零，iOS 不生成 Wi‑Fi 文件。
- 普通应用接口无法读取原始 GPS 卫星数量。SensorKit 数据需要 Apple 授予研究用途 entitlement，因此当前应用不使用 SensorKit。
- iOS 后台持续采集依赖定位权限和系统后台定位服务。关闭定位、系统中断或终止应用后，无法保证记录持续进行。

### iOS 开发与构建

- 在 macOS 上用 Xcode 打开 `ios/SensorInfo.xcodeproj`，选择 `SensorInfo` scheme。模拟器可用于检查界面和文件操作；真机运行需要在 Signing & Capabilities 中选择自己的 Team。
- iOS 编译由 macOS GitHub Actions 工作流检查。Windows 上可在 WSL 配置 Swift、Darwin SDK 和 `zip` 后，从 `ios` 目录运行 `SENSORINFO_BUILD_IOS_APP=1 xtool dev build --configuration release --ipa` 生成 IPA。用于真机安装时需要签名。

SensorInfo 源码采用 [MIT 许可证](LICENSE)。

## English

SensorInfo is a data collection app for Android and iOS. It supports Android 6.0 and later, and iOS 16 and later. The current version is **v1.1**.

### Features

- Choose data sources and set the sampling rate. Available readings include motion and orientation, pressure, location, battery status, and nearby Wi-Fi information on Android.
- View live readings. Android supports foreground and background recording. iOS supports foreground recording and optional background recording through location services.
- Save records in the app’s local directory. Sensor logs use a compatible 33-column TSV format. Preview, export, share, or delete records in the app.
- Record video with the camera. Videos are saved in the app’s local directory and can be previewed, exported, shared, or deleted.
- The Android interface can switch between Simplified Chinese and English.

### iOS features unavailable because of system API limits

- Regular iOS apps cannot read ambient light or ambient temperature sensor data, or scan for nearby Wi-Fi access points. The corresponding sensor columns in the compatible format are filled with zeros, and iOS does not create Wi-Fi files.
- Regular app APIs do not expose raw GPS satellite counts. SensorKit requires an Apple research entitlement, so the app does not use SensorKit.
- Continuous background recording on iOS depends on location authorization and the system’s background location service. Recording cannot be guaranteed after location is disabled, the system interrupts the app, or the app is terminated.

### iOS development and builds

- Open `ios/SensorInfo.xcodeproj` in Xcode on macOS and select the `SensorInfo` scheme. The simulator can be used to check the interface and file operations. Running on a device requires selecting your Team under Signing & Capabilities.
- The macOS GitHub Actions workflow checks the iOS build. On Windows, configure Swift, a Darwin SDK, and `zip` in WSL, then run `SENSORINFO_BUILD_IOS_APP=1 xtool dev build --configuration release --ipa` from the `ios` directory to create an IPA. Device installation requires signing.

The SensorInfo source code is licensed under the [MIT License](LICENSE).
