import UIKit
import UserNotifications

/// Fetches what Blood says is being downloaded, with or without the app: iOS itself fetches the ranges, all asked for at
/// once, and starts the app again when they are here. Each range is a file under a name that says what it is of, so
/// whatever is there already is never fetched twice, whoever asked for it.
///
/// shortcut: one download at a time is handed to iOS, so with the phone locked the next of several may take its time to
/// begin; hand over the ones that wait as well if that matters.
@MainActor final class Downloads: NSObject, URLSessionDownloadDelegate {
    static let it = Downloads()
    /// A larger range is sent at a trickle.
    nonisolated static let range: Int64 = 8 << 20
    /// How often a range is asked for again before it is given up.
    private static let tries = 5
    /// How many ranges iOS has at once, 3.2 GB: with thousands it takes seconds to stop and to go on. When all are
    /// here it starts the app, which asks for more.
    private static let most = 400

    nonisolated static let folder = URL.applicationSupportDirectory.appending(path: "coming")
    private var net: URLSession!
    private var fetch: Fetch?
    /// What is fetched now, so that how far it is does not count as something else.
    private var doing = ""
    /// Whose ranges iOS may go on with, and whether where data costs.
    private var rule: String?
    /// What was given up last: Blood says it once more before it has heard of that.
    private var spent = ""
    /// The ranges of it, in order and by name, and which of them are here.
    private var all: [Piece] = []
    private var pieces: [String: Piece] = [:]
    private var here: Set<String> = []
    private var agent = ""
    /// The ranges iOS is fetching, by name, how much of each came, and how often each failed.
    private var tasks: [String: URLSessionDownloadTask] = [:]
    private var came: [String: Int64] = [:]
    private var failed: [String: Int] = [:]
    /// Downloads cancelled or deleted: what of them is still on its way is not kept.
    private var gone: Set<String> = []
    private var told = 0.0
    private var joining: Task<Void, Never>?
    /// One called off, which may still be at its files.
    private var ending: Task<Void, Never>?
    private var turn = 0
    private var work = UIBackgroundTaskIdentifier.invalid
    private var done: (() -> Void)?
    private var delivered = false
    /// Whether iOS has said what it is fetching since the app last ran.
    private var ready = false
    /// Whether Blood has said what is coming; before that it has nothing to be fetched, which is no reason to stop.
    private var known = false

    private override init() {
        super.init()
        try? FileManager.default.createDirectory(at: Downloads.folder, withIntermediateDirectories: true)
        // They can be had again, and would fill the user's iCloud.
        for var big in [Downloads.folder, .documentsDirectory] {
            var how = URLResourceValues()
            how.isExcludedFromBackup = true
            try? big.setResourceValues(how)
        }
        let how = URLSessionConfiguration.background(withIdentifier: "app.bloodypipe.downloads")
        how.sessionSendsLaunchEvents = true
        how.httpMaximumConnectionsPerHost = 3
        how.httpShouldSetCookies = false
        how.timeoutIntervalForResource = 24 * 3600
        net = URLSession(configuration: how, delegate: self, delegateQueue: .main)
        net.getAllTasks { all in
            main {
                for case let task as URLSessionDownloadTask in all { if let name = task.taskDescription { self.tasks[name] = task } }
                self.ready = true
                self.follow(self.fetch)
            }
        }
    }

    /// iOS started the app because all it was fetching is here.
    func woken(_ done: @escaping () -> Void) {
        self.done?()
        self.done = done
        delivered = false
        hold()
    }

    /// A range of a stream: "id-itag-size-number"; a stream of another size is another stream.
    private struct Piece {
        let part: Part
        let stream: String
        let number: Int64
        let name: String

        var file: URL { Downloads.folder.appending(path: name) }
        var from: Int64 { number * Downloads.range }
        var size: Int64 { part.size == 0 ? 0 : min(Downloads.range, part.size - from) }
        var isHere: Bool {
            guard let had = (try? FileManager.default.attributesOfItem(atPath: file.path))?[.size] as? Int64 else { return false }
            return size == 0 ? had > 0 : had == size
        }
    }

