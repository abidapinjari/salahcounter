import CoreMotion
import Foundation
import SwiftUI
import WatchKit

/// Phase 8 Feasibility Spike — Standalone watchOS 10+ app for 2-day physical Apple Watch testing
/// across Series 4-8 (watchosArm64 / arm64_32) and Series 9/10/Ultra 2 (watchosDeviceArm64 / arm64).
///
/// Purpose:
/// 1. Validate `WKExtendedRuntimeSession` (`mindfulness` background mode) + `CMMotionManager`
///    at 25 Hz (`-gravity`, `-userAcceleration`, `rotationRate`) over 20-minute wrist-down,
///    floor/Sajda wrist-flip, and notification/call interruption scenarios.
/// 2. Detect any `WKExtendedRuntimeSessionErrorCode.exceededResourceLimits` kills or
///    `> 1.0 s` monotonic sensor gaps and export `:tools:replay`-compatible `.csv` + `.meta.json`.
///
/// NOTE: Drop this file into a fresh watchOS App target in Xcode alongside `Info.plist.template`.
/// Do NOT add watchOS KMP targets until this physical spike meets all pass criteria in
/// `docs/PHASE8_WATCHOS_FEASIBILITY_SPIKE.md`.
@main
struct NamazSpikeWatchApp: App {
    @StateObject private var runner = WatchSpikeRunner()

    var body: some Scene {
        WindowGroup {
            SpikeControlView(runner: runner)
        }
    }
}

enum SpikeScenario: String, CaseIterable, Identifiable {
    case wristDown20m = "wrist_down_20m"
    case floorAndSajda = "floor_sajda_20m"
    case notificationAndCall = "notification_interruption"

    var id: String { rawValue }

    var shortLabel: String {
        switch self {
        case .wristDown20m: return "20m Wrist-Down"
        case .floorAndSajda: return "Floor / Sajda"
        case .notificationAndCall: return "Notif / Call"
        }
    }
}

final class WatchSpikeRunner: NSObject, ObservableObject, WKExtendedRuntimeSessionDelegate {
    @Published var selectedScenario: SpikeScenario = .wristDown20m
    @Published var isRunning: Bool = false
    @Published var elapsedSec: Int = 0
    @Published var sampleCount: Int = 0
    @Published var maxGapMs: Int64 = 0
    @Published var gapsOver1Sec: Int = 0
    @Published var effectiveHz: Double = 0.0
    @Published var statusLine: String = "Ready (25 Hz, -gravity)"
    @Published var lastInvalidationDetail: String = "none"
    @Published var exceededResourceLimits: Bool = false
    @Published var lastExportedSessionId: String?

    private let motionManager = CMMotionManager()
    private let sensorQueue: OperationQueue = {
        let q = OperationQueue()
        q.name = "com.namazcounter.spike.imu"
        q.qualityOfService = .userInitiated
        q.maxConcurrentOperationCount = 1
        return q
    }()

    private var extendedSession: WKExtendedRuntimeSession?
    private var sessionId: String = ""
    private var csvFileHandle: FileHandle?
    private var csvUrl: URL?
    private var metaUrl: URL?

    private var startUptimeSec: TimeInterval = 0
    private var firstMotionTimestampSec: TimeInterval?
    private var lastSampleMs: Int64 = -1
    private var localSampleCount: Int = 0
    private var localMaxGapMs: Int64 = 0
    private var localGapsOver1Sec: Int = 0
    private var batteryStartPct: Int = -1
    private var uiTimer: Timer?

    private let targetHz: Double = 25.0
    private let gravityMetersPerSecSq: Double = 9.80665

