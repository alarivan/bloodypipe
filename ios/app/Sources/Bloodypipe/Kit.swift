import SafariServices
import UIKit

// MARK: Colours

extension UIColor {
    /// 0xAARRGGBB
    convenience init(_ argb: UInt32) {
        func part(_ by: UInt32) -> CGFloat { CGFloat(argb >> by & 0xFF) / 255 }
        self.init(red: part(16), green: part(8), blue: part(0), alpha: part(24))
    }
}

/// The colours of one look; app/res/values*/colors.xml say what each is for.
struct Palette {
    var waterTop, waterBottom, text, soft, accent, seen, blank, hairline, veilTop, veilMiddle: UIColor
    var light = false

    /// For who asked the phone for more contrast.
    var strong: Palette {
        var p = self
        p.soft = text
        p.hairline = soft
        if light { p.accent = UIColor(0xFF00455A) } else if accent == Palette.blood.accent { p.accent = UIColor(0xFFFF6B7E) }
        return p
    }

    static let day = Palette(waterTop: UIColor(0xFFE4EAEC), waterBottom: UIColor(0xFFD3DDE0), text: UIColor(0xFF3E5660), soft: UIColor(0xFF4A6069),
        accent: UIColor(0xFF00627D), seen: .white, blank: UIColor(0x17314A54), hairline: UIColor(0x66314A54), veilTop: UIColor(0xA6E4EAEC),
        veilMiddle: UIColor(0xE6DAE3E5), light: true)
    static let night = Palette(waterTop: UIColor(0xFF0C1317), waterBottom: UIColor(0xFF121D23), text: UIColor(0xFFA9BEC7), soft: UIColor(0xFF8299A3),
        accent: UIColor(0xFF62C3DC), seen: .white, blank: UIColor(0x17A8C0CA), hairline: UIColor(0x66A8C0CA), veilTop: UIColor(0xA60C1317),
        veilMiddle: UIColor(0xE6101A1F))
    static let black = Palette(waterTop: .black, waterBottom: .black, text: night.text, soft: night.soft, accent: UIColor(0xFF7DB7FF), seen: .white,
        blank: night.blank, hairline: night.hairline, veilTop: UIColor(0xA6000000), veilMiddle: UIColor(0xE6000000))
    static let blood = Palette(waterTop: UIColor(0xFF0A0A0A), waterBottom: UIColor(0xFF0A0A0A), text: UIColor(0xFFD8D8D8), soft: UIColor(0xFFA2A2A2),
        accent: UIColor(0xFFE8324C), seen: UIColor(0xFFE8324C), blank: UIColor(0x1CF2F2F2), hairline: UIColor(0x66898989), veilTop: UIColor(0xA60A0A0A),
        veilMiddle: UIColor(0xE60A0A0A))
}

/// The look Blood last asked for. A change of it draws the screen anew.
@MainActor enum Look {
    /// Kept here too: a screen has its colours before Blood's first frame.
    static var name: String {
        get { UserDefaults.standard.string(forKey: "look") ?? "blood" }
        set { UserDefaults.standard.set(newValue, forKey: "look") }
    }
    /// Whether the phone is in its dark mode, which one look follows.
    static var dark = true

    private static var plain: Palette {
        switch name {
        case "phone": dark ? .night : .day
        case "light": .day
        case "dark": .night
        case "black": .black
        default: .blood
        }
    }
    private static func seen(_ p: Palette) -> Palette { UIAccessibility.isDarkerSystemColorsEnabled ? p.strong : p }

    static var here: Palette { seen(plain) }
    /// The video's page is always dark.
    static var page: Palette { seen(plain.light ? .night : plain) }
}

/// The hand the phone is held in: on its side stands what is tapped most. What has a direction keeps it: text, the time
/// line, previous and next.
@MainActor enum Hand {
    static var left = false

