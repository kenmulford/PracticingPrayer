import SwiftUI

struct CollectionNameLabel: View {
    let name: String
    let isLocked: Bool

    var body: some View {
        if isLocked {
            Label(name, systemImage: "lock.fill")
                .accessibilityLabel(String(localized: "\(name), locked"))
        } else {
            Text(verbatim: name)
        }
    }
}
