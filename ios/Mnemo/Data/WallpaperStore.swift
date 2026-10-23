import Observation
import UIKit

/// The person's own wallpaper photo (spec-pro-backup M5.2): picked with the system
/// photo picker and kept app-private, in the same protected, backup-excluded folder
/// as the diary. Mnemo never gets access to the photo library, only to the one image.
@MainActor @Observable
final class WallpaperStore {
    /// Bumped on every change so views showing the photo reload it.
    private(set) var revision = 0

    let directory: URL
    @ObservationIgnored private let fileManager: FileManager

    /// Longest side kept, in pixels: sharp on any iPhone, but not a 12-megapixel file.
    static let maxPixelSize: CGFloat = 2_400

    init(directory: URL, fileManager: FileManager = .default) {
        self.directory = directory
        self.fileManager = fileManager
    }

    var url: URL { directory.appendingPathComponent("custom.jpg") }

    var hasPhoto: Bool {
        _ = revision
        return fileManager.fileExists(atPath: url.path)
    }

    enum SaveError: Error { case notAnImage }

    /// Decodes, shrinks and stores a picked photo as JPEG.
    func save(imageData: Data) throws {
        guard let image = UIImage(data: imageData) else { throw SaveError.notAnImage }
        let scaled = Self.scaled(image, maxPixelSize: Self.maxPixelSize)
        guard let jpeg = scaled.jpegData(compressionQuality: 0.85) else { throw SaveError.notAnImage }
        try fileManager.createDirectory(at: directory, withIntermediateDirectories: true)
        try jpeg.write(to: url, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
        revision += 1
    }

    func remove() {
        try? fileManager.removeItem(at: url)
        revision += 1
    }

    func image() -> UIImage? {
        _ = revision
        return UIImage(contentsOfFile: url.path)
    }

    /// Shrinks so the longest side is at most `maxPixelSize`; smaller images are untouched.
    static func scaled(_ image: UIImage, maxPixelSize: CGFloat) -> UIImage {
        let pixelSize = CGSize(width: image.size.width * image.scale, height: image.size.height * image.scale)
        let longest = max(pixelSize.width, pixelSize.height)
        guard longest > maxPixelSize else { return image }
        let ratio = maxPixelSize / longest
        let target = CGSize(width: (pixelSize.width * ratio).rounded(), height: (pixelSize.height * ratio).rounded())
        let format = UIGraphicsImageRendererFormat.default()
        format.scale = 1
        return UIGraphicsImageRenderer(size: target, format: format).image { _ in
            image.draw(in: CGRect(origin: .zero, size: target))
        }
    }
}

/// Bundled wallpapers and their thumbnails, decoded once. WebP decodes natively on iOS.
enum WallpaperImages {
    private static let cache = NSCache<NSString, UIImage>()

    static func bundled(_ id: String, thumbnail: Bool = false, bundle: Bundle = .main) -> UIImage? {
        let name = thumbnail ? "\(id)-thumb" : id
        let key = "\(bundle.bundleURL.lastPathComponent)/\(name)" as NSString
        if let hit = cache.object(forKey: key) { return hit }
        guard let path = bundle.path(forResource: name, ofType: "webp", inDirectory: "wallpapers"),
              let image = UIImage(contentsOfFile: path)
        else { return nil }
        cache.setObject(image, forKey: key)
        return image
    }
}