    /// Where what stands at `x` for the right hand stands for this one, between edges that make `both`.
    static func turned(_ x: CGFloat, _ both: CGFloat) -> CGFloat { left ? both - x : x }
}

extension UIView {
    /// The safe area, and clear of the dots a window of iPadOS has in its corner.
    var clear: UIEdgeInsets {
        if #available(iOS 26, *), UIDevice.current.userInterfaceIdiom == .pad { return edgeInsets(for: .safeArea(cornerAdaptation: .vertical)) }
        return safeAreaInsets
    }
}

// MARK: Words

/// A font that grows with the phone's text size, to twice its own.
@MainActor func font(_ size: CGFloat, _ weight: UIFont.Weight = .regular, digits: Bool = false) -> UIFont {
    let plain = digits ? UIFont.monospacedDigitSystemFont(ofSize: size, weight: weight) : .systemFont(ofSize: size, weight: weight)
    return UIFontMetrics.default.scaledFont(for: plain, maximumPointSize: size * 2)
}

@MainActor func label(_ size: CGFloat, _ color: UIColor, _ weight: UIFont.Weight = .regular, lines: Int = 1, digits: Bool = false) -> UILabel {
    let l = UILabel()
    l.font = font(size, weight, digits: digits)
    l.textColor = color
    l.numberOfLines = lines
    return l
}

extension UILabel {
    /// Its height at this width; none without words.
    func high(_ width: CGFloat) -> CGFloat {
        if (text ?? "").isEmpty { return 0 }
        return ceil(numberOfLines == 1 ? font.lineHeight : sizeThatFits(CGSize(width: width, height: .greatestFiniteMagnitude)).height)
    }
}

extension String {
    /// A line may be a little higher than its font asks.
    @MainActor func spaced(_ font: UIFont, _ color: UIColor, centred: Bool = false, by: CGFloat = 1.2) -> NSMutableAttributedString {
        let how = NSMutableParagraphStyle()
        how.lineSpacing = font.lineHeight * (by - 1)
        how.alignment = centred ? .center : .natural
        return NSMutableAttributedString(string: self, attributes: [.font: font, .foregroundColor: color, .paragraphStyle: how])
    }
}

