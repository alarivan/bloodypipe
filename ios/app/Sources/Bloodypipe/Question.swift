import UIKit

/// "Choose your primary hand", asked by the water of a new installation: the words come up through its surface and stand
/// on it with their reflection, where the search will, and each half of the water is an answer. Tapped, they sink, a wave
/// runs out from that side, and the search and the settings' sign come up behind it.
@MainActor final class Question: Swaying {
    /// How long the water lies there alone, how long the words take to come, and what follows the answer.
    private static let alone = 1.0, coming = 2.0, following = 3.0
    private static let whole = "Choose your primary hand", answers = ["left", "right"]

    private let look: Palette, water: Water, surface: Surface
    /// Where the search and the settings' sign will stand; not to be seen before.
    private let field: UITextField, settings: UIView
    private let onAnswer: (_ left: Bool) -> Void, after: () -> Void
    /// No `UIButton`: without a picture or words it has no middle for VoiceOver to tap.
    private let asked = UIView(), sides = [UIControl(), UIControl()]
    private let lines = [Floating(), Floating()], words = [Floating(), Floating()], search = Floating()
    /// Three from each thumb while it waits, and three far ones from the one that answered.
    private let rings = (0..<9).map { _ in CAShapeLayer() }
    private let sign = CALayer(), signAbove = CALayer()
    /// When it was shown, and answered.
    private var began = 0.0, answered: Double?
    private var chosen = 0
    /// Where the question stands, and the answers; and what of the foot is not the water's.
    private var base: CGFloat = 0, low: CGFloat = 0, under: CGFloat = 0
    private var size: CGFloat = 0, room = CGSize.zero

    /// - Parameter after: runs once the still page is there in its place
    init(_ look: Palette, _ water: Water, _ surface: Surface, _ field: UITextField, _ settings: UIView, onAnswer: @escaping (_ left: Bool) -> Void, after: @escaping () -> Void) {
        (self.look, self.water, self.surface, self.field, self.settings, self.onAnswer, self.after) = (look, water, surface, field, settings, onAnswer, after)
        super.init(frame: .zero)
        isHidden = true
        for r in rings {
            r.fillColor = nil
            r.strokeColor = look.accent.cgColor
            layer.addSublayer(r)
        }
        for w in lines + words + [search] { w.layers.forEach(layer.addSublayer) }
        sign.contents = Sign.choices.image(look.accent).cgImage
        signAbove.masksToBounds = true
        signAbove.addSublayer(sign)
        layer.addSublayer(signAbove)
        asked.isAccessibilityElement = true
        asked.accessibilityLabel = Question.whole
        asked.accessibilityTraits = .header
        addSubview(asked)
        for (i, b) in sides.enumerated() {
            b.isAccessibilityElement = true
            b.accessibilityTraits = .button
            b.accessibilityLabel = Question.answers[i]
            b.addAction(UIAction { [weak self] _ in self?.tapped(i) }, for: .touchUpInside)
            addSubview(b)
        }
    }

    required init?(coder: NSCoder) { fatalError() }

    /// Whether the answer is being followed: until then the still page is not there yet.
    var isGoing: Bool { answered != nil }

    /// - Parameters:
    ///   - base: where the search's letters will stand
    ///   - under: how much of the foot is not the water's
    func show(_ on: Bool, base: CGFloat, under: CGFloat) {
        if on == isHidden {
            isHidden = !on
            began = CACurrentMediaTime()
            answered = nil
            surface.alpha = 1
            water.calm = nil
            water.wave = nil
            room = .zero
        }
        if on, (base, under, bounds.size) != (self.base, self.under, room) {
            (self.base, self.under, room) = (base, under, bounds.size)
            measure()
        }
        moving = on
        again()
    }

    private func tapped(_ side: Int) {
        // A finger may have stayed on the other half until all was over.
        guard !isHidden, !isGoing, come >= 0.3 else { return }
        chosen = side
        answered = CACurrentMediaTime()
        surface.alpha = 0
        measure()
        onAnswer(side == 0)
        again()
        // Where nothing moves it stays a while too, for a second tap is not meant for the search.
        let wait = UIAccessibility.isReduceMotionEnabled ? 0.5 : Question.following
        DispatchQueue.main.asyncAfter(deadline: .now() + wait) { [weak self] in self?.end() }
    }

