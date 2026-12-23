import Foundation

struct Recording: Identifiable {
    let url: URL
    let date: Date
    let size: Int64
    let kind: Kind

    var id: URL { url }

    enum Kind: Equatable {
        case sensor
        case video
    }
}

struct RecordingPreview {
    let text: String
    let truncated: Bool
}

enum RecordingFiles {
    private static let suffix = "_SensorInfo.txt"

    private static func supportDirectory(named name: String) throws -> URL {
        let support = try FileManager.default.url(
            for: .applicationSupportDirectory, in: .userDomainMask,
            appropriateFor: nil, create: true
        )
        let directory = support.appendingPathComponent(name, isDirectory: true)
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        return directory
    }

    private static func directory() throws -> URL {
        try supportDirectory(named: "Recordings")
    }

    private static func videoDirectory() throws -> URL {
        try supportDirectory(named: "Videos")
    }

    static func saveVideo(from temporaryURL: URL) throws -> URL {
        let directory = try videoDirectory()
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.dateFormat = "yyyyMMddHHmmss"
        let fileExtension = temporaryURL.pathExtension.isEmpty ? "mov" : temporaryURL.pathExtension
        let fileName = formatter.string(from: Date()) + "_" + UUID().uuidString + "_SensorInfo." + fileExtension
        let destination = directory.appendingPathComponent(fileName)
        try FileManager.default.copyItem(at: temporaryURL, to: destination)
        return destination
    }

    static func create(at date: Date) throws -> (url: URL, handle: FileHandle) {
        let directory = try directory()
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.dateFormat = "yyyyMMddHHmmss"
        let prefix = formatter.string(from: date)
        var url = directory.appendingPathComponent(prefix + suffix)
        if FileManager.default.fileExists(atPath: url.path) {
            url = directory.appendingPathComponent(prefix + "_" + UUID().uuidString + suffix)
        }
        guard FileManager.default.createFile(atPath: url.path, contents: nil) else {
            throw CocoaError(.fileWriteUnknown)
        }
        do {
            return (url, try FileHandle(forWritingTo: url))
        } catch {
            try? FileManager.default.removeItem(at: url)
            throw error
        }
    }

    static func list(excluding activeURL: URL?) throws -> [Recording] {
        let keys: Set<URLResourceKey> = [.creationDateKey, .contentModificationDateKey, .fileSizeKey, .isRegularFileKey]
        let sensorURLs = try FileManager.default.contentsOfDirectory(
            at: directory(), includingPropertiesForKeys: Array(keys), options: .skipsHiddenFiles
        )
        let videoURLs = try FileManager.default.contentsOfDirectory(
            at: videoDirectory(), includingPropertiesForKeys: Array(keys), options: .skipsHiddenFiles
        )
        let sensorRecordings = try recordings(from: sensorURLs, excluding: activeURL, kind: .sensor) {
            $0.lastPathComponent.hasSuffix(suffix)
        }
        let videoRecordings = try recordings(from: videoURLs, excluding: activeURL, kind: .video) {
            ["mov", "mp4", "m4v"].contains($0.pathExtension.lowercased())
        }
        return (sensorRecordings + videoRecordings).sorted { $0.date > $1.date }
    }

    private static func recordings(
        from urls: [URL], excluding activeURL: URL?, kind: Recording.Kind,
        matching predicate: (URL) -> Bool
    ) throws -> [Recording] {
        let keys: Set<URLResourceKey> = [.creationDateKey, .contentModificationDateKey, .fileSizeKey, .isRegularFileKey]
        return try urls.compactMap { url -> Recording? in
            guard url != activeURL, predicate(url) else { return nil }
            let values = try url.resourceValues(forKeys: keys)
            guard values.isRegularFile == true else { return nil }
            return Recording(url: url, date: values.creationDate ?? values.contentModificationDate ?? .distantPast,
                             size: Int64(values.fileSize ?? 0), kind: kind)
        }
    }

    static func preview(_ url: URL) throws -> RecordingPreview {
        let handle = try FileHandle(forReadingFrom: url)
        defer { try? handle.close() }
        let limit = 16 * 1024
        let data = try handle.read(upToCount: limit + 1) ?? Data()
        guard data.count > limit else {
            return RecordingPreview(text: String(decoding: data, as: UTF8.self), truncated: false)
        }
        let prefix = data.prefix(limit)
        let completeRows = prefix.lastIndex(of: 10).map { prefix.prefix(through: $0) } ?? Data()
        return RecordingPreview(text: String(decoding: completeRows, as: UTF8.self), truncated: true)
    }
}
