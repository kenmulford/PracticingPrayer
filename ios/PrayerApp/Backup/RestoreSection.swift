import SwiftUI

struct RestoreSection: View {
    let flow: RestoreFlow?
    /// While a get-back runs, which writes the same restore copy.
    var isDisabled = false

    private var isUnavailable: Bool { isDisabled || (flow?.isBusy ?? true) }

    var body: some View {
        Section {
            Button(role: .destructive) { flow?.start() } label: {
                Text("Restore from Backup\u{2026}")
                    .foregroundStyle(isUnavailable ? Color.secondary : Color(.errorRed))
            }
            .disabled(isUnavailable)
            .accessibilityIdentifier("backup.restore")
            .scrollRow(2)
        } header: {
            Text("Restore")
                .foregroundStyle(.secondaryText)
                .accessibilityAddTraits(.isHeader)
        } footer: {
            Text("Replace all current data with a previously exported backup. This cannot be undone.")
                .foregroundStyle(.secondaryText)
        }
    }
}

private struct RestorePresentation: ViewModifier {
    let flow: RestoreFlow?

    func body(content: Content) -> some View {
        content
            .alert("Restore Backup?", isPresented: binding(for: .confirming)) {
                Button("Cancel", role: .cancel) { flow?.cancel() }
                Button("Restore", role: .destructive) { flow?.confirm() }
                    .accessibilityIdentifier("backup.restoreConfirm")
            } message: {
                Text("This will permanently replace all your current prayer data.")
            }
            .fileImporter(isPresented: binding(for: .picking), allowedContentTypes: [.pcrd]) { result in
                guard let flow else { return }
                Task { await flow.picked(result) }
            }
            .passphraseSheet(
                isPresented: flow.map { Bindable($0).isPromptingPassphrase } ?? .constant(false),
                onDismiss: { Task { await flow?.passphraseSheetDismissed() } }
            ) {
                PassphraseSheet(
                    use: .enterPassphrase,
                    isChecking: flow?.isChecking ?? false,
                    isWrongPassphrase: flow?.isWrongPassphrase ?? false,
                    refusals: flow?.refusals ?? 0,
                    onConfirm: { entered in Task { await flow?.check(passphrase: entered) } },
                    onClose: { flow?.cancel() },
                    onRestoreWithoutProtected: { flow?.restoreWithoutProtected() })
            }
            .alert("Restore Failed", isPresented: failureBinding) {
                Button("OK") { flow?.acknowledgeFailure() }
            } message: {
                Text("This file doesn't appear to be a valid Practicing Prayer backup.")
            }
    }

    private func binding(for phase: RestoreFlow.Phase) -> Binding<Bool> {
        Binding(
            get: { flow?.phase == phase },
            set: { if !$0, flow?.phase == phase { flow?.cancel() } })
    }

    private var failureBinding: Binding<Bool> {
        Binding(get: { flow?.failure != nil }, set: { if !$0 { flow?.acknowledgeFailure() } })
    }
}

extension View {
    func restorePresentation(_ flow: RestoreFlow?) -> some View {
        modifier(RestorePresentation(flow: flow))
    }
}
