import Combine
import CoreLocation
import CoreMotion
import Foundation
import UIKit

struct CaptureSelection {
    var acceleration = true
    var gyroscope = true
    var magnetic = true
    var gravity = true
    var attitude = true
    var pressure = true
    var location = true
}

// The UI, timer, Core Location delegate and altimeter callback all run on the main thread.
final class CaptureController: NSObject, ObservableObject, CLLocationManagerDelegate {
    @Published private(set) var isRecording = false
    @Published private(set) var rowCount = 0
    @Published private(set) var readings = SensorRow()
    @Published private(set) var recordings: [Recording] = []
    @Published private(set) var locationStatus = AppStrings.text("未开始采集")
    @Published private(set) var stoppedInBackground = false
    @Published private(set) var backgroundCaptureActive = false
    @Published private(set) var batteryStatus = AppStrings.text("电池信息不可用")
    @Published var errorMessage: String?

    private let motion = CMMotionManager()
    private let altimeter = CMAltimeter()
    private let location = CLLocationManager()
    private var timer: Timer?
    private var activeFile: (url: URL, handle: FileHandle)?
    private var activeSession: UUID?
    private var bytesWritten: UInt64 = 0
    private var pendingPressure: Double?
    private var latestReadings = SensorRow()
    private var accelerationTime = SensorSampleTime()
    private var gyroscopeTime = SensorSampleTime()
    private var magneticTime = SensorSampleTime()
    private var gravityTime = SensorSampleTime()
    private var lastLocationDate = Date.distantPast
    private var locationStarted = false
    private var backgroundCaptureRequested = false
    private var selection = CaptureSelection()
    private var batteryObservers: [NSObjectProtocol] = []
    private static let accelerationFactor = -9.80665

    override init() {
        super.init()
        location.delegate = self
        location.desiredAccuracy = kCLLocationAccuracyBest
        location.distanceFilter = kCLDistanceFilterNone
        UIDevice.current.isBatteryMonitoringEnabled = true
        batteryObservers = [
            UIDevice.batteryLevelDidChangeNotification,
            UIDevice.batteryStateDidChangeNotification
        ].map { notification in
            NotificationCenter.default.addObserver(
                forName: notification, object: nil, queue: .main
            ) { [weak self] _ in
                self?.refreshBatteryStatus()
            }
        }
        refreshBatteryStatus()
        refreshRecordings()
    }

    deinit {
        batteryObservers.forEach { NotificationCenter.default.removeObserver($0) }
        UIDevice.current.isBatteryMonitoringEnabled = false
    }

    func start(selection: CaptureSelection, sampleRate: Int, continuesInBackground: Bool) {
        guard !isRecording else { return }
        guard selection.acceleration || selection.gyroscope || selection.magnetic
                || selection.gravity || selection.attitude || selection.pressure || selection.location else {
            errorMessage = AppStrings.text("请至少选择一个采集项。")
            return
        }
        let startedAt = Date()
        do {
            activeFile = try RecordingFiles.create(at: startedAt)
        } catch {
            errorMessage = AppStrings.text("无法创建记录文件：") + error.localizedDescription
            return
        }

        let session = UUID()
        activeSession = session
        self.selection = selection
        let sampleRate = [5, 10, 25, 50].contains(sampleRate) ? sampleRate : 25
        backgroundCaptureRequested = selection.location && continuesInBackground
        backgroundCaptureActive = false
        bytesWritten = 0
        rowCount = 0
        pendingPressure = nil
        latestReadings = SensorRow()
        accelerationTime = SensorSampleTime()
        gyroscopeTime = SensorSampleTime()
        magneticTime = SensorSampleTime()
        gravityTime = SensorSampleTime()
        lastLocationDate = startedAt
        readings = SensorRow()
        stoppedInBackground = false
        isRecording = true

        let interval = 1.0 / Double(sampleRate)
        if selection.acceleration && motion.isAccelerometerAvailable {
            motion.accelerometerUpdateInterval = interval
            motion.startAccelerometerUpdates()
        }
        if selection.gyroscope && motion.isGyroAvailable {
            motion.gyroUpdateInterval = interval
            motion.startGyroUpdates()
        }
        if (selection.magnetic || selection.attitude) && motion.isMagnetometerAvailable {
            motion.magnetometerUpdateInterval = interval
            motion.startMagnetometerUpdates()
        }
        if (selection.gravity || selection.attitude) && motion.isDeviceMotionAvailable {
            motion.deviceMotionUpdateInterval = interval
            motion.startDeviceMotionUpdates(using: .xArbitraryZVertical)
        }
        if selection.pressure && CMAltimeter.isRelativeAltitudeAvailable() {
            altimeter.startRelativeAltitudeUpdates(to: .main) { [weak self] data, _ in
                guard let self, self.activeSession == session, let data else { return }
                self.pendingPressure = data.pressure.doubleValue * 10 // kPa to hPa
            }
        }
        if selection.location {
            updateLocationAuthorization()
            if location.authorizationStatus == .notDetermined {
                location.requestWhenInUseAuthorization()
            }
        } else {
            locationStatus = AppStrings.text("本次采集未启用定位")
        }
        if motion.isAccelerometerActive || motion.isGyroActive || motion.isMagnetometerActive
            || motion.isDeviceMotionActive || (selection.pressure && CMAltimeter.isRelativeAltitudeAvailable()) {
            let timer = Timer(timeInterval: interval, target: self, selector: #selector(sampleSensors),
                              userInfo: nil, repeats: true)
            timer.tolerance = 0.004
            RunLoop.main.add(timer, forMode: .common)
            self.timer = timer
        }
    }

