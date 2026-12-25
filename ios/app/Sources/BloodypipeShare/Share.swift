import UIKit
import UniformTypeIdentifiers

/// "Bloodypipe" among the apps another one can share a video's address with: it opens the app with that address, and
/// shows nothing of its own unless that fails.
@objc(ShareController) final class ShareController: UIViewController {
    override func viewDidAppear(_ animated: Bool) {
        super.viewDidAppear(animated)
        Task {
            // Only what may be YouTube's: a note can be long, and an address has little room.
            let words = await shared().flatMap { $0.split(whereSeparator: \.isWhitespace) }.filter { $0.lowercased().contains("youtu") }
            guard !words.isEmpty else { say("No YouTube link here"); return }
            let safe = words.prefix(20).joined(separator: " ").addingPercentEncoding(withAllowedCharacters: .alphanumerics) ?? ""
            guard let url = URL(string: "bloodypipe:\(safe)"), await open(url) else { say("Couldn't open Bloodypipe"); return }
            done()
        }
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
