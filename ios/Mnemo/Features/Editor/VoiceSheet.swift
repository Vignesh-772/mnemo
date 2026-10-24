import SwiftUI

/// The voice sheet (spec §4.4): a record button, a live level meter, a live
/// transcript, a timer and the "Keep recording" toggle.
struct VoiceSheet: View {
    @Environment(AppContainer.self) private var app
    @Environment(\.mnemo) private var theme
    @Environment(\.dismiss) private var dismiss
    @Environment(\.openURL) private var openURL

    let recorder: VoiceRecorder

    @State private var pulse = false

    var body: some View {
        @Bindable var recorder = recorder
        VStack(spacing: Metrics.unit * 1.5) {
            header
            transcriptArea
            LevelMeter(levels: recorder.levels, isActive: recorder.state == .recording)
                .frame(height: 32)
                .accessibilityHidden(true)
            timer
            recordButton
            Toggle("Keep recording", isOn: $recorder.keepAudio)
                .font(theme.typography.body(.body, size: 17))
                .disabled(recorder.isBusy)
            statusLine
        }
        .padding(.horizontal, Metrics.screenPadding)
        .padding(.top, Metrics.unit * 2)
        .padding(.bottom, Metrics.unit * 2)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
        .background(theme.background.ignoresSafeArea())
        .foregroundStyle(theme.text)
        // Leaving mid-recording would lose it; Stop is the way out.
        .interactiveDismissDisabled(recorder.isBusy)
        .onChange(of: recorder.state) { old, new in
            // A normal stop closes the sheet. At the free limit it stays up to
            // say so; Done then closes it.
            if old != .idle, new == .idle, !recorder.reachedLimit, recorder.problem == nil { dismiss() }
        }
        .onDisappear { recorder.cancel() }
    }

    private var header: some View {
        HStack {
            VStack(alignment: .leading, spacing: 2) {
                Text("Speak your memory")
                    .font(theme.typography.sectionTitle)
                    .accessibilityAddTraits(.isHeader)
                Text(SpeechLocales.displayName(for: app.settings.voiceLocaleIdentifier))
                    .font(theme.typography.caption)
                    .foregroundStyle(theme.textSecondary)
            }
            Spacer()
            if recorder.reachedLimit && !recorder.isBusy {
                Button { dismiss() } label: {
                    Text("Done").font(theme.typography.body(.body, size: 17, weight: .semibold)).minTouchTarget()
                }
            } else if !recorder.isBusy {
                Button { dismiss() } label: {
                    Text("Close").font(theme.typography.body(.body, size: 17)).minTouchTarget()
                }
            }
        }
    }

    private var transcriptArea: some View {
        ScrollView {
            Text(recorder.transcript.isEmpty ? placeholder : recorder.transcript)
                .font(theme.typography.body())
                .foregroundStyle(recorder.transcript.isEmpty ? theme.textSecondary : theme.text)
                .frame(maxWidth: .infinity, alignment: .leading)
                .accessibilityLabel(recorder.transcript.isEmpty ? placeholder : "Transcript: \(recorder.transcript)")
        }
        .frame(minHeight: 72, maxHeight: .infinity)
        .padding(Metrics.unit * 1.5)
        .background(theme.surface, in: RoundedRectangle(cornerRadius: Metrics.cardRadius, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: Metrics.cardRadius, style: .continuous).strokeBorder(theme.outline, lineWidth: 0.5))
    }

    private var placeholder: String {
        switch recorder.state {
        case .idle: "Tap the button and start talking."
        case .starting: "Getting ready…"
        case .recording: "Listening…"
        case .finishing: "Finishing…"
        }
    }

    private var timer: some View {
        HStack(spacing: 4) {
            Text(Formatters.duration(seconds: recorder.elapsed)).monospacedDigit()
            Text("/ \(Formatters.duration(seconds: recorder.maxDuration))")
                .foregroundStyle(theme.textSecondary).monospacedDigit()
        }
        .font(theme.typography.label)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("Recorded \(Formatters.duration(seconds: recorder.elapsed)) of \(Formatters.duration(seconds: recorder.maxDuration))")
    }

    private var recordButton: some View {
        let recording = recorder.state == .recording
        return Button {
            Task { recording ? await recorder.stop() : await recorder.start() }
        } label: {
            ZStack {
                Circle()
                    .stroke(Color.red.opacity(0.35), lineWidth: 4)
                    .frame(width: 88, height: 88)
                    .scaleEffect(recording && pulse ? 1.12 : 1)
                    .opacity(recording ? 1 : 0)
                Circle().fill(Color.red).frame(width: 72, height: 72)
                Image(systemName: recording ? "stop.fill" : "mic.fill")
                    .font(.system(size: 28, weight: .semibold))
                    .foregroundStyle(.white)
            }
            .frame(width: 92, height: 92)
        }
        .disabled(recorder.state == .starting || recorder.state == .finishing)
        .accessibilityLabel(recording ? "Stop recording" : "Start recording")
        // The one thing that animates for show: a gentle pulse while recording.
        .onChange(of: recording) { _, nowRecording in
            if nowRecording {
                withAnimation(.easeInOut(duration: 1).repeatForever(autoreverses: true)) { pulse = true }
            } else {
                withAnimation(.default) { pulse = false }
            }
        }
    }

    @ViewBuilder
    private var statusLine: some View {
        if recorder.problem == .microphoneDenied {
            problemText("Mnemo can't use the microphone.", action: ("Open Settings", openSettings))
        } else if recorder.problem == .microphoneUnavailable {
            problemText("No microphone is available on this device.")
        } else if recorder.problem == .failedToStart {
            problemText("Recording couldn't start. Please try again.")
        } else if recorder.reachedLimit {
            problemText("That's the \(Int(recorder.maxDuration / 60))-minute limit for \(app.showsPro && !app.entitlements.isPro ? "free recordings" : "one recording"). Your memory is safe.")
        } else if let note = recorder.transcriptionNote {
            problemText(note)
        } else if !recorder.keepAudio && !recorder.isBusy {
            Text("Only the words are saved. Turn on Keep recording to save the audio too.")
                .font(theme.typography.caption).foregroundStyle(theme.textSecondary)
                .multilineTextAlignment(.center)
                .fixedSize(horizontal: false, vertical: true)
        }
    }

    private func problemText(_ text: String, action: (String, () -> Void)? = nil) -> some View {
        VStack(spacing: 4) {
            Text(text)
                .font(theme.typography.caption)
                .foregroundStyle(theme.textSecondary)
                .multilineTextAlignment(.center)
            if let action {
                Button(action.0, action: action.1).font(theme.typography.caption)
            }
        }
    }

    private func openSettings() {
        if let url = URL(string: UIApplication.openSettingsURLString) { openURL(url) }
    }
}

/// A row of bars that follows the input level.
struct LevelMeter: View {
    @Environment(\.mnemo) private var theme
    let levels: [Float]
    let isActive: Bool

    var body: some View {
        GeometryReader { proxy in
            let count = max(levels.count, 1)
            let spacing: CGFloat = 3
            let barWidth = max((proxy.size.width - spacing * CGFloat(count - 1)) / CGFloat(count), 2)
            HStack(alignment: .center, spacing: spacing) {
                ForEach(Array(levels.enumerated()), id: \.offset) { _, level in
                    Capsule()
                        .fill(isActive ? theme.accent : theme.outline)
                        .frame(width: barWidth, height: max(proxy.size.height * CGFloat(level), 4))
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
        }
    }
}
