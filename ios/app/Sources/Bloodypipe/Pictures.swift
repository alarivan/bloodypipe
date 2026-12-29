import AVFoundation
import AVKit
import CryptoKit
import UIKit

/// Thumbnails: kept on disk and shown a little muted, so they sit quietly on the water.
@MainActor enum Pictures {
    private static let disk = PictureDisk()
    private static var keeping: [String: Task<Void, Never>] = [:]
    private static var loading: [String: Flight] = [:]
    private static let cache: NSCache<NSString, UIImage> = {
        let c = NSCache<NSString, UIImage>()
        c.totalCostLimit = 96 << 20
        return c
    }()
    private static let net: URLSession = {
        let how = URLSessionConfiguration.default
        how.httpMaximumConnectionsPerHost = 6
        how.httpCookieStorage = nil
        how.urlCache = nil
        how.timeoutIntervalForRequest = 20
        return URLSession(configuration: how)
    }()

    /// Fetches a picture to be kept; a video without one is still downloaded.
    static func keep(_ url: String) {
        guard !url.isEmpty, keeping[url] == nil else { return }
        keeping[url] = Task {
            if case .image(let file) = await load(url), file.source != .kept { await disk.keep(file.data, url) }
            if !Task.isCancelled { keeping[url] = nil }
        }
    }

    static func drop(_ url: String) {
        keeping.removeValue(forKey: url)?.cancel()
        Task { await disk.drop(url) }
    }

    /// The picture as it is.
    static func fetch(_ url: String, _ done: @escaping @MainActor (UIImage?) -> Void) {
        Task {
            if case .image(let file) = await load(url) { done(file.image) } else { done(nil) }
        }
    }

    private enum Answer { case image(PictureFile), missing, failed }
    private struct Flight {
        let task: Task<Void, Never>
        var waiters: [UUID: CheckedContinuation<Answer, Never>]
    }

    private static func load(_ url: String) async -> Answer {
        guard !Task.isCancelled, !url.isEmpty else { return .failed }
        let id = UUID()
        return await withTaskCancellationHandler {
            await withCheckedContinuation { done in
                guard !Task.isCancelled else { done.resume(returning: .failed); return }
                if loading[url] != nil {
                    loading[url]?.waiters[id] = done
                    return
                }
                let task = Task {
                    let answer = await request(url)
                    // A cancelled flight may already have been replaced by a new one.
                    guard !Task.isCancelled, let flight = loading.removeValue(forKey: url) else { return }
                    for waiter in flight.waiters.values { waiter.resume(returning: answer) }
                }
                loading[url] = Flight(task: task, waiters: [id: done])
            }
        } onCancel: {
            Task { @MainActor in
                guard let waiter = loading[url]?.waiters.removeValue(forKey: id) else { return }
                if loading[url]?.waiters.isEmpty == true { loading.removeValue(forKey: url)?.task.cancel() }
                waiter.resume(returning: .failed)
            }
        }
    }

    private static func request(_ url: String) async -> Answer {
        if let file = await disk.read(url) { return .image(file) }
        guard !Task.isCancelled, let address = URL(string: url), let (data, response) = try? await net.data(from: address),
              let status = (response as? HTTPURLResponse)?.statusCode else { return .failed }
        if status == 404 || status == 410 { return .missing }
        guard status == 200, let image = UIImage(data: data) else { return .failed }
        await disk.save(data, url)
        return .image(PictureFile(data: data, image: image, source: .network))
    }

    private static func picture(_ url: String, or other: String) async -> (file: PictureFile, stable: Bool)? {
        let alternate = !other.isEmpty && other != url
        var known = false
        if alternate, await disk.remembers(url, or: other) {
            known = true
            if let file = await disk.read(url) { return (file, true) }
            if case .image(let file) = await load(other) { return (file, true) }
        }
        let answer = await load(url)
        if case .image(let file) = answer { return (file, true) }
        guard alternate, !known, case .image(let file) = await load(other) else { return nil }
        if case .missing = answer {
            await disk.remember(url, or: other)
            return (file, true)
        }
        return (file, false)
    }