func clock(_ s: Int) -> String {
    s >= 3600 ? String(format: "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) : String(format: "%d:%02d", s / 60, s % 60)
}

extension UITextField {
    /// Whether a change may be made as it is; of one too long, as much is put in as there is room for.
    func takes(_ range: NSRange, _ new: String, most: Int) -> Bool {
        let had = (text ?? "") as NSString
        guard range.location + range.length <= had.length else { return false }
        let room = most - (had.length - range.length)
        if (new as NSString).length <= room { return true }
        if room > 0 {
            let part = (new as NSString).substring(with: (new as NSString).rangeOfComposedCharacterSequences(for: NSRange(location: 0, length: room)))
            if (part as NSString).length <= room { insertText(part) }
        }
        return false
    }
}

// MARK: Addresses

/// Opens an address. iOS would hand YouTube's to its own app: what this one can show is shown here, the rest in a browser
/// on top of it. A mix is made for whoever asks, so Blood cannot open one.
@MainActor func follow(_ url: URL) {
    let host = url.host()?.lowercased() ?? "", first = url.pathComponents.dropFirst().first ?? ""
    guard host == "youtu.be" || host == "youtube.com" || host.hasSuffix(".youtube.com") else { UIApplication.shared.open(url); return }
    let known = ["youtube.com", "www.youtube.com", "m.youtube.com", "music.youtube.com"].contains(host)
    let list = URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems?.first { $0.name == "list" }?.value ?? ""
    let mix = first == "playlist" && (list.isEmpty || list.hasPrefix("RD") && !list.hasPrefix("RDCLAK"))
    let named = ["shorts", "live", "channel", "c", "user"].contains(first) && url.pathComponents.count > 2
    // One cannot join a channel on its page here.
    let join = url.lastPathComponent == "join" && url.pathComponents.count > (first.hasPrefix("@") ? 2 : 3)
    if host == "youtu.be" || known && !mix && !join && (named || first.hasPrefix("@") || first == "watch" || first == "playlist") {
        Brain.it.tell("link", url.absoluteString)
    } else { browse(url) }
}

extension URL {
    /// One a browser opens; iOS's own ends the app that gives it another.
    var isWeb: Bool { ["http", "https"].contains(scheme?.lowercased() ?? "") }
}

@MainActor func browse(_ url: URL) {
    let scene = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first
    guard url.isWeb, let top = scene?.keyWindow?.rootViewController, top.presentedViewController == nil else { return }
    top.present(SFSafariViewController(url: url), animated: true)
}

// MARK: Signs

/// The app's signs: strokes in a box of 48, as app/res/drawable has them.
enum Sign: String {
    case back = "M28,14L18,24L28,34"
    case browser = "M23,17H17V32H32V26M27,16H34V23M34,16L24,26"
    case choices = "M13,19H24.5M30.5,19H35M24.5,19a3,3 0 1,0 6,0a3,3 0 1,0 -6,0M13,29H17.5M23.5,29H35M17.5,29a3,3 0 1,0 6,0a3,3 0 1,0 -6,0"
    case clear = "M17.5,17.5L30.5,30.5M30.5,17.5L17.5,30.5"
    case forget = "M19.5,19.5L28.5,28.5M28.5,19.5L19.5,28.5"
    case full = "M14,20V14H20M34,20V14H28M14,28V34H20M34,28V34H28"
    case small = "M20,14V20H14M28,14V20H34M20,34V28H14M28,34V28H34"
    case handle = "M17,21H31M17,27H31"
    case minus = "M16,24H32"
    case plus = "M24,16V32M16,24H32"
    case next = "M31,16V32M17,16L27,24L17,32Z"
    case previous = "M17,16V32M31,16L21,24L31,32Z"
    case popup = "M15,17H33V31H15ZM24,24H29.5V27.5H24Z"
    case share = "M24,25V14M20,18L24,14L28,18M18,22V32H30V22"
    case pause = "M20,17V31M28,17V31"
    case play = "M19,16.5L32,24L19,31.5Z"
    case up = "M17,27.5L24,20.5L31,27.5"
    case shut = "M17,20.5L24,27.5L31,20.5"
    case person = "M24,14.6a4.6,4.6 0 1,0 0,9.2a4.6,4.6 0 1,0 0,-9.2M15.5,33.5Q16,26.6 24,26.6Q32,26.6 32.5,33.5"
    case tick = "M19,24.5L22.5,28L29,20.5"
    case speaker = "M10,19h6l9,-8v26l-9,-8h-6zM31,18q4,6 0,12M35,13q8,11 0,22"
    case muted = "M10,19h6l9,-8v26l-9,-8h-6zM31,19l10,10M41,19l-10,10"
    case sun = "M24,17a7,7 0 1,0 0,14a7,7 0 1,0 0,-14M24,8v4M24,36v4M8,24h4M36,24h4M12.7,12.7l2.8,2.8M32.5,32.5l2.8,2.8M35.3,12.7l-2.8,2.8M15.5,32.5l-2.8,2.8"

    private var stroke: CGFloat {
        switch self {
        case .back, .clear, .full, .small, .pause, .speaker, .muted, .sun: 1.9
        case .play: 1.8
        case .choices, .next, .previous: 1.6
        case .forget, .tick: 1.2
        default: 1.4
        }
    }

    @MainActor private static var drawn: [String: UIImage] = [:]

    @MainActor func image(_ color: UIColor) -> UIImage {
        let key = "\(self) \(color)"
        if let had = Sign.drawn[key] { return had }
        let made = UIGraphicsImageRenderer(size: CGSize(width: 48, height: 48)).image { _ in
            let path = Strokes.read(rawValue)
            path.lineWidth = stroke
            path.lineCapStyle = .round
            path.lineJoinStyle = .round
            color.setStroke()
            path.stroke()
        }
        Sign.drawn[key] = made
        return made
    }
}

/// Reads what the signs use of SVG's paths: M L H V Q Z, small or large, and half circles.
enum Strokes {
    static func read(_ data: String) -> UIBezierPath {
        let path = UIBezierPath()
        let scan = Scanner(string: data)
        scan.charactersToBeSkipped = CharacterSet(charactersIn: " ,")
        var command: Character = "M"
        var at = CGPoint.zero, start = CGPoint.zero
        func number() -> CGFloat { CGFloat(scan.scanDouble() ?? 0) }
        while !scan.isAtEnd {
            let mark = scan.currentIndex
            if let letter = scan.scanCharacter(), letter.isLetter { command = letter } else { scan.currentIndex = mark }
            let from = command.isLowercase ? at : .zero
            func point() -> CGPoint { let x = number(), y = number(); return CGPoint(x: from.x + x, y: from.y + y) }
            switch command.uppercased() {
            case "M":
                at = point()
                start = at
                path.move(to: at)
                continue
            case "H": at.x = from.x + number()
            case "V": at.y = from.y + number()
            case "L": at = point()
            case "Q":
                let bend = point()
                at = point()
                path.addQuadCurve(to: at, controlPoint: bend)
                continue
            case "A":
                let radius = number()
                _ = (number(), number(), number())
                let sweep = number() == 1, to = point()
                let middle = CGPoint(x: (at.x + to.x) / 2, y: (at.y + to.y) / 2)
                let angle = atan2(at.y - middle.y, at.x - middle.x)
                path.addArc(withCenter: middle, radius: radius, startAngle: angle, endAngle: angle + (sweep ? .pi : -.pi), clockwise: sweep)
                at = to
                continue
            default:
                path.close()
                at = start
                continue
            }
            path.addLine(to: at)
        }
        return path
    }
}

// MARK: Things to tap

/// A button that tints its ground while it is pressed, and can be tapped 48 high.
class Press: UIButton {
    var tint: UIColor = .clear

    override var isHighlighted: Bool {
        didSet {
            if isHighlighted { backgroundColor = tint } else { UIView.animate(withDuration: 0.2, delay: 0, options: .allowUserInteraction) { self.backgroundColor = nil } }
        }
    }

    func onTap(_ act: @escaping () -> Void) { addAction(UIAction { _ in act() }, for: .touchUpInside) }
}

@MainActor func signButton(_ sign: Sign, _ color: UIColor, _ name: String, _ act: @escaping () -> Void) -> Press {
    let b = Press(frame: CGRect(x: 0, y: 0, width: 48, height: 48))
    b.setImage(sign.image(color), for: .normal)
    b.adjustsImageWhenDisabled = false
    b.accessibilityLabel = name
    b.onTap(act)
    return b
}

@MainActor func wordButton(_ text: String, _ size: CGFloat, _ look: Palette, _ act: @escaping () -> Void) -> Press {
    let b = Press()
    b.setTitle(text, for: .normal)
    b.setTitleColor(look.accent, for: .normal)
    b.titleLabel?.font = font(size)
    b.tint = look.blank
    b.contentEdgeInsets = UIEdgeInsets(top: 0, left: 14, bottom: 0, right: 14)
    b.onTap(act)
    return b
}

/// For words that may ask first, such as "delete": nobody has read "delete?" after a double tap.
struct Unhurried {
    private var tapped = -Double.infinity

    /// Whether this tap did not come on the heels of the one before.
    mutating func tap() -> Bool {
        let now = CACurrentMediaTime()
        defer { tapped = now }
        return now - tapped > 0.35
    }
}

// MARK: Movement

/// Leads a number from one value to another, frame by frame.
@MainActor final class Glide {
    private var link: CADisplayLink?
    private let begun = CACurrentMediaTime()
    private let from, to: CGFloat, seconds: Double
    private let bend: (CGFloat) -> CGFloat
    private let step: (CGFloat) -> Void
    private let done: () -> Void

    /// It slows down towards its end, unless told how to go; with no time it is there at once.
    init(_ from: CGFloat, _ to: CGFloat, _ seconds: Double, bend: @escaping (CGFloat) -> CGFloat = { 1 - (1 - $0) * (1 - $0) }, step: @escaping (CGFloat) -> Void, done: @escaping () -> Void = {}) {
        self.from = from
        self.to = to
        self.seconds = seconds
        self.bend = bend
        self.step = step
        self.done = done
        if seconds <= 0 {
            step(to)
            done()
            return
        }
        link = CADisplayLink(target: self, selector: #selector(tick))
        link?.add(to: .main, forMode: .common)
    }

    @objc private func tick() {
        let t = min(1, (CACurrentMediaTime() - begun) / seconds)
        step(from + (to - from) * bend(CGFloat(t)))
        guard t >= 1 else { return }
        stop()
        done()
    }

    func stop() {
        link?.invalidate()
        link = nil
    }
}

/// Lets what scrolls fade out where there is more of it. To be called whenever it is laid out, as scrolling does.
extension UIScrollView {
    func fadeEnds(_ length: CGFloat, sideways: Bool = false) {
        let mask = layer.mask as? CAGradientLayer ?? CAGradientLayer()
        layer.mask = mask
        let room = sideways ? bounds.width : bounds.height
        guard room > 0 else { return }
        let at = sideways ? contentOffset.x + contentInset.left : contentOffset.y + contentInset.top
        let all = sideways ? contentSize.width + contentInset.left + contentInset.right : contentSize.height + contentInset.top + contentInset.bottom
        let before = max(0, min(length, at)) / room, after = max(0, min(length, all - at - room)) / room
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        mask.frame = bounds
        mask.startPoint = .zero
        mask.endPoint = sideways ? CGPoint(x: 1, y: 0) : CGPoint(x: 0, y: 1)
        mask.colors = [UIColor.clear.cgColor, UIColor.black.cgColor, UIColor.black.cgColor, UIColor.clear.cgColor]
        mask.locations = [0, NSNumber(value: before), NSNumber(value: 1 - after), 1]
        CATransaction.commit()
    }
}

// MARK: Said once

@MainActor private weak var said: UIView?

/// A few words over everything for a moment, and to a screen reader.
@MainActor func say(_ words: String) {
    UIAccessibility.post(notification: .announcement, argument: words)
    guard let window = UIApplication.shared.connectedScenes.compactMap({ ($0 as? UIWindowScene)?.keyWindow }).first else { return }
    said?.removeFromSuperview()
    let note = UILabel()
    note.text = words
    note.font = font(14)
    note.textColor = Look.here.waterTop
    note.backgroundColor = Look.here.text
    note.textAlignment = .center
    note.numberOfLines = 0
    let most = min(420, window.bounds.width - 64), size = note.sizeThatFits(CGSize(width: most - 32, height: 400))
    note.frame = CGRect(x: 0, y: 0, width: min(most, size.width + 32), height: size.height + 20)
    // Not behind the keyboard.
    let foot = window.bounds.height - max(window.safeAreaInsets.bottom, (window.rootViewController as? Home)?.keyboard ?? 0)
    note.center = CGPoint(x: window.bounds.midX, y: foot - 130)
    note.layer.cornerRadius = min(18, note.bounds.height / 2)
    note.clipsToBounds = true
    note.isUserInteractionEnabled = false
    note.alpha = 0
    window.addSubview(note)
    said = note
    UIView.animate(withDuration: 0.2) { note.alpha = 1 } completion: { _ in
        UIView.animate(withDuration: 0.3, delay: 1.8) { note.alpha = 0 } completion: { _ in note.removeFromSuperview() }
    }
}
