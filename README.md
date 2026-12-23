# SensorInfo

[简体中文](#简体中文) · [English](#english)

## 简体中文

SensorInfo 是一款 Android 数据采集工具，可记录手机传感器、GPS 定位和周边 Wi‑Fi 数据。支持 Android 6.0 及以上版本。

- **采集设置**可单独勾选采集项，默认全部启用。开始采集后，切到后台仍可继续记录。
- **采集终端**在同一页实时显示运动与姿态、环境、GPS、Wi‑Fi 和电池信息。
- **数据文件**保存在本机。可查看最近或全部记录，通过文件右侧菜单导出、分享或删除。
- **录像**可调用系统相机，录制完成后选择保存位置。
- **界面语言**可在首页的设置菜单中切换简体中文和英语。

SensorInfo 源码采用 [MIT 许可证](LICENSE)。

### iOS 采集

- 支持 iOS 16 及以上。可选择加速度、陀螺仪、磁场、重力、姿态、气压和定位，以 5、10、25 或 50 Hz 采集。应用也显示设备电量，可用摄像头录制视频并保存到本机。
- 可选择仅前台采集，或开启后台定位采集。后台模式由用户在应用内启用，使用系统定位后台服务和定位指示。定位未授权时无法持续后台采集。系统终止应用、关闭定位或系统中断时，持续性无法保证。
- 记录文件可预览、分享和删除。传感器记录沿用 Android 的 33 列 UTF-8 TSV 列序和单位，文件名以 `_SensorInfo.txt` 结尾，无表头，使用 CRLF 换行。缺失值和光照列填零。iOS 版不生成周边 Wi‑Fi 文件。
- iOS 常规应用接口不提供环境光、环境温度传感器读数或周边 Wi‑Fi 扫描，原始 GPS 卫星数量也不可读。SensorKit 数据需要 Apple 授予研究用途 entitlement。
- 在 Mac 上用 Xcode 打开 `ios/SensorInfo.xcodeproj`，选择 `SensorInfo` scheme。模拟器可检查界面和文件操作。真机运行需在 Signing & Capabilities 选择自己的 Team，可用真机检查传感器和定位权限。
- Windows 可通过 WSL 运行可移植测试。iOS 工程的编译由 macOS GitHub Actions 工作流检查。
- 在 Ubuntu WSL 中配置好 Swift、Darwin SDK 和 `zip` 后，从 `ios` 目录运行 `SENSORINFO_BUILD_IOS_APP=1 xtool dev build --configuration release --ipa`，生成 `ios/xtool/SensorInfo.ipa`。用于真机安装时需另行签名。

## English

SensorInfo is an Android tool for recording motion and environmental sensor readings, GPS fixes, and nearby Wi-Fi access points. It supports Android 6.0 and later.

- Choose what to record. All sources are enabled by default, and recording continues when the app moves to the background.
- Open **Live readings** to see motion, orientation, environmental, GPS, Wi-Fi, and battery information on one page.
- Browse files saved on the device, and export, share, or delete individual files. Sensor logs follow the legacy 33-column TSV format, with Wi-Fi results in a separate text file.
- Record video with the system camera and choose where to save it.
- Switch between Simplified Chinese and English from Settings on the home screen.

The SensorInfo source code is licensed under the [MIT License](LICENSE).

### iOS foreground recording

Open `ios/SensorInfo.xcodeproj` in Xcode on macOS. The iOS 16+ app lets users select motion and location sources and a 5, 10, 25, or 50 Hz sampling rate. It can display battery status, record video, and optionally continue a user-started location capture in the background. Background location depends on system authorization and execution and is not guaranteed after termination or interruption. Sensor logs retain Android-compatible 33-column TSV ordering. iOS does not expose nearby Wi-Fi scans, ambient light, ambient temperature, or raw GNSS satellite counts to regular apps. SensorKit requires an Apple research entitlement. Use a real device to verify camera, sensor, location, and background behavior. The macOS CI workflow runs the TSV tests and builds the simulator app.