    func startSpike() {
        guard !isRunning else { return }
        guard motionManager.isDeviceMotionAvailable else {
            statusLine = "CMDeviceMotion unavailable"
            return
        }

        WKInterfaceDevice.current().isBatteryMonitoringEnabled = true
        let rawBattery = WKInterfaceDevice.current().batteryLevel
        batteryStartPct = rawBattery >= 0 ? Int((rawBattery * 100.0).rounded()) : -1

        sessionId = UUID().uuidString.lowercased()
        startUptimeSec = ProcessInfo.processInfo.systemUptime
        firstMotionTimestampSec = nil
        lastSampleMs = -1
        localSampleCount = 0
        localMaxGapMs = 0
        localGapsOver1Sec = 0
        exceededResourceLimits = false
        lastInvalidationDetail = "none"

        guard openCsvWriter(sessionId: sessionId) else {
            statusLine = "Failed to open CSV file"
            return
        }

        let session = WKExtendedRuntimeSession()
        session.delegate = self
        extendedSession = session
        session.start()

        motionManager.deviceMotionUpdateInterval = 1.0 / targetHz
        motionManager.startDeviceMotionUpdates(using: .xArbitraryZVertical, to: sensorQueue) { [weak self] motion, error in
            guard let self = self else { return }
            if let error = error {
                DispatchQueue.main.async {
                    self.statusLine = "Motion err: \(error.localizedDescription)"
                }
                return
            }
            guard let motion = motion else { return }
            self.handleDeviceMotion(motion)
        }

        isRunning = true
        elapsedSec = 0
        sampleCount = 0
        maxGapMs = 0
        gapsOver1Sec = 0
        effectiveHz = 0
        statusLine = "Running \(selectedScenario.shortLabel)..."

        uiTimer?.invalidate()
        uiTimer = Timer.scheduledTimer(withTimeInterval: 1.0, repeats: true) { [weak self] _ in
            guard let self = self, self.isRunning else { return }
            let elapsed = max(0, Int(ProcessInfo.processInfo.systemUptime - self.startUptimeSec))
            self.elapsedSec = elapsed
            if elapsed > 0 {
                self.effectiveHz = Double(self.sampleCount) / Double(elapsed)
            }
        }
    }

    func stopSpike(reasonLabel: String = "manual_stop") {
        guard isRunning else { return }
        isRunning = false
        uiTimer?.invalidate()
        uiTimer = nil

        motionManager.stopDeviceMotionUpdates()

        if let session = extendedSession, session.state == .running || session.state == .scheduled {
            session.invalidate()
        }
        extendedSession = nil

        // Capture WatchKit device properties and flags on the main thread before flushing on sensorQueue
        let device = WKInterfaceDevice.current()
        let rawEndBattery = device.batteryLevel
        let batteryEndPct = rawEndBattery >= 0 ? Int((rawEndBattery * 100.0).rounded()) : -1
        let deviceModel = device.model
        let systemName = device.systemName
        let systemVersion = device.systemVersion
        let wristLocation = device.wristLocation == .right ? "right" : "left"
        let crownOrientation = device.crownOrientation == .left ? "crown_left" : "crown_right"
        let scenario = selectedScenario
        let hitResourceLimit = exceededResourceLimits
        let durationSec = max(1.0, ProcessInfo.processInfo.systemUptime - startUptimeSec)

        sensorQueue.addOperation { [weak self] in
            self?.finalizeAndWriteMetadata(
                stopReason: reasonLabel,
                scenario: scenario,
                durationSec: durationSec,
                deviceModel: deviceModel,
                systemName: systemName,
                systemVersion: systemVersion,
                wristLocation: wristLocation,
                crownOrientation: crownOrientation,
                batteryEndPct: batteryEndPct,
                hitResourceLimit: hitResourceLimit
            )
        }
    }

    // MARK: - CoreMotion Processing (Dedicated Serial Queue)

    private func handleDeviceMotion(_ motion: CMDeviceMotion) {
        let baseTs: TimeInterval
        if let first = firstMotionTimestampSec {
            baseTs = first
        } else {
            firstMotionTimestampSec = motion.timestamp
            baseTs = motion.timestamp
        }
        let nowMs = Int64(((motion.timestamp - baseTs) * 1000.0).rounded())
        if nowMs < 0 { return }

        if lastSampleMs >= 0 {
            let delta = nowMs - lastSampleMs
            if delta < 0 { return } // Ignore non-monotonic out-of-order sample
            if delta > localMaxGapMs { localMaxGapMs = delta }
            if delta > 1_000 { localGapsOver1Sec += 1 }
        }
        lastSampleMs = nowMs
        localSampleCount += 1

        // Align CoreMotion sign & units to Android TYPE_GRAVITY / TYPE_LINEAR_ACCELERATION (m/s^2):
        // CoreMotion gravity & userAcceleration are in G pointing opposite to Android reaction frame.
        let gx = -motion.gravity.x * gravityMetersPerSecSq
        let gy = -motion.gravity.y * gravityMetersPerSecSq
        let gz = -motion.gravity.z * gravityMetersPerSecSq

        let ax = -motion.userAcceleration.x * gravityMetersPerSecSq
        let ay = -motion.userAcceleration.y * gravityMetersPerSecSq
        let az = -motion.userAcceleration.z * gravityMetersPerSecSq

        let wx = motion.rotationRate.x
        let wy = motion.rotationRate.y
        let wz = motion.rotationRate.z

        let line = String(
            format: "%lld,%.5f,%.5f,%.5f,%.5f,%.5f,%.5f,%.5f,%.5f,%.5f\n",
            nowMs, gx, gy, gz, ax, ay, az, wx, wy, wz
        )
        if let data = line.data(using: .utf8) {
            try? csvFileHandle?.write(contentsOf: data)
        }

        if localSampleCount % 25 == 0 {
            let snapCount = localSampleCount
            let snapMaxGap = localMaxGapMs
            let snapGaps = localGapsOver1Sec
            DispatchQueue.main.async {
                self.sampleCount = snapCount
                self.maxGapMs = snapMaxGap
                self.gapsOver1Sec = snapGaps
            }
        }
    }

