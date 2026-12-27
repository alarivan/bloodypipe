import UIKit

/// The video made small: still moving, over the foot of the lists, with a hairline that says how far it is.
@MainActor final class Strip: UIView {
    /// The picture's box; the page's picture shrinks into it.
    let box = UIView()
    private let look: Palette
    private let title, channel: UILabel
    private let rest = UIView(), line = UIView()
    private var pause: PlayPause!, shut: Press!
    /// Which opening of a video this shows; 0 while there is none.
    private(set) var id = 0
    private var tick: Timer?
    private var far: CGFloat = 0
    /// Room at both sides.
    var sides: (left: CGFloat, right: CGFloat) = (0, 0) { didSet { setNeedsLayout() } }
    static let high: CGFloat = 74

    init(_ look: Palette) {
        self.look = look
        title = label(14, look.text)
        channel = label(13, look.soft)
        super.init(frame: .zero)
        isHidden = true
        backgroundColor = look.waterBottom
        box.backgroundColor = look.blank
        box.layer.cornerRadius = 10
        box.layer.cornerCurve = .continuous
        box.clipsToBounds = true
        rest.backgroundColor = look.hairline
        line.backgroundColor = look.accent
        pause = PlayPause(small: true, look) {
            // A tap beside a held video lets it go.
            Brain.it.tell("let_go")
            Playback.it.toggle()
        }
        shut = signButton(.clear, look.accent, "Close") { Brain.it.tell("close") }
        for b in [pause, shut] as [Press?] { b?.tint = look.blank }
        let open = Large()
        open.addAction(UIAction { _ in Brain.it.tell("large") }, for: .touchUpInside)
        self.open = open
        for v in [open, rest, line, box, title, channel, pause, shut] as [UIView] { addSubview(v) }
        for v in [box, title, channel] as [UIView] { v.isUserInteractionEnabled = false }
        for v in [title, channel] { v.isAccessibilityElement = false }
        NotificationCenter.default.addObserver(self, selector: #selector(time), name: Playback.changed, object: nil)
    }

    required init?(coder: NSCoder) { fatalError() }

    private var open: UIControl!

    /// All of the strip that is no button: a tap makes the video large.
    private final class Large: UIControl {
        init() {
            super.init(frame: .zero)
            isAccessibilityElement = true
            accessibilityTraits = .button
            accessibilityIdentifier = "strip"
        }

        required init?(coder: NSCoder) { fatalError() }
    }

    var isOpen: Bool { id != 0 }
    var works: Bool { pause.isEnabled }

    /// Stands under the page on its way here: what it will say, its box left to the page's picture.
    func preview(_ now: Playing) {
        write(now)
        for v in [rest, line] { v.isHidden = true }
        pause.show(Playback.it.on, begun: false)
        dim()
    }

    /// Faint where there is nothing to pause: given up, or still on its way.
    private func dim() { pause.alpha = Playback.it.waiting && Playback.it.on || !pause.isEnabled ? 0.3 : 1 }

    /// Shows the small video Blood says is playing; nil for none.
    func show(_ now: Playing?) {
        guard let now else {
            id = 0
            tick?.invalidate()
            return
        }
        if id != now.id {
            id = now.id
            pause.forget()
        }
        let picture = Picture.it
        if picture.superview !== box {
            picture.transform = .identity
            picture.layer.cornerRadius = 0
            // It fills its box, cut where it is shaped otherwise, as the thumbnail is.
            picture.film.videoGravity = .resizeAspectFill
            box.addSubview(picture)
        }
        for v in [rest, line] { v.isHidden = false }
        write(now)
        picture.show(now, failed: now.state == "failed")
        setNeedsLayout()
        time()
    }

    private func write(_ now: Playing) {
        let failed = now.state == "failed"
        title.text = now.video.title
        // What went wrong is said on the page, where a tap leads and it can be tried again.
        channel.text = failed ? "Couldn't play" : now.video.channel
        open.accessibilityLabel = [title.text, channel.text].compactMap { $0 }.filter { !$0.isEmpty }.joined(separator: ", ")
        pause.isEnabled = !failed
        setNeedsLayout()
    }

    @objc private func time() {
        tick?.invalidate()
        guard isOpen else { return }
        let p = Playback.it
        far = p.keptAt ?? p.length.map { CGFloat(p.position / $0) } ?? 0
        pause.show(p.on, begun: p.begun)
        dim()
        lay()
        guard p.playing, window != nil, UIApplication.shared.applicationState != .background else { return }
        tick = .scheduledTimer(withTimeInterval: 0.5, repeats: false) { [weak self] _ in MainActor.assumeIsolated { self?.time() } }
    }

    private func lay() {
        let l = sides.left + 20, wide = bounds.width - sides.left - sides.right - 40
        rest.frame = CGRect(x: l, y: 0.5, width: wide, height: 1)
        line.frame = CGRect(x: l, y: 0, width: wide * max(0, min(1, far)), height: 2)
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        lay()
        // Its buttons stand on the hand's side; the picture stays before the words.
        let both = bounds.width + sides.left - sides.right, end = bounds.width - sides.right - 8, y: CGFloat = 2 + 36
        let l = sides.left + (Hand.left ? 110 : 20)
        open.frame = bounds
        box.frame = CGRect(x: l, y: y - 24, width: 85, height: 48)
        if Picture.it.superview === box { Picture.it.frame = box.bounds }
        for (b, x) in [(shut, end - 24), (pause, end - 72)] as [(UIView?, CGFloat)] { b?.frame = CGRect(x: Hand.turned(x, both) - 24, y: y - 24, width: 48, height: 48) }
        let x = box.frame.maxX + 14, wide = max(0, end - (Hand.left ? 12 : 100) - x), a = title.high(wide), b = channel.high(wide)
        title.frame = CGRect(x: x, y: y - (a + b) / 2, width: wide, height: a)
        channel.frame = CGRect(x: x, y: title.frame.maxY, width: wide, height: b)
    }
}

/// The video's page on its way down into the strip at the foot, or up out of it: the picture shrinks to the strip's box,
/// the rest of the page goes down with it and fades, and the search shows behind. At the bottom Blood hears "small".
@MainActor final class Sink {
    private static let seconds = 0.25
    /// How far of the way, from either end, a finger let go slowly has to be to go on to the other.
    private static let enough: CGFloat = 0.25
    /// Faster than this, in points a second, a flick says which way.
    private static let flick: CGFloat = 500
    /// For this last part of the way the page fades.
    private static let fade: CGFloat = 0.5

