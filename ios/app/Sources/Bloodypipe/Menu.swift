import UIKit

/// Words in a row, to tap; they scroll sideways where there are too many. The open one stands over a hairline.
@MainActor final class TabRow: UIScrollView {
    private let look: Palette
    private let size: CGFloat, side: CGFloat
    private var words: [TabWord] = []
    private(set) var tabs: [Tab] = []
    /// - Parameter open: whether it was the open one
    var onTap: (_ at: Int, _ open: Bool) -> Void = { _, _ in }

    init(_ look: Palette, small: Bool) {
        self.look = look
        size = small ? 14 : 16
        side = small ? 12 : 14
        super.init(frame: .zero)
        showsHorizontalScrollIndicator = false
        contentInsetAdjustmentBehavior = .never
    }

    required init?(coder: NSCoder) { fatalError() }

    /// Changes the words where they stand, so a row scrolled sideways stays put.
    func show(_ tabs: [Tab]) {
        guard tabs != self.tabs else { return }
        self.tabs = tabs
        write(tabs)
    }

    private func write(_ tabs: [Tab]) {
        while words.count > tabs.count { words.removeLast().removeFromSuperview() }
        while words.count < tabs.count {
            let at = words.count, w = TabWord()
            w.setTitleColor(look.accent, for: .normal)
            w.tint = look.blank
            w.line.backgroundColor = look.accent
            w.contentEdgeInsets = UIEdgeInsets(top: 0, left: side, bottom: 0, right: side)
            w.onTap { [weak self] in if let self, at < self.tabs.count { onTap(at, self.tabs[at].on) } }
            words.append(w)
            addSubview(w)
        }
        var x: CGFloat = 0
        for (w, tab) in zip(words, tabs) {
            w.setTitle(tab.text, for: .normal)
            // All words have one colour: the open one, or one to be seen first, is written heavier.
            w.titleLabel?.font = font(size, tab.on || tab.firm ? .semibold : .regular)
            w.line.isHidden = !tab.on
            if tab.on { w.accessibilityTraits.insert(.selected) } else { w.accessibilityTraits.remove(.selected) }
            w.frame = CGRect(x: x, y: 0, width: max(48, ceil(w.sizeThatFits(.zero).width)), height: 48)
            x = w.frame.maxX
        }
        contentSize = CGSize(width: x, height: 48)
        setNeedsLayout()
    }

    /// A finger that rested on a word can still scroll them.
    override func touchesShouldCancel(in v: UIView) -> Bool { true }

    /// How wide all words are.
    var wide: CGFloat { contentSize.width }

    func seeOpen() {
        layoutIfNeeded()
        if let i = tabs.firstIndex(where: \.on) { scrollRectToVisible(words[i].frame, animated: false) }
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        fadeEnds(32, sideways: true)
    }
}

private final class TabWord: Press {
    let line = UIView()

    init() {
        super.init(frame: .zero)
        line.isUserInteractionEnabled = false
        addSubview(line)
    }

    required init?(coder: NSCoder) { fatalError() }

    override func layoutSubviews() {
        super.layoutSubviews()
        guard let words = titleLabel?.frame, let font = titleLabel?.font else { return }
        line.frame = CGRect(x: words.minX, y: words.minY + font.ascender + 5, width: words.width, height: 1)
    }
}

/// "new playlist", which gives its place to a field for the name; "download" beside it, under a video's lines.
@MainActor final class Naming: UIView {
    private let word, download: Press
    let field: NameField

    init(_ look: Palette) {
        word = wordButton("new playlist", 16, look) { Brain.it.tell("new_playlist") }
        download = wordButton("download", 16, look) { Brain.it.tell("download") }
        field = NameField(look.accent, font(16))
        super.init(frame: .zero)
        field.textAlignment = .center
        field.attributedPlaceholder = NSAttributedString(string: "name", attributes: [.foregroundColor: look.soft])
        for v in [word, download, field] { addSubview(v) }
        for b in [word, download] {
            b.titleLabel?.adjustsFontSizeToFitWidth = true
            b.titleLabel?.minimumScaleFactor = 0.5
        }
        download.isHidden = true
        field.isHidden = true
    }

