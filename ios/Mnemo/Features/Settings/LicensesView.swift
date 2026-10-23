import SwiftUI

/// Open-source licences, rendered from `shared-assets/licenses.md`, followed by
/// the font licences that the SIL Open Font License asks to travel with the fonts.
struct LicensesView: View {
    @Environment(\.mnemo) private var theme

    private struct Notice: Identifiable {
        let id = UUID()
        let title: String
        let text: String
    }

    private let intro: String
    private let items: [AttributedString]
    private let notices: [Notice]

    init(bundle: Bundle = .main) {
        let markdown = bundle.url(forResource: "licenses", withExtension: "md")
            .flatMap { try? String(contentsOf: $0, encoding: .utf8) } ?? ""
        var intro = ""
        var items: [AttributedString] = []
        for raw in markdown.split(whereSeparator: \.isNewline) {
            let line = raw.trimmingCharacters(in: .whitespaces)
            if line.hasPrefix("- ") {
                let body = String(line.dropFirst(2))
                items.append((try? AttributedString(markdown: body)) ?? AttributedString(body))
            } else if !line.hasPrefix("#"), !line.isEmpty, items.isEmpty {
                intro += (intro.isEmpty ? "" : " ") + line
            }
        }
        self.intro = intro
        self.items = items

        func font(_ name: String, in folder: String = "fonts") -> String {
            bundle.url(forResource: name, withExtension: "txt", subdirectory: folder)
                .flatMap { try? String(contentsOf: $0, encoding: .utf8) } ?? ""
        }
        let pro: [(String, String)] = [
            ("Caveat", "caveat"), ("Courier Prime", "courierprime"), ("EB Garamond", "ebgaramond"), ("Fraunces", "fraunces"),
            ("Kalam", "kalam"), ("Literata", "literata"), ("Nunito", "nunito"), ("Patrick Hand", "patrickhand"),
        ]
        notices = ([
            Notice(title: "Lora: SIL Open Font License 1.1", text: font("Lora-OFL")),
            Notice(title: "Atkinson Hyperlegible: SIL Open Font License 1.1", text: font("AtkinsonHyperlegible-OFL")),
        ] + pro.map { name, file in
            Notice(title: "\(name): SIL Open Font License 1.1", text: font("\(file)-OFL", in: "fonts-pro"))
        }).filter { !$0.text.isEmpty }
    }

    var body: some View {
        List {
            Section {
                if !intro.isEmpty { Text(intro).foregroundStyle(theme.textSecondary) }
                ForEach(Array(items.enumerated()), id: \.offset) { _, item in
                    Text(item).font(theme.typography.body(.subheadline, size: 15))
                }
            }
            .listRowBackground(theme.surface)

            Section("Licence texts") {
                ForEach(notices) { notice in
                    DisclosureGroup(notice.title) {
                        Text(notice.text)
                            .font(.caption)
                            .foregroundStyle(theme.textSecondary)
                            .textSelection(.enabled)
                    }
                }
            }
            .listRowBackground(theme.surface)
        }
        .scrollContentBackground(.hidden)
        .mnemoScreen()
        .mnemoTitle("Open-source licences")
    }
}