    private static func pieces(_ fetch: Fetch) -> [Piece] {
        fetch.parts.flatMap { part in
            let stream = "\(fetch.id)-\(part.itag)-\(part.size)"
            return (0..<max(1, (part.size + range - 1) / range)).map { Piece(part: part, stream: stream, number: $0, name: "\(stream)-\($0)") }
        }
    }

    // MARK: What Blood says

    func follow(_ fetch: Fetch?) {
        self.fetch = fetch
        guard ready, known else { return }
        defer { rest() }
        let id = fetch.map { $0.id != 0 ? $0.id : $0.next } ?? 0
        // Which network a request may go over is settled when it is made: the others are asked for anew.
        let rule = "\(id) \(fetch?.free == true)", ruled = rule != self.rule
        self.rule = rule
        if ruled { stop { name in !name.hasPrefix("\(id)-") || tasks[name]?.originalRequest?.allowsExpensiveNetworkAccess == fetch?.free } }
        guard let fetch, !fetch.parts.isEmpty else {
            // While it waits for its addresses or a network, what is under way goes on: iOS waits for one by itself.
            if id == 0 || !doing.hasPrefix("\(id) ") {
                halt()
                doing = ""
            } else if ruled, fetch?.id == 0 {
                // iOS is to wait for the network that may be used now. With an id, new addresses are on their way.
                more()
            }
            spent = ""
            return
        }
        let want = "\(id) \(fetch.parts.map(\.url)) \(fetch.name) \(fetch.folder)"
        guard want != spent, want != doing || ruled else { return }
        spent = ""
        if want != doing {
            halt()
            doing = want
            agent = fetch.agent
            // An id can come again, after the clock was set back.
            gone.remove(String(id))
            failed = [:]
            came = [:]
            all = Downloads.pieces(fetch)
            pieces = Dictionary(uniqueKeysWithValues: all.map { ($0.name, $0) })
            here = Set(all.filter(\.isHere).map(\.name))
            // Streams of another size, and what a file half made has left.
            for name in Downloads.names where name.hasPrefix("\(id)-") && pieces[name] == nil { try? FileManager.default.removeItem(at: Downloads.folder.appending(path: name)) }
            stop { pieces[$0] == nil }
            Pictures.keep(fetch.image)
        }
        let missing = all.filter { !here.contains($0.name) }
        // Room for what is missing, the streams made whole, and the file made of them.
        let size = all.map(\.size).reduce(0, +), left = missing.map(\.size).reduce(0, +)
        if !missing.isEmpty, room < left + 2 * size { fail("space"); return }
        more()
        tell(true)
        if missing.isEmpty { join() }
    }

    private static var names: [String] { (try? FileManager.default.contentsOfDirectory(atPath: folder.path)) ?? [] }

    /// Calls the joining off.
    private func halt() {
        turn += 1
        joining?.cancel()
        ending = joining ?? ending
        joining = nil
    }

    private var room: Int64 {
        (try? Downloads.folder.resourceValues(forKeys: [.volumeAvailableCapacityForImportantUsageKey]).volumeAvailableCapacityForImportantUsage) ?? .max
    }

    private func more() {
        for piece in all where tasks[piece.name] == nil && !here.contains(piece.name) {
            guard tasks.count < Downloads.most else { return }
            ask(piece)
        }
    }

    private func ask(_ piece: Piece, after seconds: Double = 0) {
        guard let fetch, let url = URL(string: piece.part.url) else { return }
        var request = URLRequest(url: url)
        request.setValue(agent, forHTTPHeaderField: "User-Agent")
        if piece.size > 0 { request.setValue("bytes=\(piece.from)-\(piece.from + piece.size - 1)", forHTTPHeaderField: "Range") }
        // Blood cannot watch the network while the app is away.
        request.allowsExpensiveNetworkAccess = !fetch.free
        request.allowsConstrainedNetworkAccess = !fetch.free
        let task = net.downloadTask(with: request)
        task.taskDescription = piece.name
        if seconds > 0 { task.earliestBeginDate = Date(timeIntervalSinceNow: seconds) }
        tasks[piece.name] = task
        task.resume()
    }

