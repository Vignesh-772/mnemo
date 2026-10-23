import SwiftData
import SwiftUI

/// Looks the entry up by id instead of holding the model, so a delete can never
/// leave this screen reading a model that no longer exists.
struct EntryDetailView: View {
    @Query private var matches: [Entry]

    init(entryID: String) {
        _matches = Query(filter: #Predicate<Entry> { $0.id == entryID })
    }

    var body: some View {
        if let entry = matches.first {
            EntryDetailContent(entry: entry)
        } else {
            Color.clear.mnemoScreen()
        }
    }
}

private struct EntryDetailContent: View {
    @Environment(AppContainer.self) private var app
    @Environment(\.mnemo) private var theme
    @Environment(\.dismiss) private var dismiss

    let entry: Entry
    @State private var confirmDelete = false

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Metrics.unit * 2) {
                header
                if !entry.trimmedTitle.isEmpty {
                    Text(entry.trimmedTitle)
                        .font(theme.typography.detailTitle)
                        .accessibilityAddTraits(.isHeader)
                }
                if !entry.body.isEmpty {
                    Text(entry.body)
                        .font(theme.typography.journalBody())
                        .lineSpacing(5)
                        .textSelection(.enabled)
                        .frame(maxWidth: .infinity, alignment: .leading)
                }
                ForEach(entry.clips) { clip in
                    ClipRow(clip: clip)
                }
                if !entry.tags.isEmpty {
                    FlowLayout(spacing: 8, lineSpacing: 4) {
                        ForEach(entry.tags, id: \.self) { tag in
                            ChipLabel(title: "#\(tag)").accessibilityLabel("Tag \(tag)")
                        }
                    }
                }
            }
            .padding(.horizontal, Metrics.screenPadding)
            .padding(.vertical, Metrics.unit * 2)
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .mnemoScreen()
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItemGroup(placement: .topBarTrailing) {
                Button { app.repository.setStarred(!entry.starred, for: entry) } label: {
                    Label(entry.starred ? "Unstar" : "Star", systemImage: entry.starred ? "star.fill" : "star")
                }
                ShareLink(item: ExportBuilder.text(for: entry)) {
                    Label("Share", systemImage: "square.and.arrow.up")
                }
                Menu {
                    Button { app.session.edit(entryID: entry.id) } label: { Label("Edit", systemImage: "pencil") }
                    Button(role: .destructive) { confirmDelete = true } label: { Label("Delete", systemImage: "trash") }
                } label: {
                    Label("More", systemImage: "ellipsis.circle")
                }
            }
        }
        .confirmationDialog("Delete this memory?", isPresented: $confirmDelete, titleVisibility: .visible) {
            Button("Delete", role: .destructive) { delete() }
            Button("Cancel", role: .cancel) {}
        } message: {
            Text("Its voice recordings are deleted too. This can't be undone.")
        }
    }

    private var header: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack(alignment: .firstTextBaseline) {
                Text(Formatters.longDate(for: entry.entryDate))
                    .font(theme.typography.label)
                    .foregroundStyle(theme.textSecondary)
                Spacer()
                if let mood = entry.moodValue {
                    HStack(spacing: 4) {
                        Text(mood.emoji).accessibilityHidden(true)
                        Text(mood.word.capitalized).font(theme.typography.label).foregroundStyle(theme.textSecondary)
                    }
                    .accessibilityElement(children: .ignore)
                    .accessibilityLabel(mood.accessibilityText)
                }
            }
            if let place = entry.location {
                PlaceChip(name: place.displayName)
            }
        }
    }

    /// Leaves the screen first and deletes after it is gone, so nothing renders a
    /// model mid-deletion.
    private func delete() {
        let id = entry.id
        let repository = app.repository
        dismiss()
        Task { @MainActor in
            try? await Task.sleep(for: .milliseconds(450))
            repository.delete(id: id)
        }
    }
}

/// One clip: play or pause, a scrubber and the length.
struct AudioClipPlayer: View {
    @Environment(\.mnemo) private var theme
    @State private var player: AudioPlayerModel
    let clip: AudioClip

    init(clip: AudioClip, url: URL) {
        self.clip = clip
        _player = State(initialValue: AudioPlayerModel(url: url, knownDurationMs: clip.durationMs))
    }

    var body: some View {
        HStack(spacing: Metrics.unit) {
            Button { player.toggle() } label: {
                Image(systemName: player.isPlaying ? "pause.circle.fill" : "play.circle.fill")
                    .font(.system(size: 36))
                    .foregroundStyle(theme.primary)
                    .frame(width: Metrics.minTouchTarget, height: Metrics.minTouchTarget)
            }
            .accessibilityLabel(player.isPlaying ? "Pause voice note" : "Play voice note")

            VStack(spacing: 2) {
                Slider(
                    value: Binding(get: { player.currentTime }, set: { player.seek(to: $0) }),
                    in: 0...max(player.duration, 0.1)
                )
                .tint(theme.primary)
                .accessibilityLabel("Playback position")
                HStack {
                    Text(Formatters.duration(seconds: player.currentTime))
                    Spacer()
                    Text(Formatters.duration(seconds: player.duration))
                }
                .font(theme.typography.caption.monospacedDigit())
                .foregroundStyle(theme.textSecondary)
                .accessibilityHidden(true)
            }
        }
        .padding(.horizontal, Metrics.unit)
        .padding(.vertical, 6)
        .mnemoCard(padding: 4)
        .overlay(alignment: .bottom) {
            if player.failed {
                Text("This recording can't be played.").font(theme.typography.caption).foregroundStyle(.red)
            }
        }
        .onDisappear { player.stop() }
    }
}

/// A voice note, or, when the entry came back from a backup without its file, a way to fetch
/// it. Audio is downloaded when first wanted rather than all at once after a restore.
private struct ClipRow: View {
    @Environment(AppContainer.self) private var app
    @Environment(\.mnemo) private var theme
    let clip: AudioClip

    @State private var fetching = false
    @State private var failure: String?

    var body: some View {
        // Reading this makes the row look again once a download has finished.
        let _ = app.backup.audioVersion
        if app.audioStore.exists(fileName: clip.fileName) {
            AudioClipPlayer(clip: clip, url: app.audioStore.url(for: clip.fileName))
        } else {
            missing
        }
    }

    private var missing: some View {
        VStack(alignment: .leading, spacing: 4) {
            HStack(spacing: Metrics.unit) {
                Image(systemName: "icloud.and.arrow.down")
                    .font(.title2)
                    .foregroundStyle(theme.primary)
                    .accessibilityHidden(true)
                VStack(alignment: .leading, spacing: 2) {
                    Text("Voice note in your backup").font(theme.typography.label)
                    Text(Formatters.duration(milliseconds: clip.durationMs))
                        .font(theme.typography.caption.monospacedDigit())
                        .foregroundStyle(theme.textSecondary)
                }
                Spacer()
                Button(fetching ? "Downloading…" : "Download") { Task { await fetch() } }
                    .disabled(fetching)
                    .minTouchTarget()
            }
            if let failure {
                Text(failure).font(theme.typography.caption).foregroundStyle(.red)
            }
        }
        .padding(.horizontal, Metrics.unit)
        .padding(.vertical, 6)
        .mnemoCard(padding: 4)
        .accessibilityElement(children: .contain)
    }

    private func fetch() async {
        fetching = true
        failure = nil
        defer { fetching = false }
        do {
            try await app.backup.fetchAudio(for: clip)
        } catch {
            failure = (error as? BackupError)?.errorDescription ?? "Couldn't download this recording."
        }
    }
}
