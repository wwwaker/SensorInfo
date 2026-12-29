import XCTest
@testable import SensorInfoCore

final class SensorRowTests: XCTestCase {
    func testPollingDoesNotReusePreviousSamples() {
        var accelerationTime = SensorSampleTime()
        var gravityTime = SensorSampleTime()
        XCTAssertTrue(accelerationTime.accept(10))
        XCTAssertFalse(accelerationTime.accept(10))
        XCTAssertFalse(accelerationTime.accept(9.99))
        XCTAssertFalse(accelerationTime.accept(.infinity))
        XCTAssertTrue(gravityTime.accept(9.99))
        XCTAssertTrue(accelerationTime.accept(10.02))
    }

    func testLocationOnlyRowLeavesSensorColumnsEmpty() {
        let row = SensorRow(location: LocationReading(
            latitude: 31.2, longitude: 121.5, altitude: nil, accuracy: 4.5, bearing: nil, speed: nil
        ))
        let fields = row.tsv(timestampMillis: 123).dropLast().split(separator: "\t")
        XCTAssertEqual(fields.count, 33)
        XCTAssertEqual(fields.dropFirst().prefix(26).compactMap { Double($0) }, Array(repeating: 0, count: 26))
        XCTAssertEqual(fields.suffix(6).compactMap { Double($0) }, [31.2, 121.5, 0, 4.5, 0, 0])
    }

    func testAndroidColumnOrderAndLineEnding() throws {
        let attitude = try XCTUnwrap(SensorAttitude(gravity: SIMD3(0, 3, 4), magnetic: SIMD3(-8, 0, 0)))
        let row = SensorRow(
            acceleration: SIMD3(1, 2, 3), gyroscope: SIMD3(4, 5, 6), magnetic: SIMD3(7, 8, 9),
            gravity: SIMD3(13, 14, 15), attitude: attitude, pressure: 1013.25,
            location: LocationReading(latitude: 31.2, longitude: 121.5, altitude: 18,
                                      accuracy: 4.5, bearing: 275, speed: 2.5)
        )
        let timestamp: Int64 = 1_767_225_600_123
        let tsv = row.tsv(timestampMillis: timestamp)
        XCTAssertEqual(Array(tsv.utf8.suffix(2)), [13, 10])
        let body = String(tsv.dropLast()) // Swift treats CRLF as one character.
        XCTAssertFalse(body.utf8.contains(13))
        XCTAssertFalse(body.utf8.contains(10))
        let fields = body.split(separator: "\t", omittingEmptySubsequences: false)
        XCTAssertEqual(fields.count, 33)
        XCTAssertEqual(fields.first, "1767225600123")
        let expected: [Double] = [
            1, 2, 3, 4, 5, 6, 7, 8, 9, 90, -36.86989764584402, 0, 13, 14, 15, 1013.25, 0,
            0, 0.8, -0.6, -1, 0, 0, 0, 0.6, 0.8, 31.2, 121.5, 18, 4.5, 275, 2.5
        ]
        for (index, pair) in zip(fields.dropFirst(), expected).enumerated() {
            XCTAssertEqual(try XCTUnwrap(Double(pair.0)), pair.1, accuracy: 1e-10, "Column \(index + 2)")
        }
    }

    func testMissingAndNonFiniteValuesAreZero() {
        let empty = SensorRow().tsv(timestampMillis: 1)
        XCTAssertEqual(empty, "1" + String(repeating: "\t0.0", count: 32) + "\r\n")
        let row = SensorRow(pressure: .infinity, location: LocationReading(
            latitude: .nan, longitude: -73, altitude: nil, accuracy: 3, bearing: nil, speed: nil
        ))
        let fields = row.tsv(timestampMillis: 1).dropLast().split(separator: "\t")
        XCTAssertEqual(fields[16], "0.0")
        XCTAssertEqual(fields.suffix(6).compactMap { Double($0) }, [0, -73, 0, 3, 0, 0])
    }

    func testFlatAndDegenerateAttitudeVectors() throws {
        let gravity = SIMD3(0.0, 0, 9.80665)
        let flat = try XCTUnwrap(SensorAttitude(gravity: gravity, magnetic: SIMD3(0, 50, 0)))
        XCTAssertEqual(flat.east, SIMD3(1, 0, 0))
        XCTAssertEqual(flat.north, SIMD3(0, 1, 0))
        XCTAssertEqual(flat.up, SIMD3(0, 0, 1))
        XCTAssertEqual(flat.angles, .zero)
        XCTAssertNil(SensorAttitude(gravity: gravity, magnetic: SIMD3(0, 0, 50)))
        XCTAssertNil(SensorAttitude(gravity: SIMD3(0, 0, 0.5), magnetic: SIMD3(0, 50, 0)))
    }
}
