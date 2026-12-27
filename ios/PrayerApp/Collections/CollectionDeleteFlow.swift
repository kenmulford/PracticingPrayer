import PrayerKit
import SwiftUI

/// The one way a list deletes a collection: the confirmation, the owner check for a protected one, the delete and
/// its errors. Apply it at a screen's root, so folding a Duo does not drop the confirmation.
struct CollectionDeleteFlow: ViewModifier {
    @Binding var target: CardBoxRecord?
    let onDeleted: () -> Void

    @Environment(AppServices.self) private var services
    @State private var errorMessage: String?

    func body(content: Content) -> some View {
        // Held by value, because dismissing the dialog clears the binding.
        let pending = target
        content
            .deleteCollectionDialog(isPresented: presented, name: pending?.name ?? "") { option in
                guard let pending else { return }
                Task { await confirm(pending, option) }
            }
            .alert("Couldn't Delete", isPresented: errorBinding) {
                Button("OK") {}
            } message: {
                Text(errorMessage ?? "")
            }
            // The stored record, because the one held can predate the collection turning Hidden.
            .onChange(of: services.confidential.relockCount) {
                let stored = target.flatMap { ProtectedContent(services).storedCollection($0.id) }
                target = Self.pending(stored, isSessionUnlocked: false)
            }
    }

    /// A relock hides a Hidden collection, so its confirmation must not stay open.
    static func pending(_ target: CardBoxRecord?, isSessionUnlocked: Bool) -> CardBoxRecord? {
        CollectionProtection.rootState(of: target, isSessionUnlocked: isSessionUnlocked) == .hidden ? nil : target
    }

    /// Returns false when the owner check is refused, and then nothing is deleted.
    static func delete(
        _ target: CardBoxRecord, option: CollectionDeleteOption, database: PrayerDatabase,
        announce: @MainActor (String) -> Void = HighPriorityAnnouncement.post,
        verifyOwner: () async -> Bool
    ) async throws -> Bool {
        var verified = false
        if CollectionEditorModel.requiresOwnerVerificationToDelete(target) {
            guard await verifyOwner() else { return false }
            verified = true
        }
        try CollectionStore(database: database).delete(id: target.id, option: option, ownerVerified: verified)
        announce(String(localized: "Collection deleted"))
        return true
    }

    private func confirm(_ target: CardBoxRecord, _ option: CollectionDeleteOption) async {
        do {
            let deleted = try await Self.delete(target, option: option, database: services.database) {
                await services.confidential.verifyOwner(reason: "Delete protected collection")
            }
            guard deleted else { return }
            services.reconcileReminders()
            onDeleted()
        } catch {
            errorMessage = error.localizedDescription
        }
    }

    private var presented: Binding<Bool> {
        Binding(get: { target != nil }, set: { if !$0 { target = nil } })
    }

    private var errorBinding: Binding<Bool> {
        Binding(get: { errorMessage != nil }, set: { if !$0 { errorMessage = nil } })
    }
}

extension View {
    func collectionDeleteFlow(target: Binding<CardBoxRecord?>, onDeleted: @escaping () -> Void) -> some View {
        modifier(CollectionDeleteFlow(target: target, onDeleted: onDeleted))
    }
}
