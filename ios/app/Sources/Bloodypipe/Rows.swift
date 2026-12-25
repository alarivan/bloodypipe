import UIKit

/// A list of videos, channels and playlists; the history's and the playlists' have headings between them. On the video's
/// page also of its chapters or comments. Videos may stand side by side, then a line of the list holds several; all else
/// takes a line of its own.
///
/// Every line's height is worked out before it is shown, so that a place in the list can be gone back to exactly.
@MainActor final class Rows: UITableView, UITableViewDataSource, UITableViewDelegate, UIGestureRecognizerDelegate {
    private let look: Palette
    private(set) var rows: [Row] = []
    /// `rows`, `grid`, `cards` or `own`, as Blood says, and how many videos stand side by side.
    private(set) var layout = "rows"
    private(set) var across = 1
    /// The first row of each line, and after the last line the end.
    private var starts = [0]
    private var highs: [String: CGFloat] = [:]
    private var width: CGFloat = 0
    private var patterns: [String: RowView] = [:]
    /// The row of the chapter playing, or -1.
    var here = -1 { didSet { if here != oldValue { rewrite() } } }

    /// One for the list: which heading stands where may change between two taps.
    private var unhurried = Unhurried()
    var onTap: (Row) -> Void = { _ in }
    var onHold: (Row) -> Void = { Brain.it.tell("hold", $0.id) }
    /// The list was moved by a finger, and its end is near.
    var onDrag: () -> Void = {}
    var onEnd: () -> Void = {}
    /// A tap that met no row.
    var onNothing: () -> Void = {}
    /// Whether what scrolls out fades.
    var fades = false

    // A row dragged by its handle: a copy of it follows the finger, the others make room.
    private var lifted: UIView?
    private var from = 0, to = 0
    private var grip: CGFloat = 0, finger: CGFloat = 0
    private var rolling: CADisplayLink?
    /// What came while a row was dragged.
    private var held: [Row]?

