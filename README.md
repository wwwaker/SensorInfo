# SensorInfo

SensorInfo 是一款简单、轻量的 Android 和 iOS 原始数据采集应用。它只负责采集和保存数据，不提供数据分析、清洗、可视化或其他处理服务。

Android APK 约 **69 KiB（70,617 字节）**。采集记录默认保存在设备本机，用户可以在需要时查看、导出或分享。

[简体中文](#简体中文) · [English](#english)

## 简体中文

### 可以采集什么

- 运动和姿态数据，包括加速度、陀螺仪、磁场、重力、气压、光照和环境温度。实际可用项目取决于设备硬件和系统权限。
- GPS 定位数据，包括位置、海拔、精度、航向和速度。
- Android 周边 Wi‑Fi 扫描结果。
- 使用设备摄像头快速录制视频。

### 如何使用

1. 选择需要采集的数据项目和写入频率。
2. 开始采集。应用会显示当前状态、部分实时读数和电量信息。
3. 需要时将应用切到后台继续采集。后台行为受 Android 或 iOS 的系统策略影响。
4. 停止采集后，在记录列表中预览或管理文件。

### 文件和数据

- 传感器记录使用便于读取的 TSV 文本格式，保存在应用本机目录。
- 记录和视频可以在应用内预览、导出、分享或删除。
- SensorInfo 不会替用户分析、清洗、转换或解释采集结果。导出的原始文件可以交给其他工具继续处理。

### 平台差异和限制

- Android 支持 6.0 及以上版本。APK 约 69 KiB。
- iOS 支持 16 及以上版本。由于系统 API 限制，当前不提供环境光、环境温度、周边 Wi‑Fi 扫描和 GPS 卫星数量采集。
- 传感器是否存在、定位是否可用以及后台采集持续时间，都可能因设备型号、系统版本、权限和省电策略而不同。
- 维护者目前没有 iOS 设备用于真机测试。遇到问题时，欢迎在 Issues 中附上设备型号、系统版本、复现步骤和相关日志。

### 当前版本

当前版本为 **v1.1.1**。版本变化请查看 [发布说明](release-notes/v1.1.1.md)。

## English

SensorInfo is a simple, lightweight raw data collection app for Android and iOS. It only collects and saves data. It does not provide data analysis, cleaning, visualization, or other processing services.

The Android APK is about **69 KiB (70,617 bytes)**. Records are stored on the device by default and can be viewed, exported, or shared when needed.

### What it collects

- Motion and orientation data, including acceleration, gyroscope, magnetic field, gravity, pressure, light, and ambient temperature. Available sources depend on the device hardware and granted permissions.
- GPS location data, including position, altitude, accuracy, heading, and speed.
- Nearby Wi‑Fi scan results on Android.
- Video recorded with the device camera.

### How to use it

1. Choose the data sources and write frequency.
2. Start a capture session. The app shows capture status, selected live readings, and battery information.
3. Move the app to the background when needed. Background behavior is subject to Android and iOS system policies.
4. Stop the session and manage the files from the recordings list.

### Files and data

- Sensor records use a readable TSV text format and are stored in the app's local directory.
- Records and videos can be previewed, exported, shared, or deleted in the app.
- SensorInfo does not analyze, clean, transform, or interpret the collected results. Exported raw files can be processed with other tools.

### Platform differences and limits

- Android 6.0 and later are supported. The APK is about 69 KiB.
- iOS 16 and later are supported. Because of system API limits, ambient light, ambient temperature, nearby Wi‑Fi scanning, and GPS satellite counts are not currently available on iOS.
- Sensor availability, location results, and background capture duration can vary with the device model, operating system, permissions, and power saving policies.
- The maintainer currently has no iOS device for physical-device testing. If you encounter a problem, please open an issue with the device model, operating system version, reproduction steps, and relevant logs.

### Current version

The current version is **v1.1.1**. See the [release notes](release-notes/v1.1.1.md) for changes.

## License

SensorInfo is released under the [MIT License](LICENSE).
