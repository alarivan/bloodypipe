import AVFoundation
import Network
import UIKit
import VideoToolbox

/// The one player. It belongs to the process, so a screen drawn anew finds its video still playing, and sound goes on
/// without one. It tells Blood what it finds in a video and does as Blood wishes.
@MainActor final class Playback: NSObject {
    static let it = Playback()
    /// Something about what plays changed: posted for the views.
    static let changed = Notification.Name("playback"), captioned = Notification.Name("captions")
    /// What YouTube names its qualities by.
    nonisolated private static let heights = [144, 240, 360, 480, 720, 1080, 1440, 2160, 4320]
    /// How often Blood hears how far it is.
    private static let tellSeconds = 10.0

    private(set) var player = AVPlayer()
    /// How loud it plays within the phone's volume, 0 to 1: for every video, as long as the app runs.
    var loud: Float = 1 { didSet { player.volume = loud } }
    private var item: AVPlayerItem?, coming: AVPlayerItem?
    /// Whether it is to play: what was asked for last, whatever the player can do just now.
    private var going = false { didSet { sounding() } }
    /// What Blood was last told of whether the player is set to sound, what a call holds included: the sleep timer goes
    /// by it. Nil for a new opening, which is told in any case.
    private var sounds: Bool?
    /// How often the sleep timer ran out, and what wakes Blood when it or the wait for the network is over.
    private var slept = 0
    private var waking: Timer?
    /// Whether this item played at all.
    private var played = false
    /// Where to go once there is something to play, and where the player is on its way to.
    private var aim: Double?, sought: Double?, seeks = 0
    /// Whether Blood was told that this address broke: it is, in more than one way.
    private var brokeTold = false
    /// Whether another app's sound was stopped for this one, and nothing has been heard since.
    private var hushed = false
    /// Which opening of a video is played; 0 for none.
    private(set) var opened = 0
    /// What it plays from, as Blood gave it; empty before and after Blood gave it up.
    private var url = ""
    private var failed = false
    private var rewound = 0
    private var wished: Wish?
    private var now: Playing?
    /// The stream's playlist of playlists, and the height it was cut down to; 0 for all.
    private var master: Master?
    private var pinned = 0
    private var server: Pinned?
    /// A chosen folder's file is ours to read only while this is held.
    private var opening: Store.Opened?
    /// What Blood last heard of this video.
    private var told: Found?
    private var looping = false
    /// Runs while it goes from its end to its start by itself, for which iOS stops it for a moment.
    private var round: Timer?
    private(set) var ended = false
    /// Whether a screen is there to see the picture, or the popup.
    private var seen = true
    /// Whether iOS stopped it for a call or another app.
    private var interrupted = false { didSet { sounding() } }
    private var watching: [NSKeyValueObservation] = []
    private var telling: Timer?
    /// Reads the playing item's subtitles: iOS lets one serve a single item only.
    private var written = AVPlayerItemLegibleOutput()
    private var automatic = Automatic()
    /// The subtitles' lines to show now.
    private(set) var captions: [String] = []
    private var ticking: Any?
    private var work = UIBackgroundTaskIdentifier.invalid

    private override init() {
        super.init()
        // The page draws them itself, clear of its controls; the popup leaves them to iOS.
        written.suppressesPlayerRendering = true
        attach()
        let center = NotificationCenter.default
        center.addObserver(forName: AVPlayerItem.didPlayToEndTimeNotification, object: nil, queue: .main) { n in
            let which = n.object as? AVPlayerItem
            main { if which === Playback.it.item { Playback.it.finished() } }
        }
        center.addObserver(forName: AVPlayerItem.failedToPlayToEndTimeNotification, object: nil, queue: .main) { n in
            let which = n.object as? AVPlayerItem, why = n.userInfo?[AVPlayerItemFailedToPlayToEndTimeErrorKey] as? Error
            main { if which === Playback.it.item { Playback.it.broke(why) } }
        }
        center.addObserver(forName: AVAudioSession.interruptionNotification, object: nil, queue: .main) { n in
            let began = n.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt == AVAudioSession.InterruptionType.began.rawValue
            let resume = AVAudioSession.InterruptionOptions(rawValue: n.userInfo?[AVAudioSessionInterruptionOptionKey] as? UInt ?? 0).contains(.shouldResume)
            main { Playback.it.interrupted(began, resume) }
        }
        center.addObserver(forName: AVAudioSession.routeChangeNotification, object: nil, queue: .main) { n in
            // Headphones pulled out: iOS stops the player, and it is to stay so.
            guard n.userInfo?[AVAudioSessionRouteChangeReasonKey] as? UInt == AVAudioSession.RouteChangeReason.oldDeviceUnavailable.rawValue else { return }
            main { Playback.it.pause() }
        }
        center.addObserver(forName: AVPlayerItem.timeJumpedNotification, object: nil, queue: .main) { n in
            let which = n.object as? AVPlayerItem
            // The popup's own buttons jump without a word.
            main { if which === Playback.it.item, Picture.it.isPopup { Playback.it.news() } }
        }
        center.addObserver(forName: AVPlayer.rateDidChangeNotification, object: nil, queue: .main) { n in
            let why = n.userInfo?[AVPlayer.rateDidChangeReasonKey] as? AVPlayer.RateDidChangeReason
            main { Playback.it.paced(why) }
        }
        center.addObserver(forName: AVAudioSession.mediaServicesWereResetNotification, object: nil, queue: .main) { _ in
            main { Playback.it.remade() }
        }
    }

