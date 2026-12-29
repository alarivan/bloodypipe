import UIKit

/// The search page: one word on still water, which sinks to the thumb when there are results to read. Channels, lists,
/// the feed, the history and the playlists are shown in the same list, with their words at the foot, or in the history's
/// place the same field, to filter it. While a video is held the foot says what can be done with it. A video tapped
/// opens `Page` over it.
@MainActor final class Home: UIViewController, Screen, UITextFieldDelegate, UIGestureRecognizerDelegate {
    private let look = Look.here
    /// All but the video's page.
    private let root = Under()
    private let water: Water, surface: Surface, results: Rows, message: UILabel, field = UITextField()
    private let head: HeadView, wordList: WordList, tabs: TabRow, strip: Strip
    private var clear, leave, settings: Press!
    private var question: Question!
    private let veil: Gradient, lines: Choices, naming: Naming
    private var menu: Motion!
    private var page: Page!
    private(set) var sink: Sink!

    private var frame: Frame?
    private var state: String { frame?.state ?? "" }
    private var query: String { frame?.query ?? "" }
    private var over: Bool { frame?.over ?? false }
    private var held: Bool { frame?.held ?? false }
    private var adding: Bool { frame?.add ?? false }
    private var find: String? { frame?.find }
    /// Whether the lines over the search stand.
    private var picking: Bool { frame?.lines != nil && page.id == 0 }
    /// Whether a new installation was not told the hand yet: until then its still page is only that question.
    private var asks: Bool { (frame?.hand == "ask" || question.isGoing) && !over && query.isEmpty && !field.isFirstResponder }
    private var unhurried = Unhurried()
    /// What a screen reader was last told of the search.
    private var heard: String?
    /// How long the list was when more was asked for: once for each length.
    private var askedAt = 0
    /// The list shown, as Blood counts them, and where each one left was scrolled to, on a screen drawn anew too.
    private var shown = -1
    private static var places: [Int: (row: Int, y: CGFloat)] = [:]
    /// Where the search stands: 0 in the middle of the water, 1 at the bottom.
    private var down: CGFloat = 0, sinksTo: CGFloat = 0
    private var sinking: Glide?
    /// How far the keyboard comes up.
    private(set) var keyboard: CGFloat = 0
    /// What stands at the list's foot takes this much of it.
    private var foot: CGFloat = 0
    /// How large the screen was when it was laid out last.
    private var size = CGSize.zero
    /// How the screen may be turned, besides as the phone is held.
    private var turns: UIInterfaceOrientationMask
    /// Whether fullscreen was asked for, not only come by turning the phone: then turning back does not end it.
    private var asked = false

    /// What a screen had that the one in its place goes on with.
    struct Kept {
        let typed: String?
        var turns = UIInterfaceOrientationMask.allButUpsideDown, full = false, asked = false
        var video = 0, reading: (row: Int, y: CGFloat) = (-1, 0), about: CGFloat = 0
    }

    private var before: Kept?

    init(_ before: Kept?) {
        self.before = before
        turns = before?.turns ?? .allButUpsideDown
        water = Water(look)
        surface = Surface(look)
        results = Rows(look)
        message = label(18, look.text, .light, lines: 0)
        head = HeadView(look)
        wordList = WordList(look)
        tabs = TabRow(look, small: false)
        strip = Strip(look)
        veil = Gradient([look.veilTop, look.veilMiddle, look.waterBottom])
        lines = Choices(look)
        naming = Naming(look)
        super.init(nibName: nil, bundle: nil)
    }

    required init?(coder: NSCoder) { fatalError() }

    // MARK: The screen

