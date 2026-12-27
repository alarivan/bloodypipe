import AVFoundation
import MediaPlayer
import UIKit

/// What the lock screen, the Control Centre and headsets show of the video and do with it.
@MainActor final class Session {
    static let it = Session()
    private var about: [String: Any] = [:]
    private var id = 0
    /// Whether there is a queue, and whether it has a video after this one.
    private var ways = (previous: false, next: false)

    private init() {
        let all = MPRemoteCommandCenter.shared()
        func on(_ command: MPRemoteCommand, _ act: @escaping @MainActor () -> Void) {
            command.addTarget { _ in Session.does { act() } }
        }
        on(all.playCommand) { Playback.it.play() }
        on(all.pauseCommand) { Playback.it.pause() }
        on(all.togglePlayPauseCommand) { Playback.it.toggle() }
        on(all.nextTrackCommand) { Brain.it.tell("next") }
        on(all.previousTrackCommand) { Playback.it.previous() }
        all.skipBackwardCommand.preferredIntervals = [10]
        all.skipForwardCommand.preferredIntervals = [10]
        for (command, way) in [(all.skipBackwardCommand, -1.0), (all.skipForwardCommand, 1.0)] {
            command.addTarget { event in
                let by = (event as? MPSkipIntervalCommandEvent)?.interval ?? 10
                return Session.does { Playback.it.jump(way * by) }
            }
        }
        all.changePlaybackPositionCommand.addTarget { event in
            guard let to = (event as? MPChangePlaybackPositionCommandEvent)?.positionTime else { return .commandFailed }
            return Session.does { Playback.it.seek(to) }
        }
        buttons()
    }

    /// iOS asks on the main thread; with nothing open there is nothing to do.
    nonisolated private static func does(_ act: @escaping @MainActor () -> Void) -> MPRemoteCommandHandlerStatus {
        guard Thread.isMainThread else { main(act); return .success }
        return MainActor.assumeIsolated {
            guard Playback.it.opened != 0 else { return .noActionableNowPlayingItem }
            act()
            return .success
        }
    }

    /// Takes the phone's sound: stops other apps', and plays with the ringer off and the screen off.
    /// - Returns: whether it could; not during a call
    @discardableResult static func wake() -> Bool {
        let sound = AVAudioSession.sharedInstance()
        do {
            try sound.setCategory(.playback, mode: .moviePlayback)
            try sound.setActive(true)
            return true
        } catch {
            NSLog("%@", "no sound: \(error)")
            return false
        }
    }

    /// A queue may have come or gone, or come to an end: the buttons change where they are.
    func queued(_ turns: Turns?) {
        // "previous" is there in every queue: at its first video it starts that one over.
        let now = (previous: turns != nil, next: turns?.next == true)
        guard now != ways else { return }
        ways = now
        buttons()
    }

    private func buttons() {
        let all = MPRemoteCommandCenter.shared(), open = id != 0
        for c in [all.playCommand, all.pauseCommand, all.togglePlayPauseCommand, all.changePlaybackPositionCommand] { c.isEnabled = open }
        all.previousTrackCommand.isEnabled = open && ways.previous
        all.nextTrackCommand.isEnabled = open && ways.next
        // In a queue too. The lock screen has room for one pair and draws these; next and previous stay for headphones,
        // a car and Siri.
        for c in [all.skipBackwardCommand, all.skipForwardCommand] { c.isEnabled = open }
    }

    func name(_ now: Playing) {
        let another = id != now.id
        guard another || about[MPMediaItemPropertyTitle] as? String != now.video.title || about[MPMediaItemPropertyArtist] as? String != now.video.channel else { return }
        id = now.id
        if another { about = [:] }
        about[MPMediaItemPropertyTitle] = now.video.title
        about[MPMediaItemPropertyArtist] = now.video.channel
        buttons()
        refresh()
        guard another else { return }
        let which = id
        Pictures.fetch(now.video.image) { image in
            guard which == self.id, let image else { return }
            self.about[MPMediaItemPropertyArtwork] = MPMediaItemArtwork(boundsSize: image.size) { _ in image }
            self.refresh()
        }
    }

    func refresh() {
        guard id != 0 else { return }
        let p = Playback.it
        about[MPNowPlayingInfoPropertyElapsedPlaybackTime] = p.position
        // Set to play but not there yet (loading, filling, waiting for the network), the button is to show pause, and
        // pause holds it: next to no rate, so that the place stands still.
        about[MPNowPlayingInfoPropertyPlaybackRate] = p.playing ? Double(p.player.rate) : p.on ? 0.001 : 0
        about[MPMediaItemPropertyPlaybackDuration] = p.length
        about[MPNowPlayingInfoPropertyIsLiveStream] = p.live
        MPNowPlayingInfoCenter.default().nowPlayingInfo = about
    }

    /// The video was closed: other apps' sound may go on.
    func end(others: Bool = true) {
        id = 0
        about = [:]
        buttons()
        MPNowPlayingInfoCenter.default().nowPlayingInfo = nil
        // Not told to go on, their sound stays ours until the video is closed: then they are told.
        if others { Session.give() }
    }

    /// Lets the phone's sound go: what was stopped for it may go on.
    static func give() { try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation) }
}