    private func end() {
        guard isGoing else { return }
        answered = nil
        after()
        UIAccessibility.post(notification: .layoutChanged, argument: field)
    }

    /// How far the words have come, and the answer been followed: each 0 to 1.
    private var come: CGFloat { UIAccessibility.isReduceMotionEnabled ? 1 : min(1, max(0, (CACurrentMediaTime() - began - Question.alone) / Question.coming)) }
    private var gone: CGFloat {
        guard let answered else { return 0 }
        return UIAccessibility.isReduceMotionEnabled ? 1 : min(1, (CACurrentMediaTime() - answered) / Question.following)
    }

    /// On one line where that takes little off its size, else on two; as large as fits.
    private func measure() {
        let w = bounds.width, height = bounds.height, free = w - 48, thin = font(32, .thin), wanted = thin.pointSize
        guard free > 0 else { return }
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        func wide(_ s: String, _ f: UIFont) -> CGFloat { (s as NSString).size(withAttributes: [.font: f]).width }
        var parts = [Question.whole], fits = wanted * free / wide(Question.whole, thin)
        if fits < 0.8 * wanted {
            parts = ["Choose your", "primary hand"]
            fits = wanted * free / parts.map { wide($0, thin) }.max()!
        }
        size = min(wanted, fits)
        for (i, l) in lines.enumerated() {
            let text = i < parts.count ? parts[parts.count - 1 - i] : ""
            l.set(text, thin.withSize(size), x: w / 2, y: base - CGFloat(i) * size * 1.15, color: look.accent)
        }
        low = base + (height - under - base) / 2
        let plain = font(40, .thin), large = plain.pointSize * min(1, (free / 2 - 24) / Question.answers.map { wide($0, plain) }.max()!)
        for (i, a) in words.enumerated() {
            let mine = isGoing && chosen == i
            a.set(Question.answers[i], .systemFont(ofSize: large, weight: mine ? .light : .thin), x: middle(i), y: low, color: look.accent)
        }
        search.set(isGoing ? field.placeholder ?? "" : "", field.font ?? plain, x: w / 2, y: base, surface: 8, color: look.accent)
        let top = base + 24, foot = max(top, height - under), high = size * 1.2 * CGFloat(parts.count)
        asked.frame = CGRect(x: 0, y: max(0, base - high), width: w, height: top - max(0, base - high))
        for (i, b) in sides.enumerated() { b.frame = CGRect(x: CGFloat(i) * w / 2, y: top, width: w / 2, height: foot - top) }
        CATransaction.commit()
    }

    /// Where an answer stands: near the thumb on its side, no further apart on a wide screen.
    private func middle(_ side: Int) -> CGFloat { bounds.midX + (side == 0 ? -1 : 1) * min(bounds.width, 600) * 0.257 }

    override func sway(_ t: CGFloat) {
        let come = come, gone = gone, still = UIAccessibility.isReduceMotionEnabled
        // At rest it is as slow as the water.
        quick = come < 1 || isGoing
        water.calm = (base - size, low + 14, soft(come) * (1 - soft(gone * 2)))
        for (i, l) in lines.enumerated() { word(l, wait: 0.1, stay: 0, mirrored: i == 0, t) }
        for (i, a) in words.enumerated() { word(a, wait: 0.75, stay: isGoing && chosen == i ? 0.3 : 0, mirrored: true, t) }
        let y = low + 6, seen = still ? 0 : soft(come * 2 - 1) * (1 - soft(gone * 3))
        for i in 0..<3 {
            let p = (t * 0.16 + CGFloat(i) / 3).truncatingRemainder(dividingBy: 1)
            for side in 0..<2 { ring(i * 3 + side, middle(side), y, 52 + p * 80, seen * 0.34 * sin(p * .pi)) }
            let far = ease(gone - CGFloat(i) * 0.05)
            ring(i * 3 + 2, middle(chosen), y, far * 640, isGoing && !still ? 0.55 * (1 - far) / CGFloat(i + 1) : 0)
        }
        water.wave = isGoing && !still ? (CGPoint(x: middle(chosen), y: y), ease(gone) * 620, (chosen == 0 ? -1 : 1) * (1 - gone)) : nil
        // The search comes up in the question's place, its reflection with it, and the settings' sign on the side answered.
        let up = ease((gone - 0.42) / 0.5), sure = ease((gone - 0.62) / 0.36)
        search.stand((1 - up) * 70)
        if isGoing { surface.alpha = up }
        search.isHidden = up == 0
        signAbove.isHidden = sure == 0
        signAbove.frame = CGRect(x: settings.center.x - 24, y: settings.center.y - 24, width: 48, height: 37)
        sign.frame = CGRect(x: 0, y: (1 - sure) * 30, width: 48, height: 48)
    }