    override func loadView() {
        view = UIView()
        view.backgroundColor = look.waterTop
        // Nothing has its place before the first frame.
        root.isHidden = true
        // A second finger is not to reach the search while the first moves the page.
        root.shut = { [weak self] in self?.sink.under == true }
        view.addSubview(root)
        page = Page(self)
        view.addSubview(page)
        sink = Sink(page, strip, held: { [weak self] in self?.held ?? false }, shown: { [weak self] in self?.covered() })
        menu = Motion(lines, shade: veil, foot: naming)
        clear = signButton(.clear, look.accent, "Clear search") { [weak self] in
            guard let self else { return }
            if field.isFirstResponder { field.text = ""; typed() } else if find != nil { Brain.it.tell("typing") } else { search("") }
        }
        leave = signButton(.back, look.accent, "Back") { [weak self] in self?.goBack() }
        settings = signButton(.choices, look.accent, "Settings") { Brain.it.tell("settings") }
        question = Question(look, water, surface, field, settings, onAnswer: { Brain.it.tell("hand", $0 ? "left" : "right") }, after: { [weak self] in self?.arrange(false) })
        message.textAlignment = .center
        message.isUserInteractionEnabled = true
        message.addGestureRecognizer(UITapGestureRecognizer(target: self, action: #selector(retry)))
        for v in [water, results, surface, question, wordList, message, field, clear, tabs, leave, strip, veil, lines, settings, naming] as [UIView] { root.addSubview(v) }
        // By name, for what heads a list is not found inside it.
        root.accessibilityElements = [question!, head, results, message, wordList, veil, lines, naming, leave, field, clear, tabs, settings, strip]

        field.textAlignment = .center
        field.textColor = look.accent
        field.tintColor = look.accent
        field.returnKeyType = .search
        field.autocorrectionType = .no
        field.autocapitalizationType = .none
        field.delegate = self
        field.accessibilityLabel = "search"
        field.accessibilityIdentifier = "field"
        field.addTarget(self, action: #selector(typed), for: .editingChanged)

        results.tableHeaderView = head
        results.onTap = { [weak self] row in
            self?.putKeyboardAway()
            Brain.it.tell("play", row.id)
        }
        results.onHold = { [weak self] row in
            // What can be done with it stands where the keyboard would cover it.
            self?.putKeyboardAway()
            Brain.it.tell("hold", row.id)
        }
        results.onNothing = { Brain.it.tell("let_go") }
        results.onDrag = { [weak self] in
            guard let self, let frame else { return }
            putKeyboardAway()
            if frame.asking || held { Brain.it.tell("scrolled") }
            // The rest of the list did not come: a new scroll asks again.
            if state == "failed" { Brain.it.tell("retry") }
        }
        results.onEnd = { [weak self] in
            guard let self, state == "ready", results.rows.count != askedAt else { return }
            askedAt = results.rows.count
            Brain.it.tell("more")
        }
        wordList.onNothing = { [weak self] in self?.putKeyboardAway() }
        wordList.onTap = { [weak self] in self?.search($0) }
        tabs.onTap = { [weak self] at, open in
            guard let self, !held || unhurried.tap() else { return }
            // The open one again: back to the top, where what is new will show.
            if open { results.place = (-1, 0) }
            Brain.it.tell("tab", String(at))
        }
        let taps = UITapGestureRecognizer(target: self, action: #selector(tappedWater))
        water.addGestureRecognizer(taps)
        let beside = UITapGestureRecognizer(target: self, action: #selector(tappedVeil))
        veil.isUserInteractionEnabled = true
        veil.act = { Brain.it.tell("let_go") }
        veil.accessibilityLabel = "Close"
        veil.accessibilityTraits = .button
        veil.addGestureRecognizer(beside)
        let edge = UIScreenEdgePanGestureRecognizer(target: self, action: #selector(swiped))
        edge.edges = .left
        edge.delegate = self
        view.addGestureRecognizer(edge)
        let lift = UIPanGestureRecognizer(target: self, action: #selector(lifted))
        lift.delegate = self
        strip.addGestureRecognizer(lift)
    }

    override func viewDidLoad() {
        super.viewDidLoad()
        let center = NotificationCenter.default
        center.addObserver(self, selector: #selector(clockChanged), name: UIApplication.significantTimeChangeNotification, object: nil)
        center.addObserver(self, selector: #selector(keyboardMoves), name: UIResponder.keyboardWillChangeFrameNotification, object: nil)
        center.addObserver(self, selector: #selector(keyboardMoves), name: UIResponder.keyboardWillHideNotification, object: nil)
        UIDevice.current.beginGeneratingDeviceOrientationNotifications()
        center.addObserver(self, selector: #selector(upright), name: UIDevice.orientationDidChangeNotification, object: nil)
    }

    @objc private func clockChanged() {
        if frame?.feed_days == true, view.window?.windowScene?.activationState == .foregroundActive { Brain.it.tell("shown") }
    }

    /// Another screen takes this one's place: it finds the list where it was.
    func giveWay() -> Kept {
        if shown >= 0 { Home.places[shown] = results.place }
        NameField.carried = [naming.field, page.nameField(), head.renaming].first { $0.isFirstResponder }?.text
        let read = page.reading
        return Kept(typed: field.isFirstResponder ? field.text : nil, turns: turns, full: page.isFull, asked: asked, video: page.id, reading: read.place, about: read.about)
    }

    /// The search being typed. What the history is filtered by is none.
    var typing: String? { field.isFirstResponder && find == nil ? field.text : nil }

    private func goOn(_ kept: Kept) {
        if page.id != 0, page.id == kept.video {
            page.reading = (kept.reading, kept.about)
            asked = kept.asked
            if kept.full { fill(true) }
        } else { Levels.full(false) }
        if let typed = kept.typed {
            field.becomeFirstResponder()
            field.text = typed
            self.typed()
        }
    }

    override var preferredStatusBarStyle: UIStatusBarStyle { (page.id == 0 || sink.past) && look.light ? .darkContent : .lightContent }
    override var prefersStatusBarHidden: Bool { page.isFull }
    override var prefersHomeIndicatorAutoHidden: Bool { page.isFull }
    override var supportedInterfaceOrientations: UIInterfaceOrientationMask { UIDevice.current.userInterfaceIdiom == .pad ? .all : turns }

    override func viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        root.frame = view.bounds
        if page.transform.isIdentity { page.frame = view.bounds }
        for v in [water, surface, question, veil] as [UIView] { v.frame = root.bounds }
        guard view.bounds.width > 0 else { return }
        if size == .zero {
            size = view.bounds.size
            // Not before: a list without a width has no places to go back to.
            Brain.it.watch(self)
            if let kept = before {
                before = nil
                goOn(kept)
            }
            return
        }
        // While a window is made wider and narrower it is one place that is read, however the lines divide.
        let turned = size != view.bounds.size, at = turned ? results.anchor ?? results.place : results.place
        size = view.bounds.size
        if turned { reshape() }
        place()
        guard turned else { return }
        if head.show(frame?.head, width: headWide) { results.tableHeaderView = head }
        results.place = at
        results.anchor = at
    }

    override func viewWillTransition(to size: CGSize, with c: UIViewControllerTransitionCoordinator) {
        super.viewWillTransition(to: size, with: c)
        sink.reset()
        c.animate(alongsideTransition: nil) { _ in self.upright() }
        guard page.id != 0, UIDevice.current.userInterfaceIdiom == .phone else { return }
        // A phone turned on its side while a video plays shows it in fullscreen.
        // Asked for holds only for a tall picture: a wide one the queue went on to is not to stand in it upright.
        if size.width > size.height { fill(true) } else if turns == .allButUpsideDown && !(asked && page.tall) { asked = false; fill(false) }
    }

    // MARK: What Blood says

    func run(_ errand: Errand) { Errands.run(errand, self) }

    func show(_ next: Frame) {
        // Drawn anew, in the look's colours.
        if next.look != Look.name {
            Look.name = next.look
            (view.window?.windowScene?.delegate as? SceneDelegate)?.draw()
            return
        }
        let before = frame
        frame = next
        if before == nil {
            // The list needs its width before it can be gone back to where it was.
            results.shape(next.lists, across(next.lists))
            place()
            root.isHidden = false
        }
        if (next.hand == "left") != Hand.left {
            Hand.left.toggle()
            results.handed()
            wordList.subviews.forEach { $0.setNeedsLayout() }
            strip.setNeedsLayout()
            page.handed()
        }
        // Every new search passes through an empty list, one for the same words too.
        if next.videos.isEmpty { askedAt = 0 }
        // A link that was pasted opened, and left the search as it was.
        if !field.isFirstResponder, field.text != said { field.text = said }
        let playing = next.playing, small = playing?.small == true, other = next.page != shown
        list(next, covered: playing != nil && !small)
        tabs.show(next.tabs)
        if other { DispatchQueue.main.async { self.tabs.seeOpen() } }
        wordList.show(next.words, field.text ?? "")
        let open = page.id != 0
        // The small video made large comes up out of the strip.
        let enlarged = playing != nil && !small && strip.id == playing!.id && strip.isOpen
        sink.about(playing)
        // First the one that comes, so the list's foot stays where it is.
        if small { strip.show(playing) }
        page.show(small ? nil : playing, next)
        if !small { strip.show(nil) }
        // On the video's page it has its own.
        let mine = page.id == 0
        // A screen drawn anew has them where they were.
        menu.still = before == nil
        menu.fill(mine ? next.lines : nil, next.depth)
        menu.stand(mine && next.lines != nil, shaded: true, footed: mine && next.add)
        if mine && next.add { naming.keep(next.download) }
        naming.show(mine && next.add ? next.naming : nil)
        if head.name(mine && !next.add ? next.naming : nil) { results.tableHeaderView = head }
        arrange(before != nil)
        // The list may be wider now than when its head was written.
        if head.show(next.head, width: headWide) { results.tableHeaderView = head }
        if open != (page.id != 0) { opened() }
        // Another one than was asked for with the finger stands at once.
        if playing == nil || !open && page.id != 0 && !enlarged { sink.reset() } else if enlarged { sink.rise() }
    }

    /// Fills the list. One left comes back where it was, and rows stay under the finger when others come above.
    private func list(_ next: Frame, covered: Bool) {
        let turned = next.page != shown, fresh = results.rows.isEmpty
        if turned {
            Home.places[shown] = results.place
            shown = next.page
            askedAt = 0
            results.callOff()
        }
        if head.show(next.head, width: headWide) { results.tableHeaderView = head }
        // Under the video's page the lines stay as they were, however the phone is turned.
        results.shape(next.lists, covered ? results.across : across(next.lists))
        results.set(next.videos)
        if turned { results.place = Home.places[next.page] ?? (-1, 0) } else if fresh { results.place = (-1, 0) }
    }

    /// How many videos stand side by side in the width there is.
    private func across(_ layout: String) -> Int {
        let wide = Int(view.bounds.width)
        switch layout {
        case "rows": return wide >= 600 ? 2 : 1
        case "grid": return max(2, wide / 200)
        case "cards": return max(1, wide / 380)
        default: return 1
        }
    }

    private func reshape() {
        guard let frame, page.id == 0 || sink.under else { return }
        results.shape(frame.lists, across(frame.lists))
    }

    private var headWide: CGFloat { results.bounds.width - results.contentInset.left - results.contentInset.right }

    /// The video page came or went.
    private func opened() {
        covered()
        if page.id != 0 {
            if view.bounds.width > view.bounds.height, UIDevice.current.userInterfaceIdiom == .phone { fill(true) }
        } else { turn(.allButUpsideDown) }
    }

    /// More or less of the search is to be seen: covered, it rests, out of a screen reader's way too.
    private func covered() {
        root.isHidden = page.id != 0 && !sink.under
        root.accessibilityElementsHidden = page.id != 0
        if root.isHidden { results.callOff() }
        setNeedsStatusBarAppearanceUpdate()
        // The strip and what stands on it.
        place()
    }

    // MARK: Fullscreen

    /// - Parameter wide: whether the picture is wider than high
    func full(_ on: Bool, wide: Bool) {
        if UIDevice.current.userInterfaceIdiom == .phone {
            if !on { turn(page.id == 0 ? .allButUpsideDown : .portrait) } else if wide { turn(.landscape) }
        }
        asked = on
        fill(on)
        upright()
    }

    /// Left by its button or by back, the page stays upright however the phone is held, until it has been upright once:
    /// from then on turning it brings fullscreen again.
    @objc private func upright() {
        guard turns == .portrait, UIDevice.current.orientation == .portrait, view.bounds.height > view.bounds.width else { return }
        turn(.allButUpsideDown)
    }

    private func turn(_ how: UIInterfaceOrientationMask) {
        guard how != turns else { return }
        turns = how
        setNeedsUpdateOfSupportedInterfaceOrientations()
        if how != .allButUpsideDown { view.window?.windowScene?.requestGeometryUpdate(.iOS(interfaceOrientations: how)) }
    }

    private func fill(_ on: Bool) {
        page.setFull(on)
        Levels.full(on)
        setNeedsStatusBarAppearanceUpdate()
        setNeedsUpdateOfHomeIndicatorAutoHidden()
    }

    // MARK: What stands where

    /// What the field says while it is not typed in.
    private var said: String { find ?? query }

    /// Shows what belongs now: what to search for while typing, else what was found; the history stays while typed.
    private func arrange(_ slowly: Bool) {
        let typing = field.isFirstResponder && find == nil, searched = !query.isEmpty, empty = results.rows.isEmpty
        let failed = empty && state == "failed", nothing = empty && (searched || over) && state == "ready"
        results.isHidden = typing || (empty && !head.isShown)
        wordList.isHidden = !typing
        // A held video's actions, "new playlist" or lines on a veil stand in its place.
        field.isHidden = asks || held || adding || frame?.setting == true || picking || (over && find == nil)
        message.text = failed ? "Couldn't reach YouTube.\nTap to try again." : find?.trimmingCharacters(in: .whitespaces).isEmpty == true ? "Nothing watched yet" : "Nothing found"
        // A playlist with nothing in it yet says so itself.
        let silent = typing || !(failed || nothing && !adding && !head.isList)
        if !silent && (message.isHidden || heard != message.text) {
            heard = message.text
            UIAccessibility.post(notification: .announcement, argument: heard)
        }
        message.isHidden = silent
        // Behind the lines only the way back to it is read.
        results.accessibilityElementsHidden = picking
        veil.isAccessibilityElement = picking
        message.accessibilityTraits = failed ? .button : .staticText
        settle(typing || searched || over ? 1 : 0, slowly && !over)
        place()
    }

    private func settle(_ to: CGFloat, _ slowly: Bool) {
        guard to != sinksTo else { return }
        sinksTo = to
        sinking?.stop()
        sinking = Glide(down, to, slowly && !UIAccessibility.isReduceMotionEnabled ? 0.5 : 0) { [weak self] at in
            self?.down = at
            self?.place()
        }
    }

    /// Puts the search where it stands now, above the keyboard, as large as its words allow.
    private func place() {
        let w = root.bounds.width, height = root.bounds.height, safe = view.clear, room = w - 128
        guard height > 0, room > 0, frame != nil else { return }
        let typing = field.isFirstResponder, keys = keyboard > 0, bottom = max(safe.bottom, keyboard)
        // On a wide screen what is read stands in the middle, no wider than 600; videos side by side take it all.
        let spare = max(0, (w - safe.left - safe.right - 600) / 2), side = results.across > 1 ? 0 : spare
        // The small video stands at the very foot, and what stood there stands on it.
        let stripped = (strip.isOpen || sink.under) && !typing && !keys && !picking
        strip.isHidden = !stripped
        strip.sides = (safe.left + spare, safe.right + spare)
        let stripHigh = Strip.high + safe.bottom
        strip.frame = CGRect(x: 0, y: height - stripHigh, width: w, height: stripHigh)
        let under = stripped ? max(bottom, stripHigh - 16) : bottom
        // Beneath a standing page nothing moves: it may go down again.
        if page.id == 0 || sink.under || foot == 0 { foot = under }
        // The list ends above what stands at its foot.
        let inset = UIEdgeInsets(top: safe.top + 4, left: 0, bottom: foot + 100, right: 0)
        let list = CGRect(x: safe.left + side, y: 0, width: w - safe.left - safe.right - 2 * side, height: height)
        if results.contentInset != inset || results.frame != list {
            let start = results.place
            results.frame = list
            results.contentInset = inset
            // What is being read stays there; a list at its start does too.
            results.place = start.row < 0 && start.y >= 0 ? (-1, 0) : start
        }
        let words = (field.text ?? "").isEmpty ? (find == nil ? "search" : "search history") : field.text!
        // Long words are written smaller, with a little room left for the caret; past the least size they scroll.
        let scale = UIFontMetrics.default.scaledValue(for: 100) / 100, big = 58 * min(1.4, scale), small = 26 * min(1.6, scale)
        let measured = (words as NSString).size(withAttributes: [.font: UIFont.systemFont(ofSize: big, weight: .thin)]).width
        let fits = max(18, big * 0.94 * room / max(1, measured)), large = min(big, fits), least = min(small, fits)
        let size = large + (least - large) * down, font = UIFont.systemFont(ofSize: size, weight: down > 0.5 ? .light : .thin)
        if abs((field.font?.pointSize ?? 0) - size) > 0.2 || field.font?.fontName != font.fontName { field.font = font }
        if field.placeholder != words || field.attributedPlaceholder == nil, (field.text ?? "").isEmpty {
            field.attributedPlaceholder = NSAttributedString(string: words, attributes: [.foregroundColor: look.accent])
        }
        let middle = (height - under) * 0.42, low = height - under - (keys ? 44 : 40), y = middle + (low - middle) * down
        field.frame = CGRect(x: 64, y: y - 40, width: room, height: 80)
        let both = w + safe.left - safe.right
        clear.center = CGPoint(x: Hand.turned(w - safe.right - 36, both), y: y)
        clear.alpha = down
        clear.isHidden = held || adding || picking || (over && find == nil) || (field.text ?? "").isEmpty
        // On the still page only, and at once: not when the search has risen back to its place.
        let still = sinksTo == 0 && !over && query.isEmpty && !typing && !held && !asks
        // The sliders end where the settings' lines do; on a wide screen, in the middle.
        let wide = max(0, (w - safe.left - safe.right - Choices.widest - 48) / 2)
        settings.center = CGPoint(x: Hand.turned(w - safe.right - wide - 36, both), y: low)
        settings.isHidden = !still
        leave.center = CGPoint(x: Hand.turned(safe.left + 36, both), y: low)
        leave.isHidden = !over || typing || keys || picking
        // Beside the way back or the sliders the words stand in the middle too, while there is room.
        let free = w - safe.left - safe.right, sides: CGFloat = 60
        let first = over ? sides : still && spare > 0 ? sides + wide : 0, last = still ? sides + wide : over ? max(0, min(sides, free - sides - tabs.wide)) : 0
        let most = free - first - last, wides = min(most, tabs.wide)
        tabs.frame = CGRect(x: safe.left + (Hand.left ? last : first) + (most - wides) / 2, y: low - 24, width: wides, height: 48)
        tabs.isHidden = asks || typing || keys || adding || frame?.setting == true || picking
        // On their way out the lines stay where they stood, though the small video comes back under them.
        if menu.open || !menu.there {
            naming.frame = CGRect(x: 0, y: low - 24, width: w, height: 48)
            let at = CGRect(x: safe.left + 24, y: safe.top, width: w - safe.left - safe.right - 48, height: max(0, low - 36 - safe.top))
            if lines.frame != at { lines.frame = at }
        }
        // The words end where the search begins, which grows with larger text.
        wordList.frame = CGRect(x: safe.left + spare, y: safe.top, width: w - safe.left - safe.right - 2 * spare, height: max(0, low - 30 - safe.top))
        let box = message.sizeThatFits(CGSize(width: w - 48, height: height))
        message.frame = CGRect(x: 24, y: (height - under - box.height) / 2 - 24, width: w - 48, height: box.height + 48)
        // Where the field's letters stand.
        let base = y - font.lineHeight / 2 + font.ascender
        surface.set(held || (over && find == nil) || field.isHidden && !question.isGoing ? "" : words, font, room: room, base: base, down: down, top: safe.top)
        // Covered, or read over, it is still.
        water.set(!root.isHidden && (down < 1 || (state == "loading" && results.rows.isEmpty && !typing)), middle + 32)
        if root.isHidden { surface.moving = false }
        let asked = asks
        question.show(asked && !root.isHidden, base: base, under: under)
        // Covered while the answer was followed: the still page is there when it is seen again.
        if asked != asks { arrange(false) }
        page.keyboard = keyboard
    }

    // MARK: Typing

    @objc private func keyboardMoves(_ n: Notification) {
        guard let end = n.userInfo?[UIResponder.keyboardFrameEndUserInfoKey] as? CGRect, let screen = view.window?.screen else { return }
        // One that floats on an iPad covers nothing for good, and one fading away is told as nowhere.
        let there = view.convert(end, from: screen.coordinateSpace), low = there.height > 0 && there.maxY >= view.bounds.maxY - 1
        keyboard = low && n.name != UIResponder.keyboardWillHideNotification ? max(0, view.bounds.maxY - there.minY) : 0
        let time = n.userInfo?[UIResponder.keyboardAnimationDurationUserInfoKey] as? Double ?? 0.25
        UIView.animate(withDuration: time, delay: 0, options: .allowUserInteraction) {
            self.place()
            self.page.layoutIfNeeded()
        }
    }

    private func putKeyboardAway() { view.endEditing(true) }

    @objc private func typed() {
        place()
        if field.isFirstResponder { Brain.it.tell("typing", field.text ?? "") }
    }

    func textFieldDidBeginEditing(_ f: UITextField) {
        Brain.it.tell("typing", field.text ?? "")
        arrange(true)
    }

    func textFieldDidEndEditing(_ f: UITextField) {
        // Left without searching, it says again what is shown.
        field.text = said
        arrange(true)
    }

    func textFieldShouldReturn(_ f: UITextField) -> Bool {
        // The history is filtered already.
        if find != nil { putKeyboardAway() } else { search((field.text ?? "").trimmingCharacters(in: .whitespaces)) }
        return true
    }

    func textField(_ f: UITextField, shouldChangeCharactersIn range: NSRange, replacementString s: String) -> Bool {
        f.takes(range, s, most: 200)
    }

    /// Searches; for nothing, goes back to the empty page.
    private func search(_ words: String) {
        putKeyboardAway()
        field.text = words
        Brain.it.tell("search", words)
    }

    // MARK: Fingers

    @objc private func retry() { if state == "failed" { Brain.it.tell("retry") } }

    /// On the empty page all the water is the search field.
    @objc private func tappedWater() { if !over && query.isEmpty { field.becomeFirstResponder() } }

    @objc private func tappedVeil() { Brain.it.tell("let_go") }

    /// From the screen's left edge, as everywhere on an iPhone: back.
    @objc private func swiped(_ g: UIScreenEdgePanGestureRecognizer) {
        if g.state == .ended, g.translation(in: view).x > 60 || g.velocity(in: view).x > 500 { goBack() }
    }

    /// VoiceOver's own gesture for back.
    override func accessibilityPerformEscape() -> Bool { goBack(); return true }

    private func goBack() {
        if page.id != 0 { page.goBack() } else if held || frame?.naming != nil || picking { Brain.it.tell("let_go") }
        else if field.isFirstResponder { putKeyboardAway() } else if over { Brain.it.tell("back") } else if !query.isEmpty { search("") }
    }

    /// Slid up, the strip takes the page with it; a tap does the same without the finger.
    func gestureRecognizerShouldBegin(_ g: UIGestureRecognizer) -> Bool {
        guard let pan = g as? UIPanGestureRecognizer, !(g is UIScreenEdgePanGestureRecognizer) else { return true }
        let v = pan.velocity(in: view)
        // One that failed would be closed, were it let fall again.
        return v.y < 0 && abs(v.y) > abs(v.x) && strip.works && strip.isOpen && !sink.busy
    }

    /// A video at its start has the time line's dot at the edge that means back.
    func gestureRecognizer(_ g: UIGestureRecognizer, shouldReceive touch: UITouch) -> Bool {
        !(g is UIScreenEdgePanGestureRecognizer) || !page.onLine(touch)
    }

    @objc private func lifted(_ g: UIPanGestureRecognizer) {
        switch g.state {
        case .began: sink.lift()
        case .changed: sink.drag(g.translation(in: view).y)
        default: sink.drop(g.state == .ended ? g.velocity(in: view).y : 0)
        }
    }

    // MARK: Other apps

    func share(_ things: [Any], from: UIView? = nil, done: @escaping () -> Void = {}) {
        let sheet = UIActivityViewController(activityItems: things, applicationActivities: nil)
        sheet.popoverPresentationController?.sourceView = from ?? view
        sheet.popoverPresentationController?.sourceRect = from?.bounds ?? CGRect(x: view.bounds.midX, y: view.bounds.maxY - 60, width: 1, height: 1)
        sheet.completionWithItemsHandler = { _, _, _, _ in done() }
        present(sheet, animated: true)
    }

    /// A video opened or shared from another app.
    func receive(_ link: String) {
        putKeyboardAway()
        // It would play under a browser or a sheet, or in the popup with its page empty.
        if presentedViewController != nil { dismiss(animated: false) }
        Picture.it.unpop()
        Brain.it.tell("link", link)
    }
}

/// The search, which takes no new touch while `shut`.
private final class Under: UIView {
    var shut: () -> Bool = { false }
    override func hitTest(_ p: CGPoint, with e: UIEvent?) -> UIView? { shut() ? nil : super.hitTest(p, with: e) }
}

/// What to search for, the best at the bottom: nearest the search and the thumb.
@MainActor final class WordList: UIScrollView {
    private let look: Palette
    private var lines: [WordLine] = []
    private var words: [Word] = []
    private var typed = ""
    /// How far above the foot it is scrolled, and how high it was.
    private var above: CGFloat = 0, room: CGFloat = 0
    var onTap: (String) -> Void = { _ in }
    /// Beside the words: an iPhone has no key that ends the typing.
    var onNothing: () -> Void = {}

    init(_ look: Palette) {
        self.look = look
        super.init(frame: .zero)
        addGestureRecognizer(UITapGestureRecognizer(target: self, action: #selector(tapped)))
        showsVerticalScrollIndicator = false
        contentInsetAdjustmentBehavior = .never
        isHidden = true
    }

    required init?(coder: NSCoder) { fatalError() }

    override func gestureRecognizerShouldBegin(_ g: UIGestureRecognizer) -> Bool {
        g is UITapGestureRecognizer ? hitTest(g.location(in: self), with: nil) === self : super.gestureRecognizerShouldBegin(g)
    }

    @objc private func tapped() { onNothing() }

    func show(_ next: [Word], _ typed: String) {
        let typed = typed.trimmingCharacters(in: .whitespaces).lowercased()
        guard next != words || typed != self.typed else { return }
        // The best line is the last; for the same words what is read stays in sight.
        above = typed == self.typed ? max(0, contentSize.height - contentOffset.y - bounds.height) : 0
        words = next
        self.typed = typed
        while lines.count > next.count { lines.removeLast().removeFromSuperview() }
        while lines.count < next.count {
            let line = WordLine(look) { [weak self] in self?.onTap($0) }
            lines.append(line)
            addSubview(line)
        }
        for (line, word) in zip(lines, next) { line.write(word, typed) }
        room = 0
        setNeedsLayout()
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        let line = max(48, font(18, .light).lineHeight + 16), all = max(line * CGFloat(lines.count), bounds.height)
        for (i, l) in lines.enumerated() { l.frame = CGRect(x: 0, y: all - line * CGFloat(i + 1), width: bounds.width, height: line) }
        contentSize = CGSize(width: bounds.width, height: all)
        if room != bounds.height {
            room = bounds.height
            contentOffset.y = max(0, all - bounds.height - above)
        }
        fadeEnds(32)
    }
}

private final class WordLine: UIView {
    private let look: Palette
    private let line = Press()
    private var forget: Press!
    private var word = "", touched: String?

    init(_ look: Palette, _ onTap: @escaping (String) -> Void) {
        self.look = look
        super.init(frame: .zero)
        forget = signButton(.forget, look.soft, "") { [weak self] in if let self { Brain.it.tell("forget", self.word) } }
        line.titleLabel?.lineBreakMode = .byTruncatingTail
        line.contentHorizontalAlignment = .left
        line.tint = look.blank
        // The word meant is the one touched: another may take its place before the finger is up.
        line.addAction(UIAction { [weak self] _ in self?.touched = self?.word }, for: .touchDown)
        line.onTap { [weak self] in
            guard let self else { return }
            onTap(touched ?? word)
            touched = nil
        }
        addSubview(line)
        addSubview(forget)
    }

    required init?(coder: NSCoder) { fatalError() }

    func write(_ next: Word, _ typed: String) {
        word = next.text
        let text = NSMutableAttributedString(string: word, attributes: [.font: font(18, .light), .foregroundColor: look.accent])
        // What is typed already is fainter: the eye goes to what is not.
        let at = typed.isEmpty ? NSNotFound : (" \(word.lowercased())" as NSString).range(of: " \(typed)").location, long = (typed as NSString).length
        if at != NSNotFound, at + long <= text.length { text.addAttribute(.foregroundColor, value: look.soft, range: NSRange(location: at, length: long)) }
        line.setAttributedTitle(text, for: .normal)
        forget.isHidden = !next.mine
        forget.accessibilityLabel = "Forget \(word)"
        setNeedsLayout()
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        line.frame = bounds
        // From where the videos' pictures start, up to the cross; at the left its room stays free, so all start at one edge.
        line.contentEdgeInsets = UIEdgeInsets(top: 0, left: Hand.left ? 60 : 20, bottom: 0, right: Hand.left || forget.isHidden ? 20 : 60)
        forget.center = CGPoint(x: Hand.turned(bounds.width - 36, bounds.width), y: bounds.midY)
    }
}

/// The top of a channel's page or a playlist's, which scrolls away with its list: who it is, following or keeping it, and
/// what can be done with a playlist.
@MainActor final class HeadView: UIView {
    private let look: Palette
    private let face: Pictured
    private let name, owner, count: UILabel
    let renaming: NameField
    private let subscribe: Press, pill = UIView()
    private let words: TabRow
    private var unhurried = Unhurried()
    private var head: Head?
    private var wide: CGFloat = 0

    init(_ look: Palette) {
        self.look = look
        face = Pictured(round: 32, look)
        name = label(24, look.text, .light, lines: 2)
        owner = label(13, look.soft)
        count = label(13, look.soft)
        renaming = NameField(look.text, font(24, .light))
        subscribe = wordButton("", 15, look) {}
        words = TabRow(look, small: true)
        super.init(frame: .zero)
        subscribe.contentEdgeInsets = UIEdgeInsets(top: 0, left: 16, bottom: 0, right: 16)
        subscribe.tint = .clear
        subscribe.onTap { [weak self] in if let self { Brain.it.tell(isList ? "keep" : "subscribe") } }
        pill.layer.borderColor = look.hairline.cgColor
        pill.layer.borderWidth = 1
        pill.layer.cornerRadius = 20
        pill.isUserInteractionEnabled = false
        words.onTap = { [weak self] at, _ in if self?.unhurried.tap() == true { Brain.it.tell("does", String(at)) } }
        for v in [face, name, renaming, owner, count, pill, subscribe, words] as [UIView] { addSubview(v) }
        clipsToBounds = true
    }

    required init?(coder: NSCoder) { fatalError() }

    var isShown: Bool { head != nil }
    /// Whether it is a playlist's.
    var isList: Bool { head?.words.isEmpty == false }

    /// Shows Blood's head of the page; nil on a page without one, where it takes no room.
    /// - Returns: whether its height is another now
    func show(_ next: Head?, width: CGFloat) -> Bool {
        guard next != head || width != wide else { return false }
        head = next
        wide = width
        accessibilityElementsHidden = next == nil
        if let next {
            name.text = next.name
            name.accessibilityTraits = .header
            owner.text = next.channel
            count.text = next.about
            face.isHidden = isList
            Pictures.show(face, next.image, night: !look.light)
            subscribe.isHidden = isList && next.keep == nil
            subscribe.setTitle(isList ? next.keep == true ? "Kept" : "Keep" : next.followed ? "Subscribed" : "Subscribe", for: .normal)
            words.show(next.words)
        }
        let was = bounds.height
        frame = CGRect(x: 0, y: 0, width: width, height: arrange())
        return bounds.height != was
    }

    /// The field for the playlist's new name; nil closes it.
    /// - Returns: whether its height is another now
    func name(_ text: String?) -> Bool {
        let text = isList ? text : nil
        guard (text != nil) == renaming.isHidden else { return false }
        name.isHidden = text != nil
        renaming.isHidden = text == nil
        let was = bounds.height
        frame.size.height = arrange()
        renaming.open(text)
        return bounds.height != was
    }

    private func arrange() -> CGFloat {
        guard head != nil, wide > 0 else { return 0 }
        let x: CGFloat = isList ? 20 : 100, button = subscribe.isHidden ? 0 : ceil(subscribe.sizeThatFits(.zero).width)
        // Large words take the button's place, and it stands below them.
        let beside = button > 0 && wide - x - 32 - button >= 130
        let room = wide - x - 20 - (beside ? button + 12 : 0), a = max(renaming.isHidden ? 0 : 48, name.high(room)), b = owner.high(room), c = count.high(room)
        let high = max(isList ? 48 : 64, a + b + c), middle = 16 + high / 2
        face.frame = CGRect(x: 20, y: middle - 32, width: 64, height: 64)
        name.frame = CGRect(x: x, y: middle - (a + b + c) / 2, width: room, height: a)
        renaming.frame = name.frame
        owner.frame = CGRect(x: x, y: name.frame.maxY, width: room, height: b)
        count.frame = CGRect(x: x, y: owner.frame.maxY, width: room, height: c)
        let below = button > 0 && !beside ? CGFloat(52) : 0
        subscribe.frame = CGRect(x: beside ? wide - 20 - button : x, y: beside ? middle - 24 : 16 + high + 4, width: button, height: 48)
        pill.frame = subscribe.frame.insetBy(dx: 0, dy: 4)
        pill.isHidden = subscribe.isHidden
        words.isHidden = !isList
        words.frame = CGRect(x: 8, y: 16 + high + below + 8, width: wide - 16, height: 48)
        return 16 + high + below + (isList ? 56 : 0) + 4
    }
}
