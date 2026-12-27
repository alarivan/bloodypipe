import AVFoundation
import CryptoKit
import UIKit
import UniformTypeIdentifiers
import UserNotifications

/// The finished files, in the app's folder in Files or in one chosen: picture and sound joined as they are, nothing coded
/// anew; subtitles as they came.
///
/// Blood knows a file by an address of ours: "here:NAME" in the app's folder, whose own path changes with every update of
/// the app, or "there:BOOKMARK:NAME" in one chosen, which iOS lets the app into by that bookmark only.
enum Store {
    /// It did not work; the word is Blood's.
    struct Failed: Error { let why: String }

    /// A file that may be read as long as this is kept.
    final class Opened {
        let url: URL
        private let guarded: URL?

        fileprivate init(_ url: URL, _ guarded: URL?) {
            self.url = url
            self.guarded = guarded
        }

        deinit { guarded?.stopAccessingSecurityScopedResource() }
    }

    static func owns(_ address: String) -> Bool { address.hasPrefix("here:") || address.hasPrefix("there:") }

    static func opened(_ address: String) -> Opened? {
        guard owns(address), let at = address.lastIndex(of: ":") else { return nil }
        let name = String(address[address.index(after: at)...]).removingPercentEncoding ?? ""
        guard let folder = folder(address.hasPrefix("there:") ? String(address[..<at].dropFirst(6)) : "") else { return nil }
        return Opened(folder.url.appending(path: name), folder.take())
    }

    /// The folder a bookmark stands for, or the app's own for none.
    private static func folder(_ bookmark: String) -> (url: URL, take: () -> URL?)? {
        if bookmark.isEmpty { return (.documentsDirectory, { nil }) }
        var stale = false
        guard let data = Data(base64Encoded: bookmark), let url = try? URL(resolvingBookmarkData: data, bookmarkDataIsStale: &stale) else { return nil }
        return (url, { url.startAccessingSecurityScopedResource() ? url : nil })
    }

    /// Why a finished file cannot be read: `gone`, `denied`, or empty when it can.
    static func trouble(_ address: String) -> String {
        guard let file = opened(address) else { return address.hasPrefix("there:") ? "denied" : "gone" }
        if FileManager.default.isReadableFile(atPath: file.url.path) { return "" }
        // One in iCloud that is not on the phone now stands there under another name.
        if (try? file.url.checkResourceIsReachable()) == true { return "" }
        return FileManager.default.isReadableFile(atPath: file.url.deletingLastPathComponent().path) ? "gone" : "denied"
    }

    static func delete(_ address: String) {
        guard let file = opened(address) else { return }
        do { try FileManager.default.removeItem(at: file.url) } catch { NSLog("%@", "not deleted: \(error)") }
    }

    /// Makes the file Blood's `fetch` names of the pieces, and says its address. It is made in the app's own folder first,
    /// so a half-made one is never seen.
    static func save(_ fetch: Fetch, _ pieces: [URL], _ half: URL) async throws -> String {
        try? FileManager.default.removeItem(at: half)
        defer { try? FileManager.default.removeItem(at: half) }
        if fetch.mime.hasPrefix("application/") { try FileManager.default.copyItem(at: pieces[0], to: half) } else { try await join(pieces, half, sound: fetch.mime.hasPrefix("audio/")) }
        try Task.checkCancellation()
        guard let folder = folder(fetch.folder) else { throw Failed(why: "folder") }
        let guarded = folder.take()
        defer { guarded?.stopAccessingSecurityScopedResource() }
        let name = free(fetch.name, in: folder.url)
        // To a stick it is copied, which takes a while: under a name the Files app does not show.
        // shortcut: ended just then and cancelled later, that copy stays; note the folder with the errand if it matters.
        let aside = folder.url.appending(path: ".\(half.lastPathComponent)")
        do {
            try? FileManager.default.removeItem(at: aside)
            try FileManager.default.moveItem(at: half, to: aside)
            try FileManager.default.moveItem(at: aside, to: folder.url.appending(path: name))
        } catch {
            NSLog("%@", "no file: \(error)")
            try? FileManager.default.removeItem(at: aside)
            throw Failed(why: full(error) ? "space" : "folder")
        }
        let safe = name.addingPercentEncoding(withAllowedCharacters: .alphanumerics) ?? name
        return fetch.folder.isEmpty ? "here:\(safe)" : "there:\(fetch.folder):\(safe)"
    }

    /// Whether there was no room, whoever says so.
    static func full(_ error: Error) -> Bool {
        let e = error as NSError
        switch (e.domain, e.code) {
        case (NSPOSIXErrorDomain, Int(ENOSPC)), (NSCocoaErrorDomain, CocoaError.fileWriteOutOfSpace.rawValue), (AVFoundationErrorDomain, AVError.diskFull.rawValue): return true
        default: return (e.userInfo[NSUnderlyingErrorKey] as? Error).map(full) ?? false
        }
    }

    /// "Name (2).mp4" where "Name.mp4" is taken.
    static func free(_ name: String, in folder: URL) -> String {
        let bare = (name as NSString).deletingPathExtension, ending = (name as NSString).pathExtension
        var now = name, n = 1
        while FileManager.default.fileExists(atPath: folder.appending(path: now).path) {
            n += 1
            now = "\(bare) (\(n)).\(ending)"
        }
        return now
    }

