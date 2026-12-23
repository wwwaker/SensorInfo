import Combine
import CoreLocation
import CoreMotion
import Foundation

// The UI, timer, Core Location delegate and altimeter callback all run on the main thread.
final class CaptureController: NSObject, ObservableObject, CLLocationManagerDelegate {
    @Published private(set) var isRecording = false
    @Published private(set) var rowCount = 0
    @Published private(set) var readings = SensorRow()
    @Published private(set) var recordings: [Recording] = []
    @Published private(set) var locationStatus = "未开始采集"
    @Published private(set) var stoppedInBackground = false
    @Published var errorMessage: String?

    private let motion = CMMotionManager()
    private let altimeter = CMAltimeter()
    private let location = CLLocationManager()
    private var timer: Timer?
    private var activeFile: (url: URL, handle: FileHandle)?
    private var activeSession: UUID?
    private var bytesWritten: UInt64 = 0
    private var pressure: Double?
    private var latestLocation: LocationReading?
    private var lastLocationDate: Date?
    private var locationStarted = false
    private static let interval = 1.0 / 25.0
    private static let accelerationFactor = -9.80665

    override init() {
        super.init()
        location.delegate = self
        location.desiredAccuracy = kCLLocationAccuracyBest
        location.distanceFilter = kCLDistanceFilterNone
        refreshRecordings()
    }

    func start() {
        guard !isRecording else { return }
        do {
            activeFile = try RecordingFiles.create(at: Date())
        } catch {
            errorMessage = "无法创建记录文件：" + error.localizedDescription
            return
        }

        let session = UUID()
        activeSession = session
        bytesWritten = 0
        rowCount = 0
        pressure = nil
        latestLocation = nil
        lastLocationDate = nil
        readings = SensorRow()
        stoppedInBackground = false
        isRecording = true

        if motion.isAccelerometerAvailable {
            motion.accelerometerUpdateInterval = Self.interval
            motion.startAccelerometerUpdates()
        }
        if motion.isGyroAvailable {
            motion.gyroUpdateInterval = Self.interval
            motion.startGyroUpdates()
        }
        if motion.isMagnetometerAvailable {
            motion.magnetometerUpdateInterval = Self.interval
            motion.startMagnetometerUpdates()
        }
        if motion.isDeviceMotionAvailable {
            motion.deviceMotionUpdateInterval = Self.interval
            motion.startDeviceMotionUpdates(using: .xArbitraryZVertical)
        }
        if CMAltimeter.isRelativeAltitudeAvailable() {
            altimeter.startRelativeAltitudeUpdates(to: .main) { [weak self] data, _ in
                guard let self, self.activeSession == session else { return }
                self.pressure = data.map { $0.pressure.doubleValue * 10 } // kPa to hPa
            }
        }
        updateLocationAuthorization()
        if location.authorizationStatus == .notDetermined {
            location.requestWhenInUseAuthorization()
        }
        let timer = Timer(timeInterval: Self.interval, target: self, selector: #selector(writeRow),
                          userInfo: nil, repeats: true)
        timer.tolerance = 0.004
        RunLoop.main.add(timer, forMode: .common)
        self.timer = timer
    }

    func stop(enteredBackground: Bool = false) {
        guard isRecording else { return }
        timer?.invalidate()
        timer = nil
        activeSession = nil
        motion.stopAccelerometerUpdates()
        motion.stopGyroUpdates()
        motion.stopMagnetometerUpdates()
        motion.stopDeviceMotionUpdates()
        altimeter.stopRelativeAltitudeUpdates()
        location.stopUpdatingLocation()
        locationStarted = false
        locationStatus = "已停止定位"
        do {
            try activeFile?.handle.close()
        } catch {
            errorMessage = "关闭记录文件失败：" + error.localizedDescription
        }
        activeFile = nil
        isRecording = false
        stoppedInBackground = enteredBackground
        refreshRecordings()
    }

    @objc private func writeRow() {
        guard let handle = activeFile?.handle else { return }
        let timestamp = Date().timeIntervalSince1970
        let acceleration = motion.accelerometerData.map {
            SIMD3($0.acceleration.x, $0.acceleration.y, $0.acceleration.z) * Self.accelerationFactor
        }
        let gravity = motion.deviceMotion.map {
            SIMD3($0.gravity.x, $0.gravity.y, $0.gravity.z) * Self.accelerationFactor
        }
        let gyro = motion.gyroData.map {
            SIMD3($0.rotationRate.x, $0.rotationRate.y, $0.rotationRate.z)
        }
        let magnetic = motion.magnetometerData.map {
            SIMD3($0.magneticField.x, $0.magneticField.y, $0.magneticField.z)
        }
        let attitude = gravity.flatMap { gravity in
            magnetic.flatMap { SensorAttitude(gravity: gravity, magnetic: $0) }
        }
        let row = SensorRow(acceleration: acceleration, gyroscope: gyro, magnetic: magnetic,
                            gravity: gravity, attitude: attitude, pressure: pressure, location: latestLocation)
        let data = Data(row.tsv(timestampMillis: Int64(timestamp * 1000)).utf8)
        do {
            try handle.write(contentsOf: data)
            bytesWritten += UInt64(data.count)
            rowCount += 1
            if rowCount == 1 || rowCount.isMultiple(of: 5) { readings = row }
        } catch {
            try? handle.truncate(atOffset: bytesWritten)
            stop()
            errorMessage = "写入记录失败，采集已停止：" + error.localizedDescription
        }
    }

    func refreshRecordings() {
        do {
            recordings = try RecordingFiles.list(excluding: activeFile?.url)
        } catch {
            errorMessage = "无法读取记录列表：" + error.localizedDescription
        }
    }

    func delete(_ recording: Recording) {
        guard recording.url != activeFile?.url else { return }
        do {
            try FileManager.default.removeItem(at: recording.url)
            refreshRecordings()
        } catch {
            errorMessage = "无法删除记录：" + error.localizedDescription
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
            locationStatus = "等待定位"
            locationStarted = true
            location.startUpdatingLocation()
        case .notDetermined:
            locationStatus = "等待定位授权"
        case .denied, .restricted:
            location.stopUpdatingLocation()
            locationStarted = false
            latestLocation = nil
            lastLocationDate = nil
            locationStatus = "未获得定位权限，可在系统设置中开启"
        @unknown default:
            locationStatus = "定位不可用"
        }
    }

    func locationManager(_ manager: CLLocationManager, didUpdateLocations locations: [CLLocation]) {
        guard isRecording, locationStarted,
              let fix = locations.last(where: { $0.horizontalAccuracy >= 0 }),
              Date().timeIntervalSince(fix.timestamp) <= 15,
              lastLocationDate.map({ fix.timestamp >= $0 }) ?? true else { return }
        lastLocationDate = fix.timestamp
        latestLocation = LocationReading(
            latitude: fix.coordinate.latitude, longitude: fix.coordinate.longitude,
            altitude: fix.verticalAccuracy >= 0 ? fix.altitude : nil, accuracy: fix.horizontalAccuracy,
            bearing: fix.course >= 0 ? fix.course : nil, speed: fix.speed >= 0 ? fix.speed : nil
        )
        locationStatus = manager.accuracyAuthorization == .fullAccuracy ? "已定位" : "已定位（大致位置）"
    }

    func locationManager(_ manager: CLLocationManager, didFailWithError error: Error) {
        guard isRecording, locationStarted else { return }
        locationStatus = latestLocation == nil ? "暂未获取定位" : "暂未更新定位，沿用最近一次读数"
    }
}