    required init?(coder: NSCoder) { fatalError() }

    var isOpen: Bool { !field.isHidden }

    /// - Parameter name: what the field opens with; nil closes it
    func show(_ name: String?) {
        guard (name != nil) != isOpen else { return }
        word.isHidden = name != nil
        field.open(name)
        setNeedsLayout()
    }

    func keep(_ on: Bool) {
        download.isHidden = !on
        setNeedsLayout()
    }

    /// As wide as the page, it leaves what stands beside its words to be tapped.
    override func hitTest(_ p: CGPoint, with e: UIEvent?) -> UIView? {
        let hit = super.hitTest(p, with: e)
        return hit === self ? nil : hit
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        let one = isOpen ? 200 : ceil(word.sizeThatFits(.zero).width), two = download.isHidden ? 0 : ceil(download.sizeThatFits(.zero).width)
        // Large words are written smaller where they would not fit.
        let fits = min(1, (bounds.width - 16) / max(1, one + two)), a = one * fits, b = two * fits, x = (bounds.width - a - b) / 2
        for v in [word, field] as [UIView] { v.frame = CGRect(x: x, y: 0, width: a, height: 48) }
        download.frame = CGRect(x: x + a, y: 0, width: b, height: 48)
    }
}

/// A field for a playlist's name.
final class NameField: UITextField, UITextFieldDelegate {
    init(_ color: UIColor, _ font: UIFont) {
        super.init(frame: .zero)
        textColor = color
        tintColor = color
        self.font = font
        returnKeyType = .done
        autocapitalizationType = .sentences
        accessibilityLabel = "name"
        delegate = self
        isHidden = true
    }

    required init?(coder: NSCoder) { fatalError() }

    /// What was typed on a screen that another takes the place of.
    static var carried: String?

    func open(_ name: String?) {
        isHidden = name == nil
        if let name {
            text = NameField.carried ?? name
            NameField.carried = nil
            becomeFirstResponder()
        } else { resignFirstResponder() }
    }

    /// The keyboard was put away: so is the question for a name.
    func textFieldDidEndEditing(_ f: UITextField) { if !isHidden, NameField.carried == nil { Brain.it.tell("unname") } }

    /// The field and the keyboard stay while the name is refused.
    func textFieldShouldReturn(_ f: UITextField) -> Bool {
        Brain.it.tell("named", text ?? "")
        return false
    }

    func textField(_ f: UITextField, shouldChangeCharactersIn range: NSRange, replacementString s: String) -> Bool {
        takes(range, s, most: 60)
    }
}

/// The playback choices: rows, the options of one, or the speed and pitch panel, resting at the bottom, nearest the
/// thumb; the playlists' lines and the settings too.
@MainActor final class Choices: UIScrollView {
    /// Lines no wider than this: a name and what it is set to stay one thing.
    static let widest: CGFloat = 480
    private let look: Palette
    private var lines: [ChoiceLine] = []
    private var pace: PacePanel?
    private var all: [Choice] = []
    /// Whether the chosen line is to be brought into sight, or the first, as the lines ask.
    private var seek = false
    private var size = CGSize.zero
    /// All that is in it, which moves as one when a level opens.
    let body = UIView()
    /// What the accent marks: over the picture in fullscreen another colour takes its place.
    var ink: UIColor {
        didSet {
            guard ink != oldValue else { return }
            lines.forEach { $0.ink = ink }
            pace?.ink = ink
        }
    }