    /// Does an errand that needs no screen; false for the others.
    func tidy(_ errand: Errand) -> Bool {
        switch errand.what {
        case "delete":
            gone.insert(String(errand.id))
            drop { $0.hasPrefix("\(errand.id)-") }
            if !errand.uri.isEmpty { Store.delete(errand.uri) }
            if !errand.image.isEmpty { Pictures.drop(errand.image) }
        case "sweep":
            // Of what is not coming any more: the app may have ended before it went.
            known = true
            let keep = Set(errand.ids.map(String.init))
            drop { !keep.contains(String($0.prefix { $0 != "-" })) }
        default: return false
        }
        return true
    }

    private func drop(_ which: (String) -> Bool) {
        for name in Downloads.names where which(name) {
            here.remove(name)
            try? FileManager.default.removeItem(at: Downloads.folder.appending(path: name))
        }
        stop(which)
    }

    /// The last asked for first: in place of one that is stopped iOS begins the next at once.
    private func stop(_ which: (String) -> Bool) {
        for (name, task) in tasks.filter({ which($0.key) }).sorted(by: { $0.value.taskIdentifier > $1.value.taskIdentifier }) {
            task.cancel()
            tasks[name] = nil
            came[name] = nil
        }
    }

    // MARK: What came

    nonisolated func urlSession(_ s: URLSession, downloadTask task: URLSessionDownloadTask, didWriteData n: Int64, totalBytesWritten all: Int64, totalBytesExpectedToWrite of: Int64) {
        main {
            guard let name = task.taskDescription, self.tasks[name] === task else { return }
            self.came[name] = all
            self.tell(false)
        }
    }

    nonisolated func urlSession(_ s: URLSession, downloadTask task: URLSessionDownloadTask, didFinishDownloadingTo file: URL) {
        // The file is gone when this returns.
        guard let name = task.taskDescription, let code = (task.response as? HTTPURLResponse)?.statusCode, code == (name.contains("-0-") ? 200 : 206) else { return }
        // Told on the main thread, as the session was made to.
        guard MainActor.assumeIsolated({ !gone.contains(String(name.prefix { $0 != "-" })) }) else { return }
        let to = Downloads.folder.appending(path: name)
        try? FileManager.default.removeItem(at: to)
        do { try FileManager.default.moveItem(at: file, to: to) } catch { NSLog("%@", "not kept: \(error)") }
        MainActor.assumeIsolated {
            guard pieces[name]?.isHere == true else { return }
            here.insert(name)
            // Stopped when it was all but here, and asked for anew.
            if let other = tasks[name], other !== task {
                other.cancel()
                tasks[name] = task
            }
        }
    }

    nonisolated func urlSession(_ s: URLSession, task: URLSessionTask, didCompleteWithError error: Error?) {
        main {
            guard let name = task.taskDescription, self.tasks[name] === task else { return }
            self.tasks[name] = nil
            self.came[name] = nil
            guard let piece = self.pieces[name] else { return }
            if self.here.contains(name) {
                self.failed[name] = nil
                self.tell(false)
                if self.here.count == self.all.count { self.join() } else if self.tasks.count < Downloads.most / 2 { self.more() }
                return
            }
            let code = (task.response as? HTTPURLResponse)?.statusCode ?? 0
            NSLog("range %@: HTTP %d, %@", name, code, String(describing: error))
            // The address has run out, or was made for another network.
            if code == 403 || code == 410 { self.fail("expired"); return }
            let times = self.failed[name, default: 0] + 1
            self.failed[name] = times
            if times >= Downloads.tries { self.fail(self.room < Downloads.range ? "space" : "") } else { self.ask(piece, after: Double(1 << times)) }
        }
    }

    nonisolated func urlSessionDidFinishEvents(forBackgroundURLSession s: URLSession) {
        main {
            self.delivered = true
            self.rest()
        }
    }

