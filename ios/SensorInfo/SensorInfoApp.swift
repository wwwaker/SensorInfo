import AVKit
import SwiftUI
import UIKit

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

    var body: some View {
        NavigationStack {
            List {
                Section("采集") {
                    LabeledContent("状态", value: capture.isRecording ? "采集中" : "已停止")
                    LabeledContent("本次记录行数", value: capture.rowCount.formatted())
                    LabeledContent("电池", value: capture.batteryStatus)
                    if capture.backgroundCaptureActive {
                        Label("后台定位采集已启用", systemImage: "location.fill")
                            .font(.footnote).foregroundStyle(.secondary)
                    }
                    if capture.stoppedInBackground {
                        Text("应用进入后台，记录已结束。").foregroundStyle(.secondary)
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
                        Label(capture.isRecording ? "停止采集" : "开始采集",
                              systemImage: capture.isRecording ? "stop.circle" : "record.circle")
                    }
                }
                Section("采集设置 · 下次开始时生效") {
                    Picker("采样频率", selection: $sampleRate) {
                        ForEach([5, 10, 25, 50], id: \.self) { rate in
                            Text("\(rate) Hz").tag(rate)
                        }
                    }
                    Toggle("加速度", isOn: $recordsAcceleration)
                    Toggle("陀螺仪", isOn: $recordsGyroscope)
                    Toggle("磁场", isOn: $recordsMagnetic)
                    Toggle("重力", isOn: $recordsGravity)
                    Toggle("姿态角", isOn: $recordsAttitude)
                    Toggle("气压", isOn: $recordsPressure)
                    Toggle("定位", isOn: $recordsLocation)
                    Toggle("进入后台后继续采集", isOn: $recordsInBackground)
                        .disabled(!recordsLocation)
                    Text("后台采集依赖定位权限和系统后台定位服务，状态栏会显示定位指示。停止采集或关闭定位后，记录结束。")
                        .font(.footnote).foregroundStyle(.secondary)
                }
                Section("录像") {
                    if CameraCaptureView.isAvailable {
                        Button {
                            cameraPresented = true
                        } label: {
                            Label("录制视频", systemImage: "video")
                        }
                    } else {
                        Text("此设备没有可用的摄像头").foregroundStyle(.secondary)
                    }
                }
                Section("平台可用性") {
                    Text("iOS 不提供通用的环境光、环境温度传感器和周边 Wi‑Fi 扫描接口。对应列仍按兼容格式写入，当前填零或不生成 Wi‑Fi 文件。")
                        .font(.footnote).foregroundStyle(.secondary)
                }
                Section("关于") {
                    LabeledContent("版本", value: "v\(Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "1.1")")
                }
                Section {
                    let row = capture.readings
                    reading("加速度 · m/s²", vector(row.acceleration))
                    reading("陀螺仪 · rad/s", vector(row.gyroscope))
                    reading("磁场 · µT", vector(row.magnetic))
                    reading("重力 · m/s²", vector(row.gravity))
                    reading("方位 / 俯仰 / 横滚 · °", vector(row.attitude?.angles))
                    reading("气压 · hPa", row.pressure.map { number($0) })
                    reading("纬度 / 经度", row.location.map { number($0.latitude, digits: 6) + " / " + number($0.longitude, digits: 6) })
                    reading("定位精度 · m", row.location.map { number($0.accuracy) })
                    Text(capture.locationStatus).font(.footnote).foregroundStyle(.secondary)
                } header: {
                    Text("传感器与定位")
                }
                Section("本机记录") {
                    if capture.recordings.isEmpty {
                        Text("暂无已完成的记录").foregroundStyle(.secondary)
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
                            Button("删除", role: .destructive) { recordingToDelete = recording }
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
                        capture.errorMessage = "保存录像失败：" + error.localizedDescription
                    }
                }
                .ignoresSafeArea()
            }
            .alert("记录错误", isPresented: Binding(
                get: { capture.errorMessage != nil },
                set: { if !$0 { capture.errorMessage = nil } }
            )) {
                Button("关闭", role: .cancel) { capture.errorMessage = nil }
            } message: {
                Text(capture.errorMessage ?? "")
            }
            .confirmationDialog("删除这份记录？", isPresented: Binding(
                get: { recordingToDelete != nil },
                set: { if !$0 { recordingToDelete = nil } }
            ), titleVisibility: .visible, presenting: recordingToDelete) { recording in
                Button("删除", role: .destructive) { capture.delete(recording) }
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

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text(recording.url.lastPathComponent).font(.footnote).textSelection(.enabled)
            ShareLink(item: recording.url) {
                Label(recording.kind == .video ? "导出或分享视频" : "分享完整记录",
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
                    Text("仅预览文件开头的完整行。").font(.footnote).foregroundStyle(.secondary)
                }
                if preview.text.isEmpty {
                    Text("记录内没有数据行").foregroundStyle(.secondary)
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
        .navigationTitle("记录预览")
        .navigationBarTitleDisplayMode(.inline)
        .task {
            if recording.kind == .video {
                videoPlayer = AVPlayer(url: recording.url)
            } else {
                do {
                    preview = try RecordingFiles.preview(recording.url)
                } catch {
                    previewError = "无法读取记录：" + error.localizedDescription
                }
            }
        }
        .onDisappear { videoPlayer?.pause() }
    }
}