    init(_ look: Palette) {
        self.look = look
        ink = look.accent
        super.init(frame: .zero)
        showsVerticalScrollIndicator = false
        contentInsetAdjustmentBehavior = .never
        delaysContentTouches = false
        addSubview(body)
        // Only a touch that no line took comes to this view itself.
        let beside = UITapGestureRecognizer(target: self, action: #selector(tapped))
        beside.cancelsTouchesInView = false
        addGestureRecognizer(beside)
    }

    required init?(coder: NSCoder) { fatalError() }

    @objc private func tapped(_ g: UITapGestureRecognizer) {
        let hit = hitTest(g.location(in: self), with: nil)
        if hit === self || hit === body { Brain.it.tell("let_go") }
    }

    override func touchesShouldCancel(in view: UIView) -> Bool { !(view is Line) }

    /// The lines from the foot up.
    var rising: [UIView] { pace.map { [$0] } ?? lines.reversed() }

    /// Writes each line into the one standing there, so what is being read or scrolled stays put.
    func show(_ next: [Choice]) {
        guard next != all else { return }
        // Other lines than before are brought into sight anew.
        let was = all.map(\.key)
        if next.map(\.key) != was { seek = true }
        all = next
        if let dials = next.first?.pace {
            lines.forEach { $0.removeFromSuperview() }
            lines = []
            let panel = pace ?? PacePanel(look)
            panel.ink = ink
            pace = panel
            body.addSubview(panel)
            panel.show(dials)
        } else {
            pace?.removeFromSuperview()
            pace = nil
            while lines.count > next.count { lines.removeLast().removeFromSuperview() }
            while lines.count < next.count {
                lines.append(ChoiceLine(look) { [weak self] in self?.raised = $0 })
                lines.last!.ink = ink
                body.addSubview(lines.last!)
            }
            // Lines that are moved into an order leave room for that, the first too.
            let ordered = next.contains(where: \.up)
            for (line, choice) in zip(lines, next) { line.write(choice, ordered: ordered) }
        }
        setNeedsLayout()
        read(was)
    }

    /// Which line a screen reader just moved up: it stays with that one.
    private var raised = ""

    /// Tells a screen reader of other lines, and where to go on: at the one that was moved, or else at the chosen one.
    private func read(_ was: [String]) {
        guard UIAccessibility.isVoiceOverRunning, window != nil, all.map(\.key) != was, !all.isEmpty else { return }
        let i = all.firstIndex { $0.key == raised } ?? all.firstIndex(where: \.on) ?? 0
        raised = ""
        layoutIfNeeded()
        UIAccessibility.post(notification: .layoutChanged, argument: i < lines.count ? lines[i] : pace)
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        if size != bounds.size {
            size = bounds.size
            seek = true
        }
        let wide = min(Choices.widest, bounds.width), x = (bounds.width - wide) / 2
        let high = pace?.high ?? lines.map { $0.high(wide) }.reduce(0, +)
        body.bounds.size = CGSize(width: bounds.width, height: max(high, bounds.height))
        body.center = CGPoint(x: bounds.width / 2, y: body.bounds.height / 2)
        var y = body.bounds.height - high
        func put(_ v: UIView, _ h: CGFloat) {
            v.bounds.size = CGSize(width: wide, height: h)
            v.center = CGPoint(x: x + wide / 2, y: y + h / 2)
            y += h
        }
        if let pace { put(pace, high) }
        for l in lines { put(l, l.high(wide)) }
        contentSize = CGSize(width: bounds.width, height: body.bounds.height)
        if seek, bounds.height > 0, !all.isEmpty {
            seek = false
            // The first where they ask for it; else the chosen one in sight, or the foot.
            let at = pace != nil || all[0].top ? 0 : (all.firstIndex(where: \.on).map { lines[$0].frame.maxY } ?? body.bounds.height) - bounds.height
            contentOffset = CGPoint(x: 0, y: max(0, at))
        }
        fadeEnds(28)
    }
}

/// A row of the choices, or an option of one.
private final class ChoiceLine: UIControl {
    private let look: Palette
    private let name, value: UILabel
    private let tick: UIImageView
    private var up: Press!
    private var ordered = false
    private var choice: Choice?
    private let raised: (String) -> Void
    var ink: UIColor { didSet { paint() } }

