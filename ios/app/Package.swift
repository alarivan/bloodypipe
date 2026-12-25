// swift-tools-version: 6.0
import PackageDescription

let package = Package(
    name: "Bloodypipe",
    platforms: [.iOS(.v17)],
    products: [
        .library(name: "Bloodypipe", targets: ["Bloodypipe"]),
        .library(name: "BloodypipeShare", targets: ["BloodypipeShare"]),
    ],
    targets: [
        // `../build.sh` makes it of `bloodypipe.ios`.
        .binaryTarget(name: "BloodypipeCore", path: "BloodypipeCore.xcframework"),
        .target(name: "Bloodypipe", dependencies: ["BloodypipeCore"], resources: [.process("LaunchScreen.storyboard")]),
        .target(name: "BloodypipeShare"),
    ],
    swiftLanguageModes: [.v5]
)