    /// From its first sample to its last. YouTube's pieces say their length both in their head and piece by piece, and iOS
    /// takes the two together.
    private static func span(_ track: AVAssetTrack) async throws -> CMTimeRange {
        let (all, parts) = try await track.load(.timeRange, .segments)
        guard let last = track.makeSampleCursor(presentationTimeStamp: .positiveInfinity), let from = parts.first(where: { !$0.isEmpty })?.timeMapping.source.start else { return all }
        let end = last.presentationTimeStamp + last.currentSampleDuration - from
        return end > all.start && end < all.end ? CMTimeRange(start: all.start, end: end) : all
    }

    /// Lays picture and sound side by side in one file.
    private static func join(_ pieces: [URL], _ to: URL, sound: Bool) async throws {
        let all = AVMutableComposition()
        for piece in pieces {
            let asset = AVURLAsset(url: piece)
            guard let track = try await asset.load(.tracks).first else { throw Failed(why: "") }
            let made = all.addMutableTrack(withMediaType: track.mediaType, preferredTrackID: kCMPersistentTrackID_Invalid)
            let span = try await Store.span(track)
            try made?.insertTimeRange(span, of: track, at: span.start)
            if track.mediaType == .video { made?.preferredTransform = try await track.load(.preferredTransform) }
        }
        guard let work = AVAssetExportSession(asset: all, presetName: AVAssetExportPresetPassthrough) else { throw Failed(why: "") }
        work.outputURL = to
        work.outputFileType = sound ? .m4a : .mp4
        work.shouldOptimizeForNetworkUse = false
        await withTaskCancellationHandler { await work.export() } onCancel: { work.cancelExport() }
        try Task.checkCancellation()
        if let error = work.error { throw error }
        guard work.status == .completed else { throw Failed(why: "") }
    }
}

/// What Blood asks a screen to do once, with the downloads' files and folder.
@MainActor enum Errands {
    static func run(_ errand: Errand, _ screen: Home) {
        switch errand.what {
        // Downloads work without the leave; only word of them needs it.
        case "notify": UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound]) { _, _ in }
        case "folder":
            guard !errand.uri.isEmpty else { choose(screen); return }
            // From elsewhere iOS's own list does not lead back into the app's folder.
            let ask = UIAlertController(title: "Folder for downloads", message: nil, preferredStyle: .alert)
            ask.addAction(UIAlertAction(title: "On My \(UIDevice.current.model) / Bloodypipe", style: .default) { _ in Brain.it.tell("folder", "") })
            ask.addAction(UIAlertAction(title: "Another folder…", style: .default) { _ in choose(screen) })
            ask.addAction(UIAlertAction(title: "Cancel", style: .cancel))
            screen.present(ask, animated: true)
        default: use(errand, screen)
        }
    }

    private static func choose(_ screen: Home) {
        let list = UIDocumentPickerViewController(forOpeningContentTypes: [.folder])
        list.delegate = Chooser.it
        screen.present(list, animated: true)
    }

    /// With a finished file, once it is known to be there and ours to read.
    private static func use(_ errand: Errand, _ screen: Home) {
        let trouble = Store.trouble(errand.uri)
        // Chosen again: Blood fetches it anew only when it is not there.
        if errand.what == "check" { Brain.it.tell("checked", trouble, errand.id); return }
        guard trouble.isEmpty, let file = Store.opened(errand.uri) else { Brain.it.tell("unreadable", trouble.isEmpty ? "gone" : trouble, errand.id); return }
        // On an iPhone one sheet both sends a file and opens it in another app.
        if errand.what == "checksum" { checksum(file, screen) } else { screen.share([file.url]) { withExtendedLifetime(file) {} } }
    }

    /// The file's SHA-256, copied and shown, to compare with another's.
    private static func checksum(_ file: Store.Opened, _ screen: Home) {
        Task {
            let sum = await Task.detached { () -> String? in
                guard let in_ = try? FileHandle(forReadingFrom: file.url) else { return nil }
                var hash = SHA256()
                do {
                    while let part = try autoreleasepool(invoking: { try in_.read(upToCount: 1 << 20) }), !part.isEmpty { hash.update(data: part) }
                } catch { return nil }
                return hash.finalize().map { String(format: "%02x", $0) }.joined()
            }.value
            guard let sum else { say("Couldn't read the file"); return }
            UIPasteboard.general.string = sum
            let shown = UIAlertController(title: "SHA-256, copied", message: sum, preferredStyle: .alert)
            shown.addAction(UIAlertAction(title: "OK", style: .default))
            screen.present(shown, animated: true)
        }
    }

    private final class Chooser: NSObject, UIDocumentPickerDelegate {
        static let it = Chooser()

        /// The folder chosen: a bookmark keeps the leave to write in it.
        func documentPicker(_ c: UIDocumentPickerViewController, didPickDocumentsAt urls: [URL]) {
            guard let url = urls.first else { return }
            // The app's own folder again.
            if url.standardizedFileURL.path == URL.documentsDirectory.standardizedFileURL.path { Brain.it.tell("folder", ""); return }
            guard url.startAccessingSecurityScopedResource() else { return }
            defer { url.stopAccessingSecurityScopedResource() }
            guard let mark = try? url.bookmarkData() else { return }
            // As the Files app calls it: iCloud Drive's own is "com~apple~CloudDocs".
            // The phone's own has no name of its own.
            let name = url.lastPathComponent == "File Provider Storage" ? "On My \(UIDevice.current.model)" : (try? url.resourceValues(forKeys: [.localizedNameKey]))?.localizedName ?? url.lastPathComponent
            Brain.it.tell("folder", "\(mark.base64EncodedString()) \(name)")
        }
    }
}
