import Foundation

/// The plaintext header, `mnemo-backup.json` (spec-pro-backup M6). It says how the key was
/// wrapped and where the blobs are; it holds nothing secret.
struct BackupHeader: Codable, Equatable {
    static let formatName = "mnemo-backup"
    static let currentVersion = 1

    var format: String
    var version: Int
    /// Milliseconds since the epoch. Also how an install recognises the header it wrote last.
    var createdAt: Int64
    var app: String
    var appVersion: String
    var kdf: KDF
    var wrappedKey: Sealed
    var entries: Entries
    var audio: [Audio]

    struct KDF: Codable, Equatable {
        static let passwordName = "PBKDF2-HMAC-SHA256"
        static let rawName = "raw"

        var name: String
        /// Unused (0) in key mode.
        var iterations: Int
        /// Base64; empty in key mode.
        var salt: String

        init(name: String, iterations: Int, salt: String) {
            self.name = name
            self.iterations = iterations
            self.salt = salt
        }

        // Key mode has no salt or iteration count, and another writer may leave them out.
        init(from decoder: Decoder) throws {
            let container = try decoder.container(keyedBy: CodingKeys.self)
            name = try container.decode(String.self, forKey: .name)
            iterations = try container.decodeIfPresent(Int.self, forKey: .iterations) ?? 0
            salt = try container.decodeIfPresent(String.self, forKey: .salt) ?? ""
        }
    }

    /// A nonce and the bytes it goes with, both Base64.
    struct Sealed: Codable, Equatable {
        var nonce: String
        var data: String
    }

    struct Entries: Codable, Equatable {
        var nonce: String
        /// Lower-case hex SHA-256 of the stored blob, checked before anything is decrypted.
        var sha256: String
    }

    struct Audio: Codable, Equatable {
        var id: String
        var nonce: String
        /// The stored size, ciphertext and tag, in bytes.
        var size: Int
    }

    init(
        createdAt: Int64, appVersion: String, kdf: KDF, wrappedKey: Sealed, entries: Entries, audio: [Audio],
        app: String = "ios"
    ) {
        format = Self.formatName
        version = Self.currentVersion
        self.createdAt = createdAt
        self.app = app
        self.appVersion = appVersion
        self.kdf = kdf
        self.wrappedKey = wrappedKey
        self.entries = entries
        self.audio = audio
    }

    // Unknown fields are ignored, and a missing audio list means no audio.
    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        format = try container.decode(String.self, forKey: .format)
        version = try container.decode(Int.self, forKey: .version)
        createdAt = try container.decode(Int64.self, forKey: .createdAt)
        app = try container.decodeIfPresent(String.self, forKey: .app) ?? ""
        appVersion = try container.decodeIfPresent(String.self, forKey: .appVersion) ?? ""
        kdf = try container.decode(KDF.self, forKey: .kdf)
        wrappedKey = try container.decode(Sealed.self, forKey: .wrappedKey)
        entries = try container.decode(Entries.self, forKey: .entries)
        audio = try container.decodeIfPresent([Audio].self, forKey: .audio) ?? []
    }

    func encoded() throws -> Data {
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.sortedKeys, .withoutEscapingSlashes]
        return try encoder.encode(self)
    }

    /// Reads and checks a header: the right format, and a version this app understands.
    static func decode(_ data: Data) throws -> BackupHeader {
        guard let header = try? JSONDecoder().decode(BackupHeader.self, from: data), header.format == formatName else {
            throw BackupError.corrupt
        }
        guard header.version <= currentVersion else { throw BackupError.unsupportedVersion(header.version) }
        return header
    }
}

/// What the entries blob holds once decrypted and inflated: every entry, and a few settings.
struct BackupDocument: Codable, Equatable {
    var entries: [BackupEntry]
    var settings: BackupSettings?

    init(entries: [BackupEntry], settings: BackupSettings?) {
        self.entries = entries
        self.settings = settings
    }

    func encoded() throws -> Data {
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.sortedKeys, .withoutEscapingSlashes]
        return try encoder.encode(self)
    }

    static func decode(_ data: Data) throws -> BackupDocument {
        do { return try JSONDecoder().decode(BackupDocument.self, from: data) } catch { throw BackupError.corrupt }
    }
}

/// One entry, with the field names of spec §3. Optional fields are written as explicit `null`
/// so the other platform's parser sees every key, and are read leniently so a backup from a
/// newer or older writer still opens.
struct BackupEntry: Codable, Equatable {
    var id: String
    var createdAt: Int64
    var updatedAt: Int64
    var entryDate: String
    var title: String?
    var body: String
    var mood: Int?
    var tags: [String]
    var location: Location?
    var audio: [Clip]
    var source: String
    var starred: Bool