    init(_ look: Palette, _ raised: @escaping (String) -> Void) {
        self.look = look
        self.raised = raised
        ink = look.accent
        name = label(15, look.soft)
        value = label(15, ink)
        value.textAlignment = .right
        tick = UIImageView(image: Sign.tick.image(ink))
        super.init(frame: .zero)
        up = signButton(.up, ink, "") { [weak self] in if let key = self?.choice?.key { Brain.it.tell("raise", key) } }
        up.tint = look.blank
        for v in [name, value, tick, up] as [UIView] { addSubview(v) }
        isAccessibilityElement = true
        addAction(UIAction { [weak self] _ in
            guard let c = self?.choice else { return }
            // An app cannot open the phone's caption settings, only say where they are.
            if c.phone { say("In the Settings app: Accessibility, Subtitles & Captioning") } else { Brain.it.tell("choose", c.key) }
        }, for: .touchUpInside)
    }

    required init?(coder: NSCoder) { fatalError() }

    /// Whether what it is set to finds no room beside its name: then it stands under it.
    private func under(_ w: CGFloat) -> Bool {
        guard !(value.text ?? "").isEmpty else { return false }
        return name.sizeThatFits(.zero).width + 24 + value.sizeThatFits(.zero).width > w - (ordered ? 60 : 0)
    }

    func high(_ w: CGFloat) -> CGFloat { max(48, (name.numberOfLines == 0 ? name.high(w) : name.font.lineHeight * (under(w) ? 2 : 1)) + 16) }

    func write(_ c: Choice, ordered: Bool) {
        choice = c
        self.ordered = ordered
        name.text = c.name
        // One that only says something, such as why there is nothing to choose, says all of it.
        name.numberOfLines = c.value.isEmpty && (c.off || c.key == "again") ? 0 : 1
        value.text = c.value
        paint()
        tick.isHidden = !c.on
        up.isHidden = !c.up
        isEnabled = !c.off
        accessibilityLabel = c.name
        accessibilityValue = c.toggle ? c.on ? "on" : "off" : c.value.isEmpty ? nil : c.value
        accessibilityIdentifier = "choice \(c.key)"
        accessibilityTraits = c.off ? .staticText : c.on && !c.toggle ? [.button, .selected] : .button
        accessibilityCustomActions = c.up ? [UIAccessibilityCustomAction(name: "move up") { [weak self] _ in
            self?.raised(c.key)
            Brain.it.tell("raise", c.key)
            return true
        }] : nil
        setNeedsLayout()
    }

    private func paint() {
        name.textColor = choice?.on == true ? ink : look.soft
        value.textColor = choice?.off == true ? look.soft : ink
        tick.image = Sign.tick.image(ink)
        up.setImage(Sign.up.image(ink), for: .normal)
    }

    override var isHighlighted: Bool { didSet { backgroundColor = isHighlighted ? look.blank : nil } }

    override func layoutSubviews() {
        super.layoutSubviews()
        let h = bounds.height, end = bounds.width - (ordered ? 60 : 0)
        let a = name.numberOfLines == 0 ? end : min(name.sizeThatFits(.zero).width, end - 32), line = name.font.lineHeight
        if under(bounds.width) {
            name.frame = CGRect(x: 0, y: h / 2 - line, width: end, height: line)
            value.frame = CGRect(x: 0, y: h / 2, width: end, height: line)
        } else {
            name.frame = CGRect(x: 0, y: 0, width: a, height: h)
            value.frame = CGRect(x: a + 24, y: 0, width: max(0, end - a - 24), height: h)
        }
        tick.frame = CGRect(x: end - 32, y: (h - 48) / 2, width: 48, height: 48)
        up.frame = CGRect(x: bounds.width - 48, y: (h - 48) / 2, width: 48, height: 48)
    }
}

/// The speed and pitch panel: a dial each, and "reset" while either differs from normal.
private final class PacePanel: UIView {
    private let look: Palette
    private var dials: [DialView] = []
    private let reset: Press
    var ink: UIColor {
        didSet {
            reset.setTitleColor(ink, for: .normal)
            dials.forEach { $0.ink = ink }
        }
    }

