import UIKit

@main final class AppDelegate: UIResponder, UIApplicationDelegate {
    func application(_ app: UIApplication, didFinishLaunchingWithOptions how: [UIApplication.LaunchOptionsKey: Any]?) -> Bool {
        // iOS also starts the app without a screen, when what it was downloading is here.
        _ = Brain.it
        _ = Downloads.it
        return true
    }

    func application(_ app: UIApplication, handleEventsForBackgroundURLSession name: String, completionHandler done: @escaping () -> Void) {
        Downloads.it.woken(done)
    }

    /// Swiped away while it plays.
    func applicationWillTerminate(_ app: UIApplication) {
        Playback.it.over()
        // Swiped away it is done with, the queue too. A suspended app iOS ends without a word, and then the queue stays.
        Brain.it.tell("close")
        Brain.it.settle()
    }
}

final class SceneDelegate: UIResponder, UIWindowSceneDelegate {
    var window: UIWindow?
    private static let kept = "app.bloodypipe.search"
    /// Whether Blood was told how the app begins: iOS may take the screen of an app that goes on, and bring it back.
    private static var begun = false
    /// The text's size and the contrast the screen was drawn with.
    private var size: UIContentSizeCategory?, contrast: UIAccessibilityContrast?

    func scene(_ scene: UIScene, willConnectTo session: UISceneSession, options: UIScene.ConnectionOptions) {
        guard let scene = scene as? UIWindowScene else { return }
        let window = UIWindow(windowScene: scene)
        self.window = window
        Look.dark = scene.traitCollection.userInterfaceStyle == .dark
        size = scene.traitCollection.preferredContentSizeCategory
        contrast = scene.traitCollection.accessibilityContrast
        scene.registerForTraitChanges([UITraitUserInterfaceStyle.self, UITraitPreferredContentSizeCategory.self, UITraitAccessibilityContrast.self]) { [weak self] (scene: UIWindowScene, _: UITraitCollection) in
            // In the background iOS turns it dark and light for its own pictures of the app.
            if scene.activationState != .background { self?.compare(scene) }
        }
        let kept = session.stateRestorationActivity?.userInfo, searched = kept?["query"] as? String ?? ""
        let link = options.urlContexts.first.flatMap { SceneDelegate.link($0.url) }
        // A link opens over the search, not over a keyboard.
        let typed = link == nil ? kept?["typed"] as? String : nil
        // iOS ended the app while it was away: search again. Started by its icon, with no search to come back to, sent or
        // still typed: the app begins where it was asked to.
        if !SceneDelegate.begun {
            SceneDelegate.begun = true
            if !searched.isEmpty { Brain.it.tell("restore", searched) } else if link == nil, typed == nil { Brain.it.tell("opens") }
            Brain.it.bringBack()
        }
        draw(typed)
        window.makeKeyAndVisible()
        if let link { screen?.receive(link) }
    }

    private var screen: Home? { window?.rootViewController as? Home }

    /// The phone may have turned dark or light, or its text larger: then all is drawn anew.
    private func compare(_ scene: UIWindowScene) {
        let dark = scene.traitCollection.userInterfaceStyle == .dark, size = scene.traitCollection.preferredContentSizeCategory
        let other = size != self.size || (dark != Look.dark && Look.name == "phone") || scene.traitCollection.accessibilityContrast != contrast
        // Not from under a browser, a folder to choose or a sheet: once that is closed.
        if other, screen?.presentedViewController != nil {
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.5) { [weak self, weak scene] in if let scene, scene.activationState != .background { self?.compare(scene) } }
            return
        }
        Look.dark = dark
        self.size = size
        contrast = scene.traitCollection.accessibilityContrast
        if other { draw() }
    }

    /// The screen anew, in the look's colours.
    /// - Parameter typed: a word iOS ended the app over
    func draw(_ typed: String? = nil) {
        let before = screen?.giveWay() ?? typed.map { Home.Kept(typed: $0) }
        window?.overrideUserInterfaceStyle = Look.name == "phone" ? .unspecified : Look.here.light ? .light : .dark
        window?.rootViewController = Home(before)
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.5) { NameField.carried = nil }
    }

    func scene(_ scene: UIScene, openURLContexts all: Set<UIOpenURLContext>) {
        if let link = all.first.flatMap({ SceneDelegate.link($0.url) }) { screen?.receive(link) }
    }

    /// The YouTube address in one of ours, "bloodypipe:https://youtu.be/…", or in one meant for YouTube's own app; nil
    /// for one that only opens the app.
    static func link(_ url: URL) -> String? {
        let text = url.absoluteString
        guard let colon = text.firstIndex(of: ":") else { return nil }
        let ours = text[..<colon].lowercased() == "bloodypipe"
        var bare = String(text[text.index(after: colon)...].drop { $0 == "/" })
        guard !bare.isEmpty else { return nil }
        if ours { bare = bare.removingPercentEncoding ?? bare }
        // After "//" a browser takes "https:" for a server without its port, and drops the colon.
        for web in ["https", "http"] where bare.hasPrefix("\(web)//") { bare = "\(web)://\(bare.dropFirst(web.count + 2))" }
        if ours || bare.hasPrefix("https://") || bare.hasPrefix("http://") { return bare }
        // "youtube://www.youtube.com/watch?v=…", "youtube://watch?v=…" or "vnd.youtube:dQw4w9WgXcQ?t=30"
        let host = bare.prefix { $0 != "/" && $0 != "?" }.lowercased()
        if host == "youtu.be" || host == "youtube.com" || host.hasSuffix(".youtube.com") { return "https://\(bare)" }
        return bare.contains("/") || bare.hasPrefix("watch?") || bare.hasPrefix("playlist?") ? "https://www.youtube.com/\(bare)" : "https://youtu.be/\(bare)"
    }

    func stateRestorationActivity(for scene: UIScene) -> NSUserActivity? {
        // Where searches are not remembered, neither the search nor the words being typed are kept, and an empty one
        // is kept over what was there before.
        let searches = Brain.it.searches
        let typed = searches ? screen?.typing ?? "" : "", query = searches ? Brain.it.query : ""
        guard !searches || !query.isEmpty || !typed.isEmpty else { return nil }
        let now = NSUserActivity(activityType: SceneDelegate.kept)
        now.addUserInfoEntries(from: ["query": query])
        // An empty field is nothing to come back to.
        if !typed.isEmpty { now.addUserInfoEntries(from: ["typed": typed]) }
        return now
    }

    func sceneWillEnterForeground(_ scene: UIScene) {
        if let scene = scene as? UIWindowScene { compare(scene) }
        Picture.it.seen(true)
    }

    func sceneDidEnterBackground(_ scene: UIScene) {
        // The phone's own brightness again.
        Levels.full(false)
        // The sound goes on; the picture is not fetched for no one.
        Picture.it.seen(false)
    }

    func sceneDidBecomeActive(_ scene: UIScene) {
        // Another day may have begun, even during an interruption in the foreground.
        Brain.it.tell("shown")
        if Picture.it.superview is Page, screen?.prefersStatusBarHidden == true { Levels.full(true) }
    }
}
