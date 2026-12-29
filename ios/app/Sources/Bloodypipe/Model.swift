/// What Blood sends for every event: `Frame` in core/app.blood and what is in it, where each field is explained.
struct Frame: Decodable {
    let query: String
    /// Whether searches are remembered: where not, none is kept over the app's end.
    let searches: Bool
    let words: [Word]
    let videos: [Row]
    let state: String
    let page: Int
    let over: Bool
    let feed_days: Bool
    let head: Head?
    let tabs: [Tab]
    let lists: String
    let playing: Playing?
    let asks: [Ask]
    let find: String?
    let asking: Bool
    let save: [Kept]
    let held: Bool
    let note: String
    let lines: [Choice]?
    let add: Bool
    let download: Bool
    let fetch: Fetch?
    let errand: Errand?
    let setting: Bool
    let depth: Int
    let hand: String
    let look: String
    let naming: String?
}

struct Word: Decodable, Equatable {
    let text: String
    let mine: Bool
}

struct Ask: Decodable {
    let id: Int
    let url: String
    let body: String
    let agent: String
    let wait: Int
}

struct Kept: Decodable {
    let name: String
    let text: String
}

struct Tab: Decodable, Equatable {
    let text: String
    let on: Bool
    let firm: Bool
}

struct Head: Decodable, Equatable {
    let name: String
    let image: String
    let about: String
    let followed: Bool
    let channel: String
    let words: [Tab]
    let keep: Bool?
}

struct Time: Decodable, Hashable {
    let from: Int
    let to: Int
    let at: Int
}

/// `Video` in core/search.blood: a row of any list.
struct Row: Decodable, Hashable {
    let kind: String
    let id: String
    let title: String
    let channel: String
    let about: String
    let image: String
    let large: String
    let seen: Int
    let mark: Bool
    let drag: Bool
    let text: String
    let times: [Time]
    let replies: String
    let whole: Bool
    let open: Bool
    let under: String

    var isVideo: Bool { kind.isEmpty || kind == "watched" }
    var canBeHeld: Bool { isVideo || kind == "file" || kind == "coming" || kind == "halted" }
}

struct Playing: Decodable {
    let id: Int
    let video: Row
    let channel_id: String
    let state: String
    let why: String
    let url: String
    let agent: String
    let language: String
    let start: Int
    let text: String
    let times: [Time]
    let link: String
    let choices: [Choice]
    let wish: Wish
    let tabs: [Tab]
    let unfolded: Bool
    let rows: [Row]
    let chapters: [Chapter]
    let facts: [Fact]
    let small: Bool
    let automatic: [Caption]
    let rewound: Int
    let queue: Turns?
    let word: String
    let passing: Bool
    let passed: Int
    let length: Int
    let waits: Bool
    let tick_in: Int
    let slept: Int
}

struct Chapter: Decodable, Equatable {
    let at: Int
    let title: String
}

struct Fact: Decodable, Equatable {
    let name: String
    let value: String
}

struct Caption: Decodable, Equatable {
    let name: String
    let language: String
    let url: String
}

struct Turns: Decodable {
    let place: String
    let previous: Bool
    let next: Bool
    let looping: Bool
    let words: [Tab]
}

struct Wish: Decodable, Equatable {
    let height: Int
    let most: Int
    let sound: String
    let subtitles: String
    let speed: Int
    let pitch: Int
}

struct Choice: Decodable, Equatable {
    let key: String
    let name: String
    let value: String
    let on: Bool
    let top: Bool
    let off: Bool
    let phone: Bool
    let toggle: Bool
    let up: Bool
    let pace: Pace?
}

struct Pace: Decodable, Equatable {
    let dials: [Dial]
    let reset: Bool
}

struct Dial: Decodable, Equatable {
    let key: String
    let name: String
    let less: String
    let more: String
    let stops: [Stop]
    let at: Int
    let normal: Int
}

struct Stop: Decodable, Equatable {
    let value: Int
    let name: String
    let said: String
}

struct Fetch: Decodable {
    let id: Int
    let parts: [Part]
    let agent: String
    let name: String
    let mime: String
    let folder: String
    let image: String
    let title: String
    /// Only over a network where data costs nothing.
    let free: Bool
    /// The one that waits for a network, when none has an id.
    let next: Int
}

struct Part: Decodable, Equatable {
    let itag: Int
    let size: Int64
    let url: String
}

struct Errand: Decodable {
    let what: String
    let id: Int
    let uri: String
    let mime: String
    let image: String
    let ids: [Int]
}

/// `Tracks` in core/choices.blood: what the player found in a video.
struct Found: Encodable, Equatable {
    var heights: [Int] = []
    var sounds: [Track] = []
    var subtitles: [Track] = []
    var now = 0
    var live = false
}

struct Track: Encodable, Equatable {
    let name: String
    let language: String
    let own: String
    let on: Bool
}
