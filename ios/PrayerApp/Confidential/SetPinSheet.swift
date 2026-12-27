import SwiftUI

struct SetPinSheet: View {
    let flow: PinFallbackFlow
    @State private var pin = ""
    @State private var confirm = ""

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    SecureField("PIN", text: $pin, prompt: Text("PIN").foregroundStyle(.secondaryText))
                        .accessibilityHint(PinFallbackFlow.rule)
                        .accessibilityIdentifier("SetPin_Pin")
                    SecureField(
                        "Confirm PIN", text: $confirm, prompt: Text("Confirm PIN").foregroundStyle(.secondaryText))
                        .accessibilityIdentifier("SetPin_Confirm")
                } footer: {
                    Text(flow.footerText(pin: pin, confirm: confirm))
                        .font(.footnote)
                        .foregroundStyle(.secondaryText)
                }
            }
            .pageColor()
            .keyboardType(.numberPad)
            .onChange(of: pin) { _, new in
                let clean = PinFallbackFlow.sanitized(new)
                if clean != new { pin = clean }
            }
            .onChange(of: confirm) { _, new in
                let clean = PinFallbackFlow.sanitized(new)
                if clean != new { confirm = clean }
            }
            .onChange(of: PinFallbackFlow.isMismatch(pin: pin, confirm: confirm)) { _, mismatch in
                if mismatch {
                    AccessibilityNotification.Announcement(String(localized: "PINs don't match.")).post()
                }
            }
            .navigationTitle("Set PIN")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button(role: .close) { flow.cancel() }
                        .accessibilityIdentifier("SetPin_Cancel")
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button(role: .confirm) {
                        Task { await flow.save(pin: pin) }
                    } label: {
                        ConfirmSymbol()
                    }
                    .accessibilityLabel("Save")
                    .disabled(!PinFallbackFlow.canSave(pin: pin, confirm: confirm))
                    .accessibilityIdentifier("SetPin_Save")
                }
            }
        }
    }
}
