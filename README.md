# SensorInfo

[简体中文](#简体中文) · [English](#english)

## 简体中文

SensorInfo 是一款 Android 和 iOS 数据采集应用。Android 支持 6.0 及以上版本，iOS 支持 16 及以上版本。当前版本为 **v1.1**。

### 功能

- 可选择采集项和采样频率，记录运动与姿态、气压、定位及周边 Wi‑Fi 数据。
- 采集时可查看实时读数和设备电量，并支持后台采集。
- 采集记录保存在应用本机目录，传感器数据采用 TSV 格式，可预览、导出、分享或删除。
- 可使用摄像头录像，视频保存在本机，并可预览、导出、分享或删除。
- 支持简体中文和英语界面切换。

受 API 限制，iOS 暂不支持环境光、环境温度、周边 Wi‑Fi 扫描及 GPS 卫星数量采集。后台采集也受系统限制。

Android 的设定频率控制传感器 TSV 写入。有新读数的周期最多写一行，每项保留周期内最后一次更新，未更新的原始传感器字段为零。姿态使用最近的有效结果。GPS 每收到一个新定位独立写一行，Wi‑Fi 按独立间隔扫描。

SensorInfo 源码采用 [MIT 许可证](LICENSE)。

## English

SensorInfo is a data collection app for Android and iOS. It supports Android 6.0 and later, and iOS 16 and later. The current version is **v1.1**.

### Features

- Choose data sources and sampling rates to record motion and orientation, pressure, location, and nearby Wi-Fi.
- View live readings and battery status while recording, with background recording support.
- Sensor records are saved locally in a compatible 33-column TSV format. Preview, export, share, or delete them in the app.
- Record video with the camera. Videos are saved locally and can be previewed, exported, shared, or deleted.
- Switch the interface between Simplified Chinese and English.

Due to API limits, iOS does not currently support ambient light or temperature collection, nearby Wi-Fi scanning, or GPS satellite counts. Background recording is also subject to system limits.

On Android, the rate controls sensor TSV logging. Each interval with new readings writes at most one row, using the last update for each sensor and zero for unchanged raw fields. Orientation uses the latest valid result. GPS fixes are written as separate rows and Wi-Fi scans run on their own schedule.

The SensorInfo source code is licensed under the [MIT License](LICENSE).
