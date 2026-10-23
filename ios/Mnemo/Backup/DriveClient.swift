import Foundation

/// Google Drive REST over `URLSession`, limited to the app's own `appDataFolder` (scope
/// `drive.appdata`). It never logs: not tokens, not file names, not content.
struct DriveClient: BackupStorage {
    static let scope = "https://www.googleapis.com/auth/drive.appdata"

    private static let filesURL = "https://www.googleapis.com/drive/v3/files"
    private static let uploadURL = "https://www.googleapis.com/upload/drive/v3/files"
    private static let fileFields = "id,name,size,sha256Checksum,modifiedTime"
    private static let maxAttempts = 4

    typealias TokenProvider = @Sendable () async throws -> String

    private let tokenProvider: TokenProvider
    private let session: URLSession

    /// `wifiOnly` keeps the transfer off cellular and Personal Hotspot connections.
    init(wifiOnly: Bool, tokenProvider: @escaping TokenProvider) {
        self.tokenProvider = tokenProvider
        let configuration = URLSessionConfiguration.ephemeral
        configuration.allowsExpensiveNetworkAccess = !wifiOnly
        configuration.allowsConstrainedNetworkAccess = !wifiOnly
        configuration.waitsForConnectivity = false
        configuration.timeoutIntervalForRequest = 60
        configuration.timeoutIntervalForResource = 900
        session = URLSession(configuration: configuration)
    }

    // MARK: BackupStorage

    func list() async throws -> [RemoteFile] {
        var files: [RemoteFile] = []
        var pageToken: String?
        repeat {
            var query = [
                URLQueryItem(name: "spaces", value: "appDataFolder"),
                URLQueryItem(name: "pageSize", value: "1000"),
                URLQueryItem(name: "fields", value: "nextPageToken,files(\(Self.fileFields))"),
            ]
            if let pageToken { query.append(URLQueryItem(name: "pageToken", value: pageToken)) }
            var components = URLComponents(string: Self.filesURL)!
            components.queryItems = query
            let data = try await send(URLRequest(url: components.url!))
            guard let page = try? JSONDecoder().decode(ListResponse.self, from: data) else { throw BackupError.corrupt }
            files += page.files.map(\.remote)
            pageToken = page.nextPageToken
        } while pageToken != nil
        return files
    }

    func download(_ file: RemoteFile) async throws -> Data {
        var components = URLComponents(string: "\(Self.filesURL)/\(file.id)")!
        components.queryItems = [URLQueryItem(name: "alt", value: "media")]
        return try await send(URLRequest(url: components.url!))
    }

    func upload(name: String, data: Data, replacing existing: RemoteFile?) async throws -> RemoteFile {
        // A new file names its parent, the app's hidden folder; an update must not.
        var metadata: [String: Any] = ["name": name]
        if existing == nil { metadata["parents"] = ["appDataFolder"] }
        let boundary = "mnemo-\(UUID().uuidString)"
        var body = Data()
        body.append(Data("--\(boundary)\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n".utf8))
        body.append(try JSONSerialization.data(withJSONObject: metadata))
        body.append(Data("\r\n--\(boundary)\r\nContent-Type: application/octet-stream\r\n\r\n".utf8))
        body.append(data)
        body.append(Data("\r\n--\(boundary)--".utf8))

        var components = URLComponents(string: existing.map { "\(Self.uploadURL)/\($0.id)" } ?? Self.uploadURL)!
        components.queryItems = [
            URLQueryItem(name: "uploadType", value: "multipart"),
            URLQueryItem(name: "fields", value: Self.fileFields),
        ]
        var request = URLRequest(url: components.url!)
        request.httpMethod = existing == nil ? "POST" : "PATCH"
        request.setValue("multipart/related; boundary=\(boundary)", forHTTPHeaderField: "Content-Type")
        let response = try await send(request, body: body)
        guard let file = try? JSONDecoder().decode(DriveFile.self, from: response) else { throw BackupError.corrupt }
        return file.remote
    }

    func delete(_ file: RemoteFile) async throws {
        var request = URLRequest(url: URL(string: "\(Self.filesURL)/\(file.id)")!)
        request.httpMethod = "DELETE"
        do {
            _ = try await send(request)
        } catch BackupError.drive(status: 404) {
            // Already gone, which is what was asked for.
        }
    }

    // MARK: Transport

    /// One request with a bearer token. A 401 is tried once more with a fresh token, and busy
    /// servers and dropped connections are retried a few times with a growing pause.
    private func send(_ template: URLRequest, body: Data? = nil) async throws -> Data {
        var attempt = 0
        var retriedAuth = false
        while true {
            attempt += 1
            try Task.checkCancellation()
            var request = template
            request.setValue("Bearer \(try await tokenProvider())", forHTTPHeaderField: "Authorization")
            do {
                let (data, response): (Data, URLResponse)
                if let body {
                    (data, response) = try await session.upload(for: request, from: body)
                } else {
                    (data, response) = try await session.data(for: request)
                }
                guard let http = response as? HTTPURLResponse else { throw BackupError.network }
                switch http.statusCode {
                case 200..<300:
                    return data
                case 401 where !retriedAuth:
                    retriedAuth = true
                case 401:
                    throw BackupError.notSignedIn
                case let code where Self.isBusy(code) && attempt < Self.maxAttempts:
                    try await Task.sleep(for: .seconds(Double(attempt)))
                default:
                    throw BackupError.drive(status: http.statusCode)
                }
            } catch let error as URLError {
                if error.code == .cancelled { throw CancellationError() }
                if Self.isTransient(error), attempt < Self.maxAttempts {
                    try await Task.sleep(for: .seconds(Double(attempt)))
                    continue
                }
                throw Self.backupError(for: error)
            }
        }
    }

    private static func isBusy(_ status: Int) -> Bool { [429, 500, 502, 503, 504].contains(status) }

    private static func isTransient(_ error: URLError) -> Bool {
        [.timedOut, .networkConnectionLost, .cannotConnectToHost, .dnsLookupFailed].contains(error.code)
    }

    /// "Wi-Fi only" shows up as the network being unavailable for being expensive or cellular.
    private static func backupError(for error: URLError) -> BackupError {
        switch error.networkUnavailableReason {
        case .cellular, .expensive, .constrained: .wifiRequired
        default: .network
        }
    }

    // MARK: Wire types

    private struct ListResponse: Decodable {
        var files: [DriveFile]
        var nextPageToken: String?
    }

    private struct DriveFile: Decodable {
        var id: String
        var name: String
        var size: String?
        var sha256Checksum: String?
        var modifiedTime: String?

        var remote: RemoteFile {
            RemoteFile(
                id: id, name: name, size: size.flatMap(Int.init), sha256: sha256Checksum?.lowercased(),
                modifiedAt: modifiedTime.flatMap(Self.parse)
            )
        }

        private static func parse(_ text: String) -> Date? {
            let formatter = ISO8601DateFormatter()
            formatter.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
            return formatter.date(from: text) ?? ISO8601DateFormatter().date(from: text)
        }
    }
}
