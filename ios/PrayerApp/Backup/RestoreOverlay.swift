import SwiftUI

struct RestoreOverlay: View {
    var body: some View {
        ProgressView {
            Text("Restoring\u{2026}")
                .foregroundStyle(.secondaryText)
        }
        .controlSize(.large)
        .pageColor()
        .accessibilityIdentifier("backup.restoreOverlay")
    }
}