    /// iOS changed the rate, or was asked to past this app.
    private func paced(_ why: AVPlayer.RateDidChangeReason?) {
        switch why {
        case .setRateCalled where Picture.it.isPopup:
            // The popup's own button. What the player holds before the next one is here is the one before.
            if failed || item == nil {
                if player.rate != 0 {
                    player.pause()
                    play()
                }
            } else if !ended {
                going = player.rate != 0
                news()
            }
        case .setRateFailed:
            going = false
            news()
        case .appBackgrounded: goOn()
        default: break
        }
    }

    /// The phone was locked: a player whose picture is on a screen is stopped for that, before this app hears of it.
    private func goOn() {
        guard on, item?.status == .readyToPlay, player.timeControlStatus == .paused else { return }
        if !Picture.it.isPopup { Picture.it.film.player = nil }
        player.play()
    }

    private func attach() {
        player.volume = loud
        // With the screen off the sound goes on.
        player.audiovisualBackgroundPlaybackPolicy = .continuesIfPossible
        // `lightUp` does that, and not for the strip; but outside the app nothing else can.
        player.preventsDisplaySleepDuringVideoPlayback = !written.suppressesPlayerRendering
        player.appliesMediaSelectionCriteriaAutomatically = false
        watching = [
            player.observe(\.timeControlStatus) { _, _ in main { Playback.it.turned() } },
            player.observe(\.currentItem?.status) { _, _ in main { Playback.it.settled() } },
            player.observe(\.currentItem?.presentationSize) { _, _ in main { Playback.it.news() } },
            player.observe(\.currentItem?.duration) { _, _ in main { Playback.it.news() } },
        ]
        tick()
    }

    /// Between the player's own words the automatic subtitles go by, while someone sees them.
    private func tick() {
        let need = seen && automatic.url != nil
        guard need != (ticking != nil) else { return }
        if let ticking { player.removeTimeObserver(ticking) }
        ticking = !need ? nil : player.addPeriodicTimeObserver(forInterval: CMTime(value: 1, timescale: 10), queue: .main) { t in
            main { Playback.it.follow(t.seconds) }
        }
    }

    /// iOS started its media service anew, and every player made before is dead.
    private func remade() {
        aim = live ? nil : position
        item = nil
        coming = nil
        stayAwake()
        if let ticking { player.removeTimeObserver(ticking) }
        ticking = nil
        player = AVPlayer()
        attach()
        Picture.it.film.player = seen || Picture.it.isPopup ? player : nil
        url = ""
        if let now, now.state == "ready" { play(now) }
    }

    // MARK: What the views ask

    var position: Double {
        if let to = aim ?? sought { return to }
        // What the player still holds is of the one before.
        guard item != nil else { return 0 }
        let t = player.currentTime().seconds; return t.isFinite ? max(0, t) : 0
    }
    /// In seconds; nil for a live one, and before it is known.
    var length: Double? {
        guard let d = item?.duration, d.isNumeric, d.seconds > 0 else { return nil }
        return d.seconds
    }
    /// Of the stream: before the first piece came nothing is known.
    var live: Bool { item?.status == .readyToPlay && item?.duration.isIndefinite == true }
    /// Whether it is set to play, as a pause button shows.
    var on: Bool { going && !ended && !failed }
    var playing: Bool { player.timeControlStatus == .playing }
    /// The same to who looks on: the short stop between two rounds is none. One that lasts longer is.
    var runs: Bool { playing || round != nil && on }
    /// Whether what is there broke off, or was given up.
    var broken: Bool { brokeTold || failed }
    var waiting: Bool { !failed && (item?.status != .readyToPlay || player.timeControlStatus == .waitingToPlayAtSpecifiedRate) }
    /// Whether there is something to play.
    var begun: Bool { item != nil && !failed }
    /// The picture's shape, wide to high; nil before it is known.
    var shape: CGFloat? {
        guard let s = item?.presentationSize, s.width > 0, s.height > 0 else { return nil }
        return s.width / s.height
    }

