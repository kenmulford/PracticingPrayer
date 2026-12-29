import PrayerKit
import SwiftUI

extension KeptDatabase {
    /// The date a row, its button and the confirmation all name the file by.
    fileprivate var lastChangedText: String {
        lastChanged.formatted(date: .abbreviated, time: .shortened)
    }
}

struct GetBackSection: View {
    let flow: GetBackFlow?
    /// While a backup or a restore runs.
    let isDisabled: Bool
    /// The first row's `scrollRow` id.
    let firstRow: Int64

    var body: some View {
        if let flow, let files = flow.files, !files.isEmpty {
            Section {
                ForEach(Array(files.enumerated()), id: \.element.id) { index, file in
                    GetBackRow(
                        date: file.lastChangedText, counts: file.counts(isSessionUnlocked: flow.isSessionUnlocked),
                        isDisabled: isDisabled
                    ) {
                        flow.start(file)
                    }
                    .scrollRow(firstRow + Int64(index))
                }
            } header: {
                Text("Earlier data found")
                    .foregroundStyle(.secondaryText)
                    .accessibilityAddTraits(.isHeader)
            } footer: {
                Text("Older data kept on this device. Getting it back replaces your current data.")
                    .foregroundStyle(.secondaryText)
            }
        }
    }
}

private struct GetBackRow: View {
    let date: String
    let counts: KeptDatabase.Counts?
    let isDisabled: Bool
    let getBack: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(date)
            if let counts {
                Text("\(counts.cards) cards, \(counts.prayers) prayers")
                    .foregroundStyle(.secondaryText)
            }
            GetBackButton(date: date, action: getBack)
                .disabled(isDisabled)
        }
    }
}

struct GetBackButton: View {
    let date: String
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Text("Get Back")
                .frame(minWidth: 44, minHeight: 44, alignment: .leading)
                .contentShape(.rect)
        }
        // Any other style makes the whole row the button.
        .buttonStyle(.borderless)
        .accessibilityLabel(Text("Get Back \(date)"))
    }
}

private struct GetBackPresentation: ViewModifier {
    let flow: GetBackFlow?

    func body(content: Content) -> some View {
        content
            .alert("Get Back This Data?", isPresented: confirmingBinding, presenting: flow?.confirming) { file in
                Button("Cancel", role: .cancel) { flow?.cancel() }
                Button("Get Back", role: .destructive) {
                    guard let flow else { return }
                    Task { await flow.confirm(file) }
                }
            } message: { file in
                Text("The data from \(file.lastChangedText) will replace all your current data. Nothing is merged. Your current data is kept, so you can get it back too.")
            }
    }

    private var confirmingBinding: Binding<Bool> {
        Binding(get: { flow?.confirming != nil }, set: { if !$0 { flow?.cancel() } })
    }
}

extension View {
    func getBackPresentation(_ flow: GetBackFlow?) -> some View {
        modifier(GetBackPresentation(flow: flow))
    }
}