    func stop(enteredBackground: Bool = false) {
        guard isRecording else { return }
        do {
            try writeSensorUpdates()
            finishRecording(enteredBackground: enteredBackground)
        } catch {
            failWriting(error, enteredBackground: enteredBackground)
        }
    }

    private func finishRecording(enteredBackground: Bool) {
        timer?.invalidate()
        timer = nil
        activeSession = nil
        motion.stopAccelerometerUpdates()
        motion.stopGyroUpdates()
        motion.stopMagnetometerUpdates()
        motion.stopDeviceMotionUpdates()
        altimeter.stopRelativeAltitudeUpdates()
        location.stopUpdatingLocation()
        location.allowsBackgroundLocationUpdates = false
        location.showsBackgroundLocationIndicator = false
        locationStarted = false
        backgroundCaptureRequested = false
        backgroundCaptureActive = false
        locationStatus = AppStrings.text("已停止定位")
        do {
            try activeFile?.handle.close()
        } catch {
            errorMessage = AppStrings.text("关闭记录文件失败：") + error.localizedDescription
        }
        activeFile = nil
        isRecording = false
        stoppedInBackground = enteredBackground
        refreshRecordings()
    }

    @objc private func sampleSensors() {
        do {
            try writeSensorUpdates()
        } catch {
            failWriting(error)
        }
    }

    private static func newSample<T: CMLogItem>(_ sample: T?, time: inout SensorSampleTime) -> T? {
        guard let sample, time.accept(sample.timestamp) else { return nil }
        return sample
    }

    private func writeSensorUpdates() throws {
        let acceleration = selection.acceleration ? Self.newSample(motion.accelerometerData, time: &accelerationTime).map {
            SIMD3($0.acceleration.x, $0.acceleration.y, $0.acceleration.z) * Self.accelerationFactor
        } : nil
        let gyroscope = selection.gyroscope ? Self.newSample(motion.gyroData, time: &gyroscopeTime).map {
            SIMD3($0.rotationRate.x, $0.rotationRate.y, $0.rotationRate.z)
        } : nil
        let magneticSample = motion.isMagnetometerActive ? motion.magnetometerData : nil
        let gravitySample = motion.isDeviceMotionActive ? motion.deviceMotion : nil
        let newMagnetic = Self.newSample(magneticSample, time: &magneticTime)
        let newGravity = Self.newSample(gravitySample, time: &gravityTime)
        let magnetic = selection.magnetic ? newMagnetic.map {
            SIMD3($0.magneticField.x, $0.magneticField.y, $0.magneticField.z)
        } : nil
        let gravity = selection.gravity ? newGravity.map {
            SIMD3($0.gravity.x, $0.gravity.y, $0.gravity.z) * Self.accelerationFactor
        } : nil
        var attitude: SensorAttitude?
        if selection.attitude, newGravity != nil || newMagnetic != nil,
           let g = gravitySample?.gravity, let m = magneticSample?.magneticField {
            attitude = SensorAttitude(gravity: SIMD3(g.x, g.y, g.z) * Self.accelerationFactor,
                                      magnetic: SIMD3(m.x, m.y, m.z))
        }
        let pressure = pendingPressure
        pendingPressure = nil
        guard acceleration != nil || gyroscope != nil || magnetic != nil || gravity != nil
                || attitude != nil || pressure != nil else { return }

        latestReadings.acceleration = acceleration ?? latestReadings.acceleration
        latestReadings.gyroscope = gyroscope ?? latestReadings.gyroscope
        latestReadings.magnetic = magnetic ?? latestReadings.magnetic
        latestReadings.gravity = gravity ?? latestReadings.gravity
        latestReadings.attitude = attitude ?? latestReadings.attitude
        latestReadings.pressure = pressure ?? latestReadings.pressure
        try append(SensorRow(acceleration: acceleration, gyroscope: gyroscope, magnetic: magnetic,
                             gravity: gravity, attitude: latestReadings.attitude, pressure: pressure))
        if rowCount == 1 || rowCount.isMultiple(of: 5) { readings = latestReadings }
    }

