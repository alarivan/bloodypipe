import UIKit

/// Something on the water that sways, thirty times a second, while it is in sight; still when the phone moves nothing.
@MainActor class Swaying: UIView {
    private var link: CADisplayLink?
    var moving = false { didSet { if moving != oldValue { turn() } } }
    /// Twice as often, while something passes.
    var quick = false { didSet { if quick != oldValue { turn() } } }

    override func didMoveToWindow() {
        super.didMoveToWindow()
        turn()
    }

    private func turn() {
        link?.invalidate()
        link = nil
        guard moving, window != nil else { return }
        guard !UIAccessibility.isReduceMotionEnabled else { beat(); return }
        // It holds its target: gone from its window, it lets go.
        link = CADisplayLink(target: self, selector: #selector(beat))
        link?.preferredFrameRateRange = quick ? CAFrameRateRange(minimum: 30, maximum: 60, preferred: 60) : CAFrameRateRange(minimum: 15, maximum: 30, preferred: 30)
        link?.add(to: .main, forMode: .common)
        beat()
    }

    @objc private func beat() {
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        sway(UIAccessibility.isReduceMotionEnabled ? 2 : CGFloat(CACurrentMediaTime().truncatingRemainder(dividingBy: 3600)))
        CATransaction.commit()
    }

    /// Something about it changed: where nothing moves by itself, it is drawn again.
    func again() { if moving, UIAccessibility.isReduceMotionEnabled { beat() } }

    /// - Parameter t: the water's time, in seconds
    func sway(_ t: CGFloat) {}
}

/// The lake behind everything. Slow ripples drift on it while there is nothing to read, and while a search runs.
@MainActor final class Water: Swaying {
    private let ripples = (0..<70).map { _ in CALayer() }
    private var horizon: CGFloat = 0
    /// Where words stand in it, and how much calmer it is there.
    var calm: (from: CGFloat, to: CGFloat, by: CGFloat)?
    /// A wave under way: where it began, how far it is, and how it pushes, to the left when negative.
    var wave: (from: CGPoint, reach: CGFloat, push: CGFloat)?
    override class var layerClass: AnyClass { CAGradientLayer.self }

    init(_ look: Palette) {
        super.init(frame: .zero)
        (layer as! CAGradientLayer).colors = [look.waterTop.cgColor, look.waterBottom.cgColor]
        for r in ripples {
            r.backgroundColor = look.accent.cgColor
            r.cornerRadius = 0.5
            r.opacity = 0
            layer.addSublayer(r)
        }
    }

    required init?(coder: NSCoder) { fatalError() }

    func set(_ on: Bool, _ horizon: CGFloat) {
        self.horizon = horizon
        moving = on
        again()
        if !on { for r in ripples { r.opacity = 0 } }
    }

    override func sway(_ t: CGFloat) {
        for (i, r) in ripples.enumerated() {
            let i = CGFloat(i), d = i / 70
            let length = 14 + Water.noise(i) * 70 * (0.4 + d), span = bounds.width + 120
            var x = (Water.noise(i + 40) * span + sin(t * 0.11 + i) * 18 + t * (1.5 + d * 3)).truncatingRemainder(dividingBy: span) - 60
            let y = horizon + 12 + d * d * (bounds.height - horizon - 16)
            var seen = 0.05 + 0.13 * max(0, sin(t * 0.35 + Water.noise(i + 7) * 6.3))
            if let calm, y > calm.from, y < calm.to { seen *= 1 - 0.75 * calm.by }
            if let wave {
                let near = max(0, 1 - abs(hypot(x + length / 2 - wave.from.x, (y - wave.from.y) * 2.2) - wave.reach) / 70)
                seen += near * 0.5 * abs(wave.push)
                x += near * (wave.push < 0 ? -16 : 16)
            }
            r.frame = CGRect(x: x, y: y, width: length, height: 1)
            r.opacity = Float(seen)
        }
    }