    /// The pause button; it begins again at the end of a video.
    func toggle() {
        if on { pause() } else { play() }
    }

    func play() {
        guard opened != 0 else { return }
        // Waiting since the app ended: Blood starts it, where it was. The sound first, while iOS has the press in mind.
        if now?.state == "kept" {
            take()
            Brain.it.tell("resume")
            return
        }
        going = true
        interrupted = false
        // With the screen off there may be something to be fetched first.
        stayAwake()
        // Set going from outside the app, one Blood gave up gets a new address; the sound first, while iOS still has the
        // press in mind.
        if failed {
            Session.wake()
            Brain.it.tell("again")
            return
        }
        guard Session.wake() else {
            // In a call, for one: iOS says nothing when it is over.
            going = false
            news()
            return
        }
        if ended { seek(0) }
        // One still to come plays when it is here.
        if item != nil { player.play() }
        news()
    }

    func pause() {
        going = false
        interrupted = false
        player.pause()
        news()
    }

    func seek(_ to: Double) {
        guard opened != 0 else { return }
        let to = max(0, to)
        // Before it is ready iOS takes no such wish.
        guard let item, item.status == .readyToPlay, !failed else {
            aim = to
            // Nothing else may tell the lock screen for a while, and its line would jump back.
            Session.it.refresh()
            return
        }
        let over = ended
        ended = false
        sought = to
        Session.it.refresh()
        seeks += 1
        let mine = seeks
        player.seek(to: CMTime(seconds: to, preferredTimescale: 600), toleranceBefore: .zero, toleranceAfter: .zero) { there in
            main {
                // Another one took its place.
                guard mine == Playback.it.seeks else { return }
                Playback.it.sought = nil
                guard there else { return }
                // Moved while it rests: nothing else would tell.
                if !Playback.it.playing { Playback.it.tellPlace(stopped: true) }
                Playback.it.news()
            }
        }
        // Back from the end it goes on.
        if over && going { play() }
    }

    func jump(_ by: Double) {
        // From a video still on its way, 10 seconds would stand in for the place it is to begin at.
        guard item != nil else { return }
        if ended && by > 0 { return }
        if live {
            guard let range = item?.seekableTimeRanges.last?.timeRangeValue else { return }
            // Past what a live stream has sent there is nothing to see yet.
            seek(min(position + by, range.end.seconds - 1))
        } else { seek(min(position + by, length ?? .greatestFiniteMagnitude)) }
    }

    private func sounding() {
        let on = going || interrupted
        guard on != sounds, opened != 0 else { return }
        sounds = on
        Brain.it.tell("sounds", on ? "on" : "off", opened)
    }

    /// Whether it waits for the network, to go on by itself.
    var waits: Bool { now?.waits == true }

    /// How far it was, while it only waits since the app ended.
    var keptAt: CGFloat? {
        guard let now, now.state == "kept", now.length > 0 else { return nil }
        return CGFloat(now.start) / CGFloat(now.length)
    }

    /// Blood says from how far in it goes back to the start.
    func previous() { Brain.it.tell("previous", String(Int(position))) }

    /// Whether a screen is there to see the picture; without one only its smallest is fetched, where all sizes are open.
    func seen(_ on: Bool) {
        seen = on
        if !on { tellPlace(stopped: !playing) }
        fit()
        tick()
        // The views rested meanwhile.
        if on { news() } else { goOn() }
    }

    /// iOS draws the subtitles in its popup, where this app cannot.
    func popped(_ on: Bool) {
        written.suppressesPlayerRendering = !on
        player.preventsDisplaySleepDuringVideoPlayback = on
    }

    // MARK: What Blood says

