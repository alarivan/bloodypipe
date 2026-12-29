import BloodypipeCore
import UIKit

/// The screen, as Brain sees it.
@MainActor protocol Screen: AnyObject {
    func show(_ frame: Frame)
    /// Does once what Blood asked for.
    func run(_ errand: Errand)
}

/// What the frame of the step under way is written into.
nonisolated(unsafe) private var emitted = Data()

@_cdecl("bloodypipe_emit")
func bloodypipeEmit(_ data: UnsafePointer<UInt8>?, _ count: Int) {
    emitted = data.map { Data(bytes: $0, count: count) } ?? Data()
}

/// The app's one brain: runs Blood on a thread of its own, sends the requests it asks for, and hands every frame to the
/// player, the downloads and the screen. It lives as long as the process, with or without a screen.
final class Brain: @unchecked Sendable {
    static let it = Brain()

    private let blood = Worker(name: "blood")
    /// Blood's thread only.
    private var state: UInt64 = 0
    private let folder = URL.applicationSupportDirectory
    let net: URLSession = {
        let how = URLSessionConfiguration.ephemeral
        how.timeoutIntervalForRequest = 20
        // No request is to know of another.
        how.httpShouldSetCookies = false
        how.httpCookieAcceptPolicy = .never
        how.urlCache = nil
        return URLSession(configuration: how)
    }()

    @MainActor private weak var screen: Screen?
    @MainActor private var last: Frame?

    private init() {
        // A new installation is asked for the hand; one that was open before has its folder.
        let new = !FileManager.default.fileExists(atPath: folder.path)
        try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        let lacks = Host.lacks
        // On its thread, before whatever is told later.
        blood.run {
            self.state = bloodypipe_open()
            for (event, text) in [("start", self.read("saved.json")), ("history", self.read("history.json")), ("playlists", self.read("playlists.json")),
                                  ("host", lacks), ("downloads", self.read("downloads.json"))] { self.take(self.event(event, text, ok: new && event == "start"), Data()) }
        }
        tell("locale", Host.locale)
        NotificationCenter.default.addObserver(forName: NSLocale.currentLocaleDidChangeNotification, object: nil, queue: nil) { _ in
            self.tell("locale", Host.locale)
        }
        Network.watch()
    }

    /// Brings back the queue as it was when the app ended: once, and before a link that started the app, which comes
    /// into it.
    func bringBack() {
        blood.run { self.take(self.event("queue_file", self.read("queue.json")), Data()) }
    }

    /// Shows the frames on `screen` from now on.
    @MainActor func watch(_ screen: Screen) {
        self.screen = screen
        if let last { screen.show(last) }
    }

    /// The search shown, for the next start.
    @MainActor var query: String { last?.query ?? "" }
    @MainActor var searches: Bool { last?.searches ?? true }

    /// On Blood's thread, which waits here while the phone was not unlocked since it started: until then no file can be
    /// read, and one taken for empty would be written over.
    private func read(_ name: String) -> String {
        while true {
            do { return String(decoding: try Data(contentsOf: folder.appending(path: name)), as: UTF8.self) } catch {
                guard (error as? CocoaError)?.code == .fileReadNoPermission else { return "" }
                Thread.sleep(forTimeInterval: 1)
            }
        }
    }

    func tell(_ type: String, _ text: String = "", _ id: Int = 0) {
        let bytes = event(type, text, id)
        blood.run { self.take(bytes, Data()) }
    }

    private func event(_ type: String, _ text: String = "", _ id: Int = 0, ok: Bool = false) -> Data {
        // Blood counts days as the phone does.
        // Blood takes no time before 1970, which a phone set wrong can give.
        let now = Date(), utc = Int(now.timeIntervalSince1970)
        let local = max(0, utc + TimeZone.current.secondsFromGMT(for: now))
        // A clock that goes on through the phone's sleep, for the sleep timer.
        let up = clock_gettime_nsec_np(CLOCK_MONOTONIC_RAW) / 1_000_000_000
        return try! JSONSerialization.data(withJSONObject: ["t": type, "text": text, "id": id, "ok": ok, "now": local, "utc": max(0, utc), "up": up] as [String: Any])
    }

