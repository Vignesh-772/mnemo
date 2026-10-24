import PhotosUI
import SwiftUI

/// "Font: Pro, locked except System and Atkinson Hyperlegible" (spec §4.8, M5.2). A font
/// that is locked opens a live preview with "Unlock with Pro".
struct FontPickerScreen: View {
    @Environment(AppContainer.self) private var app
    @Environment(\.mnemo) private var theme
    @State private var preview: ProSubject?

    private struct Choice: Identifiable {
        let id: String
        var name: String { FontCatalog.displayName(for: id) }
    }

    private var choices: [Choice] {
        (["system", "atkinson"] + (app.showsPro ? FontCatalog.proFontIDs : [])).map { Choice(id: $0) }
    }

    static func name(for id: String) -> String { FontCatalog.displayName(for: id) }

    var body: some View {
        List {
            Section {
                ForEach(choices) { choice in
                    let unlocked = ProGate.isFontUnlocked(choice.id, isPro: app.entitlements.isPro)
                    Button {
                        if unlocked { app.settings.fontID = choice.id } else { preview = .font(choice.id) }
                    } label: {
                        HStack {
                            Text(choice.name)
                                .font(Typography(displayID: "system", bodyID: choice.id == "system" ? "system" : choice.id).body(.body))
                                .foregroundStyle(theme.text)
                            Spacer()
                            if !unlocked {
                                Image(systemName: "lock.fill").foregroundStyle(theme.textSecondary)
                            } else if app.settings.fontID == choice.id {
                                Image(systemName: "checkmark").foregroundStyle(theme.primary)
                            }
                        }
                    }
                    .accessibilityLabel(unlocked ? choice.name : "\(choice.name), Pro, locked")
                    .accessibilityAddTraits(app.settings.fontID == choice.id && unlocked ? .isSelected : [])
                }
            } footer: {
                Text(app.showsPro
                     ? "A journal font changes how your entries look. Atkinson Hyperlegible is designed for easy reading and is always free."
                     : "A journal font changes how your entries look. Atkinson Hyperlegible is designed for easy reading.")
            }
            .listRowBackground(theme.surface)
        }
        .scrollContentBackground(.hidden)
        .mnemoScreen()
        .mnemoTitle("Font")
        .sheet(item: $preview) { ProPreviewSheet(subject: $0) }
    }
}

/// Wallpapers (Pro): the bundled ones, none, the theme's own, and the person's photo.
struct WallpaperPickerScreen: View {
    @Environment(AppContainer.self) private var app
    @Environment(\.mnemo) private var theme

    @State private var preview: ProSubject?
    @State private var showUnlock = false
    @State private var photoItem: PhotosPickerItem?
    @State private var photoError = false

    private let columns = [GridItem(.adaptive(minimum: 96), spacing: 12)]

