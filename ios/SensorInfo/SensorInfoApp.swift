import SwiftUI

@main
struct SensorInfoApp: App {
    @Environment(\.scenePhase) private var scenePhase
    @StateObject private var capture = CaptureController()

    var body: some Scene {
        WindowGroup {
            CaptureView(capture: capture)
                .onChange(of: scenePhase) { phase in
                    // Permission prompts also make the scene inactive. Stop only in the background.
                    if phase == .background { capture.stop(enteredBackground: true) }
                }
        }
    }
}

private struct CaptureView: View {
    @ObservedObject var capture: CaptureController
    @State private var recordingToDelete: Recording?

    var body: some View {
        NavigationStack {
            List {
                Section("前台采集") {
                    LabeledContent("状态", value: capture.isRecording ? "采集中" : "已停止")
                    LabeledContent("本次记录行数", value: capture.rowCount.formatted())
                    if capture.stoppedInBackground {
                        Text("应用进入后台，记录已结束。").foregroundStyle(.secondary)
                    }
                    Button {
                        if capture.isRecording { capture.stop() } else { capture.start() }
                    } label: {
                        Label(capture.isRecording ? "停止采集" : "开始采集",
                              systemImage: capture.isRecording ? "stop.circle" : "record.circle")
                    }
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
                                Text(recording.date.formatted(date: .abbreviated, time: .standard))
                                Text(ByteCountFormatter.string(fromByteCount: recording.size, countStyle: .file))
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

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text(recording.url.lastPathComponent).font(.footnote).textSelection(.enabled)
            ShareLink(item: recording.url) { Label("分享完整记录", systemImage: "square.and.arrow.up") }
            if let preview {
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
            do {
                preview = try RecordingFiles.preview(recording.url)
            } catch {
                previewError = "无法读取记录：" + error.localizedDescription
            }
        }
    }
}
