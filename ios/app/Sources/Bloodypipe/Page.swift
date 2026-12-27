import UIKit

/// A video on night water: the picture above, what moves it near the thumb. In fullscreen the picture is everything.
@MainActor final class Page: UIView, UIGestureRecognizerDelegate {
    private static let jumps = 10
    /// How long the controls stay in fullscreen; and once a video starts or goes on.
    private static let shownSeconds = 3.0, startedSeconds = 0.6
    /// A stop to load shorter than this shows no controls: a jump is over before.
    private static let stallSeconds = 1.0
    /// Past this, "previous" has the start to go back to; Blood counts the same five seconds.
    private static let begunSeconds = 6.0

    private weak var host: Home?
    private let look = Look.page
    let ground = CAGradientLayer()
    let picture = Picture.it
    /// Over the picture in fullscreen while the controls show: dark and even, so they can be read on a bright one.
    private let shade = UIView(), dim = Gradient([0x000C1317, 0xC00C1317, 0xE60C1317], sideways: true)
    private let jump: Jump, gauge: Gauge, captions = Captions(), levels: Levels
    private let name = Name()
    private let at, length, channel, about: UILabel
    private let why: UILabel
    private let details = Fading(), text = Linked()
    private var facts: [(UILabel, UILabel)] = []
    /// The channel, under the name.
    private let by = Press()
    private var visit, plus, popup, share, browser: Tool!
    private var drawer: Drawer!
    private let words: TabRow, list: Rows, queueHead = UIView(), place: UILabel, queueWords: TabRow
    private let naming: Naming, choices: Choices
    private let line: Line
    private var chapter: Press!
    private var back, previous, onward, choose, full: Press!
    /// Opens the menu and closes it; faint when it was not used for a moment.
    private var arrow: Arrow!
    private var resting: Timer?
    private var pause: PlayPause!
    private var menu: Motion!

    /// Which opening of a video this shows; 0 while closed.
    private(set) var id = 0
    private(set) var isFull = false
    private var now: Playing?
    /// Whether playlists' lines stand as the choices, "new playlist" under them, and a name is typed.
    private var choosing = false, picking = false, adding = false, typing = false
    /// The open word, whether there are words to show, and whether the menu stands.
    private var word = "", wordy = false, unfolded = false
    /// What all that stands on the page goes by.
    private var arranged: [Bool] = []
    /// How long the comments were when more was asked for: once for each length.
    private var askedAt = 0
    private var revealed = true, dragging = false
    /// Whether it played when last looked at; and whether, the next time it does, it was begun, and has not just caught up.
    private var played = false, starting = false
    private var hiding: Timer?, tick: Timer?, stalled: Timer?
    private var shape: CGFloat = 16 / 9
    /// One not known yet counts: what was asked for stays while the next one loads.
    var tall: Bool { shape <= 1 || unshaped }
    /// Whether the shape is still to be told: until then it is taken to be wide.
    private var unshaped = false
    /// How far the keyboard comes up.
    var keyboard: CGFloat = 0 { didSet { if keyboard != oldValue { setNeedsLayout() } } }
    /// What a finger sliding up or down has: the menu, the page itself, or else brightness and volume; and where it was last.
    private var menuing = false, sinking = false, sliding: CGFloat = 0
    /// Where on the screen it came down: iOS counts only from where it took it for a slide.
    private var landed = CGPoint.zero

