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

### iOS 前台采集

- 支持 iOS 16 及以上。采集加速度、陀螺仪、磁场、重力、姿态、气压和定位，支持查看实时读数、预览本机记录、分享完整文件和删除记录。切到后台或锁屏时结束采集。
- 以约 25 Hz 写入最新读数，各传感器更新频率由系统和硬件决定。定位和气压沿用本次采集中最近一次有效读数。导出为兼容 Android 列序和单位的 33 列 UTF-8 TSV，文件名以 `_SensorInfo.txt` 结尾，无表头，使用 CRLF 换行。缺失值和光照列填零。iOS 版不生成周边 Wi‑Fi 文件。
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

Open `ios/SensorInfo.xcodeproj` in Xcode on macOS. The iOS 16+ app records motion, pressure, and location while in the foreground and exports Android-compatible 33-column TSV files. Use a real device to verify sensor readings and permissions. The macOS CI workflow runs the TSV tests and builds the simulator app.