    /// Plays what Blood says is playing, whether a screen shows it or not; nil for nothing.
    func follow(_ now: Playing?) {
        let id = now?.id ?? 0
        if id != opened { open(id, now) }
        let was = on
        self.now = now
        lightUp()
        waking?.invalidate()
        guard let now else { return }
        if now.tick_in > 0 {
            let timer = Timer(timeInterval: Double(now.tick_in), repeats: false) { _ in Brain.it.tell("tick") }
            // Under a scrolling finger too.
            RunLoop.main.add(timer, forMode: .common)
            waking = timer
        }
        // One opened by its link has a name only once it was fetched. One that only waits is not shown outside the app,
        // nor one given up with nothing to come after it.
        if now.state != "kept" && (now.state != "failed" || now.queue != nil) { Session.it.name(now) }
        looping = now.queue?.looping ?? false
        player.actionAtItemEnd = looping ? .none : .pause
        Session.it.queued(now.queue)
        if now.rewound != rewound {
            rewound = now.rewound
            seek(0)
        }
        let gaveUp = now.state == "failed"
        if gaveUp && !failed {
            // Tried again, a file has the address it had.
            url = ""
            failed = true
            // Tried again, it plays.
            going = true
            player.pause()
            write([])
            rest()
            // With no queue there is nothing left to do from outside the app; tried again, it is shown there anew.
            // Else, where nothing was heard of it, what was stopped for it may go on. Other apps are told so only where
            // nobody paused it: after a pause their sound is not to begin by itself.
            if now.queue == nil { Session.it.end(others: was || hushed) } else if hushed { Session.give() }
        }
        // Tried again, it is the same opening: it is to play, whatever paused it meanwhile (headphones taken out), and
        // may be locked away from as quickly.
        if failed && !gaveUp {
            going = true
            take()
        }
        failed = gaveUp
        lightUp()
        // Asked for anew after it broke: started again even if the address that comes is the one it had.
        if now.state == "loading" && brokeTold { url = "" }
        if now.state == "ready" { play(now) }
        // The sleep timer ran out. One given up only counts it: tried again, it would come back paused.
        if now.slept != slept {
            slept = now.slept
            if !failed { pause() }
        }
        if on != was { Session.it.refresh() }
        wish(now.wish)
        NotificationCenter.default.post(name: Playback.changed, object: nil)
    }

    private func open(_ id: Int, _ now: Playing?) {
        if opened != 0 { tellPlace(stopped: true) }
        telling?.invalidate()
        // Paused on a video still coming, which the queue then passes over: the next one waits too.
        let rests = opened != 0 && item == nil && !going && now?.passing == true && (now?.passed ?? 0) > 0
        // One asked for before anything was heard: what was stopped is still stopped.
        hushed = now != nil && hushed
        // Before anything else: what the player still says is not of the next one.
        item = nil
        coming = nil
        groups = [:]
        aim = nil
        sought = nil
        opened = id
        sounds = nil
        // One that only waits since the app ended is neither fetched nor given the sound.
        let kept = now?.state == "kept"
        going = now != nil && !rests && !kept
        url = ""
        failed = false
        told = nil
        wished = nil
        master = nil
        rewound = now?.rewound ?? 0
        round?.invalidate()
        round = nil
        ended = false
        interrupted = false
        player.pause()
        // Emptied, its popup would go before the next video is there.
        if now == nil || !Picture.it.isPopup { player.replaceCurrentItem(with: nil) }
        if now == nil { Picture.it.unpop() }
        opening = nil
        server = nil
        automatic = Automatic()
        tick()
        write([])
        if kept {
            rest()
        } else if now != nil {
            // It is still to be fetched, and nothing plays meanwhile.
            stayAwake()
            take()
        } else {
            rest()
            Session.it.end()
        }
    }

    /// Takes the phone's sound for a video on its way: it may be locked before the video is here, and from the background
    /// iOS lets no sound be taken.
    private func take() {
        guard UIApplication.shared.applicationState != .background else { return }
        hushed = hushed || AVAudioSession.sharedInstance().isOtherAudioPlaying
        Session.wake()
    }

    private func play(_ now: Playing) {
        guard now.url != url else { return }
        let from = Double(now.start)
        url = now.url
        brokeTold = false
        told = nil
        // A new address for a video that broke, when the network is back for one: nothing plays until it is fetched.
        if on { stayAwake() }
        if let file = Store.opened(now.url) {
            opening = file
            start(AVURLAsset(url: file.url), from)
            return
        }
        guard let address = URL(string: now.url) else { broke(); return }
        let id = opened
        Task {
            var request = URLRequest(url: address, timeoutInterval: 20)
            request.setValue(now.agent, forHTTPHeaderField: "User-Agent")
            let got = try? await Brain.it.net.data(for: request)
            guard id == opened, now.url == url else { return }
            guard let (data, response) = got, (response as? HTTPURLResponse)?.statusCode == 200, let text = String(data: data, encoding: .utf8) else {
                broke()
                return
            }
            master = Master(text, at: address)
            stream(from)
        }
    }

    /// The stream as its playlist has it, or only the pictures of the height wished for.
    private func stream(_ from: Double) {
        guard let master, let now else { return }
        // Of a live one the seconds count from where its playlist began when it was opened; the date stays.
        let date = live && now.state == "ready" ? item?.currentDate() : nil
        pinned = master.nearest(now.wish.height)
        let options: [String: Any] = [AVURLAssetHTTPUserAgentKey: now.agent]
        if pinned == 0 { start(AVURLAsset(url: master.address, options: options), from, at: date); return }
        // shortcut: one height is fetched whole with the screen off too; when that matters, a second playlist of sound alone.
        let server = Pinned(master.only(pinned))
        self.server = server
        let asset = AVURLAsset(url: Pinned.address, options: options)
        asset.resourceLoader.setDelegate(server, queue: .main)
        start(asset, from, at: date)
    }

