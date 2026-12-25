import AVFoundation
import MediaAccessibility
import MediaPlayer
import UIKit

/// The button whose sign bends from play into pause: pause's two hairlines become the triangle.
@MainActor final class PlayPause: Press {
    /// Two lines of three points in a box of 48: as pause's two, and as one triangle.
    private static let large: (pause: [CGFloat], play: [CGFloat]) = ([17, 11, 17, 24, 17, 37, 31, 11, 31, 24, 31, 37], [18, 11, 18, 24, 18, 37, 18, 11, 36, 24, 18, 37])
    private static let small: (pause: [CGFloat], play: [CGFloat]) = ([20, 17, 20, 24, 20, 31, 28, 17, 28, 24, 28, 31], [19, 16.5, 19, 24, 19, 31.5, 19, 16.5, 32, 24, 19, 31.5])

    private let points: (pause: [CGFloat], play: [CGFloat]), widths: (pause: CGFloat, play: CGFloat)
    private let line = CAShapeLayer()
    /// Whether it offers to pause; nil until it is told, and then it is just there.
    private var on: Bool?
    private var begun = false

    init(small: Bool, _ look: Palette, _ act: @escaping () -> Void) {
        points = small ? PlayPause.small : PlayPause.large
        widths = small ? (1.9, 1.8) : (2.4, 2.2)
        super.init(frame: .zero)
        line.fillColor = nil
        line.strokeColor = look.accent.cgColor
        line.lineCap = .round
        line.lineJoin = .round
        line.bounds = CGRect(x: 0, y: 0, width: 48, height: 48)
        layer.addSublayer(line)
        accessibilityLabel = "Play"
        onTap(act)
    }

    required init?(coder: NSCoder) { fatalError() }

    /// - Parameter begun: whether there is something to play: until there is, the sign changes at once
    func show(_ on: Bool, begun: Bool) {
        accessibilityLabel = on ? "Pause" : "Play"
        let soft = self.on != nil && begun && self.begun && window != nil && !UIAccessibility.isReduceMotionEnabled
        self.begun = begun
        guard on != self.on else { return }
        self.on = on
        let p = on ? points.pause : points.play, path = CGMutablePath()
        for i in stride(from: 0, to: p.count, by: 2) {
            if i % 6 == 0 { path.move(to: CGPoint(x: p[i], y: p[i + 1])) } else { path.addLine(to: CGPoint(x: p[i], y: p[i + 1])) }
        }
        if soft {
            let bend = CABasicAnimation(keyPath: "path")
            bend.fromValue = line.presentation()?.path ?? line.path
            bend.duration = 0.2
            bend.timingFunction = CAMediaTimingFunction(name: .easeInEaseOut)
            line.add(bend, forKey: "path")
        }
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        line.path = path
        line.lineWidth = on ? widths.pause : widths.play
        CATransaction.commit()
    }

    /// Another video: the next sign is just there.
    func forget() { on = nil }

    override func layoutSubviews() {
        super.layoutSubviews()
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        line.position = CGPoint(x: bounds.midX, y: bounds.midY)
        CATransaction.commit()
    }
}

/// The ripple a double tap leaves: how many seconds it jumped, and rings spreading from it.
@MainActor final class Jump: UIView {
    private var words = "", x: CGFloat = 0
    /// 0 as it is tapped, 1 when it is gone.
    private var spread: CGFloat = 1
    private var way: Glide?
    private let color: UIColor

    init(_ look: Palette) {
        color = look.accent
        super.init(frame: .zero)
        isOpaque = false
        isUserInteractionEnabled = false
    }

    required init?(coder: NSCoder) { fatalError() }

    func show(_ seconds: Int) {
        words = seconds > 0 ? "+\(seconds)" : "−\(-seconds)"
        x = bounds.width * (seconds > 0 ? 0.78 : 0.22)
        way?.stop()
        way = Glide(0, 1, 0.9) { [weak self] at in
            self?.spread = at
            self?.setNeedsDisplay()
        }
    }

    override func draw(_ rect: CGRect) {
        guard spread < 1, let c = UIGraphicsGetCurrentContext() else { return }
        let y = bounds.midY, left = 1 - spread
        for i in 0..<3 {
            color.withAlphaComponent(0.67 * left / CGFloat(i + 1)).setStroke()
            let ring = UIBezierPath(arcCenter: CGPoint(x: x, y: y), radius: 44 + 24 * CGFloat(i) + 30 * spread, startAngle: 0, endAngle: 2 * .pi, clockwise: true)
            ring.lineWidth = 1.3
            ring.stroke()
        }
        c.setShadow(offset: .zero, blur: 12, color: UIColor(0xCC0C1317).cgColor)
        let text = NSAttributedString(string: words, attributes: [.font: UIFont.systemFont(ofSize: 40, weight: .thin), .foregroundColor: color.withAlphaComponent(min(1, 2 * left))])
        text.draw(at: CGPoint(x: x - text.size().width / 2, y: y - text.size().height / 2))
    }
}

