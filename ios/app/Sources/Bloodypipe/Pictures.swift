import AVFoundation
import AVKit
import CryptoKit
import UIKit

/// Thumbnails: fetched, kept in memory and shown a little muted, so they sit quietly on the water.
@MainActor enum Pictures {
    private static let cache: NSCache<NSString, UIImage> = {
        let c = NSCache<NSString, UIImage>()
        c.totalCostLimit = 96 << 20
        return c
    }()
    private static let net: URLSession = {
        let how = URLSessionConfiguration.default
        how.httpMaximumConnectionsPerHost = 6
        how.httpCookieStorage = nil
        how.timeoutIntervalForRequest = 20
        return URLSession(configuration: how)
    }()
    /// Where those of downloaded videos are kept, for when there is no network.
    nonisolated private static let folder = URL.applicationSupportDirectory.appending(path: "pictures")

    nonisolated private static func kept(_ url: String) -> URL {
        folder.appending(path: SHA256.hash(data: Data(url.utf8)).prefix(12).map { String(format: "%02x", $0) }.joined())
    }

    /// Fetches a picture to be kept; a video without one is still downloaded.
    static func keep(_ url: String) {
        guard let address = URL(string: url), !FileManager.default.fileExists(atPath: kept(url).path) else { return }
        net.dataTask(with: address) { data, response, _ in
            guard let data, (response as? HTTPURLResponse)?.statusCode == 200 else { return }
            try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
            try? data.write(to: kept(url), options: .atomic)
        }.resume()
    }

    static func drop(_ url: String) { try? FileManager.default.removeItem(at: kept(url)) }

    /// The picture as it is.
    @discardableResult static func fetch(_ url: String, _ done: @escaping @MainActor (UIImage?) -> Void) -> URLSessionTask? {
        guard let address = URL(string: url) else { done(nil); return nil }
        if let data = try? Data(contentsOf: kept(url)) { done(UIImage(data: data)); return nil }
        let task = net.dataTask(with: address) { data, response, error in
            // Nobody waits for it, or asked anew since.
            if (error as? URLError)?.code == .cancelled { return }
            let image = (response as? HTTPURLResponse)?.statusCode == 200 ? data.flatMap(UIImage.init) : nil
            main { done(image) }
        }
        task.resume()
        return task
    }

    /// Shows the picture at `url`, or `other` where there is none; `night` mutes it more.
    static func show(_ view: Pictured, _ url: String, or other: String = "", night: Bool) {
        let key = "\(url) \(night)"
        guard view.shown != key else { return }
        // The row may show another video by the time this one's picture comes.
        view.shown = key
        // Scrolled past before it came.
        view.coming?.cancel()
        view.coming = nil
        view.image = cache.object(forKey: key as NSString)
        guard view.image == nil, !url.isEmpty else { return }
        func arrived(_ image: UIImage?) {
            guard let image else {
                // Asked for again the next time the row is shown.
                if view.shown == key { view.shown = "" }
                return
            }
            Task {
                let made = await Task.detached { mute(image, night) }.value
                cache.setObject(made, forKey: key as NSString, cost: Int(made.size.width * made.size.height * made.scale * made.scale) * 4)
                guard view.shown == key, view.image == nil else { return }
                view.image = made
                view.alpha = 0
                UIView.animate(withDuration: 0.25, delay: 0, options: .allowUserInteraction) { view.alpha = view.strength }
            }
        }
        view.coming = fetch(url) { image in
            // Kept under the address asked for: what is not there is not asked for again.
            if image == nil, !other.isEmpty, other != url, view.shown == key { view.coming = fetch(other, arrived) } else { arrived(image) }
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

/// A view that shows one of the pictures.
class Pictured: UIImageView {
    fileprivate(set) var shown = ""
    fileprivate var coming: URLSessionTask?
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
