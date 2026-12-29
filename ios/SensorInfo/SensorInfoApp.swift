import AVKit
import SwiftUI
import UIKit

enum AppStrings {
    static var currentLanguage: String {
        UserDefaults.standard.string(forKey: "app.language") ?? "zh-Hans"
    }

    static func text(_ source: String, language: String = currentLanguage) -> String {
        if language == "en" {
            if let translated = english[source] { return translated }
            return english.reduce(source) { result, entry in
                result.replacingOccurrences(of: entry.key, with: entry.value)
            }
        }
        if let translated = english.first(where: { $0.value == source })?.key { return translated }
        return english.reduce(source) { result, entry in
            result.replacingOccurrences(of: entry.value, with: entry.key)
        }
    }

    private static let english: [String: String] = [
        "采集": "Capture", "状态": "Status", "采集中": "Recording", "已停止": "Stopped",
        "本次记录行数": "Rows in this recording", "电池": "Battery",
        "后台定位采集已启用": "Background location recording is enabled",
        "应用进入后台，记录已结束。": "Recording stopped when the app entered the background.",
        "停止采集": "Stop recording", "开始采集": "Start recording",
        "采集设置 · 下次开始时生效": "Capture settings · Apply next time",
        "采样频率": "Sampling rate", "加速度": "Acceleration", "陀螺仪": "Gyroscope",
        "磁场": "Magnetic field", "重力": "Gravity", "姿态角": "Attitude",
        "气压": "Pressure", "定位": "Location", "进入后台后继续采集": "Continue recording in background",
        "后台采集依赖定位权限和系统后台定位服务，状态栏会显示定位指示。停止采集或关闭定位后，记录结束。": "Background recording uses location services and shows the location indicator. Recording ends when stopped or when location is turned off.",
        "录像": "Video", "录制视频": "Record video", "此设备没有可用的摄像头": "No camera is available on this device",
        "平台可用性": "Platform availability",
        "iOS 不提供通用的环境光、环境温度传感器和周边 Wi‑Fi 扫描接口。对应列仍按兼容格式写入，当前填零或不生成 Wi‑Fi 文件。": "iOS does not provide general APIs for ambient light, ambient temperature, or nearby Wi-Fi scanning. Corresponding fields use compatibility values, and no Wi-Fi file is created.",
        "关于": "About", "版本": "Version", "传感器与定位": "Sensors and location",
        "加速度 · m/s²": "Acceleration · m/s²", "陀螺仪 · rad/s": "Gyroscope · rad/s",
        "磁场 · µT": "Magnetic field · µT", "重力 · m/s²": "Gravity · m/s²",
        "方位 / 俯仰 / 横滚 · °": "Yaw / pitch / roll · °", "气压 · hPa": "Pressure · hPa",
        "纬度 / 经度": "Latitude / longitude", "定位精度 · m": "Location accuracy · m",
        "本机记录": "Local recordings", "暂无已完成的记录": "No completed recordings",
        "删除": "Delete", "设置": "Settings", "界面语言": "App language",
        "简体中文": "Simplified Chinese", "英语": "English",
        "保存录像失败：": "Could not save video: ", "记录错误": "Recording error", "关闭": "Close",
        "删除这份记录？": "Delete this recording?", "导出或分享视频": "Export or share video",
        "分享完整记录": "Share full recording", "仅预览文件开头的完整行。": "Previewing complete rows from the start of the file.",
        "记录内没有数据行": "This recording contains no data rows", "记录预览": "Recording preview",
        "无法读取记录：": "Could not read recording: ", "未开始采集": "Not recording",
        "电池信息不可用": "Battery information unavailable", "请至少选择一个采集项。": "Select at least one data source.",
        "无法创建记录文件：": "Could not create recording: ", "本次采集未启用定位": "Location is disabled for this recording",
        "已停止定位": "Location stopped", "关闭记录文件失败：": "Could not close recording: ",
        "写入记录失败，采集已停止：": "Could not write recording. Recording stopped: ",
        "无法读取记录列表：": "Could not load recordings: ", "无法删除记录：": "Could not delete recording: ",
        "等待定位": "Waiting for location", "等待定位授权": "Waiting for location permission",
        "未获得定位权限，可在系统设置中开启": "Location permission not granted. Enable it in Settings.",
        "定位不可用": "Location unavailable", "已定位": "Location acquired",
        "已定位（大致位置）": "Location acquired (approximate)", "暂未获取定位": "No location fix yet",
        "暂未更新定位，沿用最近一次读数": "No new location fix. Using the latest reading",
        " · 充电中": " · Charging", " · 已充满": " · Fully charged", " · 未充电": " · Not charging"
    ]
}

@main
struct SensorInfoApp: App {
    @Environment(\.scenePhase) private var scenePhase
    @StateObject private var capture = CaptureController()

    var body: some Scene {
        WindowGroup {
            CaptureView(capture: capture)
                .onChange(of: scenePhase) { phase in
                    if phase == .background && !capture.backgroundCaptureActive {
                        capture.stop(enteredBackground: true)
                    }
                }
        }
    }
}

