import Foundation

struct SensorSampleTime {
    private var latest: TimeInterval?

    mutating func accept(_ timestamp: TimeInterval) -> Bool {
        guard timestamp.isFinite, latest.map({ timestamp > $0 }) ?? true else { return false }
        latest = timestamp
        return true
    }
}

struct LocationReading {
    var latitude: Double
    var longitude: Double
    var altitude: Double?
    var accuracy: Double
    var bearing: Double?
    var speed: Double?
}

struct SensorRow {
    var acceleration: SIMD3<Double>?
    var gyroscope: SIMD3<Double>?
    var magnetic: SIMD3<Double>?
    var gravity: SIMD3<Double>?
    var attitude: SensorAttitude?
    var pressure: Double?
    var location: LocationReading?

    func tsv(timestampMillis: Int64) -> String {
        func vector(_ value: SIMD3<Double>?) -> [Double] {
            let value = value ?? .zero
            return [value.x, value.y, value.z]
        }

        var fields = vector(acceleration)
        fields += vector(gyroscope)
        fields += vector(magnetic)
        fields += vector(attitude?.angles)
        fields += vector(gravity)
        fields += [pressure ?? 0, 0] // iOS has no public ambient-light reading.
        fields += vector(attitude?.east)
        fields += vector(attitude?.north)
        fields += vector(attitude?.up)
        if let location {
            fields.append(contentsOf: [location.latitude, location.longitude, location.altitude ?? 0,
                                       location.accuracy, location.bearing ?? 0, location.speed ?? 0])
        } else {
            fields.append(contentsOf: repeatElement(0, count: 6))
        }

        return ([String(timestampMillis)] + fields.map { String($0.isFinite ? $0 : 0) })
            .joined(separator: "\t") + "\r\n"
    }
}

struct SensorAttitude {
    let east: SIMD3<Double>
    let north: SIMD3<Double>
    let up: SIMD3<Double>

    var angles: SIMD3<Double> {
        let toDegrees = 180.0 / Double.pi
        return SIMD3(atan2(east.y, north.y), asin(min(1, max(-1, -up.y))), atan2(-up.x, up.z))
            * toDegrees
    }

    init?(gravity: SIMD3<Double>, magnetic: SIMD3<Double>) {
        // Match Android SensorManager's device-to-east/north/up rotation matrix.
        let horizontal = Self.cross(magnetic, gravity)
        let gravityLength = Self.length(gravity)
        let eastLength = Self.length(horizontal)
        guard gravityLength.isFinite, gravityLength >= 0.980665,
              eastLength.isFinite, eastLength >= 0.1 else { return nil }

        up = gravity / gravityLength
        east = horizontal / eastLength
        north = Self.cross(up, east)
    }

    private static func length(_ vector: SIMD3<Double>) -> Double {
        sqrt(vector.x * vector.x + vector.y * vector.y + vector.z * vector.z)
    }

    private static func cross(_ a: SIMD3<Double>, _ b: SIMD3<Double>) -> SIMD3<Double> {
        SIMD3(a.y * b.z - a.z * b.y, a.z * b.x - a.x * b.z, a.x * b.y - a.y * b.x)
    }
}