/// The sign for brightness or volume: a ring filled as far as it is, a sun or a speaker in it, and the number.
@MainActor final class Gauge: UIView {
    private let ground = CALayer(), rest = CAShapeLayer(), done = CAShapeLayer()
    private let sign = UIImageView(), words = UILabel()
    private let look: Palette
    private var hiding: Timer?
    private var right = false

    init(_ look: Palette) {
        self.look = look
        super.init(frame: CGRect(x: 0, y: 0, width: 104, height: 104))
        isUserInteractionEnabled = false
        accessibilityElementsHidden = true
        alpha = 0
        // A dim disk of its own, so it can be read on any picture.
        ground.frame = bounds
        ground.cornerRadius = 52
        ground.backgroundColor = UIColor(0xA60C1317).cgColor
        let ring = UIBezierPath(arcCenter: CGPoint(x: 52, y: 52), radius: 44, startAngle: -.pi / 2, endAngle: 1.5 * .pi, clockwise: true).cgPath
        for (l, wide, alpha) in [(rest, 1, 0.24), (done, 2, 1)] as [(CAShapeLayer, CGFloat, CGFloat)] {
            l.path = ring
            l.fillColor = nil
            l.lineWidth = wide
            l.lineCap = .round
            l.strokeColor = look.accent.withAlphaComponent(alpha).cgColor
        }
        for l in [ground, rest, done] { layer.addSublayer(l) }
        sign.frame = CGRect(x: 34, y: 26, width: 36, height: 36)
        words.frame = CGRect(x: 0, y: 64, width: 104, height: 18)
        words.font = .systemFont(ofSize: 14, weight: .light)
        words.textColor = look.accent
        words.textAlignment = .center
        addSubview(sign)
        addSubview(words)
    }

    required init?(coder: NSCoder) { fatalError() }

    /// - Parameter level: 0 to 1: how far the ring is filled
    /// - Parameter right: the half of the picture it stands on, the finger's
    func show(_ icon: Sign, _ level: CGFloat, _ text: String, right: Bool) {
        self.right = right
        place()
        sign.image = icon.image(look.accent)
        words.text = text
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        done.strokeEnd = level
        CATransaction.commit()
        hiding?.invalidate()
        if alpha < 1 { UIView.animate(withDuration: 0.1) { self.alpha = 1 } }
    }

    /// In the middle of its half.
    func place() {
        guard let b = superview?.bounds else { return }
        center = CGPoint(x: b.width * (right ? 0.75 : 0.25), y: b.height / 2)
    }

    /// The finger is gone: a moment longer, then away.
    func leave() {
        hiding?.invalidate()
        hiding = .scheduledTimer(withTimeInterval: 0.3, repeats: false) { [weak self] _ in
            MainActor.assumeIsolated { UIView.animate(withDuration: 0.2) { self?.alpha = 0 } }
        }
    }

    func hide() {
        hiding?.invalidate()
        layer.removeAllAnimations()
        alpha = 0
    }
}

/// The screen's brightness and the volume, as a finger sets them in fullscreen.
@MainActor final class Levels {
    /// The backlight goes by this power of what is shown: the eye tells the dim steps far better than the bright ones.
    private static let curve: CGFloat = 2
    /// The brightness chosen for fullscreen, kept while the app runs, and the phone's own, to be put back.
    private static var chosen: CGFloat?, own: CGFloat?

    private let gauge: Gauge
    private var sound = false, level: CGFloat = 0
    private var leaving: Timer?
    /// iOS sets the volume only by this view's slider. It stands out of sight while a finger slides, and keeps iOS's own sign
    /// away; at other times the phone's buttons show theirs.
    let volume = MPVolumeView(frame: CGRect(x: -200, y: -200, width: 100, height: 40))
    private var slider: UISlider? { volume.subviews.lazy.compactMap { $0 as? UISlider }.first }

    init(_ gauge: Gauge) {
        self.gauge = gauge
        volume.alpha = 0.01
        volume.isHidden = true
        volume.isAccessibilityElement = false
        volume.accessibilityElementsHidden = true
    }

    private static var screen: UIScreen? { UIApplication.shared.connectedScenes.compactMap { ($0 as? UIWindowScene)?.screen }.first }