    private var isPro: Bool { app.entitlements.isPro }
    private var stored: String? { app.settings.wallpaperID }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Metrics.unit * 2) {
                LazyVGrid(columns: columns, spacing: 14) {
                    tile(title: "Theme default", id: nil) { plain("sparkles") }
                    tile(title: "None", id: WallpaperPolicy.none) { plain("circle.slash") }
                    ForEach(WallpaperPolicy.bundledIDs, id: \.self) { id in
                        tile(title: id.replacingOccurrences(of: "-", with: " ").capitalized, id: id, locked: !isPro) {
                            thumbnail(id)
                        }
                    }
                    if app.wallpapers.hasPhoto {
                        tile(title: "My photo", id: WallpaperPolicy.custom, locked: !isPro) { photoThumbnail }
                    }
                }
                ownPhotoSection
            }
            .padding(.horizontal, Metrics.screenPadding)
            .padding(.vertical, Metrics.unit * 2)
        }
        .mnemoScreen()
        .mnemoTitle("Wallpaper")
        .sheet(item: $preview) { ProPreviewSheet(subject: $0) }
        .proUnlockSheet(isPresented: $showUnlock)
        .alert("Couldn't use that photo", isPresented: $photoError) {
            Button("OK", role: .cancel) {}
        } message: {
            Text("Choose a different picture.")
        }
        .onChange(of: photoItem) { _, item in
            guard let item else { return }
            Task { await adopt(item) }
        }
    }

    // MARK: Tiles

    private func tile<Content: View>(title: String, id: String?, locked: Bool = false, @ViewBuilder content: () -> Content) -> some View {
        let selected = stored == id
        return Button {
            if locked {
                if let id, id != WallpaperPolicy.custom { preview = .wallpaper(id) } else { showUnlock = true }
            } else {
                app.settings.wallpaperID = id
            }
        } label: {
            VStack(spacing: 6) {
                content()
                    .frame(height: 150)
                    .frame(maxWidth: .infinity)
                    .clipShape(RoundedRectangle(cornerRadius: Metrics.chipRadius, style: .continuous))
                    .overlay(alignment: .topTrailing) {
                        if locked {
                            Image(systemName: "lock.fill").font(.caption.weight(.bold)).padding(6)
                                .background(.thinMaterial, in: Circle()).padding(6)
                        }
                    }
                    .overlay(
                        RoundedRectangle(cornerRadius: Metrics.chipRadius, style: .continuous)
                            .strokeBorder(selected ? theme.primary : theme.outline, lineWidth: selected ? 3 : 1)
                    )
                Text(title).font(theme.typography.caption).foregroundStyle(theme.text).lineLimit(1)
            }
        }
        .buttonStyle(.plain)
        .accessibilityLabel(locked ? "\(title) wallpaper, Pro, locked" : "\(title) wallpaper")
        .accessibilityAddTraits(selected && !locked ? .isSelected : [])
    }

    private func plain(_ symbol: String) -> some View {
        ZStack {
            theme.surfaceVariant
            Image(systemName: symbol).font(.title).foregroundStyle(theme.textSecondary)
        }
    }

    /// A picture that fills its tile. It is an overlay on a clear base so the tile keeps the
    /// size the grid gave it; a scaled-to-fill image on its own would widen the cell.
    private func filled(_ image: UIImage?) -> some View {
        Color.clear
            .overlay {
                if let image {
                    Image(uiImage: image).resizable().scaledToFill()
                } else {
                    theme.surfaceVariant
                }
            }
            .clipped()
    }

    private func thumbnail(_ id: String) -> some View {
        filled(WallpaperImages.bundled(id, thumbnail: true))
    }

    private var photoThumbnail: some View {
        filled(app.wallpapers.image())
    }

    // MARK: Own photo

    @ViewBuilder
    private var ownPhotoSection: some View {
        VStack(alignment: .leading, spacing: Metrics.unit) {
            let hasPhoto = app.wallpapers.hasPhoto
            if isPro {
                PhotosPicker(selection: $photoItem, matching: .images, photoLibrary: .shared()) {
                    Label(hasPhoto ? "Choose a different photo" : "Use your own photo", systemImage: "photo")
                        .minTouchTarget()
                }
                if hasPhoto {
                    Button(role: .destructive) {
                        app.wallpapers.remove()
                        if stored == WallpaperPolicy.custom { app.settings.wallpaperID = nil }
                    } label: {
                        Label("Remove my photo", systemImage: "trash").minTouchTarget()
                    }
                }
            } else {
                Button { showUnlock = true } label: {
                    Label("Use your own photo · Pro", systemImage: "lock.fill").minTouchTarget()
                }
            }
            Text("Your photo stays on this phone. Mnemo only sees the one you pick, never your library.")
                .font(theme.typography.caption)
                .foregroundStyle(theme.textSecondary)
        }
    }

    private func adopt(_ item: PhotosPickerItem) async {
        defer { photoItem = nil }
        guard let data = try? await item.loadTransferable(type: Data.self), (try? app.wallpapers.save(imageData: data)) != nil else {
            photoError = true
            return
        }
        app.settings.wallpaperID = WallpaperPolicy.custom
    }
}

/// Reminder sounds: the chime is free; the rest are Pro (or come with an exclusive theme).
struct SoundPickerScreen: View {
    @Environment(AppContainer.self) private var app
    @Environment(\.mnemo) private var theme
    @State private var preview: ProSubject?

    static func name(for id: String) -> String { id.capitalized }

    private func unlocked(_ id: String) -> Bool {
        ProGate.isSoundUnlocked(id, entitlements: app.entitlements.entitlements, catalog: app.catalog)
    }

    var body: some View {
        List {
            Section {
                row(title: "Automatic", subtitle: "Follows your theme, else \(Self.name(for: ProGate.freeSoundID))",
                    selected: app.settings.notificationSoundID == nil, locked: false) {
                    app.settings.notificationSoundID = nil
                    app.reminders.replan()
                    SoundPreviewPlayer.shared.play(app.themes.effectiveSoundID)
                }
            }
            .listRowBackground(theme.surface)
            Section {
                ForEach(app.showsPro ? ProGate.allSoundIDs : [ProGate.freeSoundID], id: \.self) { id in
                    row(title: Self.name(for: id), subtitle: id == ProGate.freeSoundID && app.showsPro ? "Free" : nil,
                        selected: app.settings.notificationSoundID == id, locked: !unlocked(id)) {
                        if unlocked(id) {
                            app.settings.notificationSoundID = id
                            app.reminders.replan()
                            SoundPreviewPlayer.shared.play(id)
                        } else {
                            preview = .sound(id)
                        }
                    }
                }
            } footer: {
                Text("The sound your daily reminder and On this day notification make.")
            }
            .listRowBackground(theme.surface)
        }
        .scrollContentBackground(.hidden)
        .mnemoScreen()
        .mnemoTitle("Notification sound")
        .sheet(item: $preview) { ProPreviewSheet(subject: $0) }
    }

    private func row(title: String, subtitle: String?, selected: Bool, locked: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack {
                VStack(alignment: .leading, spacing: 2) {
                    Text(title).foregroundStyle(theme.text)
                    if let subtitle { Text(subtitle).font(theme.typography.caption).foregroundStyle(theme.textSecondary) }
                }
                Spacer()
                if locked {
                    Image(systemName: "lock.fill").foregroundStyle(theme.textSecondary)
                } else if selected {
                    Image(systemName: "checkmark").foregroundStyle(theme.primary)
                }
            }
        }
        .accessibilityLabel(locked ? "\(title), Pro, locked" : title)
        .accessibilityAddTraits(selected && !locked ? .isSelected : [])
    }
}