    // MARK: - WKExtendedRuntimeSessionDelegate

    func extendedRuntimeSessionDidStart(_ extendedRuntimeSession: WKExtendedRuntimeSession) {
        DispatchQueue.main.async {
            self.statusLine = "Extended session active"
        }
    }

    func extendedRuntimeSessionWillExpire(_ extendedRuntimeSession: WKExtendedRuntimeSession) {
        DispatchQueue.main.async {
            self.statusLine = "Session expiring soon"
        }
    }

    func extendedRuntimeSession(
        _ extendedRuntimeSession: WKExtendedRuntimeSession,
        didInvalidateWith reason: WKExtendedRuntimeSessionInvalidationReason,
        error: Error?
    ) {
        var detail = invalidationReasonName(reason)
        var hitResourceLimit = false

        if let nsErr = error as NSError? {
            detail += " (domain=\(nsErr.domain), code=\(nsErr.code): \(nsErr.localizedDescription))"
            if nsErr.domain == WKExtendedRuntimeSessionErrorDomain,
               nsErr.code == WKExtendedRuntimeSessionErrorCode.exceededResourceLimits.rawValue {
                hitResourceLimit = true
            }
        }

        DispatchQueue.main.async {
            self.lastInvalidationDetail = detail
            if hitResourceLimit {
                self.exceededResourceLimits = true
            }
            if self.isRunning {
                self.stopSpike(reasonLabel: "invalidated_\(detail)")
            }
        }
    }

    // MARK: - File Export (:tools:replay-compatible CSV + meta.json)