    private func append(_ row: SensorRow) throws {
        guard let handle = activeFile?.handle else { return }
        let timestamp = Date().timeIntervalSince1970
        let data = Data(row.tsv(timestampMillis: Int64(timestamp * 1000)).utf8)
        try handle.write(contentsOf: data)
        bytesWritten += UInt64(data.count)
        rowCount += 1
    }

    private func failWriting(_ error: Error, enteredBackground: Bool = false) {
        try? activeFile?.handle.truncate(atOffset: bytesWritten)
        finishRecording(enteredBackground: enteredBackground)
        errorMessage = AppStrings.text("写入记录失败，采集已停止：") + error.localizedDescription
    }

    func refreshRecordings() {
        do {
            recordings = try RecordingFiles.list(excluding: activeFile?.url)
        } catch {
            errorMessage = AppStrings.text("无法读取记录列表：") + error.localizedDescription
        }
    }

    func delete(_ recording: Recording) {
        guard recording.url != activeFile?.url else { return }
        do {
            try FileManager.default.removeItem(at: recording.url)
            refreshRecordings()
        } catch {
            errorMessage = AppStrings.text("无法删除记录：") + error.localizedDescription
        }
    }

    func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        guard isRecording else { return }
        updateLocationAuthorization()
    }

    private func updateLocationAuthorization() {
        switch location.authorizationStatus {
        case .authorizedWhenInUse, .authorizedAlways:
            guard !locationStarted else { return }
            location.allowsBackgroundLocationUpdates = backgroundCaptureRequested
            location.showsBackgroundLocationIndicator = backgroundCaptureRequested
            location.pausesLocationUpdatesAutomatically = !backgroundCaptureRequested
            backgroundCaptureActive = backgroundCaptureRequested
            locationStatus = AppStrings.text("等待定位")
            locationStarted = true
            location.startUpdatingLocation()
        case .notDetermined:
            locationStatus = AppStrings.text("等待定位授权")
        case .denied, .restricted:
            location.stopUpdatingLocation()
            locationStarted = false
            backgroundCaptureActive = false
            latestReadings.location = nil
            readings.location = nil
            lastLocationDate = Date()
            locationStatus = AppStrings.text("未获得定位权限，可在系统设置中开启")
        @unknown default:
            locationStatus = AppStrings.text("定位不可用")
        }
    }

    func locationManager(_ manager: CLLocationManager, didUpdateLocations locations: [CLLocation]) {
        guard isRecording, locationStarted else { return }
        let previousFixDate = lastLocationDate
        let oldestFixDate = Date().addingTimeInterval(-15)
        do {
            for fix in locations where fix.horizontalAccuracy >= 0 && fix.timestamp >= oldestFixDate {
                guard fix.timestamp > lastLocationDate else { continue }
                lastLocationDate = fix.timestamp
                let reading = LocationReading(
                    latitude: fix.coordinate.latitude, longitude: fix.coordinate.longitude,
                    altitude: fix.verticalAccuracy >= 0 ? fix.altitude : nil, accuracy: fix.horizontalAccuracy,
                    bearing: fix.course >= 0 ? fix.course : nil, speed: fix.speed >= 0 ? fix.speed : nil
                )
                try append(SensorRow(location: reading))
                latestReadings.location = reading
            }
        } catch {
            failWriting(error)
            return
        }
        guard lastLocationDate > previousFixDate else { return }
        readings = latestReadings
        locationStatus = AppStrings.text(
            manager.accuracyAuthorization == .fullAccuracy ? "已定位" : "已定位（大致位置）"
        )
    }

    func locationManager(_ manager: CLLocationManager, didFailWithError error: Error) {
        guard isRecording, locationStarted else { return }
        locationStatus = AppStrings.text(
            latestReadings.location == nil ? "暂未获取定位" : "暂未更新定位，沿用最近一次读数"
        )
    }

    private func refreshBatteryStatus() {
        let device = UIDevice.current
        guard device.batteryLevel >= 0 else {
            batteryStatus = AppStrings.text("电池信息不可用")
            return
        }
        let level = Int((device.batteryLevel * 100).rounded())
        let state: String
        switch device.batteryState {
        case .charging: state = AppStrings.text(" · 充电中")
        case .full: state = AppStrings.text(" · 已充满")
        case .unplugged: state = AppStrings.text(" · 未充电")
        case .unknown: state = ""
        @unknown default: state = ""
        }
        batteryStatus = "\(level)%\(state)"
    }
}