    init(_ look: Palette) {
        self.look = look
        ink = look.accent
        reset = wordButton("reset", 14, look) {}
        super.init(frame: .zero)
        reset.onTap { [weak self] in
            self?.dials.forEach { $0.heed() }
            Brain.it.tell("choose", "reset")
        }
        addSubview(reset)
    }

    required init?(coder: NSCoder) { fatalError() }

    func show(_ pace: Pace) {
        while dials.count > pace.dials.count { dials.removeLast().removeFromSuperview() }
        while dials.count < pace.dials.count {
            dials.append(DialView(look))
            dials.last!.ink = ink
            addSubview(dials.last!)
        }
        for (view, dial) in zip(dials, pace.dials) { view.show(dial) }
        // Keeps its room: the dials are not to move under a finger.
        reset.isHidden = !pace.reset
        setNeedsLayout()
    }

    var high: CGFloat { dials.map { $0.high + 12 }.reduce(0, +) + 48 }

    override func layoutSubviews() {
        super.layoutSubviews()
        var y: CGFloat = 0
        for d in dials {
            d.frame = CGRect(x: 0, y: y, width: bounds.width, height: d.high)
            y = d.frame.maxY + 12
        }
        let wide = max(48, reset.sizeThatFits(.zero).width)
        reset.frame = CGRect(x: (bounds.width - wide) / 2, y: y, width: wide, height: 48)
    }
}

/// A name and what it stands at, over a slider between a step down and a step up. Blood says where it can stand.
private final class DialView: UIView {
    /// The slider's half: the normal stop stands in its middle, and catches a finger that comes this near.
    private static let half = 120.0, near = 8.0
    /// Blood and the player hear no more often than this, and always the last; a held button steps as often.
    private static let often = 0.1

    private let name, value: UILabel
    private let slider: Line
    private var less, more: Press!
    private var dial: Dial?
    private var at = 0
    private var dragging = false, heard = 0.0
    private var waiting: Timer?, repeating: Timer?
    var ink: UIColor {
        didSet {
            value.textColor = ink
            less.setImage(Sign.minus.image(ink), for: .normal)
            more.setImage(Sign.plus.image(ink), for: .normal)
            slider.color(ink)
        }
    }

    init(_ look: Palette) {
        ink = look.accent
        name = label(15, look.soft)
        value = label(15, look.accent, .semibold, digits: true)
        value.textAlignment = .right
        slider = Line(look)
        super.init(frame: .zero)
        less = signButton(.minus, look.accent, "") { [weak self] in self?.step(-1) }
        more = signButton(.plus, look.accent, "") { [weak self] in self?.step(1) }
        for (b, by) in [(less!, -1), (more!, 1)] {
            b.tint = look.blank
            b.addGestureRecognizer(Holding(by, self))
        }
        slider.end = 2 * DialView.half
        slider.onMove = { [weak self] place in
            guard let self else { return }
            dragging = true
            to(stop(place))
        }
        slider.onLet = { [weak self] _ in
            guard let self else { return }
            dragging = false
            slider.now = place(at)
            if waiting != nil { send() }
        }
        slider.onStep = { [weak self] by in self?.step(by) }
        name.isAccessibilityElement = false
        value.isAccessibilityElement = false
        for v in [name, value, less, slider, more] as [UIView] { addSubview(v) }
    }

    required init?(coder: NSCoder) { fatalError() }

    private final class Holding: UILongPressGestureRecognizer {
        let by: Int
        private weak var dial: DialView?