    init(_ host: Home) {
        self.host = host
        jump = Jump(look)
        gauge = Gauge(look)
        levels = Levels(gauge)
        name.font = font(18, .light)
        name.textColor = look.text
        at = label(13, look.soft, digits: true)
        length = label(13, look.soft, digits: true)
        channel = label(15, look.text)
        about = label(13, look.soft, lines: 0)
        why = label(16, look.accent, .light, lines: 0)
        words = TabRow(look, small: true)
        list = Rows(look)
        place = label(13, look.soft)
        queueWords = TabRow(look, small: true)
        naming = Naming(look)
        choices = Choices(look)
        line = Line(look)
        super.init(frame: .zero)
        isHidden = true
        // The keyboard too.
        overrideUserInterfaceStyle = .dark
        ground.colors = [look.waterTop.cgColor, look.waterBottom.cgColor]
        layer.addSublayer(ground)
        build()
        // The app back in front may have a turn to make up for.
        for n in [Playback.changed, UIApplication.didBecomeActiveNotification] {
            NotificationCenter.default.addObserver(self, selector: #selector(changed), name: n, object: nil)
        }
        for n in [UIAccessibility.voiceOverStatusDidChangeNotification, UIAccessibility.switchControlStatusDidChangeNotification] {
            NotificationCenter.default.addObserver(self, selector: #selector(aided), name: n, object: nil)
        }
    }

    required init?(coder: NSCoder) { fatalError() }

    private func build() {
        let tell = { (t: String) in { Brain.it.tell(t) } }
        visit = Tool(.person, "Channel", look, tell("channel"))
        plus = Tool(.plus, "Save", look, tell("add"))
        popup = Tool(.popup, "Popup", look) { [weak self] in
            self?.closeMenu()
            self?.picture.pop()
        }
        share = Tool(.share, "Share", look) { [weak self] in
            // The menu goes, and what it came from stays.
            if let self, let now, let url = URL(string: now.link) { host?.share([url], from: arrow) }
            self?.closeMenu()
        }
        browser = Tool(.browser, "Browser", look, says: "Open in browser") { [weak self] in
            if let link = self?.now?.link, let url = URL(string: link) { browse(url) }
            self?.closeMenu()
        }
        drawer = Drawer(look, words, [visit, plus, popup, share, browser])
        by.tint = look.blank
        by.onTap(tell("channel"))
        for v in [channel, about] {
            v.isAccessibilityElement = false
            by.addSubview(v)
        }
        details.addSubview(text)
        details.contentInsetAdjustmentBehavior = .never
        details.showsVerticalScrollIndicator = false

        words.onTap = { at, _ in Brain.it.tell("read", String(at)) }
        queueWords.onTap = { at, _ in Brain.it.tell("order", String(at)) }
        queueHead.addSubview(place)
        queueHead.addSubview(queueWords)
        list.fades = true
        list.contentInset = UIEdgeInsets(top: 8, left: 0, bottom: 8, right: 0)
        list.onTap = { row in
            switch row.kind {
            // A chapter is only a place in what plays.
            case "chapter": Playback.it.seek(Double(row.id) ?? 0)
            case "thread": Brain.it.tell("more_replies", row.under)
            default: Brain.it.tell("take", row.id)
            }
        }
        list.onNothing = tell("let_go")
        list.onDrag = {
            // A held video is let go.
            Brain.it.tell("scrolled")
        }
        list.onEnd = { [weak self] in
            guard let self, word == "comments", list.rows.count != askedAt else { return }
            askedAt = list.rows.count
            Brain.it.tell("read_on")
        }

        back = signButton(.back, look.accent, "Back") { [weak self] in self?.goBack() }
        previous = signButton(.previous, look.accent, "Previous") { [weak self] in Playback.it.previous(); self?.reveal(true) }
        onward = signButton(.next, look.accent, "Next") { [weak self] in Brain.it.tell("next"); self?.reveal(true) }
        choose = signButton(.choices, look.accent, "Playback choices", tell("choices"))
        full = signButton(.full, look.accent, "Fullscreen") { [weak self] in if let self { host?.full(!isFull, wide: shape > 1) } }
        arrow = Arrow()
        arrow.adjustsImageWhenHighlighted = false
        arrow.accessibilityLabel = "Menu"
        arrow.onTap { [weak self] in if let self, arrow.tapped { unfold(!unfolded) } }
        arrow.free = { [weak self] in self?.line.isEnabled == true }
        arrow.onAlong = { [weak self] in self?.line.lead($0, begins: $1) }
        arrow.onLet = { [weak self] in self?.line.leave() }
        pause = PlayPause(small: false, look) { [weak self] in
            Brain.it.tell("let_go")
            Playback.it.toggle()
            // Once it plays, they follow that.
            if !Playback.it.on { self?.reveal(true) }
        }
        chapter = wordButton("", 13, look, tell("chapters"))
        chapter.contentEdgeInsets = UIEdgeInsets(top: 0, left: 8, bottom: 0, right: 8)
        chapter.titleLabel?.lineBreakMode = .byTruncatingTail
        chapter.setTitleColor(look.soft, for: .normal)
        why.textAlignment = .center
        why.isUserInteractionEnabled = true
        why.accessibilityTraits = .button
        why.addGestureRecognizer(UITapGestureRecognizer(target: self, action: #selector(retry)))

        line.accessibilityLabel = "Position"
        line.onMove = { [weak self] to in
            guard let self else { return }
            dragging = true
            hiding?.invalidate()
            at.text = clock(Int(to))
            mark(Int(to))
        }
        line.onLet = { [weak self] to in
            self?.dragging = false
            Playback.it.seek(to)
            self?.reveal(true)
        }
        line.onStep = { by in Playback.it.jump(Double(by * Page.jumps)) }
        for v in [at, length] { v.isAccessibilityElement = false }
        name.addGestureRecognizer(UITapGestureRecognizer(target: self, action: #selector(tappedName)))

        menu = Motion(choices, shade: dim, foot: naming, under: [details, by, list, queueHead])
        // From back to front.
        for v in [picture, shade, dim, jump, captions, name, by, details, queueHead, list, drawer, why, choices, naming, at, length, back, pause,
                  previous, onward, choose, full, chapter, line, arrow, gauge] as [UIView] { addSubview(v) }
        shade.backgroundColor = UIColor(0xB30C1317)
        shade.isUserInteractionEnabled = false
        shade.alpha = 0

        let once = UITapGestureRecognizer(target: self, action: #selector(tapped)), twice = UITapGestureRecognizer(target: self, action: #selector(tappedTwice))
        twice.numberOfTapsRequired = 2
        once.require(toFail: twice)
        let slide = UIPanGestureRecognizer(target: self, action: #selector(slid))
        slide.maximumNumberOfTouches = 1
        for g in [once, twice, slide] {
            g.delegate = self
            addGestureRecognizer(g)
        }
        slider = slide
    }

    private var slider: UIPanGestureRecognizer!

    // MARK: What Blood says

    /// Shows what Blood says is playing; nil closes the page. The frame's `lines` are the playlists to put a video in, or
    /// what can be kept of it.
    func show(_ playing: Playing?, _ frame: Frame) {
        guard let playing else { close(); return }
        now = playing
        let another = id != playing.id
        if another { open(playing) }
        if picture.superview !== self {
            insertSubview(picture, belowSubview: shade)
            picture.transform = .identity
            picture.layer.cornerRadius = 0
            picture.film.videoGravity = .resizeAspect
        }
        let failed = playing.state == "failed"
        picture.show(playing, failed: failed)
        // One opened by its link has no name until YouTube answers: the page is not to stand bare meanwhile.
        name.text = playing.video.title.isEmpty && playing.state == "loading" ? "Loading…" : playing.video.title
        channel.text = playing.video.channel
        about.text = playing.video.about
        by.accessibilityLabel = [playing.video.channel, playing.video.about].filter { !$0.isEmpty }.joined(separator: ", ")
        // A file or a video that failed does not say whose it is.
        by.isEnabled = !playing.channel_id.isEmpty
        by.accessibilityTraits = by.isEnabled ? .button : .staticText
        text.say(playing.text, playing.times, font(14), look.soft, link: look.text)
        note(playing.facts)
        line.gaps = playing.chapters.map { Double($0.at) }
        // Nothing to share before there is an address.
        for b in [share, browser, plus] { b?.still = playing.link.isEmpty }
        popup.place = Picture.popups && !failed
        // While it loads the channel's place is kept, so nothing moves under the finger.
        visit.still = playing.channel_id.isEmpty
        visit.place = !visit.still || playing.state == "loading"
        drawer.setNeedsLayout()
        able()
        why.text = !failed ? "" : playing.why.isEmpty ? "Couldn't reach YouTube.\nTap to try again." : playing.why
        if failed && why.isHidden { UIAccessibility.post(notification: .announcement, argument: why.text) }
        let other = why.isHidden == failed
        why.isHidden = !failed
        for b in [pause, choose] as [Press?] { b?.isEnabled = !failed }
        // Over the picture the words stand where the pause sign does.
        if other, isFull { controls() }
        // Those that go are seen out.
        if !playing.tabs.isEmpty || playing.unfolded {
            words.show(playing.tabs)
            words.isHidden = playing.tabs.isEmpty
        }
        let turned = another || playing.word != word
        var opens: Int?
        if turned { list.callOff() }
        // Replies were closed: at this length more may be asked for again.
        if playing.rows.count < list.rows.count { askedAt = 0 }
        let reading = playing.word == "comments"
        list.set(playing.rows) { !reading || $0.kind == "comment" }
        if turned {
            askedAt = 0
            mark(Int(Playback.it.position))
            // The queue and the chapters open at the one playing, clear of the faded edge.
            opens = playing.word == "chapters" ? max(0, list.here) : list.marked
        }
        let options = frame.lines ?? playing.choices, chosen = frame.lines != nil || !options.isEmpty, named = frame.lines != nil && frame.naming != nil
        // Only then are the controls called for; other words below the picture change nothing about them.
        let call = another || choosing != chosen
        menu.still = another
        menu.fill(chosen ? options : nil, frame.depth)
        if let queue = playing.queue {
            place.text = queue.place
            queueWords.show(queue.words)
            onward.isEnabled = queue.next
        }
        // A foot that goes keeps its words.
        if frame.lines != nil { naming.keep(frame.download) }
        // Shown anew, the row starts at its first word.
        if !playing.tabs.isEmpty && !wordy { DispatchQueue.main.async { self.words.seeOpen() } }
        choosing = chosen
        picking = frame.lines != nil
        adding = frame.add
        typing = named
        wordy = !playing.tabs.isEmpty
        unfolded = playing.unfolded
        word = playing.word
        naming.show(picking ? frame.naming : nil)
        let state = [choosing, picking, adding, typing, wordy, unfolded, playing.queue != nil, playing.link.isEmpty]
        if turned || state != arranged {
            arrange()
            if call { reveal(true) }
        } else {
            for b in [onward, choose] as [Press] where b.alpha > 0 { b.alpha = b.isEnabled ? 1 : 0.3 }
            setNeedsLayout()
        }
        arranged = state
        if let row = opens {
            // Once the list has the height it has under this word.
            layoutIfNeeded()
            list.place = row > 0 ? (row, 20) : (-1, 0)
        }
        time()
        picture.stands()
    }

    private func open(_ playing: Playing) {
        // The way down was the video's before.
        if id != 0 { host?.sink.reset() }
        id = playing.id
        askedAt = 0
        details.contentOffset = .zero
        shape = Playback.it.shape ?? 16 / 9
        unshaped = true
        line.now = 0
        line.letGo()
        dragging = false
        name.numberOfLines = 1
        pause.forget()
        played = Playback.it.runs
        starting = !played
        captions.write()
        isHidden = false
        revealed = true
    }

    private func close() {
        guard id != 0 else { return }
        id = 0
        now = nil
        host?.sink.reset()
        // Back again, the open word starts where it should.
        word = ""
        wordy = false
        unfolded = false
        drawer.stand(false, softly: false)
        hiding?.invalidate()
        tick?.invalidate()
        stalled?.invalidate()
        if isFull { host?.full(false, wide: true) }
        menu.drop()
        naming.show(nil)
        isHidden = true
    }

    private func note(_ all: [Fact]) {
        while facts.count > all.count { let f = facts.removeLast(); f.0.removeFromSuperview(); f.1.removeFromSuperview() }
        while facts.count < all.count {
            facts.append((label(13, look.soft, lines: 0), label(13, look.text, lines: 0)))
            details.addSubview(facts.last!.0)
            details.addSubview(facts.last!.1)
        }
        for (views, fact) in zip(facts, all) {
            views.0.text = fact.name
            views.1.text = fact.value
        }
    }

    /// Names the chapter playing at this second, under the line and in the list.
    private func mark(_ second: Int) {
        let i = (now?.chapters.lastIndex { $0.at <= second }) ?? -1
        let said = i < 0 ? "" : now!.chapters[i].title
        if chapter.title(for: .normal) != said {
            chapter.setTitle(said, for: .normal)
            setNeedsLayout()
        }
        list.here = now?.word == "chapters" ? i : -1
    }

    // MARK: What is to be seen

    func setFull(_ on: Bool) {
        guard isFull != on else { return }
        if on {
            host?.sink.reset()
            // The field for a playlist's name has no place there.
            endEditing(true)
        } else {
            gauge.hide()
            // Not over the page, not even on its way out.
            shade.layer.removeAllAnimations()
            shade.alpha = 0
        }
        isFull = on
        tones()
        full.accessibilityLabel = on ? "Leave fullscreen" : "Fullscreen"
        // Over a bright picture the thin letters need a little more than the shade.
        for v in [name, at, length, chapter.titleLabel] {
            v?.layer.shadowColor = UIColor.black.cgColor
            v?.layer.shadowOffset = .zero
            v?.layer.shadowRadius = 3
            v?.layer.shadowOpacity = on ? 1 : 0
        }
        // There it only says where one is.
        chapter.isUserInteractionEnabled = !on
        ground.isHidden = on
        backgroundColor = on ? .black : nil
        arrange()
        reveal(true)
    }

    /// On the fullscreen's dark shade signs and words are the look's light text, and only the time line keeps the accent.
    /// They change at once, so that the other colour is not seen on the way in or out.
    private func tones() {
        let ink = isFull ? look.text : look.accent
        // A button puts a new image in place at its next layout: during a turn that would be inside iOS's animation.
        UIView.performWithoutAnimation {
            for (b, sign) in [(back!, Sign.back), (previous!, .previous), (onward!, .next), (choose!, .choices), (full!, isFull ? .small : .full)] {
                b.setImage(sign.image(ink), for: .normal)
                b.layoutIfNeeded()
            }
        }
        pause.ink(ink)
        for v in [at, length] { v.textColor = isFull ? ink : look.soft }
        chapter.setTitleColor(isFull ? ink : look.soft, for: .normal)
        why.textColor = ink
        jump.color = ink
        choices.ink = ink
    }

    /// What stands where follows from fullscreen and whether the choices are open.
    private func arrange() {
        let reading = !isFull && !choosing
        by.isHidden = isFull
        details.isHidden = isFull || word != "about"
        list.isHidden = isFull || word.isEmpty || word == "about"
        queueHead.isHidden = isFull || word != "queue"
        for v in [by, details, list, queueHead] as [UIView] { v.isUserInteractionEnabled = reading }
        // What the menu covers is not to be found under it.
        for v in [details, list, queueHead] as [UIView] { v.accessibilityElementsHidden = unfolded }
        // What goes down stays as it is; a held video has words alone. Where other things take its place it is gone at once.
        let up = reading && (wordy || unfolded)
        if up { drawer.tooled = unfolded }
        setNeedsLayout()
        if up { layoutIfNeeded() }
        if up != drawer.open, reading { UIAccessibility.post(notification: .layoutChanged, argument: nil) }
        drawer.stand(up, softly: reading)
        // A held video's words stand where it would; and a link that was none has nothing to offer but the queue.
        arrow.isHidden = !(reading && (unfolded || !wordy) && (now?.queue != nil || now?.link.isEmpty == false))
        arrow.setImage((unfolded ? Sign.shut : .up).image(look.accent), for: .normal)
        arrow.accessibilityValue = unfolded ? "expanded" : "collapsed"
        resting?.invalidate()
        UIView.animate(withDuration: 0.18, delay: 0, options: [.beginFromCurrentState, .allowUserInteraction]) { self.arrow.alpha = 1 }
        if !arrow.isHidden, !unfolded {
            resting = .scheduledTimer(withTimeInterval: Page.shownSeconds, repeats: false) { [weak self] _ in
                MainActor.assumeIsolated { UIView.animate(withDuration: 0.6, delay: 0, options: .allowUserInteraction) { self?.arrow.alpha = 0.8 } }
            }
        }
        // The lines come one by one, those that are in sight.
        if choosing {
            setNeedsLayout()
            layoutIfNeeded()
        }
        menu.stand(choosing, shaded: isFull, footed: picking && adding && !isFull)
        controls()
        setNeedsLayout()
    }

    func goBack() {
        // The playlists' lines go as the choices do.
        if choosing { Brain.it.tell("choices_back") } else if isFull { host?.full(false, wide: shape > 1) } else if unfolded { closeMenu() } else { host?.sink.down() }
    }

    private func closeMenu() { if unfolded { unfold(false) } }

    /// Known here at once: the next tap may come before Blood's answer.
    private func unfold(_ open: Bool) {
        unfolded = open
        Brain.it.tell("unfold", open ? "open" : "shut")
    }

    /// In fullscreen the controls show for a moment; otherwise, and while choosing, they stay.
    private func reveal(_ show: Bool, for moment: Double? = nil) {
        hiding?.invalidate()
        revealed = show || !isFull || choosing
        controls()
        // The captions make way for the controls.
        if isFull { setNeedsLayout() }
        // A screen reader's finger has no eye to see them go, and a switch could not bring them back.
        guard isFull, !choosing, revealed, !dragging, Playback.it.runs, !UIAccessibility.isVoiceOverRunning, !UIAccessibility.isSwitchControlRunning else { return }
        hiding = .scheduledTimer(withTimeInterval: moment ?? Page.shownSeconds, repeats: false) { [weak self] _ in MainActor.assumeIsolated { self?.reveal(false) } }
    }

    /// Which of the controls stand there, while they are revealed.
    private func controls() {
        let queued = now?.queue != nil
        for v in [shade, name, line, at, length, chapter, back, previous, pause, onward, choose, full] as [UIView] {
            var seen = revealed
            switch v {
            case shade: seen = seen && isFull
            // On the page it heads the choices or a list; in fullscreen the choices take its room, and the middle.
            // While a name is typed its field may stand where the title would.
            case name: seen = seen && !typing && !(isFull && choosing)
            case pause: seen = seen && !(isFull && (choosing || !why.isHidden))
            case previous, onward: seen = seen && queued && !(isFull && choosing)
            default: break
            }
            let faint = (v === onward && !onward.isEnabled) || (v === choose && !choose.isEnabled)
            let to: CGFloat = seen ? faint ? 0.3 : 1 : 0
            // Unseen, it is not there to be tapped.
            v.isUserInteractionEnabled = seen && v !== shade && (v !== name || name.more) && !(v === chapter && isFull)
            v.accessibilityElementsHidden = !seen
            v.isAccessibilityElement = seen && v !== shade && v !== at && v !== length
            if v.alpha != to { UIView.animate(withDuration: 0.2, delay: 0, options: [.beginFromCurrentState, .allowUserInteraction]) { v.alpha = to } }
        }
        time()
    }

    private func able() {
        popup.isEnabled = picture.pops
        popup.alpha = popup.isEnabled ? 1 : 0.3
    }

    @objc private func aided() { if id != 0 { reveal(true) } }

    @objc private func changed() {
        guard id != 0 else { return }
        if let s = Playback.it.shape, abs(s - shape) > 0.01 {
            shape = s
            setNeedsLayout()
        }
        // After a tall video in the queue the screen is turned for a wide one; it stays so for a tall one after that. Away
        // from the app iOS turns nothing: then on the way back.
        if unshaped, let s = Playback.it.shape, UIApplication.shared.applicationState == .active {
            unshaped = false
            if isFull, s > 1, bounds.height > bounds.width, !picture.isPopup { host?.full(true, wide: true) }
        }
        able()
        let p = Playback.it
        // Stopped, over or broken off, it is begun anew; one that waits for what is to come only catches up.
        if !p.on || p.broken { starting = true } else if played && p.runs { starting = false }
        guard p.runs != played else { time(); return }
        played = p.runs
        stalled?.invalidate()
        // Where it stops, the controls come. Over the picture just jumped to, the shade would come for three seconds:
        // hidden ones wait to see that a stop to load lasts.
        if !played, !revealed, p.on, p.waiting {
            stalled = .scheduledTimer(withTimeInterval: Page.stallSeconds, repeats: false) { [weak self] _ in MainActor.assumeIsolated { self?.reveal(true) } }
        } else { reveal(revealed || !played, for: played && starting ? Page.startedSeconds : nil) }
        if played { starting = false }
    }

    private func time() {
        tick?.invalidate()
        guard id != 0 else { return }
        let p = Playback.it, live = p.live, end = p.length ?? 0, here = p.position
        // Without a length the line rests, and so does the finger on it.
        if end <= 0 {
            line.letGo()
            dragging = false
        }
        if !dragging {
            line.end = max(1, end.rounded())
            line.now = end > 0 ? here : 0
            let said = live ? "Live" : clock(Int(here))
            // The chapter's name stands beside it.
            if said.count != at.text?.count { setNeedsLayout() }
            at.text = said
            mark(Int(here))
            let named = chapter.title(for: .normal) ?? ""
            line.accessibilityValue = live ? "Live" : "\(clock(Int(here))) / \(clock(Int(end.rounded())))\(named.isEmpty ? "" : ", \(named)")"
        }
        let long = end > 0 ? clock(Int(end.rounded())) : ""
        if length.text != long {
            length.text = long
            setNeedsLayout()
        }
        // Back to the start of one begun, or else to the one before.
        previous.isEnabled = now?.queue?.previous == true || pause.isEnabled && here >= Page.begunSeconds
        if previous.alpha > 0 { previous.alpha = previous.isEnabled ? 1 : 0.3 }
        chapter.isHidden = (chapter.title(for: .normal) ?? "").isEmpty || !revealed
        line.isEnabled = end > 0
        pause.show(p.on, begun: p.begun)
        // Faint while there is nothing to pause yet.
        if pause.alpha > 0 { pause.alpha = p.waiting && p.on || !pause.isEnabled ? 0.3 : 1 }
        // The sound goes on without the screen; then there is nothing to move.
        guard p.playing, revealed, window != nil, UIApplication.shared.applicationState != .background else { return }
        tick = .scheduledTimer(withTimeInterval: 0.5, repeats: false) { [weak self] _ in MainActor.assumeIsolated { self?.time() } }
    }

    /// What is being read under the picture.
    var reading: (place: (row: Int, y: CGFloat), about: CGFloat) {
        get { (list.place, details.contentOffset.y) }
        set {
            layoutIfNeeded()
            list.place = newValue.place
            details.contentOffset.y = max(0, min(newValue.about, details.contentSize.height - details.bounds.height))
        }
    }

    /// The field for a new playlist's name.
    func nameField() -> NameField { naming.field }

    // MARK: Fingers

    /// Whether a finger there means the time line.
    func onLine(_ touch: UITouch) -> Bool { id != 0 && line.isEnabled && revealed && line.frame.contains(touch.location(in: self)) }

    @objc private func retry() { Brain.it.tell("retry") }

    @objc private func tappedName() {
        name.numberOfLines = name.numberOfLines == 1 ? 0 : 1
        setNeedsLayout()
        reveal(true)
    }

    @objc private func tapped() {
        // Beside a held video, the playlists' lines or the menu.
        Brain.it.tell("let_go")
        if isFull { reveal(!revealed) } else { closeMenu() }
    }

    @objc private func tappedTwice(_ g: UITapGestureRecognizer) {
        let x = g.location(in: self).x / bounds.width, by = x > 0.6 ? Page.jumps : x < 0.4 ? -Page.jumps : 0
        guard by != 0, Playback.it.length != nil || Playback.it.live else { return }
        Playback.it.jump(Double(by))
        jump.show(by)
        // A file is there at once: nothing else would call the controls to stay.
        if isFull && revealed { reveal(true) } else { time() }
    }

    func gestureRecognizer(_ g: UIGestureRecognizer, shouldReceive touch: UITouch) -> Bool {
        // While it is on its way, nothing on it is to be tapped.
        guard host?.sink.busy != true else { return false }
        if g === slider {
            if slider.numberOfTouches == 0 { landed = touch.location(in: window) }
            return true
        }
        // A tap is the page's own where nothing else takes it.
        guard let v = touch.view else { return true }
        return v === self || v === details || v === shade || v === dim || v === queueHead || v === drawer.sheet
    }

    /// The hand changed. A queue left open is there again as it was.
    func handed() {
        list.handed()
        setNeedsLayout()
    }

    override func gestureRecognizerShouldBegin(_ g: UIGestureRecognizer) -> Bool {
        guard g === slider else { return super.gestureRecognizerShouldBegin(g) }
        let p = slider.location(in: window), by = CGPoint(x: p.x - landed.x, y: p.y - landed.y), start = convert(landed, from: window)
        guard abs(by.y) > abs(by.x), !choosing, let host else { return false }
        sinking = !isFull
        menuing = false
        if sinking {
            // The menu is taken up at the arrow, or as far beside it as a thumb may miss it by; and down there, at the line and
            // on itself. Up once more it stays, and is no tap.
            let near = !arrow.isHidden && arrow.frame.insetBy(dx: -20, dy: -20).contains(start)
            menuing = near && (unfolded || by.y < 0 || arrow.isTracking) || unfolded && by.y > 0 && (line.frame.contains(start) || drawer.frame.contains(start))
            if menuing {
                // The line had the finger first, and goes back to where it was.
                line.letGo()
                dragging = false
                time()
                // Down on the closed one is no tap on it either.
                guard unfolded || by.y < 0 else { return true }
                sliding = slider.translation(in: window).y
                drawer.grab()
                // What is in it comes from Blood.
                unfold(true)
                return true
            }
            // Downwards on the picture or the name right under it, it takes the page down.
            guard by.y > 0, host.sink.may, picture.frame.contains(start) || (name.alpha > 0 && name.frame.contains(start)) else { return false }
            host.sink.grab()
            return true
        }
        // The time line is dragged along, not slid on; near the edges the finger means iOS's bars.
        guard !Playback.it.ended, !line.frame.contains(start) || !revealed, start.y > 48, start.y < bounds.height - 48 else { return false }
        sliding = 0
        levels.begin(volume: start.x > bounds.width / 2)
        return true
    }

    func gestureRecognizer(_ g: UIGestureRecognizer, shouldBeRequiredToFailBy other: UIGestureRecognizer) -> Bool {
        g === slider && other is UIPanGestureRecognizer && other.view is UIScrollView
    }

    @objc private func slid(_ g: UIPanGestureRecognizer) {
        // By its place on the screen: the page moves away under it.
        let y = g.translation(in: window).y
        switch g.state {
        case .began, .changed:
            if menuing { drawer.drag(y - sliding); return }
            if sinking { host?.sink.drag(y) }
            // This much of the height is the whole range. Turned out of fullscreen, the finger may still be down.
            else if isFull { levels.move((sliding - y) / (bounds.height * 2 / 3)) }
            sliding = y
        default:
            if menuing {
                // Fullscreen or a closed page took it from the finger.
                guard drawer.held else { return }
                let up = drawer.drop(g.location(in: window).y - landed.y, g.state == .ended ? g.velocity(in: window).y : 0)
                drawer.stand(up, softly: true)
                unfold(up)
            } else if sinking { host?.sink.drop(g.state == .ended ? g.velocity(in: window).y : 0) } else { levels.end() }
        }
    }

    override func hitTest(_ p: CGPoint, with e: UIEvent?) -> UIView? {
        let hit = super.hitTest(p, with: e)
        return host?.sink.busy == true && hit != nil ? self : hit
    }

    // MARK: Places

    /// What fades as the page goes down: all but the picture, and whether it stands on the picture, which goes first.
    var fading: [(UIView, onPicture: Bool)] {
        subviews.filter { $0 !== picture && $0 !== gauge }.map { ($0, $0 === captions || $0 === jump || $0 === why) }
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        ground.frame = bounds
        CATransaction.commit()
        let w = bounds.width, h = bounds.height, safe = host?.view.safeAreaInsets ?? .zero, foot0 = h - max(safe.bottom, keyboard)
        var left = safe.left + 24, right = w - safe.right - 24
        guard w > 0 else { return }
        func put(_ v: UIView, _ l: CGFloat, _ t: CGFloat, _ r: CGFloat, _ b: CGFloat) {
            v.bounds.size = CGSize(width: max(0, r - l), height: max(0, b - t))
            v.center = CGPoint(x: (l + r) / 2, y: (t + b) / 2)
        }
        func middle(_ v: UIView, _ x: CGFloat, _ y: CGFloat, _ wide: CGFloat = 48, _ high: CGFloat = 64) { put(v, x - wide / 2, y - high / 2, x + wide / 2, y + high / 2) }
        /// The picture as large as the box allows.
        func film(_ l: CGFloat, _ t: CGFloat, _ r: CGFloat, _ b: CGFloat) {
            let a = min(r - l, (b - t) * shape), c = min(b - t, (r - l) / shape)
            put(picture, l + (r - l - a) / 2, t + (b - t - c) / 2, l + (r - l + a) / 2, t + (b - t + c) / 2)
        }
        func below(_ v: UIView, _ x: CGFloat, _ top: CGFloat, _ room: CGFloat) {
            let a = min(max(0, room), max(48, ceil(v.sizeThatFits(.zero).width)))
            put(v, x - a / 2, top, x + a / 2, top + 32)
        }
        let line1 = ceil(at.font.lineHeight), long = ceil(length.sizeThatFits(.zero).width), named = ceil(name.font.lineHeight)
        // Also while it is not seen: a phone turned by hand would let it grow from what it was.
        put(shade, 0, 0, w, h)
        if isFull {
            film(0, 0, w, h)
            put(jump, 0, 0, w, h)
            put(dim, Hand.left ? 0 : max(0, w - safe.right - 480), 0, Hand.left ? min(w, safe.left + 480) : w, h)
            dim.transform = Hand.left ? CGAffineTransform(scaleX: -1, y: 1) : .identity
            let top = max(safe.top, 0) + 36, foot = h - max(safe.bottom, 12) - 44
            middle(back, left + 8, top)
            // Its first line beside the arrow, however many there are.
            put(name, left + 44, top - named / 2, right, top - named / 2 + name.high(right - left - 44))
            middle(pause, w / 2, h / 2, 80)
            middle(previous, w / 2 - 88, h / 2)
            middle(onward, w / 2 + 88, h / 2)
            // The time line runs beside the two at the hand's side.
            middle(full, Hand.turned(right - 8, left + right), foot)
            middle(choose, Hand.turned(right - 60, left + right), foot)
            let from = left + (Hand.left ? 100 : 0), to = right - (Hand.left ? 0 : 100)
            put(at, from, foot - line1 / 2, from + 64, foot + line1 / 2)
            put(length, to - long, foot - line1 / 2, to, foot + line1 / 2)
            put(line, from + 44, foot - 24, to - 52, foot + 24)
            let x = (from + 44 + to - 52) / 2
            below(chapter, x, foot + 12, right - left - 196)
            // Only while chosen: on their way out they stay where they stood.
            // At the left they begin under the way back.
            if choosing { put(choices, Hand.left ? left : right - 270, Hand.left ? top + 32 : safe.top + 8, Hand.left ? left + 270 : right, foot - 28) }
        } else {
            // On a wide upright screen only the picture takes all of it.
            let over = max(0, (w - safe.left - safe.right - 640) / 2), l = safe.left + over, r = w - safe.right - over
            left += over
            right -= over
            // A tall picture takes at most half the page; a third of a short one, or to leave the choices their room.
            let high = min((w - safe.left - safe.right) / shape, !choosing && h > 560 ? h / 2 : h / 3).rounded(), y = safe.top + high
            film(safe.left, safe.top, w - safe.right, y)
            put(jump, 0, safe.top, w, y)
            // From below: the buttons, the times, the line, and the words when they are shown, close to each other.
            let foot = foot0 - 32, times = foot - 46, end = times - 28, under = y + 16, title1 = name.high(right - left)
            // The menu ends at the time line, and is as wide as the page.
            drawer.side = l
            put(drawer, 0, times - 18 - drawer.high, w, times - 18)
            let c = channel.high(right - left), d = about.high(right - left), headed = under + title1 + max(48, c + d)
            put(by, left, under + title1, right, headed)
            // In a low window the menu covers it too.
            by.isAccessibilityElement = by.accessibilityLabel?.isEmpty == false && !(unfolded && headed > drawer.frame.minY + 18)
            channel.frame = CGRect(x: 0, y: (by.bounds.height - c - d) / 2, width: right - left, height: c)
            about.frame = CGRect(x: 0, y: channel.frame.maxY, width: right - left, height: d)
            put(details, l, headed, r, max(headed, end))
            put(queueHead, left, headed, right, headed + 48)
            let listed = headed + (word == "queue" ? 48 : 0)
            put(list, l, listed, r, max(listed, end))
            // At the foot of the lines, where the words are.
            put(naming, l, times - 90, r, times - 42)
            put(name, left, under, right, under + title1)
            if choosing { put(choices, left, under + title1, right, max(under + title1, times - (picking && adding ? 98 : 56))) }
            func turned(_ x: CGFloat) -> CGFloat { Hand.turned(x, left + right) }
            if now?.queue != nil {
                // Six in a row, 48 each; pause in the middle where there is room.
                let half = turned(w / 2), end6 = right - 4, after = min(half + 50, end6 - 96), mid = min(half, after - 48), before = 2 * mid - after
                middle(back, turned(min(left + 16, before - 48)), foot)
                // Previous stays before next.
                middle(previous, Hand.left ? turned(after) : before, foot)
                middle(pause, turned(mid), foot)
                middle(onward, Hand.left ? turned(before) : after, foot)
                middle(choose, turned((after + end6) / 2), foot)
                middle(full, turned(end6), foot)
            } else {
                middle(back, turned(left + 36), foot, 64)
                middle(pause, w / 2, foot, 80)
                middle(choose, turned(right - 96), foot)
                middle(full, turned(right - 36), foot, 64)
            }
            // The line runs edge to edge; its ends are room for the dot.
            put(line, left - 16, times - 42, right + 16, times + 6)
            put(at, left, times, right, times + line1)
            put(length, right - long, times, right, times + line1)
            // The arrow between them, close under the line and down to where the buttons' signs begin; the chapter beside
            // the time, up to its sign, its words at the same height. The arrow lies over it and keeps all its room.
            middle(arrow, w / 2, times + 4, 72, 40)
            let beside = left + ceil(at.sizeThatFits(.zero).width) + 2, room = max(0, w / 2 - 12 - beside)
            put(chapter, beside, times + line1 / 2 - 16, beside + min(room, max(48, ceil(chapter.sizeThatFits(.zero).width))), times + line1 / 2 + 16)
        }
        gauge.place()
        let p = CGRect(x: picture.center.x - picture.bounds.width / 2, y: picture.center.y - picture.bounds.height / 2, width: picture.bounds.width, height: picture.bounds.height)
        captions.fit(p.size)
        let low = isFull && revealed ? min(p.maxY, h - max(safe.bottom, 12) - 76) : p.maxY
        // And for the choices, on the hand's side.
        let beside = isFull && choosing
        put(captions, beside && Hand.left ? max(p.minX, left + 270) : p.minX, p.minY, beside && !Hand.left ? min(p.maxX, right - 270) : p.maxX, low - 8)
        // In fullscreen as wide as the screen: beside a tall picture there is room as well.
        var from = 0.0, to = 0.0, high = 0.0, over = 0.0
        func stand(_ side: CGFloat) {
            from = (isFull ? left : p.minX + 24) + side
            to = (isFull ? right : p.maxX - 24) - side
            high = why.high(to - from)
            // There above the signs for the next and the one before, which a queue has in the middle, and never off the top.
            over = !isFull ? p.midY - high / 2 : max(safe.top + 8, now?.queue != nil ? p.midY - 56 - high : p.midY - high / 2)
            // Beside the way back, where it reaches that high.
            if isFull, side == 0, over < back.center.y + 24 { stand(40) }
        }
        why.font = font(16, .light)
        stand(0)
        // Large words on a small screen may find no room above the signs or the time line: then they are less large.
        let floor = now?.queue != nil ? h / 2 - 32 : h - max(safe.bottom, 12) - 72
        while isFull, !why.isHidden, over + high > floor, why.font.pointSize > 16 {
            why.font = why.font.withSize(max(16, why.font.pointSize - 2))
            stand(0)
        }
        put(why, from, over - 24, to, over + high + 24)
        // It has the title's place first, and an opened title ends above it.
        if isFull, !why.isHidden {
            let top = name.frame.minY
            name.isHidden = over < top + named
            if over < name.frame.maxY { put(name, left + 44, top, right, max(top + named, over)) }
        } else { name.isHidden = false }
        name.fit()
        name.isUserInteractionEnabled = name.more && name.accessibilityElementsHidden == false
        if !isFull { write(right - left) }
        host?.sink.laid()
    }

    /// What the channel wrote, and what stands under it; and what stands over the queue.
    private func write(_ wide: CGFloat) {
        let x = (details.bounds.width - wide) / 2
        text.frame = CGRect(x: x, y: 12, width: wide, height: text.high(wide))
        var y = text.frame.maxY + 10
        for (name, value) in facts {
            let high = max(name.high(74), value.high(wide - 78))
            name.frame = CGRect(x: x, y: y + 8, width: 74, height: name.high(74))
            value.frame = CGRect(x: x + 78, y: y + 8, width: wide - 78, height: value.high(wide - 78))
            y += 8 + high
        }
        details.contentSize = CGSize(width: details.bounds.width, height: y + 28)
        let queued = ceil(queueWords.wide)
        queueWords.frame = CGRect(x: queueHead.bounds.width - queued + 12, y: 0, width: queued, height: 48)
        place.frame = CGRect(x: 0, y: 0, width: max(0, queueHead.bounds.width - queued), height: 48)
    }
}

/// The video's name: one that is cut off opens to all its lines with a tap and closes with another. Else it is as what
/// lies behind it.
private final class Name: UILabel {
    /// Whether there is more of it to open, or to close.
    private(set) var more = false

    func fit() {
        let whole = numberOfLines != 1
        more = whole ? sizeThatFits(CGSize(width: bounds.width, height: .greatestFiniteMagnitude)).height > font.lineHeight * 1.5 : sizeThatFits(.zero).width > bounds.width + 0.5
        accessibilityTraits = more ? [.header, .button] : .header
        accessibilityValue = !more ? nil : whole ? "expanded" : "collapsed"
    }

    /// 48 high for a finger.
    override func point(inside p: CGPoint, with e: UIEvent?) -> Bool { bounds.insetBy(dx: 0, dy: min(0, (font.lineHeight - 48) / 2)).contains(p) }
}

/// A scrolling text that fades at its ends.
private final class Fading: UIScrollView {
    override func layoutSubviews() {
        super.layoutSubviews()
        fadeEnds(28)
    }
}

/// A view of one colour running into another.
final class Gradient: UIView {
    override class var layerClass: AnyClass { CAGradientLayer.self }
    /// What a screen reader does with it, whatever lies over its middle.
    var act: (() -> Void)?
    override func accessibilityActivate() -> Bool { act?(); return act != nil }

    /// Where its colours stand, from 0 to 1.
    func stops(_ all: [CGFloat]) { (layer as! CAGradientLayer).locations = all.map { NSNumber(value: $0) } }

    convenience init(_ colors: [UInt32], sideways: Bool = false) { self.init(colors.map { UIColor($0) }, sideways: sideways) }

    init(_ colors: [UIColor], sideways: Bool = false) {
        super.init(frame: .zero)
        isUserInteractionEnabled = false
        let l = layer as! CAGradientLayer
        l.colors = colors.map(\.cgColor)
        if sideways {
            l.startPoint = CGPoint(x: 0, y: 0.5)
            l.endPoint = CGPoint(x: 1, y: 0.5)
        }
    }

    required init?(coder: NSCoder) { fatalError() }
}