    /// On Blood's thread.
    private func take(_ event: Data, _ body: Data) {
        emitted = Data()
        event.withUnsafeBytes { e in
            body.withUnsafeBytes { b in
                _ = bloodypipe_step(state, e.bindMemory(to: UInt8.self).baseAddress, e.count, b.bindMemory(to: UInt8.self).baseAddress, b.count)
            }
        }
        let frame: Frame
        do { frame = try JSONDecoder().decode(Frame.self, from: emitted) } catch { fatalError("a frame that is none: \(error)") }
        for ask in frame.asks { send(ask) }
        // Before it is shown: then the app may be let go, and what is written is all that is known the next time.
        for file in frame.save {
            do { try Data(file.text.utf8).write(to: folder.appending(path: file.name), options: .atomic) } catch { NSLog("%@", "not saved: \(error)") }
        }
        DispatchQueue.main.async { MainActor.assumeIsolated { self.show(frame) } }
    }

    @MainActor private func show(_ frame: Frame) {
        last = frame
        // Files are tidied without a screen, and before anything is fetched under the same number.
        let left = frame.errand.flatMap { Downloads.it.tidy($0) ? nil : $0 }
        Playback.it.follow(frame.playing)
        Downloads.it.follow(frame.fetch)
        screen?.show(frame)
        if !frame.note.isEmpty { say(frame.note) }
        if let left { screen?.run(left) }
    }

    /// Waits until all that was told is done, and written.
    func settle() {
        let done = DispatchSemaphore(value: 0)
        blood.run { done.signal() }
        _ = done.wait(timeout: .now() + 2)
    }

    private func send(_ ask: Ask) {
        var request = URLRequest(url: URL(string: ask.url)!)
        if !ask.agent.isEmpty { request.setValue(ask.agent, forHTTPHeaderField: "User-Agent") }
        if !ask.body.isEmpty {
            request.httpMethod = "POST"
            request.setValue("application/json", forHTTPHeaderField: "Content-Type")
            request.httpBody = Data(ask.body.utf8)
        }
        // Left meanwhile, the app is let finish it.
        let work = Work("ask")
        let task = net.dataTask(with: request) { data, response, _ in
            let ok = (response as? HTTPURLResponse).map { 200..<300 ~= $0.statusCode } ?? false
            let bytes = self.event("answer", "", ask.id, ok: ok)
            self.blood.run {
                self.take(bytes, ok ? data ?? Data() : Data())
                // After the frame is shown, which may have more to do.
                DispatchQueue.main.async { work.end() }
            }
        }
        DispatchQueue.global().asyncAfter(deadline: .now() + .seconds(ask.wait)) { task.resume() }
    }
}

/// What this phone cannot do, or calls otherwise, for Blood to go by.
enum Host {
    /// Asked once, on the main thread; it does not change.
    static let ipad = MainActor.assumeIsolated { UIDevice.current.userInterfaceIdiom == .pad }

    /// The language, and the region set beside it where that is another.
    static var locale: String {
        let tag = Locale.preferredLanguages.first ?? "en-US"
        guard let region = Locale.current.region?.identifier, region.count == 2, !tag.contains("-u-") else { return tag }
        return "\(tag)-u-rg-\(region.lowercased())zzzz"
    }

    static var lacks: String {
        // Faster than double, iOS stops a stream that has no pictures made for it, and YouTube's have none.
        var words = ["iphone", "twice"] + (ipad ? ["ipad"] : [])
        // Before iOS 27 the sound of a stream cannot be reached.
        if #unavailable(iOS 27) { words.append("pitchless") }
        return words.joined(separator: " ")
    }
}

/// Something iOS is asked to let the app finish, when it is left.
final class Work: @unchecked Sendable {
    private let lock = NSLock()
    private var id = UIBackgroundTaskIdentifier.invalid

    init(_ name: String) {
        let id = UIApplication.shared.beginBackgroundTask(withName: name) { self.end() }
        lock.withLock { self.id = id }
    }

    func end() {
        let had = lock.withLock { () -> UIBackgroundTaskIdentifier in
            defer { id = .invalid }
            return id
        }
        if had != .invalid { UIApplication.shared.endBackgroundTask(had) }
    }
}

/// One thread that does what it is given in order. Blood reads deep answers, for which the stack of others is small.
private final class Worker: @unchecked Sendable {
    private let lock = NSCondition()
    private var jobs: [() -> Void] = []

    init(name: String) {
        let thread = Thread { [self] in
            while true {
                lock.lock()
                while jobs.isEmpty { lock.wait() }
                let job = jobs.removeFirst()
                lock.unlock()
                autoreleasepool { job() }
            }
        }
        thread.name = name
        thread.stackSize = 8 << 20
        thread.qualityOfService = .userInitiated
        thread.start()
    }

    func run(_ job: @escaping () -> Void) {
        lock.lock()
        jobs.append(job)
        lock.signal()
        lock.unlock()
    }
}