    /// One that comes up through the surface, stands on it, and sinks: only what is over it is seen.
    private func word(_ w: Floating, wait: CGFloat, stay: CGFloat, mirrored: Bool, _ t: CGFloat) {
        let up = ease((come * 2 - wait) / 1.1), sunk = isGoing ? soft((gone * 2.4 - stay) / 0.95) : 0
        w.stand((1 - up * (1 - sunk)) * w.size * 1.3)
        w.mirror(mirrored ? up * (1 - sunk) : 0, t)
    }

    private func ring(_ i: Int, _ x: CGFloat, _ y: CGFloat, _ r: CGFloat, _ seen: CGFloat) {
        rings[i].opacity = Float(max(0, seen))
        if seen > 0 { rings[i].path = CGPath(ellipseIn: CGRect(x: x - r, y: y - r * 0.3, width: 2 * r, height: 0.6 * r), transform: nil) }
    }

    private func ease(_ t: CGFloat) -> CGFloat { 1 - pow(1 - max(0, min(1, t)), 3) }

    private func soft(_ t: CGFloat) -> CGFloat {
        let t = max(0, min(1, t))
        return t * t * (3 - 2 * t)
    }
}

/// Words on the water: what is over its surface is seen, and under it their reflection, cut into strips.
@MainActor private final class Floating {
    private let above = CALayer(), letters = CALayer(), strips = (0..<9).map { _ in CALayer() }
    private(set) var size: CGFloat = 0
    private var wide: CGFloat = 0, deep: CGFloat = 1, middle: CGFloat = 0, surface: CGFloat = 0
    var layers: [CALayer] { [above] + strips }
    var isHidden: Bool { get { above.isHidden } set { above.isHidden = newValue } }

    init() {
        above.masksToBounds = true
        above.addSublayer(letters)
        for s in strips { s.opacity = 0 }
    }

    /// - Parameters:
    ///   - y: where its letters stand
    ///   - surface: how far under that the water begins; when nil, just under what hangs from them
    func set(_ text: String, _ font: UIFont, x: CGFloat, y: CGFloat, surface under: CGFloat? = nil, color: UIColor) {
        let how: [NSAttributedString.Key: Any] = [.font: font, .foregroundColor: color], hangs = under ?? font.pointSize * 0.27
        size = font.pointSize
        wide = ceil((text as NSString).size(withAttributes: how).width) + 8
        deep = font.ascender + hangs
        middle = x
        surface = y + hangs
        let high = ceil(font.lineHeight)
        func picture(_ high: CGFloat, turned: Bool) -> CGImage? {
            UIGraphicsImageRenderer(size: CGSize(width: wide, height: high)).image { c in
                if turned {
                    c.cgContext.translateBy(x: 0, y: deep)
                    c.cgContext.scaleBy(x: 1, y: -1)
                }
                (text as NSString).draw(at: CGPoint(x: 4, y: 0), withAttributes: how)
            }.cgImage
        }
        above.frame = CGRect(x: x - wide / 2, y: surface - deep, width: wide, height: deep)
        letters.frame = CGRect(x: 0, y: letters.frame.minY, width: wide, height: high)
        letters.contents = picture(high, turned: false)
        let mirrored = under == nil ? picture(deep, turned: true) : nil
        for s in strips { s.contents = mirrored }
    }

    /// - Parameter down: how far they are under where they stand
    func stand(_ down: CGFloat) { letters.frame.origin.y = down }

    func mirror(_ seen: CGFloat, _ t: CGFloat) {
        for (i, s) in strips.enumerated() {
            let i = CGFloat(i), y = 2 + i * 3.4
            s.opacity = y + 2.2 < deep ? Float(seen * 0.34 * (1 - i / 11)) : 0
            s.contentsRect = CGRect(x: 0, y: y / deep, width: 1, height: 2.2 / deep)
            s.frame = CGRect(x: middle - wide / 2 + sin(t * 0.9 + i * 0.55) * (0.6 + i * 0.22), y: surface + y, width: wide, height: 2.2)
        }
    }
}
