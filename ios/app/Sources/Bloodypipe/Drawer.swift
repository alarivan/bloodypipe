import UIKit

/// Holds the menu of the video's page, which comes up out of its lower edge as one piece and goes back down behind it, by
/// itself or with a finger. Whether it stands open is Blood's to say; this only moves it there.
@MainActor final class Drawer: UIView {
    private static let up = 0.32, down = 0.22
    /// Faster than this, in points a second, a flick says which way.
    private static let flick: CGFloat = 300
    /// Slower, it goes on the way it was taken from this far on: below the arrow there is no room for more.
    private static let enough: CGFloat = 14
    /// How high its soft upper edge is; above the words, below what can be done, and between a sign and its name.
    private static let soft: CGFloat = 26, over: CGFloat = 18, under: CGFloat = 24

    /// What is moved: the words, and under them what can be done with the video.
    let sheet: Gradient
    private let words: TabRow, tools: [Tool]
    /// Whether the tools are among it: a held video has words alone.
    var tooled = true { didSet { if tooled != oldValue { setNeedsLayout() } } }
    private var way: Glide?
    private(set) var open = false, held = false
    /// 0 behind the edge, 1 up; and where the finger took it.
    private var there: CGFloat = 0, from: CGFloat = 0
    /// Where what is in it begins and ends, from both sides.
    var side: CGFloat = 0

    init(_ look: Palette, _ words: TabRow, _ tools: [Tool]) {
        self.words = words
        self.tools = tools
        // The page's own colour down there.
        sheet = Gradient([look.waterBottom.withAlphaComponent(0), look.waterBottom, look.waterBottom])
        super.init(frame: .zero)
        clipsToBounds = true
        isHidden = true
        sheet.isUserInteractionEnabled = true
        for v in [words] + tools as [UIView] { sheet.addSubview(v) }
        addSubview(sheet)
    }

    required init?(coder: NSCoder) { fatalError() }

    /// How high it is with what is in it.
    var high: CGFloat { Drawer.over + (words.isHidden ? 0 : 48) + (tooled ? tools[0].high : 0) + Drawer.under }

    /// - Parameter softly: whether it is seen on its way, unless a finger has it
    func stand(_ open: Bool, softly: Bool) {
        self.open = open
        accessibilityElementsHidden = !open
        if !softly { held = false }
        if !held { settle(softly && !UIAccessibility.isReduceMotionEnabled) }
    }

    func grab() {
        way?.stop()
        way = nil
        held = true
        from = there
    }

    /// - Parameter y: how far down of where it was taken the finger is
    func drag(_ y: CGFloat) { if held { move(max(0, min(1, from - y / max(1, bounds.height)))) } }

    /// - Parameters:
    ///   - way: how far down the finger went in all
    ///   - speed: downwards, points a second
    /// - Returns: whether it is to be open now
    func drop(_ way: CGFloat, _ speed: CGFloat) -> Bool {
        held = false
        if abs(speed) > Drawer.flick { return speed < 0 }
        return abs(way) > Drawer.enough ? way < 0 : from > 0.5
    }

    private func settle(_ softly: Bool) {
        way?.stop()
        way = nil
        let to: CGFloat = open ? 1 : 0, start = there
        guard softly, start != to else { move(to); return }
        // It slows down on its way up, and leaves faster and faster.
        let bend = open ? { (t: CGFloat) in 1 - pow(1 - t, 3) } : { (t: CGFloat) in pow(t, 1.6) }
        way = Glide(0, 1, (open ? Drawer.up : Drawer.down) * max(0.4, abs(to - start)), bend: bend) { [weak self] t in
            self?.move(start + (to - start) * t)
        } done: { [weak self] in self?.way = nil }
    }

    private func move(_ there: CGFloat) {
        self.there = there
        isHidden = there <= 0 && !open
        sheet.transform = CGAffineTransform(translationX: 0, y: (1 - there) * bounds.height)
    }