    private static func noise(_ i: CGFloat) -> CGFloat {
        let v = sin(i * 12.9898) * 43758.547
        return v - floor(v)
    }
}

/// The water's surface where the search stands: its reflection, and over results the haze they sink into.
@MainActor final class Surface: Swaying {
    private let above = CAGradientLayer(), below = CAGradientLayer(), line = CALayer()
    /// The words again, upside down, cut into strips.
    private let strips = (0..<15).map { _ in CALayer() }
    private var base: CGFloat = 0, down: CGFloat = 0
    private var words = "", size: CGFloat = 0, wide: CGFloat = 0
    private var high: CGFloat = 1
    private let look: Palette

    init(_ look: Palette) {
        self.look = look
        super.init(frame: .zero)
        isUserInteractionEnabled = false
        above.colors = [look.waterTop.cgColor, look.waterTop.cgColor, look.waterTop.withAlphaComponent(0).cgColor]
        below.colors = [look.waterBottom.withAlphaComponent(0).cgColor, look.waterBottom.cgColor, look.waterBottom.cgColor]
        line.backgroundColor = look.accent.cgColor
        for l in [above, below, line] as [CALayer] + strips { layer.addSublayer(l) }
    }

    required init?(coder: NSCoder) { fatalError() }

    /// - Parameters:
    ///   - words: what the field says, in `font` and no wider than `room`; none on the pages over the search
    ///   - base: where its letters stand
    ///   - down: 0 on the empty page, 1 over results
    func set(_ words: String, _ font: UIFont, room: CGFloat, base: CGFloat, down: CGFloat, top: CGFloat) {
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        self.base = base
        self.down = down
        let w = bounds.width, h = bounds.height
        above.frame = CGRect(x: 0, y: 0, width: w, height: top + 14)
        above.locations = [0, NSNumber(value: top * 0.7 / (top + 14)), 1]
        below.frame = CGRect(x: 0, y: base - 100, width: w, height: max(1, h - base + 100))
        below.locations = [0, NSNumber(value: 70 / below.frame.height), 1]
        for l in [above, below] { l.opacity = Float(down) }
        line.frame = CGRect(x: w / 2 - 88, y: base + 5.5, width: 176, height: 1)
        line.opacity = words.isEmpty ? 0 : Float(0.39 * down)
        if words != self.words || abs(font.pointSize - size) > 0.4 || room != wide { draw(words, font, room) }
        moving = down < 1
        if down == 1 { sway(0) } else { again() }
        CATransaction.commit()
    }

    private func draw(_ words: String, _ font: UIFont, _ room: CGFloat) {
        self.words = words
        size = font.pointSize
        wide = room
        guard !words.isEmpty, room > 0 else {
            for s in strips { s.contents = nil }
            return
        }
        let how = NSMutableParagraphStyle()
        how.alignment = .center
        how.lineBreakMode = .byTruncatingTail
        high = ceil(font.lineHeight)
        // Letters stand on the picture's top, upside down.
        let image = UIGraphicsImageRenderer(size: CGSize(width: room, height: high)).image { c in
            c.cgContext.translateBy(x: 0, y: font.ascender)
            c.cgContext.scaleBy(x: 1, y: -1)
            (words as NSString).draw(in: CGRect(x: 0, y: 0, width: room, height: high), withAttributes: [.font: font, .foregroundColor: look.accent, .paragraphStyle: how])
        }
        for s in strips { s.contents = image.cgImage }
    }

    override func sway(_ t: CGFloat) {
        let step = 4 - down, count = Int((15 - 8 * down).rounded()), top = base + (8 - down)
        for (i, s) in strips.enumerated() {
            s.isHidden = i >= count
            let i = CGFloat(i), y = 2 + i * step, part = 0.65 * step
            // Below the letters' own height there is nothing of them.
            guard y + part < high else { s.isHidden = true; continue }
            s.contentsRect = CGRect(x: 0, y: y / high, width: 1, height: part / high)
            s.frame = CGRect(x: (bounds.width - wide) / 2 + sin((down < 1 ? t * 0.9 : 0) + i * 0.55) * (0.6 + i * 0.22), y: top + y, width: wide, height: part)
            s.opacity = Float(0.34 * (1 - i / (CGFloat(count) + 2)))
        }
    }
}
