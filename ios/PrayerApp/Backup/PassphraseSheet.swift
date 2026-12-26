import PrayerKit
import SwiftUI

struct PassphraseSheet: View {
    enum Use { case protectBackup, enterPassphrase }

    // Two focus values, so focus moves straight between the fields and the keyboard stays up.
    private enum Field { case hidden, shown }

    let use: Use
    var isChecking = false
    var isWrongPassphrase = false
    var refusals = 0
    let onConfirm: (String) -> Void
    let onClose: () -> Void
    var onRestoreWithoutProtected: () -> Void = {}

    @State private var passphrase = ""
    @State private var isShown = false
    @FocusState private var focus: Field?

    static func canConfirm(_ passphrase: String, for use: Use) -> Bool {
        switch use {
        case .protectBackup: PassphrasePolicy.meetsMinimumLength(passphrase)
        case .enterPassphrase: !passphrase.isEmpty
        }
    }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    HStack {
                        passphraseField
                        showButton
                    }
                    .disabled(isChecking)
                } footer: {
                    footer
                }
                if use == .enterPassphrase {
                    restoreWithoutProtectedSection
                }
            }
            .navigationTitle(title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button(role: .close, action: onClose)
                }
                ToolbarItem(placement: .confirmationAction) {
                    if isChecking {
                        ProgressView()
                    } else {
                        Button(confirmLabel, systemImage: "checkmark", role: .confirm, action: confirm)
                            .disabled(!Self.canConfirm(passphrase, for: use))
                            .accessibilityIdentifier(confirmIdentifier)
                    }
                }
            }
            .onAppear { focus = .hidden }
            .onChange(of: refusals) {
                passphrase = ""
                // A check that was drawn disabled the field, which drops its focus, and focus set in the
                // update that enables it again is lost, so it is set in a later one.
                Task { focusField() }
            }
        }
    }

    // Both fields stay in the hierarchy, because a field that is removed drops the focus.
    private var passphraseField: some View {
        ZStack {
            SecureField("Passphrase", text: $passphrase)
                .focused($focus, equals: .hidden)
                .opacity(isShown ? 0 : 1)
                .accessibilityHidden(isShown)
                .accessibilityIdentifier(fieldIdentifier)
            TextField("Passphrase", text: $passphrase)
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
                .focused($focus, equals: .shown)
                .opacity(isShown ? 1 : 0)
                .accessibilityHidden(!isShown)
                .accessibilityIdentifier(fieldIdentifier)
        }
        .onSubmit(confirm)
        .onReceive(NotificationCenter.default.publisher(for: UITextField.textDidBeginEditingNotification)) {
            turnOffSmartPunctuation($0.object)
        }
    }

    // The key comes from the exact bytes, so a curly quote or a long dash typed in the shown field
    // would not match the hidden one. SwiftUI has no modifier for either trait.
    private func turnOffSmartPunctuation(_ object: Any?) {
        guard let field = object as? UITextField, !field.isSecureTextEntry else { return }
        field.smartQuotesType = .no
        field.smartDashesType = .no
        // The keyboard has already read the traits by the time editing begins.
        field.reloadInputViews()
    }

    private var showButton: some View {
        Button {
            isShown.toggle()
            focusField()
        } label: {
            Label(isShown ? "Hide passphrase" : "Show passphrase", systemImage: isShown ? "eye.slash" : "eye")
                .labelStyle(.iconOnly)
                .frame(minWidth: 44, minHeight: 44)
                .contentShape(.rect)
        }
        .buttonStyle(.borderless)
    }

    @ViewBuilder private var footer: some View {
        if isWrongPassphrase {
            HStack(alignment: .firstTextBaseline) {
                Image(systemName: "exclamationmark.triangle")
                    .accessibilityHidden(true)
                Text("That passphrase isn't right. Nothing was replaced. Try again.")
            }
            .foregroundStyle(Color(.errorRed))
        } else {
            switch use {
            case .protectBackup:
                Text("At least 12 characters. You'll need this passphrase to restore your protected cards. We can't recover it for you.")
            case .enterPassphrase:
                Text("This backup includes protected cards. Enter its passphrase to restore everything.")
            }
        }
    }

    private var restoreWithoutProtectedSection: some View {
        Section {
            Button(role: .destructive, action: onRestoreWithoutProtected) {
                Text("Restore Without Protected Cards")
                    .foregroundStyle(isChecking ? Color.secondary : Color(.errorRed))
            }
            .disabled(isChecking)
            .accessibilityIdentifier("backup.restoreWithoutProtected")
        } footer: {
            Text("Replaces all your current data, including protected cards, with everything else in this backup.")
        }
    }

    private var title: LocalizedStringKey {
        switch use {
        case .protectBackup: "Protect Backup"
        case .enterPassphrase: "Enter Passphrase"
        }
    }

    private var confirmLabel: LocalizedStringKey {
        switch use {
        case .protectBackup: "Protect Backup"
        case .enterPassphrase: "Restore"
        }
    }

    private var fieldIdentifier: String {
        switch use {
        case .protectBackup: "backup.passphraseField"
        case .enterPassphrase: "backup.restorePassphraseField"
        }
    }

    private var confirmIdentifier: String {
        switch use {
        case .protectBackup: "backup.protectBackup"
        case .enterPassphrase: "backup.restorePassphraseRestore"
        }
    }

    private func focusField() {
        focus = isShown ? .shown : .hidden
    }

    // Return comes here too, and submitting resigns the field, so a refused one takes focus back.
    private func confirm() {
        guard !isChecking, Self.canConfirm(passphrase, for: use) else {
            focusField()
            return
        }
        onConfirm(passphrase)
    }
}

private struct PassphraseSheetPresentation: ViewModifier {
    @Binding var isPresented: Bool
    let onDismiss: () -> Void
    let sheet: () -> PassphraseSheet
    @State private var hasVerticalFold = false

    func body(content: Content) -> some View {
        content
            .onGeometryChange(for: Bool.self) { proxy in
                guard #available(iOS 27.1, *) else { return false }
                return proxy.reservedRegions(kind: .division, options: .includeInactive)
                    .contains { $0.frame.height > $0.frame.width }
            } action: {
                hasVerticalFold = $0
            }
            .sheet(isPresented: $isPresented, onDismiss: onDismiss) {
                placedSheet
            }
    }

    // A branch on the fold itself would give the sheet a new identity and lose the typed text.
    @ViewBuilder private var placedSheet: some View {
        if #available(iOS 27.1, *) {
            // .large is already the default. Stating it makes a trailing sheet lay out its toolbar again
            // once it is in place; without it Close often stays under the status bar of an open Duo.
            sheet()
                .presentationPlacement(hasVerticalFold ? .trailing : .automatic)
                .presentationDetents([.large])
        } else {
            sheet()
        }
    }
}

extension View {
    func passphraseSheet(
        isPresented: Binding<Bool>, onDismiss: @escaping () -> Void, content: @escaping () -> PassphraseSheet
    ) -> some View {
        modifier(PassphraseSheetPresentation(isPresented: isPresented, onDismiss: onDismiss, sheet: content))
    }
}