    /// Shows the picture at `url`, or `other` where there is none; `night` mutes it more.
    static func show(_ view: Pictured, _ url: String, or other: String = "", night: Bool) {
        let key = "\(url)\n\(other) \(night)"
        let same = view.shown == key
        guard !same || view.tryAgain else { return }
        // The row may show another video by the time this one's picture comes.
        view.shown = key
        view.tryAgain = false
        view.coming?.cancel()
        view.coming = nil
        if let image = cache.object(forKey: key as NSString) {
            view.alpha = view.strength
            view.image = image
            return
        }
        if !same { view.image = nil }
        guard !url.isEmpty else { return }
        view.coming = Task { [weak view] in
            defer { if !Task.isCancelled { view?.coming = nil } }
            let result = await picture(url, or: other)
            guard !Task.isCancelled else { return }
            guard let (file, stable) = result else {
                view?.tryAgain = true
                return
            }
            if !stable, view?.image != nil {
                view?.tryAgain = true
                return
            }
            let image = file.image
            let made = await Task.detached { mute(image, night) }.value
            if stable {
                cache.setObject(made, forKey: key as NSString, cost: Int(made.size.width * made.size.height * made.scale * made.scale) * 4)
            }
            guard !Task.isCancelled, let view else { return }
            view.tryAgain = !stable
            if file.source != .network || view.image != nil {
                view.alpha = view.strength
                view.image = made
                return
            }
            view.alpha = 0
            view.image = made
            UIView.animate(withDuration: 0.25, delay: 0, options: .allowUserInteraction) { view.alpha = view.strength }
        }
    }

    nonisolated private static func mute(_ image: UIImage, _ night: Bool) -> UIImage {
        let how = UIGraphicsImageRendererFormat()
        how.scale = image.scale
        how.opaque = true
        let all = CGRect(origin: .zero, size: image.size)
        return UIGraphicsImageRenderer(size: image.size, format: how).image { c in
            image.draw(in: all)
            UIColor.gray.withAlphaComponent(night ? 0.22 : 0.18).setFill()
            c.fill(all, blendMode: .saturation)
            guard night else { return }
            UIColor.black.withAlphaComponent(0.14).setFill()
            c.fill(all, blendMode: .normal)
        }
    }
}

private struct PictureFile {
    enum Source { case kept, list, network }
    let data: Data
    let image: UIImage
    let source: Source
}

private actor PictureDisk {
    private let files = FileManager.default
    private let folder = URL.cachesDirectory.appending(path: "pictures")
    // Downloads keep their pictures even when old pictures from the lists are cleared.
    private let kept = URL.applicationSupportDirectory.appending(path: "pictures")
    private let limit = 256 << 20
    private var used: Int?

    private func name(_ url: String) -> String {
        SHA256.hash(data: Data(url.utf8)).prefix(12).map { String(format: "%02x", $0) }.joined()
    }

    func read(_ url: String) -> PictureFile? {
        let name = name(url)
        let pinned = try? Data(contentsOf: kept.appending(path: name))
        if let pinned, !pinned.isEmpty {
            if let image = UIImage(data: pinned) { return PictureFile(data: pinned, image: image, source: .kept) }
            // An empty retained file asks for repair even if the app ends before the network comes back.
            retain(Data(), as: name)
        }
        let file = folder.appending(path: name)
        guard let data = try? Data(contentsOf: file) else { return nil }
        guard let image = UIImage(data: data) else {
            if (try? files.removeItem(at: file)) != nil { used = nil }
            return nil
        }
        if pinned != nil { retain(data, as: name) }
        return PictureFile(data: data, image: image, source: .list)
    }

    // The old .fallback files could also record a temporary failure.
    private func choice(_ url: String, _ other: String) -> String { name("\(url)\n\(other)") + ".missing" }
    func remember(_ url: String, or other: String) { write(Data(), as: choice(url, other)) }
    func remembers(_ url: String, or other: String) -> Bool {
        files.fileExists(atPath: folder.appending(path: choice(url, other)).path)
    }

    func save(_ data: Data, _ url: String) {
        let name = name(url)
        write(data, as: name)
        let file = kept.appending(path: name)
        if (try? file.resourceValues(forKeys: [.fileSizeKey]).fileSize) == 0 { retain(data, as: name) }
    }

    func keep(_ data: Data, _ url: String) {
        guard !Task.isCancelled else { return }
        retain(data, as: name(url))
    }

    private func retain(_ data: Data, as name: String) {
        do {
            try files.createDirectory(at: kept, withIntermediateDirectories: true)
            try data.write(to: kept.appending(path: name), options: .atomic)
        } catch { }
    }

    func drop(_ url: String) { try? files.removeItem(at: kept.appending(path: name(url))) }

    private func entries() -> [(file: URL, size: Int, date: Date)] {
        let keys: Set<URLResourceKey> = [.fileSizeKey, .contentModificationDateKey]
        let names = (try? files.contentsOfDirectory(at: folder, includingPropertiesForKeys: Array(keys), options: .skipsHiddenFiles)) ?? []
        return names.compactMap { file in
            guard let info = try? file.resourceValues(forKeys: keys), let size = info.fileSize else { return nil }
            return (file, max(size, 4096), info.contentModificationDate ?? .distantPast)
        }
    }

    private func write(_ data: Data, as name: String) {
        let size = max(data.count, 4096)
        guard size <= limit else { return }
        let file = folder.appending(path: name)
        let old = (try? file.resourceValues(forKeys: [.fileSizeKey]).fileSize).map { max($0, 4096) } ?? 0
        var total = used ?? entries().reduce(0) { $0 + $1.size }
        if total - old + size > limit {
            // Leave a little room so a full cache doesn't have to count every file for each new picture.
            let all = entries()
            total = all.reduce(0) { $0 + $1.size }
            for entry in all.sorted(by: { $0.date < $1.date }) where entry.file.lastPathComponent != name {
                if total - old + size <= max(size, limit - (limit >> 4)) { break }
                if (try? files.removeItem(at: entry.file)) != nil { total -= entry.size }
            }
        }
        used = total
        guard total - old + size <= limit else { return }
        do {
            try files.createDirectory(at: folder, withIntermediateDirectories: true)
            try data.write(to: file, options: .atomic)
            used = total - old + size
        } catch { }
    }
}