    /// The next item, while iOS looks what sounds it has; what played before it goes on meanwhile.
    private func start(_ asset: AVURLAsset, _ from: Double, at date: Date? = nil) {
        let item = AVPlayerItem(asset: asset)
        coming = item
        item.audioTimePitchAlgorithm = .spectral
        // As far ahead as on Android. Left to itself iOS fetches a small stream whole at once, which YouTube refuses with a 401.
        item.preferredForwardBufferDuration = 50
        Task {
            var found: [AVMediaCharacteristic: AVMediaSelectionGroup] = [:]
            for kind in [AVMediaCharacteristic.audible, .legible] { found[kind] = (try? await asset.loadMediaSelectionGroup(for: kind)) ?? nil }
            guard coming === item else { return }
            groups = found
            begin(item, from, at: date)
        }
    }

    private func begin(_ item: AVPlayerItem, _ from: Double, at date: Date?) {
        coming = nil
        // At its end already: it stays there, to be begun again.
        if ended {
            aim = 0
            going = false
        }
        let to = aim ?? (self.item != nil && !live && position > 0 ? position : from)
        aim = to > 0 && date == nil ? to : nil
        sought = nil
        played = false
        write([])
        let drawn = !written.suppressesPlayerRendering
        written.setDelegate(nil, queue: nil)
        written = AVPlayerItemLegibleOutput()
        written.suppressesPlayerRendering = !drawn
        written.setDelegate(self, queue: .main)
        item.add(written)
        self.item = item
        ended = false
        fit()
        // Before a sound is heard: iOS would take the first of the languages.
        select()
        player.replaceCurrentItem(with: item)
        // Only so that it fetches the right piece first; `settled` sees to it that it is there.
        if let date { item.seek(to: date, completionHandler: nil) } else if let aim { player.seek(to: CMTime(seconds: aim, preferredTimescale: 600), toleranceBefore: .zero, toleranceAfter: .zero) }
        if let wished { hear(wished) }
        guard going else { return }
        guard Session.wake() else { going = false; return }
        player.play()
    }

    /// Does as `wish` says, from now on.
    private func wish(_ wish: Wish) {
        guard wish != wished else { return }
        let before = wished
        wished = wish
        if let master, item != nil || coming != nil, now?.state == "ready", master.nearest(wish.height) != pinned { stream(Double(now?.start ?? 0)) }
        fit()
        hear(wish)
        if before?.subtitles != wish.subtitles { write([]) }
        if before?.subtitles != wish.subtitles || before?.sound != wish.sound { select() }
    }

    /// Speed and pitch.
    private func hear(_ wish: Wish) {
        let rate = Float(wish.speed) / 100
        if player.defaultRate != rate {
            player.defaultRate = rate
            // What the player holds before that is of the one before.
            if on, item != nil { player.rate = rate }
            Session.it.refresh()
        }
        if let item { Pitch.set(item, wish.pitch) }
    }

    /// No larger than there is use for.
    private func fit() {
        guard let item else { return }
        let most = wished?.most ?? 0
        var size = CGSize.zero
        if !seen { size = CGSize(width: 256, height: 256) }
        // Until the pictures are known, as for a 16:9 one either way up.
        else if most > 0, pinned == 0 { size = master?.within(most) ?? CGSize(width: most * 16 / 9, height: most * 16 / 9) }
        if item.preferredMaximumResolution != size { item.preferredMaximumResolution = size }
    }

    // MARK: What the player says

    /// It began, stopped, or waits for what is to come.
    private func turned() {
        telling?.invalidate()
        if playing {
            hushed = false
            letSleep()
            // Set going by the popup's own button.
            if Picture.it.isPopup { ended = false; going = true }
            played = true
            telling = .scheduledTimer(withTimeInterval: Playback.tellSeconds, repeats: true) { _ in main { Playback.it.tellPlace(stopped: false) } }
        } else if player.timeControlStatus == .paused {
            if played { tellPlace(stopped: true) }
        } else { stayAwake() }
        news()
    }

    private func settled() {
        guard let item, player.currentItem === item else { return }
        if item.status == .failed { broke() }
        if item.status == .readyToPlay {
            if let wished { hear(wished) }
            if let to = aim {
                aim = nil
                if abs(player.currentTime().seconds - to) > 0.5 { seek(to) }
            }
        }
        news()
    }

