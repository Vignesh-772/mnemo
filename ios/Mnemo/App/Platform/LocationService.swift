import CoreLocation
import Foundation

enum LocationError: Error, Equatable {
    case denied
    case unavailable
    case timedOut
}

/// One-shot, when-in-use, coarse location, with a reverse-geocoded place name.
/// There is no background location and nothing is tracked.
@MainActor
final class LocationService: NSObject, CLLocationManagerDelegate {
    private let manager = CLLocationManager()
    private var authorization: CheckedContinuation<CLAuthorizationStatus, Never>?
    private var fix: CheckedContinuation<CLLocation, Error>?
    private var requestCounter = 0

    override init() {
        super.init()
        manager.delegate = self
        // Coarse is enough for a place name.
        manager.desiredAccuracy = kCLLocationAccuracyThreeKilometers
    }

    var isAuthorized: Bool {
        manager.authorizationStatus == .authorizedWhenInUse || manager.authorizationStatus == .authorizedAlways
    }

    var isDenied: Bool {
        manager.authorizationStatus == .denied || manager.authorizationStatus == .restricted
    }

    /// Asks for permission if it has not been asked yet. True when allowed.
    @discardableResult
    func requestAuthorizationIfNeeded() async -> Bool {
        if manager.authorizationStatus == .notDetermined {
            _ = await withCheckedContinuation { (continuation: CheckedContinuation<CLAuthorizationStatus, Never>) in
                authorization = continuation
                manager.requestWhenInUseAuthorization()
            }
        }
        return isAuthorized
    }

    /// The current place. Throws `.denied` when permission is refused.
    func currentPlace() async throws -> EntryLocation {
        guard await requestAuthorizationIfNeeded() else { throw LocationError.denied }
        let location = try await currentLocation()
        return await Self.describe(location)
    }

    private func currentLocation() async throws -> CLLocation {
        try await withCheckedThrowingContinuation { continuation in
            requestCounter += 1
            let request = requestCounter
            fix = continuation
            manager.requestLocation()
            // A fix that never arrives must not hang the editor. The counter stops
            // an old timer from cutting short a newer request.
            Task { @MainActor [weak self] in
                try? await Task.sleep(for: .seconds(12))
                guard let self, self.requestCounter == request, let pending = self.fix else { return }
                self.fix = nil
                pending.resume(throwing: LocationError.timedOut)
            }
        }
    }

    /// Reverse-geocodes with the system geocoder. If it cannot answer (offline),
    /// the entry still gets its coordinates and a generic label.
    private static func describe(_ location: CLLocation) async -> EntryLocation {
        var result = EntryLocation(
            latitude: location.coordinate.latitude,
            longitude: location.coordinate.longitude,
            accuracyM: max(location.horizontalAccuracy, 0),
            placeName: nil, locality: nil, country: nil
        )
        if let placemark = try? await CLGeocoder().reverseGeocodeLocation(location).first {
            // Prefer a landmark or neighbourhood over a street address.
            result.placeName = placemark.areasOfInterest?.first ?? placemark.subLocality ?? placemark.thoroughfare ?? placemark.name
            result.locality = placemark.locality
            result.country = placemark.country
        }
        return result
    }

    // MARK: CLLocationManagerDelegate

    nonisolated func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        let status = manager.authorizationStatus
        Task { @MainActor in
            guard status != .notDetermined else { return }
            authorization?.resume(returning: status)
            authorization = nil
        }
    }

    nonisolated func locationManager(_ manager: CLLocationManager, didUpdateLocations locations: [CLLocation]) {
        guard let last = locations.last else { return }
        Task { @MainActor in
            fix?.resume(returning: last)
            fix = nil
        }
    }

    nonisolated func locationManager(_ manager: CLLocationManager, didFailWithError error: Error) {
        Task { @MainActor in
            fix?.resume(throwing: (error as? CLError)?.code == .denied ? LocationError.denied : LocationError.unavailable)
            fix = nil
        }
    }
}