        init(_ by: Int, _ dial: DialView) {
            self.by = by
            self.dial = dial
            super.init(target: nil, action: nil)
            addTarget(self, action: #selector(turned))
        }

        @objc private func turned() {
            guard let dial else { return }
            switch state {
            case .began: dial.repeating = .scheduledTimer(withTimeInterval: DialView.often, repeats: true) { [by] _ in MainActor.assumeIsolated { dial.step(by) } }
            case .ended, .cancelled, .failed:
                dial.repeating?.invalidate()
                dial.repeating = nil
            default: break
            }
        }
    }

    var high: CGFloat { name.font.lineHeight + 48 }

    func show(_ dial: Dial) {
        self.dial = dial
        name.text = dial.name
        slider.accessibilityLabel = dial.name
        less.accessibilityLabel = dial.less
        more.accessibilityLabel = dial.more
        // While a finger leads, or its last word is still to be sent, Blood is behind.
        guard !dragging, waiting == nil, dial.at == at || CACurrentMediaTime() > heard + 3 * DialView.often else { return }
        at = dial.at
        slider.now = place(at)
        write()
    }

    /// What Blood says next is newer than anything told here.
    func heed() {
        waiting?.invalidate()
        waiting = nil
        heard = 0
    }

    private func step(_ by: Int) {
        to(at + by)
        slider.now = place(at)
    }

    /// Takes it to a stop by hand: written at once, heard soon.
    private func to(_ stop: Int) {
        guard let dial else { return }
        let stop = max(0, min(dial.stops.count - 1, stop))
        guard stop != at else { return }
        at = stop
        write()
        waiting?.invalidate()
        waiting = .scheduledTimer(withTimeInterval: max(0, heard + DialView.often - CACurrentMediaTime()), repeats: false) { [weak self] _ in
            MainActor.assumeIsolated { self?.send() }
        }
    }

    private func send() {
        waiting?.invalidate()
        waiting = nil
        heard = CACurrentMediaTime()
        if let dial { Brain.it.tell("choose", "\(dial.key) \(dial.stops[at].value)") }
    }

    private func write() {
        guard let dial else { return }
        value.text = dial.stops[at].name
        for v in [slider, less, more] as [UIView] { v.accessibilityValue = dial.stops[at].said }
        for (b, on) in [(less!, at > 0), (more!, at < dial.stops.count - 1)] {
            b.isEnabled = on
            b.alpha = on ? 1 : 0.3
        }
    }

    /// Where on the slider a stop stands.
    private func place(_ stop: Int) -> Double {
        guard let dial, stop != dial.normal else { return DialView.half }
        let off = Double(stop - dial.normal), side = Double(off < 0 ? dial.normal : dial.stops.count - 1 - dial.normal)
        return DialView.half + (off < 0 ? -1 : 1) * (DialView.near + abs(off) * (DialView.half - DialView.near) / side)
    }

    /// The stop a place on the slider means.
    private func stop(_ place: Double) -> Int {
        guard let dial else { return 0 }
        let off = place - DialView.half, side = Double(off < 0 ? dial.normal : dial.stops.count - 1 - dial.normal)
        return dial.normal + (off < 0 ? -1 : 1) * Int((max(0, abs(off) - DialView.near) * side / (DialView.half - DialView.near)).rounded())
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        let w = bounds.width, a = name.font.lineHeight
        name.frame = CGRect(x: 0, y: 0, width: w / 2, height: a)
        value.frame = CGRect(x: w / 2, y: 0, width: w / 2, height: a)
        less.frame = CGRect(x: 0, y: a, width: 48, height: 48)
        more.frame = CGRect(x: w - 48, y: a, width: 48, height: 48)
        slider.frame = CGRect(x: 48, y: a, width: w - 96, height: 48)
    }
}

/// A line to drag along: a hairline, firmer up to where it stands, with a dot there and a gap where each chapter starts.
@MainActor final class Line: UIControl {
    private let rest = CAShapeLayer(), done = CAShapeLayer(), dot = CALayer()
    var end = 1.0 { didSet { if end != oldValue { setNeedsLayout() } } }
    var now = 0.0 { didSet { if now != oldValue { setNeedsLayout() } } }
    /// Where the gaps are, in the line's own measure.
    var gaps: [Double] = [] { didSet { if gaps != oldValue { setNeedsLayout() } } }
    /// While a finger leads, and where it lets go; one step by a screen reader.
    var onMove: (Double) -> Void = { _ in }
    var onLet: (Double) -> Void = { _ in }
    var onStep: (Int) -> Void = { _ in }