    private func finished() {
        if looping {
            round?.invalidate()
            round = .scheduledTimer(withTimeInterval: 1, repeats: false) { _ in
                main {
                    Playback.it.round = nil
                    Playback.it.news()
                }
            }
            stayAwake()
            seek(0)
            player.play()
            return
        }
        ended = true
        tellPlace(stopped: true)
        if now?.queue != nil { stayAwake() }
        Brain.it.tell("ended", "", opened)
        // It rests for Blood now; begun again, it is told that it sounds.
        sounds = nil
        news()
    }

    private func broke(_ why: Error? = nil) {
        guard !url.isEmpty, !brokeTold else { return }
        brokeTold = true
        NSLog("broke: %@", String(describing: why ?? item?.error))
        if on { stayAwake() }
        Brain.it.tell("broken", Store.owns(url) ? Store.trouble(url) : "")
    }

    private func interrupted(_ began: Bool, _ resume: Bool) {
        if began {
            interrupted = on
            // With nothing to play yet there is nothing to stop, and it still plays when it is here. One that waits for
            // the network is stopped all the same: minutes later it is not to start over what was begun meanwhile.
            if (item != nil || waits) && !failed { going = false }
            news()
        } else if interrupted && resume {
            // Blood first: the sleep timer may have run out in the call, and then it is paused again at once.
            Brain.it.tell("tick")
            play()
        } else { interrupted = false }
    }

    /// Its page keeps the screen on, also where there is only sound.
    private func lightUp() { UIApplication.shared.isIdleTimerDisabled = on && now?.small == false }

    private func news() {
        lightUp()
        tell()
        Session.it.refresh()
        NotificationCenter.default.post(name: Playback.changed, object: nil)
    }

    /// How far the video is and how long, in seconds; a live one has no length.
    private func tellPlace(stopped: Bool) {
        // Not begun.
        guard let item, item.status == .readyToPlay else { return }
        Brain.it.tell("at", "\(Int(position)) \(Int((length ?? 0).rounded()))\(stopped ? " stopped" : "")", opened)
    }

    /// What is in the video, when that changed.
    private func tell() {
        guard let item, item.status == .readyToPlay else { return }
        var found = Found()
        let size = item.presentationSize
        found.live = live
        found.now = Playback.height(size.width, size.height)
        if let master {
            found.heights = master.pictures.map(\.height)
            found.sounds = master.sounds.map { track($0, on: chosen(.audible) == $0.name) }
            found.subtitles = master.subtitles.map { track($0, on: chosen(.legible) == $0.name) }
        } else if found.now > 0 { found.heights = [found.now] }
        guard found != told else { return }
        told = found
        Brain.it.tell("tracks", String(decoding: try! JSONEncoder().encode(found), as: UTF8.self))
    }

    private func track(_ m: Master.Medium, on: Bool) -> Track {
        Track(name: m.name, language: m.language, own: Locale(identifier: m.language).localizedString(forIdentifier: m.language) ?? "", on: on)
    }

    /// As YouTube names it: of its heights the nearest to that of the 16:9 frame the picture fits in, either way up, so
    /// 1080 for 1080x1920 and 2048x858 too; 0 while there is no picture.
    nonisolated static func height(_ width: CGFloat, _ height: CGFloat) -> Int {
        let side = Int(max(min(width, height), (max(width, height) * 9 / 16).rounded()))
        return side <= 0 ? 0 : heights.min { abs($0 - side) < abs($1 - side) }!
    }

    // MARK: Sounds and subtitles

    private var groups: [AVMediaCharacteristic: AVMediaSelectionGroup] = [:]

    private func chosen(_ kind: AVMediaCharacteristic) -> String {
        guard let group = groups[kind], let option = item?.currentMediaSelection.selectedMediaOption(in: group) else { return "" }
        return name(of: option)
    }

    /// The name the playlist gives it, by which Blood knows it; iOS's own is in the phone's language.
    private func name(of option: AVMediaSelectionOption) -> String {
        AVMetadataItem.metadataItems(from: option.commonMetadata, filteredByIdentifier: .commonIdentifierTitle).first?.stringValue ?? option.displayName
    }

    private func select() {
        guard let item, let wished, let now else { return }
        if let sounds = groups[.audible] {
            // The one its makers made; its language too may be written in more than one way.
            let own = sounds.options.filter { now.language.isEmpty || $0.extendedLanguageTag?.lowercased() == now.language.lowercased() }
            let pick = sounds.options.first { !wished.sound.isEmpty && name(of: $0) == wished.sound }
                ?? (own + sounds.options).first { name(of: $0).hasSuffix("original") } ?? own.first
            if let pick, item.currentMediaSelection.selectedMediaOption(in: sounds) != pick { item.select(pick, in: sounds) }
        }
        if let texts = groups[.legible] {
            item.select(texts.options.first { !wished.subtitles.isEmpty && name(of: $0) == wished.subtitles }, in: texts)
        }
        // shortcut: iOS's popup shows only the playlist's own subtitles; for these, a playlist of their own beside it.
        let made = now.automatic.first { $0.name == wished.subtitles }
        if made?.url != automatic.url {
            let next = Automatic(made?.url)
            automatic = next
            tick()
            write([])
            Task {
                await next.load(now.agent)
                // While it rests nothing else would show the line.
                if next === automatic { follow(position) }
            }
        }
        news()
    }