    enum CodingKeys: String, CodingKey {
        case id, createdAt, updatedAt, entryDate, title, body, mood, tags, location, audio, source, starred
    }

    struct Location: Codable, Equatable {
        var lat: Double
        var lng: Double
        var accuracyM: Double
        var placeName: String?
        var locality: String?
        var country: String?

        enum CodingKeys: String, CodingKey {
            case lat, lng, accuracyM, placeName, locality, country
        }

        init(lat: Double, lng: Double, accuracyM: Double, placeName: String?, locality: String?, country: String?) {
            self.lat = lat
            self.lng = lng
            self.accuracyM = accuracyM
            self.placeName = placeName
            self.locality = locality
            self.country = country
        }

        init(from decoder: Decoder) throws {
            let container = try decoder.container(keyedBy: CodingKeys.self)
            lat = try container.decode(Double.self, forKey: .lat)
            lng = try container.decode(Double.self, forKey: .lng)
            accuracyM = try container.decodeIfPresent(Double.self, forKey: .accuracyM) ?? 0
            placeName = try container.decodeIfPresent(String.self, forKey: .placeName)
            locality = try container.decodeIfPresent(String.self, forKey: .locality)
            country = try container.decodeIfPresent(String.self, forKey: .country)
        }

        func encode(to encoder: Encoder) throws {
            var container = encoder.container(keyedBy: CodingKeys.self)
            try container.encode(lat, forKey: .lat)
            try container.encode(lng, forKey: .lng)
            try container.encode(accuracyM, forKey: .accuracyM)
            try container.encode(placeName, forKey: .placeName)
            try container.encode(locality, forKey: .locality)
            try container.encode(country, forKey: .country)
        }
    }

    struct Clip: Codable, Equatable {
        var id: String
        var fileName: String
        var durationMs: Int
        var createdAt: Int64
    }

    init(
        id: String, createdAt: Int64, updatedAt: Int64, entryDate: String, title: String?, body: String, mood: Int?,
        tags: [String], location: Location?, audio: [Clip], source: String, starred: Bool
    ) {
        self.id = id
        self.createdAt = createdAt
        self.updatedAt = updatedAt
        self.entryDate = entryDate
        self.title = title
        self.body = body
        self.mood = mood
        self.tags = tags
        self.location = location
        self.audio = audio
        self.source = source
        self.starred = starred
    }

    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        id = try container.decode(String.self, forKey: .id)
        createdAt = try container.decode(Int64.self, forKey: .createdAt)
        updatedAt = try container.decodeIfPresent(Int64.self, forKey: .updatedAt) ?? createdAt
        entryDate = try container.decode(String.self, forKey: .entryDate)
        title = try container.decodeIfPresent(String.self, forKey: .title)
        body = try container.decodeIfPresent(String.self, forKey: .body) ?? ""
        mood = try container.decodeIfPresent(Int.self, forKey: .mood)
        tags = try container.decodeIfPresent([String].self, forKey: .tags) ?? []
        location = try container.decodeIfPresent(Location.self, forKey: .location)
        audio = try container.decodeIfPresent([Clip].self, forKey: .audio) ?? []
        source = try container.decodeIfPresent(String.self, forKey: .source) ?? "typed"
        starred = try container.decodeIfPresent(Bool.self, forKey: .starred) ?? false
    }

    func encode(to encoder: Encoder) throws {
        var container = encoder.container(keyedBy: CodingKeys.self)
        try container.encode(id, forKey: .id)
        try container.encode(createdAt, forKey: .createdAt)
        try container.encode(updatedAt, forKey: .updatedAt)
        try container.encode(entryDate, forKey: .entryDate)
        try container.encode(title, forKey: .title)
        try container.encode(body, forKey: .body)
        try container.encode(mood, forKey: .mood)
        try container.encode(tags, forKey: .tags)
        try container.encode(location, forKey: .location)
        try container.encode(audio, forKey: .audio)
        try container.encode(source, forKey: .source)
        try container.encode(starred, forKey: .starred)
    }
}

/// The settings that travel with a backup (spec-pro-backup M6), under the spec's key names.
/// Each is optional on the way in, so a backup missing one simply leaves it alone.
struct BackupSettings: Codable, Equatable {
    var themeID: String?
    var fontID: String?
    var appearance: String?
    var reminderEnabled: Bool?
    var reminderTime: String?
    var onThisDayEnabled: Bool?

    enum CodingKeys: String, CodingKey {
        case themeID = "theme_id"
        case fontID = "font_id"
        case appearance
        case reminderEnabled = "reminder_enabled"
        case reminderTime = "reminder_time"
        case onThisDayEnabled = "on_this_day_enabled"
    }
}