    /// Of the part up to where it stands, and of the dot; at once.
    func color(_ color: UIColor) {
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        done.fillColor = color.cgColor
        dot.backgroundColor = color.cgColor
        CATransaction.commit()
    }

    init(_ look: Palette) {
        super.init(frame: .zero)
        rest.fillColor = look.hairline.cgColor
        done.fillColor = look.accent.cgColor
        dot.backgroundColor = look.accent.cgColor
        dot.cornerRadius = 5.5
        dot.bounds.size = CGSize(width: 11, height: 11)
        for l in [rest, done, dot] { layer.addSublayer(l) }
        isAccessibilityElement = true
        accessibilityTraits = .adjustable
    }

    required init?(coder: NSCoder) { fatalError() }

    /// Room at both ends for the dot.
    private let side: CGFloat = 16

    override func layoutSubviews() {
        super.layoutSubviews()
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        let room = bounds.width - 2 * side, y = bounds.midY, at = side + room * CGFloat(end > 0 ? min(1, now / end) : 0)
        let all = UIBezierPath(), some = UIBezierPath()
        var from = side
        // Many short ones would leave no line between them.
        for x in gaps.filter({ $0 > 0 && $0 < end }).map({ side + room * CGFloat($0 / end) }) + [side + room] where x - from >= 5 || x == side + room {
            let to = x == side + room ? x : x - 1
            all.append(UIBezierPath(rect: CGRect(x: from, y: y - 0.5, width: max(0, to - from), height: 1)))
            if at > from { some.append(UIBezierPath(rect: CGRect(x: from, y: y - 1, width: min(to, at) - from, height: 2))) }
            from = x + 1
        }
        rest.path = all.cgPath
        done.path = some.cgPath
        dot.position = CGPoint(x: at, y: y)
        dot.isHidden = !isEnabled
        CATransaction.commit()
    }

    override var isEnabled: Bool { didSet { setNeedsLayout() } }

    /// A finger that came down beside it goes on along it, and leaves it.
    func lead(_ t: UITouch, begins: Bool) {
        if begins { led = true }
        if led { take(t) }
    }
    func leave() { if led { onLet(now) } }

    private func take(_ t: UITouch) {
        now = Double(max(0, min(1, (t.location(in: self).x - side) / max(1, bounds.width - 2 * side)))) * end
        onMove(now)
    }

    /// Whether the finger on it leads: one that held the line of the video before is no more than resting on it.
    private var led = false
    func letGo() { led = false }

    override func beginTracking(_ t: UITouch, with e: UIEvent?) -> Bool {
        led = true
        take(t)
        return true
    }
    override func continueTracking(_ t: UITouch, with e: UIEvent?) -> Bool { if led { take(t) }; return true }
    override func endTracking(_ t: UITouch?, with e: UIEvent?) { leave() }
    override func cancelTracking(with e: UIEvent?) { leave() }
    override func accessibilityIncrement() { onStep(1) }
    override func accessibilityDecrement() { onStep(-1) }
}

/// A menu's coming and going: its lines rise a little and fade in, those nearest the thumb first, and leave the same way,
/// quicker, while what shades the page and what stands at its foot fade along. Lines a level deeper slide in from the
/// right, back from the left. What is on its way out can no longer be tapped.
@MainActor final class Motion {
    private let lines: Choices, shade: UIView, foot: UIView
    /// What shows where the lines go, and comes back as they do.
    private let under: [UIView]
    private(set) var open = false
    /// Whether there is anything of the lines to see.
    var there: Bool { !lines.isHidden }
    private var depth = 0
    /// Counts the ways, so that one overtaken does not end the next.
    private var way = 0