    private func follow(_ second: Double) {
        guard automatic.url != nil else { return }
        write(automatic.lines(second))
    }

    fileprivate func write(_ lines: [String]) {
        guard lines != captions else { return }
        captions = lines
        NotificationCenter.default.post(name: Playback.captioned, object: nil)
    }

    // MARK: Awake

    /// With no sound playing iOS stops the app within seconds; for the step from one video to the next it is asked not to.
    private func stayAwake() {
        let before = work
        work = UIApplication.shared.beginBackgroundTask { main { Playback.it.letSleep() } }
        if before != .invalid { UIApplication.shared.endBackgroundTask(before) }
    }

    /// The app is ended: the place is kept.
    func over() { if opened != 0 { tellPlace(stopped: true) } }

    private func letSleep() {
        guard work != .invalid else { return }
        UIApplication.shared.endBackgroundTask(work)
        work = .invalid
    }

    private func rest() { letSleep() }
}

extension Playback: AVPlayerItemLegibleOutputPushDelegate {
    nonisolated func outputSequenceWasFlushed(_ output: AVPlayerItemOutput) {
        let from = ObjectIdentifier(output)
        main { if Playback.it.automatic.url == nil, from == ObjectIdentifier(Playback.it.written) { Playback.it.write([]) } }
    }

    nonisolated func legibleOutput(_ output: AVPlayerItemLegibleOutput, didOutputAttributedStrings strings: [NSAttributedString],
                                   nativeSampleBuffers: [Any], forItemTime time: CMTime) {
        let lines = strings.map { $0.string.trimmingCharacters(in: .whitespacesAndNewlines) }.filter { !$0.isEmpty }
        let from = ObjectIdentifier(output)
        main {
            // What the item before still had to say is not said over this one.
            guard Playback.it.automatic.url == nil, from == ObjectIdentifier(Playback.it.written) else { return }
            // One that goes on into the next piece of the playlist comes twice.
            Playback.it.write(lines.reduce(into: []) { if !$0.contains($1) { $0.append($1) } })
        }
    }
}

/// Runs on the main thread: at once when it is there already.
func main(_ act: @escaping @MainActor () -> Void) {
    if Thread.isMainThread { MainActor.assumeIsolated(act) } else { DispatchQueue.main.async { MainActor.assumeIsolated(act) } }
}

// MARK: The playlist

/// A stream's playlist of playlists: its pictures, sounds and subtitles.
struct Master {
    struct Picture {
        let height: Int
        let size: CGSize
        let lines: [String]
    }

    struct Medium: Equatable {
        let name: String
        let language: String
    }

    let address: URL
    private(set) var pictures: [Picture] = []
    private(set) var sounds: [Medium] = []
    private(set) var subtitles: [Medium] = []
    /// What stands before the pictures.
    private var head: [String] = []

    init(_ text: String, at address: URL) {
        self.address = address
        if #available(iOS 26.2, *) { VTRegisterSupplementalVideoDecoderIfAvailable(kCMVideoCodecType_VP9) }
        let vp9 = VTIsHardwareDecodeSupported(kCMVideoCodecType_VP9)
        var waiting: String?
        for line in text.split(whereSeparator: \.isNewline).map(String.init) {
            if line.hasPrefix("#EXT-X-STREAM-INF:") { waiting = line; continue }
            if line.hasPrefix("#") {
                head.append(line)
                guard line.hasPrefix("#EXT-X-MEDIA:"), let name = Master.value("NAME", line) else { continue }
                let medium = Medium(name: name, language: Master.value("LANGUAGE", line) ?? "")
                switch Master.value("TYPE", line) {
                case "AUDIO": if !sounds.contains(medium) { sounds.append(medium) }
                case "SUBTITLES": if !subtitles.contains(medium) { subtitles.append(medium) }
                default: break
                }
                continue
            }
            guard let about = waiting else { continue }
            waiting = nil
            let sides = (Master.value("RESOLUTION", about) ?? "").split(separator: "x").compactMap { Double($0) }
            guard sides.count == 2 else { continue }
            // Not what this phone cannot play.
            if (Master.value("CODECS", about) ?? "").contains("vp09"), !vp9 { continue }
            pictures.append(Picture(height: Playback.height(sides[0], sides[1]), size: CGSize(width: sides[0], height: sides[1]), lines: [about, line]))
        }
    }