    private unowned let page: Page, strip: Strip
    private let held: () -> Bool
    /// Hears when more or less of the search is to be seen.
    private let shown: () -> Void
    private var way: Glide?
    /// 0 where the page stands, 1 down in the strip.
    private var at: CGFloat = 0
    /// Where the finger took it, and how far it has moved down since.
    private var from: CGFloat = 0, by: CGFloat = 0
    /// Whether a finger has it; and where it was sent before the page was there.
    private var holding = false, sent = false
    /// Whether it goes down by itself, or else up.
    private var sinking = false
    private var seen = 0
    private var now: Playing?

    /// - Parameter held: whether a video is held, so that "back" only lets go of it
    init(_ page: Page, _ strip: Strip, held: @escaping () -> Bool, shown: @escaping () -> Void) {
        self.page = page
        self.strip = strip
        self.held = held
        self.shown = shown
    }

    /// What is playing, for the strip to say on the way down.
    func about(_ now: Playing?) { self.now = now }

    /// Whether the search is to be seen around it.
    var under: Bool { at > 0 }
    /// Whether it has gone down so far that the phone's own signs stand on the search.
    var past: Bool { at > 0.05 }
    /// Whether it is on its way by itself, or down and waiting for Blood: then nothing on it is to be tapped.
    var busy: Bool { !holding && (way != nil || at > 0) }
    /// Whether a finger may take the page down now.
    var may: Bool { !busy && !holding && !held() }

    /// A finger takes the page.
    func grab() {
        preview()
        holding = true
        from = 0
        by = 0
    }

    /// A finger takes the strip up: the page is asked for and follows once it is there.
    func lift() {
        holding = true
        sent = false
        from = 1
        at = 1
        by = 0
        tell()
        Brain.it.tell("large")
    }

    func drag(_ y: CGFloat) {
        guard holding else { return }
        by = y
        apply()
    }

