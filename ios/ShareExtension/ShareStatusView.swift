import SwiftUI

@Observable
final class ShareStatus {
    var failed = false
}

struct ShareStatusView: View {
    let status: ShareStatus
    let onClose: () -> Void

    var body: some View {
        NavigationStack {
            VStack(spacing: 16) {
                if !status.failed {
                    ProgressView()
                }
                Text(status.failed ? "Couldn't save. Try again." : "Saving to Practicing Prayer…")
                    .font(.body)
                    .multilineTextAlignment(.center)
            }
            .padding()
            .foregroundStyle(Color("OnAccent"))
            .tint(Color("OnAccent"))
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(Color("AccentColor").ignoresSafeArea())
            .toolbar {
                if status.failed {
                    ToolbarItem(placement: .cancellationAction) {
                        Button(role: .close, action: onClose)
                    }
                }
            }
        }
    }
}