    init(_ lines: Choices, shade: UIView, foot: UIView, under: [UIView] = []) {
        self.lines = lines
        self.shade = shade
        self.foot = foot
        self.under = under
        lines.isHidden = true
        shade.isHidden = true
        foot.isHidden = true
    }

    /// - Parameter all: the lines as Blood has them, nil while it has none: those standing stay for the way out
    func fill(_ all: [Choice]?, _ depth: Int) {
        guard let all else { return }
        let was = self.depth
        self.depth = depth
        lines.show(all)
        guard open, depth != was, soft else { return }
        // Not from nothing: no moment is blank.
        lines.body.transform = CGAffineTransform(translationX: depth > was ? 24 : -24, y: 0)
        lines.body.alpha = 0.3
        UIView.animate(withDuration: 0.18, delay: 0, options: [.curveEaseOut, .allowUserInteraction]) {
            self.lines.body.transform = .identity
            self.lines.body.alpha = 1
        }
    }

    /// - Parameters:
    ///   - shaded: whether the shade belongs to the menu here
    ///   - footed: whether the foot stands now, with the menu or without
    func stand(_ open: Bool, shaded: Bool, footed: Bool) {
        let turned = open != self.open
        self.open = open
        lines.isUserInteractionEnabled = open
        foot.isUserInteractionEnabled = footed
        if footed { foot.isHidden = false } else if open || !there { foot.isHidden = true }
        if !shaded { shade.isHidden = true } else if open { shade.isHidden = false }
        guard turned else {
            if footed { foot.alpha = 1 }
            return
        }
        way += 1
        let mine = way
        if open {
            if lines.isHidden { shade.alpha = 0; if footed { foot.alpha = 0 } }
            lines.isHidden = false
            lines.layoutIfNeeded()
        }
        let seen = lines.rising.filter { $0.frame.maxY > lines.contentOffset.y && $0.frame.minY < lines.contentOffset.y + lines.bounds.height }
        let apart = seen.count < 2 ? 0 : min(0.02, 0.07 / Double(seen.count - 1))
        let out = { (v: UIView) in
            v.alpha = 0
            v.transform = CGAffineTransform(translationX: 0, y: 14)
        }
        if open { seen.forEach(out) }
        for (i, line) in seen.enumerated() {
            UIView.animate(withDuration: soft ? open ? 0.15 : 0.1 : 0, delay: soft ? Double(i) * (open ? apart : apart / 2) : 0,
                           options: [.curveEaseOut, .beginFromCurrentState, .allowUserInteraction]) {
                if open {
                    line.alpha = 1
                    line.transform = .identity
                } else { out(line) }
            }
        }
        UIView.animate(withDuration: soft ? open ? 0.22 : 0.14 : 0, delay: 0, options: [.curveEaseOut, .beginFromCurrentState, .allowUserInteraction]) {
            self.shade.alpha = open ? 1 : 0
            // One that stands without the menu is not its to fade.
            self.foot.alpha = footed ? 1 : 0
            for v in self.under { v.alpha = open ? 0 : 1 }
        } completion: { _ in
            guard mine == self.way, !open else { return }
            self.gone(footed)
        }
    }

    private func gone(_ footed: Bool) {
        for line in lines.rising {
            line.alpha = 1
            line.transform = .identity
        }
        lines.isHidden = true
        shade.isHidden = true
        if !footed { foot.isHidden = true }
        lines.show([])
        depth = 0
    }

    /// The page goes: nothing of the menu is left for its next time.
    func drop() {
        way += 1
        open = false
        for v in under { v.alpha = 1 }
        gone(false)
    }

    /// Whether there is anyone to see it move, and the phone has it moving.
    private var soft: Bool { !still && !UIAccessibility.isReduceMotionEnabled && lines.window != nil }
    /// Whether the page itself was not there before: then it has its lines as it has all else.
    var still = false
}