/// A view that shows one of the pictures.
class Pictured: UIImageView {
    fileprivate var shown = ""
    fileprivate var tryAgain = false
    fileprivate var coming: Task<Void, Never>?
    /// How clearly it is seen once it is there.
    var strength: CGFloat = 1 { didSet { if strength != oldValue { alpha = strength } } }

    init(round: CGFloat, _ look: Palette) {
        super.init(frame: .zero)
        contentMode = .scaleAspectFill
        clipsToBounds = true
        layer.cornerRadius = round
        layer.cornerCurve = .continuous
        backgroundColor = look.blank
    }

    required init?(coder: NSCoder) { fatalError() }

    deinit { coming?.cancel() }
}

/// A video's picture, with a thin line at its foot for how much of it was watched.
final class Thumbnail: Pictured {
    private let shade = CAGradientLayer(), rest = CALayer(), line = CALayer()
    private var seen = 0
    private let look: Palette

    init(_ look: Palette) {
        self.look = look
        super.init(round: 10, look)
        shade.colors = [UIColor.clear.cgColor, UIColor(0x99000000).cgColor]
        rest.backgroundColor = UIColor(0x55FFFFFF).cgColor
        line.backgroundColor = look.seen.cgColor
        for l in [shade, rest, line] { layer.addSublayer(l) }
    }

    required init?(coder: NSCoder) { fatalError() }

    /// - Parameter percent: 0 for none, 100 for watched to the end
    func seen(_ percent: Int) {
        seen = percent
        setNeedsLayout()
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        let w = bounds.width, h = bounds.height
        for l in [shade, rest, line] { l.isHidden = seen == 0 }
        shade.frame = CGRect(x: 0, y: h - 28, width: w, height: 28)
        rest.frame = CGRect(x: 8, y: h - 9, width: w - 16, height: 2)
        line.frame = CGRect(x: 8, y: h - 9, width: (w - 16) * CGFloat(seen) / 100, height: 2)
        CATransaction.commit()
    }
}

/// The moving picture. There is one, which goes from the video's page into the strip and back, so it never stops between
/// them; over it the thumbnail, until there is something to see.
@MainActor final class Picture: UIView, AVPictureInPictureControllerDelegate {
    static let it = Picture()
    override class var layerClass: AnyClass { AVPlayerLayer.self }
    var film: AVPlayerLayer { layer as! AVPlayerLayer }
    private let still = Pictured(round: 0, .night)
    /// Over the last picture of one that failed, so the words on it can be read.
    private let dark = UIView()
    private var ready: NSKeyValueObservation?
    /// Which opening of a video the thumbnail is of.
    private var id = 0
    private var popup: AVPictureInPictureController?
    private var unhurried = Unhurried()
    /// Whether the popup is there, and whether it was made large rather than closed.
    private(set) var isPopup = false
    private var restored = false
    /// Hears that the page stands again, for the popup to fly to.
    private var standing: ((Bool) -> Void)?
    private var able: NSKeyValueObservation?

