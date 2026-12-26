import PrayerKit
import SwiftUI

struct BackupRestoreView: View {
    @Environment(AppServices.self) private var services
    @State private var flow: BackupExportFlow?
    @State private var restore: RestoreFlow?

    var body: some View {
        Form {
            Section {
                Button("Back Up Now", systemImage: "arrow.up.doc") {
                    guard let flow else { return }
                    Task { await flow.backUpNow() }
                }
                .disabled(flow?.isBusy ?? true)
                .overlay {
                    if flow?.phase == .exporting { ProgressView() }
                }
                .accessibilityElement(children: .combine)
                .accessibilityIdentifier("backup.backUpNow")
            } header: {
                Text("Backup")
                    .foregroundStyle(.secondaryText)
                    .accessibilityAddTraits(.isHeader)
            } footer: {
                Text("Export your prayer data to a file you can restore on another device.")
                    .foregroundStyle(.secondaryText)
            }
            RestoreSection(flow: restore)
        }
        .pageColor()
        .restorePresentation(restore)
        .navigationTitle(Text("Backup & Restore"))
        .navigationBarTitleDisplayMode(.inline)
        .task {
            if flow == nil { flow = BackupExportFlow(database: services.database) }
            if restore == nil { restore = RestoreFlow(services: services) }
        }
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
            isPresented: Binding($flow)?.isPromptingPassphrase ?? .constant(false),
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