    /// Beside the sheet it is as if it were not there. On its way down nothing in it is tapped any more, nor what lies under.
    override func hitTest(_ p: CGPoint, with e: UIEvent?) -> UIView? {
        guard !isHidden, bounds.contains(p), p.y >= sheet.frame.minY else { return nil }
        return open ? super.hitTest(p, with: e) : self
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        sheet.bounds.size = bounds.size
        sheet.center = CGPoint(x: bounds.midX, y: bounds.midY)
        sheet.stops([0, Drawer.soft / max(Drawer.soft, bounds.height), 1])
        let l = side, r = bounds.width - side
        var y = Drawer.over
        if !words.isHidden {
            let wide = min(r - l, words.wide)
            words.frame = CGRect(x: (l + r - wide) / 2, y: y, width: wide, height: 48)
            y += 48
        }
        // One that is not there leaves its room to the others; one still to come keeps it.
        let there = tools.filter { $0.place }, room = (r - l - 16) / CGFloat(max(1, there.count))
        for (i, tool) in there.enumerated() { tool.frame = CGRect(x: l + 8 + CGFloat(i) * room, y: y, width: room, height: tool.high) }
        for tool in tools { tool.isHidden = !tooled || !tool.place || tool.still }
        move(self.there)
    }
}

/// What can be done with the video: a sign, and its name under it.
final class Tool: Press {
    /// Whether it has a place among the others, and whether that is still empty.
    var place = true, still = false

    convenience init(_ sign: Sign, _ name: String, _ look: Palette, says: String? = nil, _ act: @escaping () -> Void) {
        self.init()
        setImage(sign.image(look.accent), for: .normal)
        setTitle(name, for: .normal)
        setTitleColor(look.soft, for: .normal)
        // Five in a row: with very large letters their names would not fit.
        let grown = Bloodypipe.font(12)
        titleLabel?.font = grown.withSize(min(17, grown.pointSize))
        titleLabel?.textAlignment = .center
        titleLabel?.adjustsFontSizeToFitWidth = true
        titleLabel?.minimumScaleFactor = 0.6
        adjustsImageWhenDisabled = false
        accessibilityLabel = says ?? name
        tint = look.blank
        onTap(act)
    }

    var high: CGFloat { 48 - 9 + ceil(titleLabel?.font.lineHeight ?? 0) + 16 }

    override func layoutSubviews() {
        super.layoutSubviews()
        imageView?.frame = CGRect(x: bounds.midX - 24, y: 0, width: 48, height: 48)
        titleLabel?.frame = CGRect(x: 0, y: 39, width: bounds.width, height: ceil(titleLabel?.font.lineHeight ?? 0))
    }
}

/// The arrow under the time line, which opens the menu and closes it. A finger that moves sideways from it goes on along
/// the line, as if it had begun there; one that only slipped does nothing.
final class Arrow: Press {
    var onAlong: (_ t: UITouch, _ begins: Bool) -> Void = { _, _ in }
    var onLet: () -> Void = {}
    /// Whether the line may have the finger, and has it.
    var free: () -> Bool = { false }
    private(set) var along = false
    private var x: CGFloat = 0, slipped = false

    override func beginTracking(_ t: UITouch, with e: UIEvent?) -> Bool {
        x = t.location(in: self).x
        along = false
        slipped = false
        return super.beginTracking(t, with: e)
    }

    override func continueTracking(_ t: UITouch, with e: UIEvent?) -> Bool {
        let now = t.location(in: self).x, was = along
        if !along, abs(now - x) > 10, free() {
            if slipped { along = true } else {
                slipped = true
                isHighlighted = false
                x = now
            }
        }
        if along { onAlong(t, !was) }
        return slipped ? true : super.continueTracking(t, with: e)
    }

    override func endTracking(_ t: UITouch?, with e: UIEvent?) {
        super.endTracking(t, with: e)
        if along { onLet() }
    }

    override func cancelTracking(with e: UIEvent?) {
        super.cancelTracking(with: e)
        if along { onLet() }
    }

    /// Whether this was a tap.
    var tapped: Bool { !slipped }

    /// A screen reader taps it without a finger on it.
    override func accessibilityActivate() -> Bool {
        slipped = false
        sendActions(for: .touchUpInside)
        return true
    }
}