    /// - Parameter speed: downwards, points a second
    func drop(_ speed: CGFloat) {
        guard holding else { return }
        holding = false
        sent = abs(speed) > Sink.flick ? speed > 0 : at - from > (from == 0 ? Sink.enough : -Sink.enough)
        if page.id != 0 { settle(sent) }
    }

    /// "back" from the page: down the same way.
    func down() {
        if held() { Brain.it.tell("small") } else if !holding && (way == nil ? at == 0 : !sinking) {
            if way == nil { preview() }
            settle(true)
        }
    }

    /// The page came out of the strip: from there it goes up, or follows the finger that lifted it.
    func rise() {
        if page.isFull { reset(); return }
        if at == 0 && !holding {
            // Tapped, not lifted.
            at = 1
            sent = false
        }
        preview()
        page.layoutIfNeeded()
        apply()
        tell()
        if !holding { settle(sent) }
    }

    /// The page was laid out anew while on its way.
    func laid() { if at > 0 { apply() } }

    /// The page stands where it belongs again, at once: it was closed, turned or made another.
    func reset() {
        way?.stop()
        way = nil
        holding = false
        if at != 0 {
            at = 0
            stand(.identity, 0, 0)
        }
        tell()
    }

    private func preview() { if let now { strip.preview(now) } }

    private func settle(_ down: Bool) {
        way?.stop()
        way = nil
        sinking = down
        let to: CGFloat = down ? 1 : 0
        if at == to { arrived(down); return }
        if UIAccessibility.isReduceMotionEnabled {
            at = to
            apply()
            arrived(down)
            return
        }
        way = Glide(at, to, Sink.seconds) { [weak self] at in
            self?.at = at
            self?.apply()
        } done: { [weak self] in
            self?.way = nil
            self?.arrived(down)
        }
    }

    private func arrived(_ down: Bool) {
        way = nil
        guard down else { return }
        // A video held in the list below meanwhile would take "small" for itself.
        Brain.it.tell("let_go")
        Brain.it.tell("small")
    }

    private func apply() {
        let picture = page.picture
        guard page.id != 0, picture.superview === page, picture.bounds.width > 0 else { return }
        let to = strip.box.convert(strip.box.bounds, to: page.superview)
        let size = picture.bounds.size, scale = min(to.width / size.width, to.height / size.height)
        let y = to.midY - picture.center.y
        // The picture's top stays with the finger.
        if holding { at = max(0, min(1, from + by / max(1, to.minY - (picture.center.y - size.height / 2)))) }
        // Down by itself its middle would leave the finger; so it goes by its top.
        let now = 1 + (scale - 1) * at
        let top = picture.center.y - size.height / 2, want = top + (to.midY - scale * size.height / 2 - top) * at
        let down = y * at, middle = want + now * size.height / 2 - picture.center.y - down
        stand(CGAffineTransform(translationX: (to.midX - picture.center.x) * at, y: middle).scaledBy(x: now, y: now), down, 10 / scale * at)
        tell()
    }

    /// - Parameters:
    ///   - film: where the picture is on the page
    ///   - down: how far down the page is
    ///   - round: the picture's corners, before it is made small
    private func stand(_ film: CGAffineTransform, _ down: CGFloat, _ round: CGFloat) {
        page.transform = CGAffineTransform(translationX: 0, y: down)
        page.picture.transform = film
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        page.picture.layer.cornerRadius = round
        let left = min(1, (1 - at) / Sink.fade)
        page.ground.opacity = Float(left)
        for (v, first) in page.fading {
            v.layer.removeAnimation(forKey: "fade")
            guard at > 0 else { continue }
            // Only what is drawn: what the page wants of it stays as it is, for when it stands again.
            let fade = CABasicAnimation(keyPath: "opacity")
            fade.fromValue = Float(v.alpha * (first ? max(0, 1 - 4 * at) : left))
            fade.toValue = fade.fromValue
            fade.duration = .greatestFiniteMagnitude
            v.layer.add(fade, forKey: "fade")
        }
        CATransaction.commit()
        if at == 0 { page.setNeedsLayout() }
    }

    private func tell() {
        let now = !under ? 0 : past ? 2 : 1
        guard now != seen else { return }
        seen = now
        shown()
    }
}