    private func openCsvWriter(sessionId: String) -> Bool {
        guard let docs = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask).first else {
            return false
        }
        let dir = docs.appendingPathComponent("watchos_spike_recordings", isDirectory: true)
        do {
            try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
            let csv = dir.appendingPathComponent("\(sessionId).csv")
            let meta = dir.appendingPathComponent("\(sessionId).meta.json")
            let header = "timestamp_ms,gx,gy,gz,ax,ay,az,wx,wy,wz\n"
            try header.write(to: csv, atomically: true, encoding: .utf8)
            csvFileHandle = try FileHandle(forWritingTo: csv)
            try csvFileHandle?.seekToEnd()
            csvUrl = csv
            metaUrl = meta
            return true
        } catch {
            return false
        }
    }

    private func finalizeAndWriteMetadata(
        stopReason: String,
        scenario: SpikeScenario,
        durationSec: TimeInterval,
        deviceModel: String,
        systemName: String,
        systemVersion: String,
        wristLocation: String,
        crownOrientation: String,
        batteryEndPct: Int,
        hitResourceLimit: Bool
    ) {
        try? csvFileHandle?.synchronize()
        try? csvFileHandle?.close()
        csvFileHandle = nil

        let measuredHz = Double(localSampleCount) / durationSec
        let drainPct = (batteryStartPct >= 0 && batteryEndPct >= 0) ? max(0, batteryStartPct - batteryEndPct) : -1
        let drainPer10m = (drainPct >= 0 && durationSec >= 60.0) ? (Double(drainPct) / (durationSec / 600.0)) : -1.0

        let metaDict: [String: Any] = [
            "sessionId": sessionId,
            "participantId": "SPIKE_WATCHOS",
            "prayerId": scenario.rawValue,
            "prayerName": scenario.shortLabel,
            "targetRakats": 4,
            "expectedRakats": 4,
            "wristSide": wristLocation,
            "crownOrientation": crownOrientation,
            "handStyle": "folded_chest",
            "nominalHz": Int(targetHz),
            "spikeTelemetry": [
                "deviceModel": deviceModel,
                "systemName": systemName,
                "systemVersion": systemVersion,
                "scenario": scenario.rawValue,
                "durationSec": Int(durationSec.rounded()),
                "sampleCount": localSampleCount,
                "effectiveHz": (measuredHz * 100.0).rounded() / 100.0,
                "maxGapMs": localMaxGapMs,
                "gapsOver1Sec": localGapsOver1Sec,
                "batteryStartPct": batteryStartPct,
                "batteryEndPct": batteryEndPct,
                "drainPer10MinPct": (drainPer10m * 100.0).rounded() / 100.0,
                "exceededResourceLimits": hitResourceLimit,
                "stopReason": stopReason,
            ],
        ]

        if let metaUrl = metaUrl,
           let jsonData = try? JSONSerialization.data(withJSONObject: metaDict, options: [.prettyPrinted, .sortedKeys]) {
            try? jsonData.write(to: metaUrl, options: .atomic)
        }

        let exportedId = sessionId
        let finalCount = localSampleCount
        let finalGaps = localGapsOver1Sec
        let finalMaxGap = localMaxGapMs
        DispatchQueue.main.async {
            self.sampleCount = finalCount
            self.gapsOver1Sec = finalGaps
            self.maxGapMs = finalMaxGap
            self.effectiveHz = measuredHz
            self.lastExportedSessionId = exportedId
            self.statusLine = "Saved \(exportedId.prefix(8)) (\(finalGaps) gaps>1s)"
        }
    }

    private func invalidationReasonName(_ reason: WKExtendedRuntimeSessionInvalidationReason) -> String {
        switch reason {
        case .none: return "none"
        case .sessionInProgress: return "sessionInProgress"
        case .expired: return "expired"
        case .resignedFrontmost: return "resignedFrontmost"
        case .suppressedBySystem: return "suppressedBySystem"
        case .error: return "error"
        @unknown default: return "unknown(\(reason.rawValue))"
        }
    }
}

struct SpikeControlView: View {
    @ObservedObject var runner: WatchSpikeRunner

    var body: some View {
        ScrollView {
            VStack(spacing: 8) {
                Text("Phase 8 Spike")
                    .font(.headline)
                    .foregroundColor(.cyan)

                if !runner.isRunning {
                    Picker("Scenario", selection: $runner.selectedScenario) {
                        ForEach(SpikeScenario.allCases) { scenario in
                            Text(scenario.shortLabel).tag(scenario)
                        }
                    }
                    .frame(height: 56)

                    Button("Start 25Hz Spike") {
                        runner.startSpike()
                    }
                    .tint(.green)
                } else {
                    Text(formatElapsed(runner.elapsedSec))
                        .font(.system(size: 32, weight: .bold, design: .rounded))
                        .monospacedDigit()

                    Text("\(runner.sampleCount) smp • \(String(format: "%.1f", runner.effectiveHz)) Hz")
                        .font(.caption2)
                        .foregroundColor(.secondary)

                    Text("MaxGap: \(runner.maxGapMs)ms | >1s: \(runner.gapsOver1Sec)")
                        .font(.caption2)
                        .foregroundColor(runner.gapsOver1Sec == 0 ? .green : .orange)

                    Button("Stop & Export") {
                        runner.stopSpike()
                    }
                    .tint(.red)
                }

                Text(runner.statusLine)
                    .font(.footnote)
                    .multilineTextAlignment(.center)
                    .foregroundColor(runner.exceededResourceLimits ? .red : .secondary)

                if runner.exceededResourceLimits {
                    Text("FAIL: exceededResourceLimits")
                        .font(.caption2)
                        .bold()
                        .foregroundColor(.red)
                }
            }
            .padding(.horizontal, 6)
        }
        .background(Color.black)
    }

    private func formatElapsed(_ sec: Int) -> String {
        String(format: "%02d:%02d", sec / 60, sec % 60)
    }
}