    private init() {
        super.init(frame: .zero)
        backgroundColor = .black
        clipsToBounds = true
        isUserInteractionEnabled = false
        still.layer.cornerRadius = 0
        dark.backgroundColor = .black
        dark.isHidden = true
        addSubview(dark)
        addSubview(still)
        film.player = Playback.it.player
        ready = film.observe(\.isReadyForDisplay) { _, _ in main { Picture.it.uncover() } }
        if AVPictureInPictureController.isPictureInPictureSupported() {
            popup = AVPictureInPictureController(playerLayer: film)
            popup?.delegate = self
            able = popup?.observe(\.isPictureInPicturePossible) { _, _ in main { NotificationCenter.default.post(name: Playback.changed, object: nil) } }
        }
    }

    required init?(coder: NSCoder) { fatalError() }

    /// - Parameter failed: the thumbnail is faint then, with what went wrong written on it
    func show(_ playing: Playing, failed: Bool) {
        if id != playing.id {
            id = playing.id
            still.isHidden = false
            Pictures.show(still, playing.video.image, night: true)
        }
        dark.isHidden = !failed
        still.strength = failed ? 0.2 : 1
        if failed { still.isHidden = false } else { uncover() }
    }

    private func uncover() { if film.isReadyForDisplay, Playback.it.begun { still.isHidden = true } }

    override func layoutSubviews() {
        super.layoutSubviews()
        still.frame = bounds
        dark.frame = bounds
    }

    // MARK: Outside the app

    static var popups: Bool { it.popup != nil }

    /// Whether the button for it does something now.
    var pops: Bool { isPopup || popup?.isPictureInPicturePossible == true }

    /// To the popup, or back from it.
    func pop() {
        guard unhurried.tap() else { return }
        if isPopup { popup?.stopPictureInPicture(); return }
        if Playback.it.on { Session.wake() }
        popup?.startPictureInPicture()
    }

    /// The video was closed in the app.
    func unpop() {
        guard isPopup else { return }
        // Nor is it to be closed again, when it is gone.
        restored = true
        popup?.stopPictureInPicture()
    }

    /// The page shows it.
    func stands() {
        standing?(true)
        standing = nil
    }

    /// The screen is left: a layer that holds the player would stop it, but for the popup's.
    func seen(_ on: Bool) {
        guard !isPopup else { return }
        film.player = on ? Playback.it.player : nil
        Playback.it.seen(on)
    }

    nonisolated func pictureInPictureControllerWillStartPictureInPicture(_ c: AVPictureInPictureController) {
        main {
            self.isPopup = true
            self.restored = false
            Playback.it.popped(true)
            NotificationCenter.default.post(name: Playback.changed, object: nil)
        }
    }

    nonisolated func pictureInPictureController(_ c: AVPictureInPictureController, failedToStartPictureInPictureWithError error: Error) {
        NSLog("%@", "no popup: \(error)")
        main { self.gone() }
    }

    nonisolated func pictureInPictureController(_ c: AVPictureInPictureController, restoreUserInterfaceForPictureInPictureStopWithCompletionHandler done: @escaping (Bool) -> Void) {
        main {
            self.restored = true
            self.stands()
            self.standing = done
            Brain.it.tell("large")
            // However long that takes, iOS is not kept waiting.
            DispatchQueue.main.asyncAfter(deadline: .now() + 1) { MainActor.assumeIsolated { self.stands() } }
        }
    }

    nonisolated func pictureInPictureControllerDidStopPictureInPicture(_ c: AVPictureInPictureController) {
        main {
            self.gone()
            // Closed, not made large. With the app in sight it rests on its page, as all videos on an iPhone do.
            if !self.restored, UIApplication.shared.applicationState == .background { Brain.it.tell("close") }
        }
    }

    private func gone() {
        isPopup = false
        Playback.it.popped(false)
        if UIApplication.shared.applicationState == .background { seen(false) }
        NotificationCenter.default.post(name: Playback.changed, object: nil)
    }
}