private struct CaptureView: View {
    @ObservedObject var capture: CaptureController
    @State private var recordingToDelete: Recording?
    @State private var cameraPresented = false
    @AppStorage("capture.sampleRate") private var sampleRate = 25
    @AppStorage("capture.acceleration") private var recordsAcceleration = true
    @AppStorage("capture.gyroscope") private var recordsGyroscope = true
    @AppStorage("capture.magnetic") private var recordsMagnetic = true
    @AppStorage("capture.gravity") private var recordsGravity = true
    @AppStorage("capture.attitude") private var recordsAttitude = true
    @AppStorage("capture.pressure") private var recordsPressure = true
    @AppStorage("capture.location") private var recordsLocation = true
    @AppStorage("capture.background") private var recordsInBackground = false
    @AppStorage("app.language") private var appLanguage = "zh-Hans"

    private func text(_ source: String) -> String {
        AppStrings.text(source, language: appLanguage)
    }

    var body: some View {
        NavigationStack {
            List {
                Section(text("采集")) {
                    LabeledContent(text("状态"), value: text(capture.isRecording ? "采集中" : "已停止"))
                    LabeledContent(text("本次记录行数"), value: capture.rowCount.formatted())
                    LabeledContent(text("电池"), value: text(capture.batteryStatus))
                    if capture.backgroundCaptureActive {
                        Label(text("后台定位采集已启用"), systemImage: "location.fill")
                            .font(.footnote).foregroundStyle(.secondary)
                    }
                    if capture.stoppedInBackground {
                        Text(text("应用进入后台，记录已结束。")).foregroundStyle(.secondary)
                    }
                    Button {
                        if capture.isRecording {
                            capture.stop()
                        } else {
                            capture.start(
                                selection: CaptureSelection(
                                    acceleration: recordsAcceleration,
                                    gyroscope: recordsGyroscope,
                                    magnetic: recordsMagnetic,
                                    gravity: recordsGravity,
                                    attitude: recordsAttitude,
                                    pressure: recordsPressure,
                                    location: recordsLocation
                                ),
                                sampleRate: sampleRate,
                                continuesInBackground: recordsInBackground
                            )
                        }
                    } label: {
                        Label(text(capture.isRecording ? "停止采集" : "开始采集"),
                              systemImage: capture.isRecording ? "stop.circle" : "record.circle")
                    }
                }
                Section(text("采集设置 · 下次开始时生效")) {
                    Picker(text("采样频率"), selection: $sampleRate) {
                        ForEach([5, 10, 25, 50], id: \.self) { rate in
                            Text("\(rate) Hz").tag(rate)
                        }
                    }
                    Toggle(text("加速度"), isOn: $recordsAcceleration)
                    Toggle(text("陀螺仪"), isOn: $recordsGyroscope)
                    Toggle(text("磁场"), isOn: $recordsMagnetic)
                    Toggle(text("重力"), isOn: $recordsGravity)
                    Toggle(text("姿态角"), isOn: $recordsAttitude)
                    Toggle(text("气压"), isOn: $recordsPressure)
                    Toggle(text("定位"), isOn: $recordsLocation)
                    Toggle(text("进入后台后继续采集"), isOn: $recordsInBackground)
                        .disabled(!recordsLocation)
                    Text(text("后台采集依赖定位权限和系统后台定位服务，状态栏会显示定位指示。停止采集或关闭定位后，记录结束。"))
                        .font(.footnote).foregroundStyle(.secondary)
                }
                Section(text("录像")) {
                    if CameraCaptureView.isAvailable {
                        Button {
                            cameraPresented = true
                        } label: {
                            Label(text("录制视频"), systemImage: "video")
                        }
                    } else {
                        Text(text("此设备没有可用的摄像头")).foregroundStyle(.secondary)
                    }
                }
                Section(text("平台可用性")) {
                    Text(text("iOS 不提供通用的环境光、环境温度传感器和周边 Wi‑Fi 扫描接口。对应列仍按兼容格式写入，当前填零或不生成 Wi‑Fi 文件。"))
                        .font(.footnote).foregroundStyle(.secondary)
                }
                Section(text("设置")) {
                    Picker(text("界面语言"), selection: $appLanguage) {
                        Text(text("简体中文")).tag("zh-Hans")
                        Text(text("英语")).tag("en")
                    }
                }
                Section(text("关于")) {
                    LabeledContent(text("版本"), value: "v\(Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "1.1.1")")
                }
                Section {
                    let row = capture.readings
                    reading(text("加速度 · m/s²"), vector(row.acceleration))
                    reading(text("陀螺仪 · rad/s"), vector(row.gyroscope))
                    reading(text("磁场 · µT"), vector(row.magnetic))
                    reading(text("重力 · m/s²"), vector(row.gravity))
                    reading(text("方位 / 俯仰 / 横滚 · °"), vector(row.attitude?.angles))
                    reading(text("气压 · hPa"), row.pressure.map { number($0) })
                    reading(text("纬度 / 经度"), row.location.map { number($0.latitude, digits: 6) + " / " + number($0.longitude, digits: 6) })
                    reading(text("定位精度 · m"), row.location.map { number($0.accuracy) })
                    Text(text(capture.locationStatus)).font(.footnote).foregroundStyle(.secondary)
                } header: {
                    Text(text("传感器与定位"))
                }
                Section(text("本机记录")) {
                    if capture.recordings.isEmpty {
                        Text(text("暂无已完成的记录")).foregroundStyle(.secondary)
                    }
                    ForEach(capture.recordings) { recording in
                        NavigationLink {
                            RecordingDetail(recording: recording)
                        } label: {
                            VStack(alignment: .leading) {
                                Label(recording.url.lastPathComponent,
                                      systemImage: recording.kind == .video ? "video" : "doc.text")
                                    .lineLimit(1)
                                Text(recording.date.formatted(date: .abbreviated, time: .standard)
                                     + " · "
                                     + ByteCountFormatter.string(fromByteCount: recording.size, countStyle: .file))
                                    .font(.caption).foregroundStyle(.secondary)
                            }
                        }
                        .swipeActions(allowsFullSwipe: false) {
                            Button(text("删除"), role: .destructive) { recordingToDelete = recording }
                        }
                    }
                }
            }
            .navigationTitle("SensorInfo")
            .sheet(isPresented: $cameraPresented) {
                CameraCaptureView { temporaryURL in
                    cameraPresented = false
                    guard let temporaryURL else { return }
                    do {
                        _ = try RecordingFiles.saveVideo(from: temporaryURL)
                        capture.refreshRecordings()
                    } catch {
                        capture.errorMessage = text("保存录像失败：") + error.localizedDescription
                    }
                }
                .ignoresSafeArea()
            }
            .alert(text("记录错误"), isPresented: Binding(
                get: { capture.errorMessage != nil },
                set: { if !$0 { capture.errorMessage = nil } }
            )) {
                Button(text("关闭"), role: .cancel) { capture.errorMessage = nil }
            } message: {
                Text(text(capture.errorMessage ?? ""))
            }
            .confirmationDialog(text("删除这份记录？"), isPresented: Binding(
                get: { recordingToDelete != nil },
                set: { if !$0 { recordingToDelete = nil } }
            ), titleVisibility: .visible, presenting: recordingToDelete) { recording in
                Button(text("删除"), role: .destructive) { capture.delete(recording) }
            } message: { recording in
                Text(recording.url.lastPathComponent)
            }
        }
    }