    private func fail(_ why: String) {
        guard let fetch else { return }
        stop { _ in true }
        // The same addresses are not to be tried again; what comes next is other ones.
        spent = doing
        doing = ""
        hold()
        Brain.it.tell("unfetched", why, fetch.id)
    }

    /// How much is here; once a second is enough to watch it by.
    private func tell(_ now: Bool) {
        guard let fetch, fetch.id != 0, !doing.isEmpty, now || CACurrentMediaTime() - told > 1 else { return }
        told = CACurrentMediaTime()
        let got = all.reduce(0) { here.contains($1.name) ? $0 + $1.size : $0 }
        Brain.it.tell("got", String(got + came.values.reduce(0, +)), fetch.id)
    }

    // MARK: The file

    /// All is here: the ranges become streams, and the streams the file.
    private func join() {
        guard let fetch, !fetch.parts.isEmpty, joining == nil else { return }
        hold()
        let all = self.all, before = ending, mine = turn
        Brain.it.tell("got", String(all.map(\.size).reduce(0, +)), fetch.id)
        joining = Task {
            // It writes under the same names, and may have made the file yet.
            await before?.value
            guard mine == turn, all.allSatisfy(\.isHere) else { return }
            do {
                if room < 2 * all.map(\.size).reduce(0, +) { throw Store.Failed(why: "space") }
                let streams = try await Task.detached { try Downloads.whole(all.map { ($0.stream, $0.file) }, fetch.mime) }.value
                try Task.checkCancellation()
                let made = try await Store.save(fetch, streams, Downloads.folder.appending(path: "\(fetch.id)-half.\(fetch.mime.hasPrefix("audio/") ? "m4a" : "mp4")"))
                drop { $0.hasPrefix("\(fetch.id)-") }
                if mine == turn { joining = nil }
                Brain.it.tell("kept", made, fetch.id)
                word(fetch.title)
            } catch {
                guard mine == turn else { return }
                joining = nil
                NSLog("%@", "no file made: \(error)")
                Brain.it.tell("unfetched", (error as? Store.Failed)?.why ?? (Store.full(error) ? "space" : ""), fetch.id)
            }
        }
    }

    /// One file for each stream, of its ranges in order. A stream of one range is that range, by a name that says its kind.
    nonisolated private static func whole(_ pieces: [(stream: String, file: URL)], _ mime: String) throws -> [URL] {
        var made: [URL] = [], names: [String] = []
        for p in pieces where !names.contains(p.stream) { names.append(p.stream) }
        for name in names {
            let to = folder.appending(path: "\(name).\(mime.hasPrefix("application/") ? "srt" : "mp4")")
            FileManager.default.createFile(atPath: to.path, contents: nil)
            let out = try FileHandle(forWritingTo: to)
            for p in pieces where p.stream == name { try autoreleasepool { try out.write(contentsOf: Data(contentsOf: p.file, options: .mappedIfSafe)) } }
            try out.close()
            made.append(to)
        }
        return made
    }

    /// Says that it is here to who does not see it.
    private func word(_ title: String) {
        guard UIApplication.shared.applicationState != .active else { return }
        let note = UNMutableNotificationContent()
        note.title = title
        note.body = "Downloaded"
        UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: UUID().uuidString, content: note, trigger: nil))
    }

    /// Asks iOS for time away from the screen: half a minute. A file not made by then is made when the app is opened.
    private func hold() {
        guard work == .invalid else { return }
        work = UIApplication.shared.beginBackgroundTask {
            main {
                if self.joining != nil {
                    self.halt()
                    self.doing = ""
                }
                self.letGo()
            }
        }
    }

    /// Nothing is left to do that iOS does not do by itself.
    private func rest() {
        guard ready, known else { return }
        // New addresses are on their way, or Blood is still to hear that there is a network.
        let waits = !spent.isEmpty || fetch.map { $0.parts.isEmpty && ($0.id != 0 || done != nil && $0.next != 0) } ?? false
        if joining == nil, !waits, done == nil || delivered { letGo() }
    }

    private func letGo() {
        if work != .invalid {
            UIApplication.shared.endBackgroundTask(work)
            work = .invalid
        }
        done?()
        done = nil
    }
}
