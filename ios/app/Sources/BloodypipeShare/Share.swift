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

    /// An address on one of the hosts Blood reads links of (core/links.blood), with something after the host.
    private func isYouTube(_ word: Substring) -> Bool {
        let address = word.range(of: "://").map { word[$0.upperBound...] } ?? word
        let parts = address.split(separator: "/", maxSplits: 1)
        let hosts = ["youtu.be", "youtube.com", "www.youtube.com", "m.youtube.com", "music.youtube.com", "www.youtube-nocookie.com"]
        return parts.count == 2 && hosts.contains(parts[0].lowercased())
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