    /// In fullscreen the chosen brightness, else the phone's own again.
    static func full(_ on: Bool) {
        guard let screen else { return }
        if on, let chosen {
            own = own ?? screen.brightness
            screen.brightness = chosen
        } else if !on, let was = own {
            own = nil
            screen.brightness = was
        }
    }

    /// A finger begins, at the volume or else the brightness.
    func begin(volume: Bool) {
        sound = volume
        leaving?.invalidate()
        self.volume.isHidden = !volume
        level = volume ? CGFloat(AVAudioSession.sharedInstance().outputVolume) : pow(Levels.screen?.brightness ?? 0.5, 1 / Levels.curve)
        write()
    }

    /// - Parameter by: up, as a part of the whole range
    func move(_ by: CGFloat) {
        level = max(0, min(1, level + by))
        if sound {
            slider?.value = Float(level)
            slider?.sendActions(for: .valueChanged)
        } else if level == 0 {
            // All the way down is the way back to the phone's own.
            Levels.chosen = nil
            Levels.full(false)
        } else {
            Levels.chosen = pow(level, Levels.curve)
            Levels.full(true)
        }
        write()
    }

    func end() {
        gauge.leave()
        leaving = .scheduledTimer(withTimeInterval: 1, repeats: false) { [weak self] _ in MainActor.assumeIsolated { self?.volume.isHidden = true } }
    }

    private func write() {
        let percent = String(Int((100 * level).rounded()))
        if sound { gauge.show(level == 0 ? .muted : .speaker, level, percent, right: true) } else { gauge.show(.sun, level, level == 0 ? "auto" : percent, right: false) }
    }
}

/// The subtitles' lines at the foot of the picture, written as the phone's caption settings say.
@MainActor final class Captions: UIView {
    private let words = UILabel()
    private var size: CGFloat = 16

    init() {
        super.init(frame: .zero)
        isUserInteractionEnabled = false
        words.numberOfLines = 0
        words.textAlignment = .center
        addSubview(words)
        let center = NotificationCenter.default
        center.addObserver(self, selector: #selector(write), name: Playback.captioned, object: nil)
        center.addObserver(self, selector: #selector(write), name: NSNotification.Name(kMACaptionAppearanceSettingsChangedNotification as String), object: nil)
    }

    required init?(coder: NSCoder) { fatalError() }

    /// Sized by the picture, never too small to read nor, however large the phone asks, so large that it covers it.
    func fit(_ picture: CGSize) {
        let usual = max(13, 0.06 * min(picture.height, picture.width * 9 / 16))
        size = min(usual * MACaptionAppearanceGetRelativeCharacterSize(.user, nil), picture.height * 0.1)
        write()
    }

    @objc func write() {
        let lines = Playback.it.captions
        words.isHidden = lines.isEmpty
        guard !lines.isEmpty else { return }
        let user = MACaptionAppearanceDomain.user
        let color = UIColor(cgColor: MACaptionAppearanceCopyForegroundColor(user, nil).takeRetainedValue()).withAlphaComponent(MACaptionAppearanceGetForegroundOpacity(user, nil))
        let behind = UIColor(cgColor: MACaptionAppearanceCopyBackgroundColor(user, nil).takeRetainedValue()).withAlphaComponent(MACaptionAppearanceGetBackgroundOpacity(user, nil))
        let face = MACaptionAppearanceCopyFontDescriptorForStyle(user, nil, .default).takeRetainedValue() as UIFontDescriptor
        var how: [NSAttributedString.Key: Any] = [.font: UIFont(descriptor: face, size: size), .foregroundColor: color, .backgroundColor: behind]
        let edge = MACaptionAppearanceGetTextEdgeStyle(user, nil)
        if edge == .uniform {
            how[.strokeColor] = UIColor.black
            how[.strokeWidth] = -3
        } else if edge != .none && edge != .undefined {
            let shadow = NSShadow()
            shadow.shadowColor = UIColor.black
            shadow.shadowBlurRadius = 2
            shadow.shadowOffset = edge == .depressed ? CGSize(width: -1, height: -1) : CGSize(width: 1, height: 1)
            how[.shadow] = shadow
        }
        words.attributedText = NSAttributedString(string: lines.joined(separator: "\n"), attributes: how)
        setNeedsLayout()
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        let room = CGSize(width: max(0, bounds.width - 16), height: bounds.height), high = min(bounds.height, ceil(words.sizeThatFits(room).height))
        words.frame = CGRect(x: 8, y: bounds.height - high, width: room.width, height: high)
    }
}
