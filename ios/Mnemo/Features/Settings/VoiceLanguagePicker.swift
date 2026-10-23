import SwiftUI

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
