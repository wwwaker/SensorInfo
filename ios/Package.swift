// swift-tools-version: 5.9
import PackageDescription

// xtool builds the same sources as the Xcode target. Host tests only need the core.
let package: Package
if Context.environment["SENSORINFO_BUILD_IOS_APP"] == "1" {
    package = Package(
        name: "SensorInfo",
        platforms: [.iOS(.v16)],
        products: [.library(name: "SensorInfo", targets: ["SensorInfo"])],
        targets: [
            .target(
                name: "SensorInfo",
                path: ".",
                exclude: ["SensorInfo/Info.plist", "SensorInfo.xcodeproj", "Tests", "xtool.yml"],
                sources: ["SensorInfo", "Sources/SensorInfoCore"]
            )
        ]
    )
} else {
    package = Package(
        name: "SensorInfoCore",
        targets: [
            .target(name: "SensorInfoCore"),
            .testTarget(name: "SensorInfoCoreTests", dependencies: ["SensorInfoCore"])
        ]
    )
}
