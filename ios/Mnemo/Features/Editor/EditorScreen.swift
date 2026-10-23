import SwiftUI

/// The full-screen editor (spec §4.3).
struct EditorScreen: View {
    @Environment(AppContainer.self) private var app
    @Environment(\.mnemo) private var theme
    @Environment(\.dismiss) private var dismiss
    @Environment(\.openURL) private var openURL

    @State private var model: EditorModel
    @State private var recorder: VoiceRecorder?
    @State private var showVoice = false
    @State private var showDatePicker = false
    @State private var showPlaceOptions = false
    @State private var showRename = false
    @State private var renameText = ""
    @FocusState private var focus: Field?

    private enum Field: Hashable { case title, body, tag }

    init(kind: EditorRequest.Kind, repository: EntryRepository) {
        _model = State(initialValue: EditorModel(kind: kind, repository: repository))
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: Metrics.unit * 2) {
                    chipRow
                    moodRow
                    titleField
                    bodyField
                    clipsSection
                    tagsSection
                }
                .padding(.horizontal, Metrics.screenPadding)
                .padding(.top, Metrics.unit)
                .padding(.bottom, Metrics.unit * 3)
            }
            .scrollDismissesKeyboard(.interactively)
            .mnemoScreen(wallpaper: true)
            .mnemoTitle(model.isNew ? "New memory" : "Edit memory")
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button(action: back) {
                        Label("Back", systemImage: "chevron.left").labelStyle(.iconOnly).minTouchTarget()
                    }
                }
                ToolbarItem(placement: .topBarTrailing) {
                    Button(action: saveAndClose) {
                        Text("Save").font(.body.weight(.semibold)).minTouchTarget()
                    }
                    .disabled(!model.canSave)
                }
                ToolbarItemGroup(placement: .keyboard) {
                    Spacer()
                    Button("Done") { focus = nil }
                }
            }
            .safeAreaInset(edge: .bottom) { micBar }
        }
        .sheet(isPresented: $showDatePicker) { datePickerSheet }
        .sheet(isPresented: $showVoice) {
            if let recorder {
                VoiceSheet(recorder: recorder)
                    .environment(app)
                    // Medium to start, and taller on request for a long transcript.
                    .presentationDetents([.medium, .large])
                    .presentationDragIndicator(.visible)
            }
        }
        .confirmationDialog("Place", isPresented: $showPlaceOptions, titleVisibility: .hidden) {
            Button("Rename place") {
                renameText = model.draft.location?.placeName ?? ""
                showRename = true
            }
            Button("Remove place", role: .destructive) { model.removePlace() }
            Button("Cancel", role: .cancel) {}
        }
        .alert("Rename place", isPresented: $showRename) {
            TextField("Place name", text: $renameText)
            Button("Save") { model.renamePlace(to: renameText) }
            Button("Cancel", role: .cancel) {}
        }
        .alert("Location is off for Mnemo", isPresented: Binding(
            get: { model.locationState == .denied },
            set: { if !$0 { model.dismissLocationProblem() } }
        )) {
            Button("Open Settings") { openSettings() }
            Button("Not now", role: .cancel) {}
        } message: {
            Text("Allow location in Settings to tag memories with the place you're in.")
        }
        .alert("Couldn't find your place", isPresented: Binding(
            get: { model.locationState == .failed },
            set: { if !$0 { model.dismissLocationProblem() } }
        )) {
            Button("OK", role: .cancel) {}
        } message: {
            Text("Check your connection and try again.")
        }
        .alert("Couldn't save this memory", isPresented: Binding(
            get: { model.saveFailed },
            set: { if !$0 { model.dismissSaveFailure() } }
        )) {
            Button("OK", role: .cancel) {}
        } message: {
            Text("Nothing was lost. Your text is still here, so try again.")
        }
        .interactiveDismissDisabled()
        .task { await onOpen() }
    }

    // MARK: Pieces

    private var chipRow: some View {
        FlowLayout(spacing: 8, lineSpacing: 0) {
            Button { showDatePicker = true } label: {
                ChipLabel(title: Formatters.dayHeading(for: model.draft.entryDate), systemImage: "calendar")
            }
            .accessibilityLabel("Date: \(Formatters.longDate(for: model.draft.entryDate))")
            .accessibilityHint("Opens the date picker")

            Button { Task { await placeChipTapped() } } label: {
                switch model.locationState {
                case .locating:
                    ChipLabel(title: "Finding place…", systemImage: "location")
                default:
                    if let place = model.draft.location {
                        ChipLabel(title: place.displayName, systemImage: "mappin.and.ellipse", isProminent: true)
                    } else {
                        ChipLabel(title: "Add place", systemImage: "mappin.and.ellipse")
                    }
                }
            }
            .accessibilityLabel(model.draft.location.map { "Place: \($0.displayName)" } ?? "Add place")
            .accessibilityHint(model.draft.location == nil ? "Uses your current location" : "Rename or remove the place")
        }
    }

    private var moodRow: some View {
        HStack(spacing: 4) {
            ForEach(Mood.displayOrder) { mood in
                let selected = model.draft.mood == mood.rawValue
                Button { model.toggleMood(mood) } label: {
                    Text(mood.emoji)
                        .font(.system(size: 28))
                        .frame(width: 52, height: 52)
                        .background(selected ? theme.accent.opacity(0.22) : .clear, in: Circle())
                        .overlay(Circle().stroke(selected ? theme.accent : .clear, lineWidth: 2))
                        .accessibilityHidden(true)
                }
                .accessibilityLabel(mood.accessibilityText)
                .accessibilityAddTraits(selected ? .isSelected : [])
            }
            Spacer(minLength: 0)
        }
    }

    private var titleField: some View {
        TextField("Title (optional)", text: $model.draft.title, axis: .vertical)
            .font(theme.typography.entryTitle)
            .lineLimit(1...3)
            .accessibilityLabel("Title")
            .focused($focus, equals: .title)
            .submitLabel(.next)
            .onSubmit { focus = .body }
    }

    private var bodyField: some View {
        TextField("What's on your mind?", text: $model.draft.body, axis: .vertical)
            .font(theme.typography.editorBody)
            // 1.5 line height at 17 pt: the face's own leading is about 3 pt.
            .lineSpacing(5)
            .lineLimit(8...)
            .accessibilityLabel("Entry text")
            .focused($focus, equals: .body)
            .frame(maxWidth: .infinity, minHeight: 200, alignment: .topLeading)
    }

    @ViewBuilder
    private var clipsSection: some View {
        if !model.draft.audio.isEmpty {
            VStack(alignment: .leading, spacing: 4) {
                ForEach(model.draft.audio) { clip in
                    HStack {
                        Image(systemName: "waveform").foregroundStyle(theme.accent).accessibilityHidden(true)
                        Text("Voice note · \(Formatters.duration(milliseconds: clip.durationMs))")
                            .font(theme.typography.label)
                        Spacer()
                        Button { model.removeClip(clip) } label: {
                            Image(systemName: "trash")
                                .frame(minWidth: Metrics.minTouchTarget, minHeight: Metrics.minTouchTarget)
                        }
                        .accessibilityLabel("Remove voice note")
                    }
                    .padding(.leading, 12)
                    .background(theme.surfaceVariant, in: RoundedRectangle(cornerRadius: Metrics.chipRadius, style: .continuous))
                }
            }
        }
    }

    private var tagsSection: some View {
        FlowLayout(spacing: 8, lineSpacing: 0) {
            ForEach(model.draft.tags, id: \.self) { tag in
                Button { model.removeTag(tag) } label: {
                    ChipLabel(title: "#\(tag)", showsRemove: true)
                }
                .accessibilityLabel("Tag \(tag)")
                .accessibilityHint("Removes the tag")
            }
            HStack(spacing: 4) {
                Image(systemName: "number").foregroundStyle(theme.textSecondary).accessibilityHidden(true)
                TextField("Add tag", text: $model.tagInput)
                    .font(theme.typography.label)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                    .submitLabel(.done)
                    .accessibilityLabel("Add tag")
                    .focused($focus, equals: .tag)
                    .onSubmit { model.commitTagInput() }
                    .onChange(of: model.tagInput) { _, text in
                        // A space or comma ends a tag, as with hashtags.
                        if text.last == " " || text.last == "," { model.commitTagInput() }
                    }
                    .frame(minWidth: 90)
            }
            .padding(.horizontal, 12)
            .frame(minHeight: 44)
        }
    }

    private var micBar: some View {
        HStack {
            Spacer()
            Button { openVoice() } label: {
                Image(systemName: "mic.fill")
                    .font(.system(size: 22, weight: .semibold))
                    .foregroundStyle(theme.onPrimary)
                    .frame(width: 56, height: 56)
                    .background(theme.primary, in: Circle())
            }
            .accessibilityLabel("Speak")
            .accessibilityHint("Opens voice recording")
        }
        .padding(.horizontal, Metrics.screenPadding)
        .padding(.vertical, Metrics.unit)
    }

    private var datePickerSheet: some View {
        NavigationStack {
            DatePicker(
                "Date",
                selection: Binding(
                    get: { DayKey.date(from: model.draft.entryDate) ?? Date() },
                    set: { model.draft.entryDate = DayKey.string(from: $0) }
                ),
                in: ...Date(),
                displayedComponents: .date
            )
            .datePickerStyle(.graphical)
            .padding(.horizontal)
            .frame(maxHeight: .infinity, alignment: .top)
            .navigationTitle("Date")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) { Button("Done") { showDatePicker = false } }
            }
        }
        .presentationDetents([.medium])
        .environment(\.mnemo, theme)
        .tint(theme.primary)
    }

    // MARK: Actions

    private func onOpen() async {
        if model.startsWithVoice {
            openVoice()
        } else if model.isNew {
            focus = .body
        }
        // "Tag location automatically": only if permission is already granted, so
        // opening the editor never throws up a permission prompt by itself.
        if model.isNew, app.settings.autoLocation, app.location.isAuthorized, model.draft.location == nil {
            await model.fetchPlace(using: app.location)
        }
    }

    private func placeChipTapped() async {
        if model.draft.location == nil {
            await model.fetchPlace(using: app.location)
        } else {
            showPlaceOptions = true
        }
    }

    private func openVoice() {
        focus = nil
        recorder = model.makeRecorder(settings: app.settings, isPro: app.entitlements.isPro)
        showVoice = true
    }

    private func back() {
        if model.shouldSaveOnBack {
            saveAndClose()
        } else {
            model.discard()
            dismiss()
        }
    }

    private func saveAndClose() {
        guard model.canSave else {
            model.discard()
            dismiss()
            return
        }
        guard let day = model.save() else { return }
        app.reminders.entrySaved(entryDate: day)
        app.review.entrySaved()
        dismiss()
    }

    private func openSettings() {
        if let url = URL(string: UIApplication.openSettingsURLString) { openURL(url) }
    }
}