    private func reading(_ title: String, _ value: String?) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(title).font(.caption).foregroundStyle(.secondary)
            Text(value ?? "—").monospacedDigit()
        }
    }

    private func vector(_ value: SIMD3<Double>?) -> String? {
        value.map { [number($0.x), number($0.y), number($0.z)].joined(separator: " / ") }
    }

    private func number(_ value: Double, digits: Int = 2) -> String {
        value.formatted(.number.precision(.fractionLength(digits)))
    }
}

private struct RecordingDetail: View {
    let recording: Recording
    @State private var preview: RecordingPreview?
    @State private var previewError: String?
    @State private var videoPlayer: AVPlayer?
    @AppStorage("app.language") private var appLanguage = "zh-Hans"

    private func text(_ source: String) -> String {
        AppStrings.text(source, language: appLanguage)
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text(recording.url.lastPathComponent).font(.footnote).textSelection(.enabled)
            ShareLink(item: recording.url) {
                Label(text(recording.kind == .video ? "导出或分享视频" : "分享完整记录"),
                      systemImage: "square.and.arrow.up")
            }
            if recording.kind == .video {
                if let videoPlayer {
                    VideoPlayer(player: videoPlayer)
                        .frame(maxWidth: .infinity)
                        .aspectRatio(16 / 9, contentMode: .fit)
                } else if let previewError {
                    Text(previewError).foregroundStyle(.secondary)
                } else {
                    ProgressView()
                }
            } else if let preview {
                if preview.truncated {
                    Text(text("仅预览文件开头的完整行。")).font(.footnote).foregroundStyle(.secondary)
                }
                if preview.text.isEmpty {
                    Text(text("记录内没有数据行")).foregroundStyle(.secondary)
                } else {
                    ScrollView([.vertical, .horizontal]) {
                        Text(verbatim: preview.text)
                            .font(.system(.caption, design: .monospaced))
                            .fixedSize(horizontal: true, vertical: true)
                            .textSelection(.enabled)
                    }
                }
            } else if let previewError {
                Text(previewError).foregroundStyle(.secondary)
            }
            Spacer(minLength: 0)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding()
        .navigationTitle(text("记录预览"))
        .navigationBarTitleDisplayMode(.inline)
        .task {
            if recording.kind == .video {
                videoPlayer = AVPlayer(url: recording.url)
            } else {
                do {
                    preview = try RecordingFiles.preview(recording.url)
                } catch {
                    previewError = text("无法读取记录：") + error.localizedDescription
                }
            }
        }
        .onDisappear { videoPlayer?.pause() }
    }
}
