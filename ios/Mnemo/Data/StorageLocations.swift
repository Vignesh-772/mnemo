import Foundation
import SwiftData

/// Where the diary lives on disk (spec §9). Everything is in Application Support,
/// protected until first unlock and excluded from iCloud and device backups.
struct StorageLocations {
    let root: URL

    var storeURL: URL { root.appendingPathComponent("Mnemo.store") }
    var audioDirectory: URL { root.appendingPathComponent("audio", isDirectory: true) }
    /// The person's own wallpaper photo (M5), kept private like the audio.
    var wallpaperDirectory: URL { root.appendingPathComponent("wallpaper", isDirectory: true) }

    static func applicationSupport(fileManager: FileManager = .default) throws -> StorageLocations {
        let support = try fileManager.url(for: .applicationSupportDirectory, in: .userDomainMask, appropriateFor: nil, create: true)
        return StorageLocations(root: support.appendingPathComponent("Mnemo", isDirectory: true))
    }

    /// Creates the folders and applies protection and backup exclusion. Safe to
    /// call on every launch.
    func prepare(fileManager: FileManager = .default) throws {
        try fileManager.createDirectory(at: audioDirectory, withIntermediateDirectories: true)
        try fileManager.createDirectory(at: wallpaperDirectory, withIntermediateDirectories: true)
        // A flag on the folder covers everything inside it, now and later.
        var values = URLResourceValues()
        values.isExcludedFromBackup = true
        var folder = root
        try folder.setResourceValues(values)
        protect(root, fileManager: fileManager)
        protect(audioDirectory, fileManager: fileManager)
        protect(wallpaperDirectory, fileManager: fileManager)
    }

    /// The store's files appear after the container opens (and the -wal and -shm
    /// files come and go), so protection is re-applied to whatever exists.
    func protectStoreFiles(fileManager: FileManager = .default) {
        for suffix in ["", "-wal", "-shm"] {
            let url = URL(fileURLWithPath: storeURL.path + suffix)
            if fileManager.fileExists(atPath: url.path) { protect(url, fileManager: fileManager) }
        }
    }

    func protect(_ url: URL, fileManager: FileManager = .default) {
        try? fileManager.setAttributes(
            [.protectionKey: FileProtectionType.completeUntilFirstUserAuthentication],
            ofItemAtPath: url.path
        )
    }
}

enum Persistence {
    static let schema = Schema([Entry.self, AudioClip.self])

    /// `storeURL == nil` gives an in-memory store, for tests and previews.
    static func makeContainer(storeURL: URL?) throws -> ModelContainer {
        let configuration: ModelConfiguration
        if let storeURL {
            configuration = ModelConfiguration(schema: schema, url: storeURL, cloudKitDatabase: .none)
        } else {
            configuration = ModelConfiguration(schema: schema, isStoredInMemoryOnly: true, cloudKitDatabase: .none)
        }
        return try ModelContainer(for: schema, configurations: [configuration])
    }
}
