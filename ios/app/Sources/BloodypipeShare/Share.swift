import UIKit
import UniformTypeIdentifiers

/// "Bloodypipe" among the apps another one can share a video's address with: it opens the app with that address, and
/// shows nothing of its own unless that fails.
@objc(ShareController) final class ShareController: UIViewController {
    override func viewDidAppear(_ animated: Bool) {
        super.viewDidAppear(animated)
        Task {
            // Only the first of YouTube's addresses goes on: another app may answer to ours, and the rest of a note is
            // nobody else's.
            let words = await shared().flatMap { $0.split(whereSeparator: \.isWhitespace) }
            guard let link = words.first(where: isYouTube) else { say("No YouTube link here"); return }
            let safe = link.addingPercentEncoding(withAllowedCharacters: .alphanumerics) ?? ""
            guard let url = URL(string: "bloodypipe:\(safe)"), await open(url) else { say("Couldn't open Bloodypipe"); return }
            done()
        }
    }

    /// Whether Blood reads a link in it (core/links.blood): one of its hosts, and after it a kind of page it knows. An
    /// address before the video's, say a channel's "subscribe" one, is not to be the only one that goes on.
    private func isYouTube(_ word: Substring) -> Bool {
        let address = word.range(of: "://").map { word[$0.upperBound...] } ?? word
        let parts = address.prefix { $0 != "?" && $0 != "#" }.split(separator: "/")
        guard parts.count > 1 else { return false }
        let host = parts[0].lowercased(), first = parts[1]
        if host == "youtu.be" { return true }
        let hosts = ["youtube.com", "www.youtube.com", "m.youtube.com", "music.youtube.com", "www.youtube-nocookie.com"]
        // A mix is made for whoever asks and has no page.
        if first == "playlist" && word.contains("list=RD") && !word.contains("list=RDCLAK") { return false }
        let pages = ["watch", "shorts", "live", "embed", "v", "e", "playlist", "channel", "c", "user"]
        return hosts.contains(host) && (first.hasPrefix("@") || pages.contains(String(first)))
    }

    /// All the texts and addresses that came, however the other app hands them over.
    private func shared() async -> [String] {
        var all: [String] = []
        for item in extensionContext?.inputItems as? [NSExtensionItem] ?? [] {
            for one in item.attachments ?? [] {
                guard let kind = [UTType.url, .plainText, .text].first(where: { one.hasItemConformingToTypeIdentifier($0.identifier) }) else { continue }
                switch try? await one.loadItem(forTypeIdentifier: kind.identifier) {
                case let url as URL: if !url.isFileURL { all.append(url.absoluteString) }
                case let text as String: all.append(text)
                case let text as NSAttributedString: all.append(text.string)
                case let data as Data: all.append(String(decoding: data, as: UTF8.self))
                default: break
                }
            }
            if let text = item.attributedContentText?.string { all.append(text) }
        }
        return all
    }

    /// An extension has no app of its own to ask; the one it runs in answers further up.
    private func open(_ url: URL) async -> Bool {
        var next: UIResponder? = self
        while let now = next {
            if let app = now as? UIApplication { return await app.open(url) }
            next = now.next
        }
        return false
    }

    private func say(_ words: String) {
        let note = UIAlertController(title: words, message: nil, preferredStyle: .alert)
        note.addAction(UIAlertAction(title: "OK", style: .default) { [weak self] _ in self?.done() })
        present(note, animated: true)
    }

    private func done() { extensionContext?.completeRequest(returningItems: nil) }
}
