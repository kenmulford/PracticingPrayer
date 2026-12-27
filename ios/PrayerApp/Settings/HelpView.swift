import SwiftUI

struct HelpView: View {
    /// The open questions, held by the Settings root because a fold rebuilds this page.
    @Binding var expanded: Set<Int64>
    @Environment(OnboardingCoordinator.self) private var onboarding

    var body: some View {
        List {
            Section {
                Button("Take the Tour Again", systemImage: "questionmark.bubble") { onboarding.replay() }
                    .scrollRow(0)
            }
            ForEach(FaqItem.all, id: \.rowID) { item in
                FaqRow(item: item, isExpanded: $expanded[isOpen: item.rowID])
            }
        }
        .listStyle(.insetGrouped)
        .keepsScroll("help", rows: [0] + FaqItem.all.map(\.rowID))
        .frame(maxWidth: 700)
        .pageColor()
        .navigationTitle("Help")
        .navigationBarTitleDisplayMode(.inline)
    }
}

private extension Set<Int64> {
    subscript(isOpen id: Int64) -> Bool {
        get { contains(id) }
        set { if newValue { insert(id) } else { remove(id) } }
    }
}

private extension FaqItem {
    var rowID: Int64 { Int64(id) }
}

private struct FaqRow: View {
    let item: FaqItem
    @Binding var isExpanded: Bool

    var body: some View {
        DisclosureGroup(isExpanded: $isExpanded) {
            Text(item.answer)
                .font(.body)
        } label: {
            Text(item.question)
                .font(.headline)
                .scrollRow(item.rowID)
        }
    }
}