    /// The height there is for one wished for, as Blood finds it: the nearest below, or else the lowest; 0 for all.
    func nearest(_ height: Int) -> Int {
        guard height > 0 else { return 0 }
        let all = pictures.map(\.height)
        return all.filter { $0 <= height }.max() ?? all.min() ?? 0
    }

    /// The same playlist with the pictures of one height, and of one kind: a change between two shows.
    func only(_ height: Int) -> String {
        func kind(_ p: Picture) -> String {
            (Master.value("CODECS", p.lines[0]) ?? "").prefix { $0 != "." } + " " + (Master.value("VIDEO-RANGE", p.lines[0]) ?? "")
        }
        let these = pictures.filter { $0.height == height }
        return (head + these.filter { kind($0) == kind(these[0]) }.flatMap(\.lines)).joined(separator: "\n") + "\n"
    }

    /// The longest sides among the pictures within `most`.
    func within(_ most: Int) -> CGSize? {
        let some = pictures.filter { $0.height <= most }
        guard let wide = some.map(\.size.width).max(), let high = some.map(\.size.height).max() else { return nil }
        return CGSize(width: wide, height: high)
    }

    /// The value of a tag's attribute, without its quotes.
    static func value(_ key: String, _ line: String) -> String? {
        guard let at = line.range(of: "[:,]\(key)=", options: .regularExpression) else { return nil }
        let rest = line[at.upperBound...]
        if rest.first == "\"" { return rest.dropFirst().prefix { $0 != "\"" }.description }
        return rest.prefix { $0 != "," }.description
    }
}

/// Gives the player a playlist that is in memory.
private final class Pinned: NSObject, AVAssetResourceLoaderDelegate {
    static let address = URL(string: "bloodypipe-playlist://one/height.m3u8")!
    private let text: Data

    init(_ text: String) { self.text = Data(text.utf8) }

    func resourceLoader(_ loader: AVAssetResourceLoader, shouldWaitForLoadingOfRequestedResource request: AVAssetResourceLoadingRequest) -> Bool {
        guard request.request.url == Pinned.address else { return false }
        request.contentInformationRequest?.contentType = "public.m3u-playlist"
        request.contentInformationRequest?.contentLength = Int64(text.count)
        if let ask = request.dataRequest {
            let from = Int(ask.requestedOffset), to = ask.requestsAllDataToEndOfResource ? text.count : min(text.count, from + ask.requestedLength)
            if from < to { ask.respond(with: text.subdata(in: from..<to)) }
        }
        request.finishLoading()
        return true
    }
}

/// Subtitles YouTube's machine made, a file of SRT beside the video.
@MainActor private final class Automatic {
    let url: String?
    private var all: [(from: Double, to: Double, text: String)] = []

    init(_ url: String? = nil) { self.url = url }

    /// One that cannot be had is as one without a line: the video plays on.
    func load(_ agent: String) async {
        guard let url, let address = URL(string: url) else { return }
        var request = URLRequest(url: address, timeoutInterval: 20)
        request.setValue(agent, forHTTPHeaderField: "User-Agent")
        guard let (data, _) = try? await Brain.it.net.data(for: request) else { return }
        all = Automatic.read(String(decoding: data, as: UTF8.self))
    }

    func lines(_ second: Double) -> [String] { all.filter { $0.from <= second && second < $0.to }.map(\.text) }

    /// "1\n00:00:01,200 --> 00:00:03,400\nwords"
    static func read(_ srt: String) -> [(from: Double, to: Double, text: String)] {
        srt.replacingOccurrences(of: "\r", with: "").components(separatedBy: "\n\n").compactMap { part in
            let lines = part.split(separator: "\n")
            guard let at = lines.firstIndex(where: { $0.contains(" --> ") }) else { return nil }
            let times = lines[at].components(separatedBy: " --> ").map { time in
                time.replacingOccurrences(of: ",", with: ".").split(separator: ":").reduce(0) { $0 * 60 + (Double($1) ?? 0) }
            }
            let text = lines[(at + 1)...].joined(separator: "\n")
            return text.isEmpty ? nil : (times[0], times[1], text)
        }
    }
}

// MARK: The network

/// Tells Blood whether data costs on the phone's network, or that there is none, at first and whenever that changes.
enum Network {
    private static let monitor = NWPathMonitor()
    nonisolated(unsafe) private static var last: String?

    static func watch() {
        monitor.pathUpdateHandler = { path in
            let now = path.status != .satisfied ? "gone" : path.isExpensive || path.isConstrained ? "metered" : ""
            guard now != last else { return }
            last = now
            Brain.it.tell("network", now)
        }
        monitor.start(queue: DispatchQueue(label: "network"))
    }
}
