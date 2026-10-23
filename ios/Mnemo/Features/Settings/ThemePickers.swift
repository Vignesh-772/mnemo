import SwiftUI

/// A grid of theme swatches. Pro themes show a lock and open the Pro prompt.
struct ThemeGrid: View {
    @Environment(AppContainer.self) private var app
    @Environment(\.mnemo) private var theme
    @Environment(\.colorScheme) private var colorScheme

    private let columns = [GridItem(.adaptive(minimum: 84), spacing: 12)]

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("Theme").font(theme.typography.label).foregroundStyle(theme.textSecondary)
            LazyVGrid(columns: columns, spacing: 14) {
                ForEach(app.themes.catalog.themes) { item in
                    swatch(item)
                }
            }
        }
        .padding(.vertical, 4)
    }

    private func swatch(_ item: Theme) -> some View {
        let palette = item.palette(for: schemeInUse)
        let selected = item.id == app.themes.current.id
        return Button {
            if item.isFree { app.settings.themeID = item.id } else { app.session.showProPrompt() }
        } label: {
            VStack(spacing: 6) {
                ZStack {
                    RoundedRectangle(cornerRadius: Metrics.chipRadius, style: .continuous).fill(Color(hex: palette.background))
                    HStack(spacing: 4) {
                        Circle().fill(Color(hex: palette.primary)).frame(width: 22, height: 22)
                        Circle().fill(Color(hex: palette.accent)).frame(width: 14, height: 14)
                    }
                    if !item.isFree {
                        Image(systemName: "lock.fill")
                            .font(.caption2.weight(.bold))
                            .foregroundStyle(Color(hex: palette.textSecondary))
                            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topTrailing)
                            .padding(6)
                    }
                }
                .frame(height: 52)
                .overlay(
                    RoundedRectangle(cornerRadius: Metrics.chipRadius, style: .continuous)
                        .strokeBorder(selected ? theme.primary : theme.outline, lineWidth: selected ? 2.5 : 1)
                )
                Text(item.name)
                    .font(theme.typography.caption)
                    .foregroundStyle(theme.text)
                    .lineLimit(1)
            }
            .frame(minHeight: Metrics.minTouchTarget)
        }
        .buttonStyle(.plain)
        .accessibilityLabel("\(item.name) theme\(item.isFree ? "" : ", Pro, locked")")
        .accessibilityAddTraits(selected ? .isSelected : [])
    }

    /// The swatch shows the theme as it would look right now.
    private var schemeInUse: ColorScheme {
        app.settings.appearance.colorScheme ?? colorScheme
    }
}

/// "Font: Pro, locked except System and Atkinson Hyperlegible" (spec §4.8).
struct FontPickerScreen: View {
    @Environment(AppContainer.self) private var app
    @Environment(\.mnemo) private var theme

    private struct Choice: Identifiable {
        let id: String
        let name: String
        let isFree: Bool
    }

    private var choices: [Choice] {
        [Choice(id: "system", name: "System", isFree: true),
         Choice(id: "atkinson", name: "Atkinson Hyperlegible", isFree: true)]
            + FontCatalog.proFontNames.map { Choice(id: $0.id, name: $0.name, isFree: false) }
    }

    static func name(for id: String) -> String {
        switch id {
        case "system": "System"
        case "atkinson": "Atkinson Hyperlegible"
        default: FontCatalog.proFontNames.first { $0.id == id }?.name ?? "System"
        }
    }

    var body: some View {
        List {
            Section {
                ForEach(choices) { choice in
                    Button {
                        if choice.isFree { app.settings.fontID = choice.id } else { app.session.showProPrompt() }
                    } label: {
                        HStack {
                            Text(choice.name).foregroundStyle(theme.text)
                            Spacer()
                            if !choice.isFree {
                                Image(systemName: "lock.fill").foregroundStyle(theme.textSecondary)
                            } else if app.settings.fontID == choice.id {
                                Image(systemName: "checkmark").foregroundStyle(theme.primary)
                            }
                        }
                    }
                    .accessibilityLabel(choice.isFree ? choice.name : "\(choice.name), Pro, locked")
                    .accessibilityAddTraits(app.settings.fontID == choice.id && choice.isFree ? .isSelected : [])
                }
            } footer: {
                Text("Atkinson Hyperlegible is designed for easy reading and is always free.")
            }
            .listRowBackground(theme.surface)
        }
        .scrollContentBackground(.hidden)
        .mnemoScreen()
        .mnemoTitle("Font")
    }
}

/// The recognizer's languages, with en-IN, en-US, ta-IN and hi-IN first when
/// it supports them.
struct VoiceLanguagePicker: View {
    @Environment(AppContainer.self) private var app
    @Environment(\.mnemo) private var theme

    private let locales = SpeechLocales.supported()

    var body: some View {
        List {
            Section {
                row(title: "Device language", subtitle: SpeechLocales.displayName(for: Locale.current.identifier), selected: app.settings.voiceLocale == nil) {
                    app.settings.voiceLocale = nil
                }
            }
            .listRowBackground(theme.surface)
            Section("Languages") {
                ForEach(locales) { locale in
                    row(title: locale.name, subtitle: locale.identifier, selected: app.settings.voiceLocale == locale.identifier) {
                        app.settings.voiceLocale = locale.identifier
                    }
                }
            }
            .listRowBackground(theme.surface)
        }
        .scrollContentBackground(.hidden)
        .mnemoScreen()
        .mnemoTitle("Voice language")
    }

    private func row(title: String, subtitle: String, selected: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack {
                VStack(alignment: .leading, spacing: 2) {
                    Text(title).foregroundStyle(theme.text)
                    Text(subtitle).font(theme.typography.caption).foregroundStyle(theme.textSecondary)
                }
                Spacer()
                if selected { Image(systemName: "checkmark").foregroundStyle(theme.primary) }
            }
        }
        .accessibilityAddTraits(selected ? .isSelected : [])
    }
}
