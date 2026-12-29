import SwiftUI

struct BackupRestoreView: View {
    // Held by the Settings root, which also presents what they ask for, so a fold drops nothing.
    let flow: BackupExportFlow?
    let restore: RestoreFlow?
    var getBack: GetBackFlow?

    private static let firstKeptRow: Int64 = 3

    private var keptRows: [Int64] {
        (getBack?.files ?? []).indices.map { Self.firstKeptRow + Int64($0) }
    }

    private var isRunning: Bool {
        (flow?.isBusy ?? true) || (restore?.isBusy ?? true) || (getBack?.isBusy ?? true)
    }

    // A get-back reads every kept file before the overlay covers the page.
    private var isGettingBack: Bool { getBack?.isBusy ?? false }

    var body: some View {
        Form {
            Section {
                Button("Back Up Now", systemImage: "arrow.up.doc") {
                    guard let flow else { return }
                    Task { await flow.backUpNow() }
                }
                .disabled((flow?.isBusy ?? true) || isGettingBack)
                .overlay {
                    if flow?.phase == .exporting { ProgressView() }
                }
                .accessibilityElement(children: .combine)
                .accessibilityIdentifier("backup.backUpNow")
                .scrollRow(1)
            } header: {
                Text("Backup")
                    .foregroundStyle(.secondaryText)
                    .accessibilityAddTraits(.isHeader)
            } footer: {
                Text("Export your prayer data to a file you can restore on another device.")
                    .foregroundStyle(.secondaryText)
            }
            RestoreSection(flow: restore, isDisabled: isGettingBack)
            GetBackSection(flow: getBack, isDisabled: isRunning, firstRow: Self.firstKeptRow)
        }
        .keepsScroll("backup", rows: [1, 2] + keptRows)
        // The flow can arrive after the page appears.
        .task(id: getBack.map(ObjectIdentifier.init)) { await getBack?.load() }
        .frame(maxWidth: 700)
        .pageColor()
        .navigationTitle(Text("Backup & Restore"))
        .navigationBarTitleDisplayMode(.inline)
    }
}

private struct BackupPresentation: ViewModifier {
    let flow: BackupExportFlow?

    func body(content: Content) -> some View {
        content
            .confirmationDialog("This backup includes confidential cards", isPresented: choosingBinding, titleVisibility: .visible) {
                Button("Protect with a Passphrase") { flow?.chooseProtect() }
                    .accessibilityIdentifier("backup.protectChoice")
                Button("Continue Unencrypted") {
                    guard let flow else { return }
                    Task { await flow.continueUnencrypted() }
                }
                .accessibilityIdentifier("backup.unencryptedChoice")
                Button("Cancel", role: .cancel) { flow?.cancel() }
            }
            .passphraseSheet(
                isPresented: flow.map { Bindable($0).isPromptingPassphrase } ?? .constant(false),
                onDismiss: { Task { await flow?.passphraseSheetDismissed() } }
            ) {
                PassphraseSheet(
                    use: .protectBackup,
                    onConfirm: { flow?.confirmPassphrase($0) },
                    onClose: { flow?.cancel() })
            }
            .foldSheet(isPresented: sharingBinding, onDismiss: { flow?.finishSharing() }) {
                if case .sharing(let url)? = flow?.phase {
                    ActivityView(url: url)
                        .onAppear { flow?.shareSheetAppeared() }
                }
            }
            .alert("Backup failed", isPresented: failureBinding) {
                Button("OK") {}
            }
    }

    private var choosingBinding: Binding<Bool> {
        Binding(
            get: { flow?.phase == .choosing },
            set: { if !$0, flow?.phase == .choosing { flow?.cancel() } })
    }

    private var sharingBinding: Binding<Bool> {
        Binding(
            get: { if case .sharing? = flow?.phase { true } else { false } },
            set: { _ in })
    }

    private var failureBinding: Binding<Bool> {
        Binding(get: { flow?.showsFailure ?? false }, set: { flow?.showsFailure = $0 })
    }
}

extension View {
    func backupPresentation(_ flow: BackupExportFlow?) -> some View {
        modifier(BackupPresentation(flow: flow))
    }
}