    init(_ look: Palette) {
        self.look = look
        super.init(frame: .zero, style: .plain)
        dataSource = self
        delegate = self
        backgroundColor = .clear
        separatorStyle = .none
        showsVerticalScrollIndicator = false
        contentInsetAdjustmentBehavior = .never
        estimatedRowHeight = 0
        estimatedSectionHeaderHeight = 0
        estimatedSectionFooterHeight = 0
        sectionHeaderTopPadding = 0
        insetsContentViewsToSafeArea = false
        keyboardDismissMode = .onDrag
        let drag = UILongPressGestureRecognizer(target: self, action: #selector(dragged))
        drag.minimumPressDuration = 0
        drag.delegate = self
        addGestureRecognizer(drag)
        let beside = UITapGestureRecognizer(target: self, action: #selector(tapped))
        beside.delegate = self
        beside.cancelsTouchesInView = false
        addGestureRecognizer(beside)
    }

    required init?(coder: NSCoder) { fatalError() }

    // MARK: What is in it

    /// Where the list stands: the first row in sight, -1 for what is above all, and how far below the top it begins.
    var place: (row: Int, y: CGFloat) {
        get {
            guard let line = lineAtTop, line > 0 || contentOffset.y + contentInset.top >= rectForRow(at: IndexPath(row: 0, section: 0)).minY else {
                return (-1, -contentOffset.y - contentInset.top)
            }
            return (starts[line], y(of: line))
        }
        set {
            layoutIfNeeded()
            guard newValue.row >= 0, !rows.isEmpty else { roll(to: -newValue.y); return }
            let line = self.line(min(newValue.row, rows.count - 1))
            roll(to: rectForRow(at: IndexPath(row: line, section: 0)).minY - newValue.y)
        }
    }

    /// The place kept while the list changes its width, until a finger scrolls it or it shows something else.
    var anchor: (row: Int, y: CGFloat)?

    /// The first of which more is in sight than not.
    private var lineAtTop: Int? { indexPathsForVisibleRows?.first { rectForRow(at: $0).midY > contentOffset.y + contentInset.top }?.row }

    private func y(of line: Int) -> CGFloat { rectForRow(at: IndexPath(row: line, section: 0)).minY - contentOffset.y - contentInset.top }

    /// - Parameter y: how much of the list lies above its top
    private func roll(to y: CGFloat) {
        let end = max(0, contentSize.height + contentInset.top + contentInset.bottom - bounds.height)
        let want = max(0, min(end, y)) - contentInset.top
        if abs(contentOffset.y - want) > 0.5 { setContentOffset(CGPoint(x: 0, y: want), animated: false) }
    }

    private func line(_ row: Int) -> Int { max(0, (starts.firstIndex { $0 > row } ?? starts.count) - 1) }

    /// Shows other rows. What is being read stays where it stands, though rows come or go above it.
    /// - Parameter keeps: which rows are held on to; the first of them in sight is
    func set(_ next: [Row], keeping keeps: (Row) -> Bool = { _ in true }) {
        if lifted != nil { held = next; return }
        guard next != rows else { return }
        // As a download does each second: loaded anew, the row under a finger would become another one.
        if next.count == rows.count, zip(next, rows).allSatisfy({ $0.id == $1.id && $0.kind == $1.kind }) {
            rows = next
            UIView.performWithoutAnimation { performBatchUpdates { rewrite() } }
            return
        }
        anchor = nil
        var kept: (id: String, was: Int, y: CGFloat)?
        if contentOffset.y + contentInset.top > 0 {
            let ids = Set(next.map(\.id))
            for path in indexPathsForVisibleRows ?? [] where path.row < starts.count - 1 {
                let row = rows[starts[path.row]]
                guard ids.contains(row.id), keeps(row) else { continue }
                // One moved up, as one just watched does, is not followed.
                if let now = next.firstIndex(where: { $0.id == row.id }), now < starts[path.row], next.count >= rows.count { continue }
                kept = (row.id, starts[path.row], y(of: path.row))
                break
            }
        }
        rows = next
        divide()
        guard let kept, let now = next.firstIndex(where: { $0.id == kept.id }) else { return }
        place = (now, kept.y)
    }

    /// Lays the videos out anew where this differs from before; the one at the top stays there.
    func shape(_ layout: String, _ across: Int) {
        guard layout != self.layout || across != self.across else { return }
        callOff()
        let at = place
        self.layout = layout
        self.across = across
        highs = [:]
        divide()
        if !rows.isEmpty { place = at }
    }

    private func divide() {
        starts = []
        var i = 0
        while i < rows.count {
            starts.append(i)
            var end = i + 1
            if shares(i) { while end < rows.count, end < i + across, shares(end) { end += 1 } }
            i = end
        }
        starts.append(rows.count)
        reloadData()
        layoutIfNeeded()
    }

    /// Whether the row is a video that shares its line: not one of one's own playlist, nor a single row to a line.
    private func shares(_ i: Int) -> Bool { layout != "own" && !(layout == "rows" && across == 1) && rows[i].isVideo }

    /// The rows written anew where they are, also those iOS keeps ready out of sight.
    private func rewrite() { reconfigureRows(at: (0..<max(0, starts.count - 1)).map { IndexPath(row: $0, section: 0) }) }

    /// The first row tinted, or the first of all.
    var marked: Int { rows.firstIndex(where: \.mark) ?? 0 }

    override func layoutSubviews() {
        if width != bounds.width {
            width = bounds.width
            highs = [:]
            reloadData()
        }
        super.layoutSubviews()
        if fades { fadeEnds(28) }
        if lifted != nil { shift() }
    }

    // MARK: Lines

    private func kind(_ line: Int) -> String {
        let row = rows[starts[line]]
        if shares(starts[line]) { return "beside \(layout) \(across)" }
        switch row.kind {
        case "channel", "day", "chapter", "comment", "said", "thread": return row.kind
        default: return "video"
        }
    }

    private func make(_ kind: String) -> RowView {
        switch kind {
        case "channel": ChannelRow(look)
        case "day": DayRow(look) { [weak self] in self?.unhurried.tap() == true }
        case "chapter": ChapterRow(look)
        case "comment": CommentRow(look)
        case "said", "thread": SaidRow(look)
        case "beside grid \(across)": CellRow(look, card: false)
        case "beside cards \(across)": CellRow(look, card: true)
        default: VideoRow(look)
        }
    }

    /// The line's cells, side by side, and what is left free at its sides.
    private func parts(_ line: Int) -> (rows: Range<Int>, across: Int, edge: CGFloat) {
        let some = starts[line]..<starts[line + 1]
        guard shares(starts[line]) else { return (some, 1, 0) }
        return (some, across, layout == "grid" ? 14 : layout == "cards" ? 10 : 0)
    }

    func tableView(_ t: UITableView, numberOfRowsInSection section: Int) -> Int { starts.count - 1 }

    func tableView(_ t: UITableView, heightForRowAt path: IndexPath) -> CGFloat {
        guard bounds.width > 0 else { return 1 }
        let kind = kind(path.row), (some, across, edge) = parts(path.row)
        let wide = (bounds.width - contentInset.left - contentInset.right - 2 * edge) / CGFloat(across)
        let pattern = patterns[kind] ?? make(kind)
        patterns[kind] = pattern
        return some.map { i in
            let key = "\(rows[i].hashValue)"
            if let had = highs[key] { return had }
            pattern.write(rows[i])
            let high = pattern.arrange(wide)
            highs[key] = high
            return high
        }.max() ?? 0
    }

    func tableView(_ t: UITableView, cellForRowAt path: IndexPath) -> UITableViewCell {
        let kind = kind(path.row)
        let line = dequeueReusableCell(withIdentifier: kind) as? Line_ ?? Line_(style: .default, reuseIdentifier: kind)
        let (_, across, edge) = parts(path.row)
        line.edge = edge
        while line.cells.count < across { line.add(make(kind)) }
        fill(line, path.row)
        return line
    }

    private func fill(_ line: Line_, _ at: Int) {
        let (some, _, _) = parts(at)
        for (k, cell) in line.cells.enumerated() {
            let i = some.lowerBound + k
            cell.isHidden = i >= some.upperBound
            guard i < some.upperBound else { continue }
            let row = rows[i]
            cell.write(row)
            cell.show(row, here: i == here)
            cell.tap = { [weak self] in self?.onTap(row) }
            cell.hold = row.canBeHeld ? { [weak self] in self?.onHold(row) } : nil
            if row.drag {
                cell.moves = [("move up", i > 0 ? { [weak self] in self?.step(i, i - 1) } : nil), ("move down", i < rows.count - 1 ? { [weak self] in self?.step(i, i + 1) } : nil)]
            } else { cell.moves = [] }
            cell.name(row)
        }
    }

    func tableView(_ t: UITableView, willDisplay cell: UITableViewCell, forRowAt path: IndexPath) {
        if path.row > starts.count - 8 { DispatchQueue.main.async { self.onEnd() } }
    }

    func scrollViewWillBeginDragging(_ s: UIScrollView) {
        anchor = nil
        onDrag()
    }

    // MARK: Taps and dragging

    func gestureRecognizer(_ g: UIGestureRecognizer, shouldReceive touch: UITouch) -> Bool {
        let at = touch.location(in: self)
        if g is UITapGestureRecognizer {
            guard let path = indexPathForRow(at: at), let line = cellForRow(at: path) as? Line_ else { return tableHeaderView?.frame.contains(at) != true }
            return !line.cells.contains { !$0.isHidden && $0.bounds.contains(touch.location(in: $0)) }
        }
        // By its handle a row is dragged, and everywhere else the list.
        let handle = Hand.turned(at.x, bounds.width) > bounds.width - 56 && (indexPathForRow(at: at).map { rows[starts[$0.row]].drag } ?? false)
        return g is UILongPressGestureRecognizer ? handle : g === panGestureRecognizer ? !handle : true
    }

    /// At the left a handle stands where the swipe back begins, which goes first.
    func gestureRecognizer(_ g: UIGestureRecognizer, shouldRequireFailureOf other: UIGestureRecognizer) -> Bool {
        g is UILongPressGestureRecognizer && other is UIScreenEdgePanGestureRecognizer
    }

    /// The hand changed: the buttons go to the other side.
    func handed() { for case let line as Line_ in visibleCells { line.cells.forEach { $0.setNeedsLayout() } } }

    @objc private func tapped() { onNothing() }

    @objc private func dragged(_ g: UILongPressGestureRecognizer) {
        switch g.state {
        case .began: lift(g.location(in: self))
        case .changed:
            finger = g.location(in: superview).y
            move()
        case .ended: if lifted != nil { drop(to) }
        default: callOff()
        }
    }

    private func lift(_ at: CGPoint) {
        guard let path = indexPathForRow(at: at), let cell = cellForRow(at: path), let copy = cell.snapshotView(afterScreenUpdates: false) else { return }
        // One still flying stops.
        setContentOffset(contentOffset, animated: false)
        from = path.row
        to = from
        grip = at.y - cell.frame.minY
        finger = convert(at, to: superview).y
        copy.frame = cell.frame
        copy.backgroundColor = look.waterBottom
        let tint = UIView(frame: copy.bounds)
        tint.backgroundColor = look.blank
        copy.insertSubview(tint, at: 0)
        addSubview(copy)
        lifted = copy
        panGestureRecognizer.isEnabled = false
        shift()
        rolling = CADisplayLink(target: self, selector: #selector(creep))
        rolling?.add(to: .main, forMode: .common)
    }

    /// The row goes where the finger does, and takes the place its middle is over.
    private func move() {
        guard let lifted else { return }
        let y = convert(CGPoint(x: 0, y: finger), from: superview).y - grip
        lifted.frame.origin.y = y
        let first = rectForRow(at: IndexPath(row: 0, section: 0)).minY
        // Rows that may be dragged are of one kind; their heights still differ with their titles.
        to = indexPathForRow(at: CGPoint(x: 10, y: max(first + 1, min(contentSize.height - 1, y + lifted.bounds.height / 2))))?.row ?? to
        shift()
    }

    /// Those between where the row was and where it is step aside.
    private func shift() {
        guard let lifted else { return }
        for cell in visibleCells {
            guard let at = indexPath(for: cell)?.row else { continue }
            let by: CGFloat = at > from && at <= to ? -lifted.bounds.height : at < from && at >= to ? lifted.bounds.height : 0
            cell.transform = CGAffineTransform(translationX: 0, y: by)
            cell.alpha = at == from ? 0 : 1
        }
        bringSubviewToFront(lifted)
    }

    @objc private func creep(_ clock: CADisplayLink) {
        let y = finger - frame.minY, end: CGFloat = 64
        let way: CGFloat = y < contentInset.top + end ? -1 : y > bounds.height - contentInset.bottom - end ? 1 : 0
        guard way != 0 else { return }
        roll(to: contentOffset.y + contentInset.top + way * 360 * (clock.targetTimestamp - clock.timestamp))
        move()
    }

    /// The rows are about to be others, or unseen: a dragged one stays where it was.
    func callOff() { if lifted != nil { drop(from) } }

    private func drop(_ at: Int) { drop(from, at) }

    /// A screen reader moves a row, and stays with it.
    private func step(_ from: Int, _ to: Int) {
        drop(from, to)
        let line = cellForRow(at: IndexPath(row: self.line(to), section: 0)) as? Line_
        UIAccessibility.post(notification: .layoutChanged, argument: line?.cells.first)
        UIAccessibility.post(notification: .announcement, argument: "\(to + 1) of \(rows.count)")
    }

    /// Nothing else is touched while a finger has a row.
    override func hitTest(_ p: CGPoint, with e: UIEvent?) -> UIView? { lifted == nil ? super.hitTest(p, with: e) : self }

    override func didMoveToWindow() {
        super.didMoveToWindow()
        if window == nil { callOff() }
    }

    /// The row was let go at another's place: shown so at once, and told to Blood.
    private func drop(_ from: Int, _ to: Int) {
        rolling?.invalidate()
        rolling = nil
        panGestureRecognizer.isEnabled = true
        lifted?.removeFromSuperview()
        lifted = nil
        for cell in visibleCells {
            cell.transform = .identity
            cell.alpha = 1
        }
        if from != to {
            Brain.it.tell("move", "\(rows[from].id) \(rows[to].id)")
            rows.insert(rows.remove(at: from), at: to)
            held = nil
            divide()
        } else if let next = held {
            held = nil
            set(next)
        }
    }
}

/// A line of the list: one row, or several videos side by side.
final class Line_: UITableViewCell {
    private(set) var cells: [RowView] = []
    var edge: CGFloat = 0

    override init(style: CellStyle, reuseIdentifier: String?) {
        super.init(style: style, reuseIdentifier: reuseIdentifier)
        backgroundColor = .clear
        selectionStyle = .none
    }

    required init?(coder: NSCoder) { fatalError() }

    func add(_ cell: RowView) {
        cells.append(cell)
        contentView.addSubview(cell)
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        let wide = (contentView.bounds.width - 2 * edge) / CGFloat(max(1, cells.count))
        for (k, cell) in cells.enumerated() { cell.frame = CGRect(x: edge + CGFloat(k) * wide, y: 0, width: wide, height: contentView.bounds.height) }
    }

    override func prepareForReuse() {
        super.prepareForReuse()
        transform = .identity
        alpha = 1
    }
}

// MARK: - The kinds of rows

/// A row: what is written in it, and where.
class RowView: UIControl, UIGestureRecognizerDelegate {
    let look: Palette
    var tap: () -> Void = {}
    var hold: (() -> Void)?
    var moves: [(String, (() -> Void)?)] = []
    private var tinted = false, pressed: String?

    init(_ look: Palette) {
        self.look = look
        super.init(frame: .zero)
        isAccessibilityElement = true
        accessibilityTraits = .button
        addAction(UIAction { [weak self] _ in if self?.stays == true { self?.tap() } }, for: .touchUpInside)
        let long = UILongPressGestureRecognizer(target: self, action: #selector(heldDown))
        long.delegate = self
        addGestureRecognizer(long)
    }

    required init?(coder: NSCoder) { fatalError() }

    /// The row is meant, though a link may lie in its middle.
    override func accessibilityActivate() -> Bool {
        if isEnabled { tap() }
        return isEnabled
    }

    /// Writes what its height goes by.
    func write(_ row: Row) {}
    /// Shows the rest of it.
    func show(_ row: Row, here: Bool) { tint(row.mark) }
    /// Puts everything in its place at this width; the height that takes.
    func arrange(_ w: CGFloat) -> CGFloat { 0 }
    /// Things a screen reader can do with the row.
    func deeds(_ row: Row) -> [(String, () -> Void)] { [] }
    func said(_ row: Row) -> String { [row.title, row.channel, row.about].filter { !$0.isEmpty }.joined(separator: ", ") }

    final func name(_ row: Row) {
        setNeedsLayout()
        accessibilityLabel = said(row)
        accessibilityIdentifier = row.id
        if row.mark { accessibilityTraits.insert(.selected) } else { accessibilityTraits.remove(.selected) }
        let all = deeds(row) + moves.compactMap { m in m.1.map { (m.0, $0) } } + (hold.map { [("hold", $0)] } ?? [])
        accessibilityCustomActions = all.map { deed in UIAccessibilityCustomAction(name: deed.0) { _ in deed.1(); return true } }
    }

    func tint(_ on: Bool) {
        tinted = on
        backgroundColor = on || isHighlighted ? look.blank : nil
    }

    /// A slow press on what cannot be held, or on a button, is a tap all the same.
    func gestureRecognizer(_ g: UIGestureRecognizer, shouldReceive touch: UITouch) -> Bool {
        pressed = accessibilityIdentifier
        return hold != nil && !(touch.view is UIButton)
    }

    /// Whether it shows what it did when the finger came down; the list may have moved on meanwhile.
    var stays: Bool { pressed == accessibilityIdentifier }

    @objc private func heldDown(_ g: UILongPressGestureRecognizer) {
        guard g.state == .began, stays else { return }
        UIImpactFeedbackGenerator(style: .medium).impactOccurred()
        hold?()
    }

    override var isHighlighted: Bool { didSet { backgroundColor = isHighlighted || tinted ? look.blank : nil } }

    override func layoutSubviews() {
        super.layoutSubviews()
        _ = arrange(bounds.width)
    }
}

/// The button at a row's end by the hand: forgetting one watched, pausing one coming or going on with it.
private extension RowView {
    func corner(_ row: Row, _ b: Press) {
        let coming = row.kind == "coming", halted = row.kind == "halted"
        b.isHidden = !(coming || halted || row.kind == "watched")
        b.setImage((coming ? Sign.pause : halted ? .play : .forget).image(coming || halted ? look.accent : look.soft), for: .normal)
        b.accessibilityLabel = cornerName(row)
    }

    func cornerName(_ row: Row) -> String { (row.kind == "coming" ? "Pause " : row.kind == "halted" ? "Resume " : "Forget ") + row.title }

    func cornerDeed(_ row: Row) -> [(String, () -> Void)] {
        guard ["coming", "halted", "watched"].contains(row.kind) else { return [] }
        return [(cornerName(row), { Brain.it.tell(row.kind == "watched" ? "unwatch" : "toggle", row.id) })]
    }

    func progress(_ row: Row) -> String {
        guard row.seen > 0 else { return "" }
        if row.kind == "coming" || row.kind == "halted" { return "\(row.seen)% downloaded" }
        return row.seen == 100 ? "Watched" : "\(row.seen)% watched"
    }
}

/// The one way a video or a playlist is shown in a list; in the history, with a button that forgets it, and in the queue
/// and one's own playlists with a handle to drag it by.
private final class VideoRow: RowView {
    private let image: Thumbnail, stack = UIView(), handle = UIImageView()
    private let title, channel, about: UILabel
    private var forget: Press!
    private var row: Row?

    override init(_ look: Palette) {
        image = Thumbnail(look)
        title = label(15, look.text, lines: 2)
        channel = label(13, look.soft)
        about = label(13, look.soft)
        super.init(look)
        forget = signButton(.forget, look.soft, "") { [weak self] in if let self, let row, stays { cornerDeed(row).first?.1() } }
        stack.backgroundColor = look.hairline
        stack.layer.cornerRadius = 10
        handle.image = Sign.handle.image(look.soft)
        stack.isUserInteractionEnabled = false
        for v in [stack, image, title, channel, about, handle, forget] as [UIView] { addSubview(v) }
    }

    required init?(coder: NSCoder) { fatalError() }

    override func write(_ row: Row) {
        self.row = row
        title.text = row.title
        channel.text = row.channel
        about.text = row.about
        // Why a download stopped, and that a tap tries it again; or how much of a paused one is here.
        about.numberOfLines = row.kind == "halted" ? 0 : 1
        stack.isHidden = row.kind != "playlist" && row.kind != "mine"
        handle.isHidden = !row.drag
        corner(row, forget)
    }

    override func show(_ row: Row, here: Bool) {
        super.show(row, here: here)
        Pictures.show(image, row.large.isEmpty ? row.image : row.large, or: row.image, night: !look.light)
        image.seen(row.seen)
    }

    override func arrange(_ w: CGFloat) -> CGFloat {
        let down: CGFloat = stack.isHidden ? 0 : 4, button: CGFloat = forget.isHidden && handle.isHidden ? 0 : 36
        let l = 20 + (Hand.left ? button : 0), x = l + 128 + 14, end = w - 20 - (Hand.left ? 0 : button), wide = max(40, end - x)
        let a = title.high(wide), b = channel.high(wide), c = about.high(wide)
        image.frame = CGRect(x: l, y: 4 + down, width: 128, height: 72)
        stack.frame = CGRect(x: l + 8, y: 4, width: 112, height: 14)
        title.frame = CGRect(x: x, y: 4, width: wide, height: a)
        channel.frame = CGRect(x: x, y: title.frame.maxY + (b > 0 ? 2 : 0), width: wide, height: b)
        about.frame = CGRect(x: x, y: channel.frame.maxY, width: wide, height: c)
        let high = max(80 + down, about.frame.maxY + 4)
        for v in [forget, handle] as [UIView] { v.frame = CGRect(x: Hand.left ? 8 : w - 56, y: (high - 48) / 2, width: 48, height: 48) }
        return high
    }

    override func said(_ row: Row) -> String { [super.said(row), progress(row)].filter { !$0.isEmpty }.joined(separator: ", ") }
    override func deeds(_ row: Row) -> [(String, () -> Void)] { cornerDeed(row) }
}

/// A video in a grid, its picture over its title, channel and facts; or as a card, larger, with one line of facts.
private final class CellRow: RowView {
    private let card: Bool
    private let image: Thumbnail
    private let title, channel, about: UILabel
    private var forget: Press!
    private var row: Row?

    init(_ look: Palette, card: Bool) {
        self.card = card
        image = Thumbnail(look)
        title = label(card ? 16 : 13, look.text, lines: 2)
        channel = label(12, look.soft)
        about = label(card ? 13 : 12, look.soft)
        super.init(look)
        forget = signButton(.forget, look.soft, "") { [weak self] in if let self, let row, stays { cornerDeed(row).first?.1() } }
        for v in [image, title, channel, about, forget] as [UIView] { addSubview(v) }
    }

    required init?(coder: NSCoder) { fatalError() }

    override func write(_ row: Row) {
        self.row = row
        title.text = row.title
        channel.text = card ? "" : row.channel
        about.text = card ? [row.channel, row.about].filter { !$0.isEmpty }.joined(separator: " · ") : row.about
        corner(row, forget)
    }

    override func show(_ row: Row, here: Bool) {
        super.show(row, here: here)
        Pictures.show(image, row.large.isEmpty ? row.image : row.large, or: row.image, night: !look.light)
        image.seen(row.seen)
    }

    override func arrange(_ w: CGFloat) -> CGFloat {
        let side: CGFloat = card ? 10 : 6, top: CGFloat = card ? 10 : 8
        let wide = w - 2 * side, button: CGFloat = forget.isHidden ? 0 : 36, words = wide - button, x = side + (Hand.left ? button : 0)
        image.frame = CGRect(x: side, y: top, width: wide, height: (wide * 9 / 16).rounded())
        title.frame = CGRect(x: x, y: image.frame.maxY + top, width: words, height: title.high(words))
        channel.frame = CGRect(x: x, y: title.frame.maxY + 2, width: words, height: channel.high(words))
        about.frame = CGRect(x: x, y: channel.frame.maxY + (card ? 2 : 0), width: words, height: about.high(words))
        forget.frame = CGRect(x: Hand.left ? side - 12 : w - side - 36, y: image.frame.maxY, width: 48, height: 48)
        return max(about.frame.maxY, forget.isHidden ? 0 : forget.frame.maxY) + top
    }

    override func said(_ row: Row) -> String { [super.said(row), progress(row)].filter { !$0.isEmpty }.joined(separator: ", ") }
    override func deeds(_ row: Row) -> [(String, () -> Void)] { cornerDeed(row) }
}

/// A channel in a list, among search results with its subscribers.
private final class ChannelRow: RowView {
    private let image: Pictured
    private let title, about: UILabel

    override init(_ look: Palette) {
        image = Pictured(round: 22, look)
        title = label(16, look.text)
        about = label(13, look.soft)
        super.init(look)
        for v in [image, title, about] { addSubview(v) }
    }

    required init?(coder: NSCoder) { fatalError() }

    override func write(_ row: Row) {
        title.text = row.title
        about.text = row.about
    }

    override func show(_ row: Row, here: Bool) {
        super.show(row, here: here)
        Pictures.show(image, row.image, night: !look.light)
    }

    override func arrange(_ w: CGFloat) -> CGFloat {
        let wide = w - 100, a = title.high(wide), b = about.high(wide), high = max(64, a + b + 20)
        image.frame = CGRect(x: 20, y: (high - 44) / 2, width: 44, height: 44)
        title.frame = CGRect(x: 80, y: (high - a - b) / 2, width: wide, height: a)
        about.frame = CGRect(x: 80, y: title.frame.maxY, width: wide, height: b)
        return high
    }
}

/// A heading; at its right "forget all", "pause all", or how much there is.
private final class DayRow: RowView {
    private let title: UILabel
    private let all: Press
    private var id = ""

    init(_ look: Palette, _ meant: @escaping () -> Bool) {
        title = label(13, look.soft, lines: 0)
        all = wordButton("", 13, look) {}
        super.init(look)
        isAccessibilityElement = false
        title.accessibilityTraits = .header
        all.onTap { [weak self] in
            guard let self, meant() else { return }
            Brain.it.tell(id == "coming" ? "pause_all" : "forget_all")
        }
        all.contentEdgeInsets = UIEdgeInsets(top: 0, left: 12, bottom: 0, right: 12)
        addSubview(title)
        addSubview(all)
    }

    required init?(coder: NSCoder) { fatalError() }

    override func write(_ row: Row) {
        id = row.id
        title.text = row.title
        all.setTitle(row.about, for: .normal)
        all.isHidden = row.about.isEmpty
        // The total is only read.
        all.isUserInteractionEnabled = row.id != "kept"
        all.setTitleColor(row.id == "kept" ? look.soft : look.accent, for: .normal)
    }

    override func arrange(_ w: CGFloat) -> CGFloat {
        let wide = all.isHidden ? 0 : all.sizeThatFits(.zero).width, room = max(60, w - 40 - max(0, wide - 12)), a = title.high(room)
        let high = max(all.isHidden ? 0 : 48, a + 20)
        title.frame = CGRect(x: 20, y: high - 4 - a, width: room, height: a)
        // Its words stand on the heading's line.
        all.frame = CGRect(x: w - 8 - wide, y: high - 4 - a / 2 - 24, width: wide, height: 48)
        return high
    }

    override var isHighlighted: Bool { get { false } set {} }
}

/// A chapter: its name, and where it starts.
private final class ChapterRow: RowView {
    private let title, about: UILabel

    override init(_ look: Palette) {
        title = label(15, look.soft, lines: 2)
        about = label(13, look.soft, digits: true)
        super.init(look)
        addSubview(title)
        addSubview(about)
    }

    required init?(coder: NSCoder) { fatalError() }

    override func write(_ row: Row) {
        title.text = row.title
        about.text = row.about
    }

    override func show(_ row: Row, here: Bool) {
        super.show(row, here: here)
        title.textColor = here ? look.accent : look.soft
        about.textColor = title.textColor
        accessibilityValue = here ? "Playing" : nil
    }

    override func arrange(_ w: CGFloat) -> CGFloat {
        let time = about.sizeThatFits(.zero), wide = w - 48 - 16 - time.width, a = title.high(wide), high = max(48, a + 8)
        title.frame = CGRect(x: 24, y: (high - a) / 2, width: wide, height: a)
        about.frame = CGRect(x: w - 24 - time.width, y: (high - time.height) / 2, width: time.width, height: time.height)
        return high
    }
}

/// A comment: who and when, what, and its likes and replies. A reply stands further in, a line at its side.
private final class CommentRow: RowView {
    private let title, about: UILabel
    private let text = Linked()
    private let replies: Press
    private let thread = UIView()
    private var row: Row?

    override init(_ look: Palette) {
        title = label(13, look.soft)
        about = label(13, look.soft)
        replies = wordButton("", 13, look) {}
        super.init(look)
        replies.onTap { [weak self] in if let id = self?.row?.id { Brain.it.tell("replies", id) } }
        replies.contentEdgeInsets = .zero
        thread.backgroundColor = look.hairline
        for v in [thread, title, text, about, replies] as [UIView] { addSubview(v) }
    }

    required init?(coder: NSCoder) { fatalError() }

    override func write(_ row: Row) {
        self.row = row
        title.text = row.title
        text.say(row.text, row.times, font(14), look.text, link: look.text)
        text.textContainer.maximumNumberOfLines = row.whole ? 0 : 6
        about.text = row.about
        replies.setTitle(row.replies, for: .normal)
        replies.isHidden = row.replies.isEmpty
        replies.accessibilityLabel = row.replies
        thread.isHidden = row.under.isEmpty
    }

    override func arrange(_ w: CGFloat) -> CGFloat {
        let x: CGFloat = thread.isHidden ? 24 : 48, wide = w - x - 24
        title.frame = CGRect(x: x, y: 6, width: wide, height: title.high(wide))
        text.frame = CGRect(x: x, y: title.frame.maxY, width: wide, height: text.high(wide))
        let beside = about.sizeThatFits(.zero), some = replies.isHidden ? CGSize.zero : replies.sizeThatFits(.zero)
        let line = max(beside.height, replies.isHidden ? 0 : title.high(wide))
        about.frame = CGRect(x: x, y: text.frame.maxY, width: min(wide, beside.width), height: line)
        // 48 to tap, reaching up under the text, whose times and addresses come first.
        replies.frame = CGRect(x: about.frame.maxX, y: about.frame.midY - 24, width: max(48, some.width + 16), height: 48)
        replies.contentHorizontalAlignment = .left
        thread.frame = CGRect(x: 24, y: 0, width: 1, height: bounds.height)
        return about.frame.maxY + 14
    }

    override func hitTest(_ p: CGPoint, with e: UIEvent?) -> UIView? {
        if text.link(at: convert(p, to: text)) != nil { return text }
        let hit = super.hitTest(p, with: e)
        return hit === text ? self : hit
    }

    override func said(_ row: Row) -> String { [row.title, row.text, row.about, row.replies].filter { !$0.isEmpty }.joined(separator: ", ") }

    override func deeds(_ row: Row) -> [(String, () -> Void)] {
        (row.replies.isEmpty ? [] : [(row.open ? "hide replies" : "show replies", { Brain.it.tell("replies", row.id) })])
            + text.links.map { link in (link.0, { Linked.go(link.1) }) }
    }
}

/// What there is to say in a list's place, at its end, or under a comment's replies: loading, none, failed, or more.
private final class SaidRow: RowView {
    private let words: UILabel
    private let thread = UIView()
    private var told = ""

    override init(_ look: Palette) {
        words = label(16, look.text, .light, lines: 0)
        super.init(look)
        thread.backgroundColor = look.hairline
        addSubview(thread)
        addSubview(words)
    }

    required init?(coder: NSCoder) { fatalError() }

    override func show(_ row: Row, here: Bool) {
        super.show(row, here: here)
        // Not for each time it is written: once for what is new.
        if told != row.id + row.under { UIAccessibility.post(notification: .announcement, argument: said(row)) }
        told = row.id + row.under
    }

    override func write(_ row: Row) {
        words.text = said(row)
        let small = row.kind == "thread", tapped = row.id == "failed" || row.id == "more"
        words.font = small ? font(13) : font(16, .light)
        words.textAlignment = small ? .natural : .center
        words.textColor = small ? tapped ? look.accent : look.soft : look.text
        thread.isHidden = !small
        isEnabled = tapped
        accessibilityTraits = tapped ? .button : .staticText
    }

    override func arrange(_ w: CGFloat) -> CGFloat {
        let left: CGFloat = thread.isHidden ? 24 : 48, a = words.high(w - left - 24), high = max(48, a + (thread.isHidden ? 48 : 16))
        words.frame = CGRect(x: left, y: (high - a) / 2, width: w - left - 24, height: a)
        thread.frame = CGRect(x: 24, y: 0, width: 1, height: high)
        return high
    }

    override func said(_ row: Row) -> String {
        switch row.id {
        case "loading": "Loading…"
        case "none": "Nothing found"
        case "more": "more replies"
        default: "Couldn't reach YouTube.\nTap to try again."
        }
    }
}

/// A text whose times and addresses can be tapped; every other tap is for what lies under it.
final class Linked: UITextView, UITextViewDelegate {
    init() {
        // The older layout says where a letter stands.
        let store = NSTextStorage(), layout = NSLayoutManager(), box = NSTextContainer(size: CGSize(width: 0, height: CGFloat.greatestFiniteMagnitude))
        box.widthTracksTextView = true
        box.lineFragmentPadding = 0
        box.lineBreakMode = .byTruncatingTail
        store.addLayoutManager(layout)
        layout.addTextContainer(box)
        super.init(frame: .zero, textContainer: box)
        backgroundColor = .clear
        isEditable = false
        isScrollEnabled = false
        textContainerInset = .zero
        delegate = self
        // Its own name would hide the links from a screen reader where it stands alone.
        textDragInteraction?.isEnabled = false
    }

    required init?(coder: NSCoder) { fatalError() }

    private var said = "", times: [Time] = [], written: UIFont?

    private static let addresses = try! NSDataDetector(types: NSTextCheckingResult.CheckingType.link.rawValue)

    /// - Parameter times: to be jumped to, each where it stands in UTF-16
    func say(_ words: String, _ times: [Time], _ font: UIFont, _ color: UIColor, link: UIColor) {
        // iOS adds to a text what it needs to draw it, so it is not compared with the one here.
        guard words != said || times != self.times || font != written || textStorage.length == 0 else { return }
        said = words
        self.times = times
        written = font
        let text = words.spaced(font, color)
        for m in Linked.addresses.matches(in: words, range: NSRange(location: 0, length: text.length)) {
            if let url = m.url, url.isWeb { text.addAttribute(.link, value: url, range: m.range) }
        }
        for t in times where t.to <= text.length && t.from < t.to {
            text.addAttribute(.link, value: URL(string: "time:\(t.at)")!, range: NSRange(location: t.from, length: t.to - t.from))
        }
        linkTextAttributes = [.foregroundColor: link, .underlineStyle: NSUnderlineStyle.single.rawValue]
        attributedText = text
    }

    func high(_ width: CGFloat) -> CGFloat { textStorage.length == 0 ? 0 : ceil(sizeThatFits(CGSize(width: width, height: .greatestFiniteMagnitude)).height) }

    func link(at p: CGPoint) -> URL? {
        guard textStorage.length > 0, bounds.contains(p) else { return nil }
        let glyph = layoutManager.glyphIndex(for: p, in: textContainer)
        guard layoutManager.boundingRect(forGlyphRange: NSRange(location: glyph, length: 1), in: textContainer).insetBy(dx: -4, dy: -4).contains(p) else { return nil }
        return textStorage.attribute(.link, at: layoutManager.characterIndexForGlyph(at: glyph), effectiveRange: nil) as? URL
    }

    func textView(_ v: UITextView, primaryActionFor item: UITextItem, defaultAction: UIAction) -> UIAction? {
        guard case .link(let url) = item.content else { return defaultAction }
        return UIAction { _ in Linked.go(url) }
    }

    static func go(_ url: URL) {
        if url.scheme == "time", let at = Double(url.absoluteString.dropFirst(5)) { Playback.it.seek(at) } else { follow(url) }
    }

    /// Its times and addresses, as they are read and where they lead.
    var links: [(String, URL)] {
        var out: [(String, URL)] = []
        textStorage.enumerateAttribute(.link, in: NSRange(location: 0, length: textStorage.length)) { url, range, _ in
            guard let url = url as? URL else { return }
            out.append(((url.scheme == "time" ? "go to " : "open ") + (textStorage.string as NSString).substring(with: range), url))
        }
        return out
    }

    func textView(_ v: UITextView, menuConfigurationFor item: UITextItem, defaultMenu: UIMenu) -> UITextItem.MenuConfiguration? {
        if case .link(let url) = item.content, url.scheme == "time" { return nil }
        return .init(menu: defaultMenu)
    }
}
