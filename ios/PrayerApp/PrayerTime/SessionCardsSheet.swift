import PrayerKit
import SwiftUI

/// The session's cards under their collections, to go straight to one of them.
struct SessionCardsSheet: View {
    let session: PrayerSession
    let isSessionUnlocked: Bool
    let choose: (Int) -> Void

    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            ScrollViewReader { proxy in
                List {
                    ForEach(session.collectionRuns) { run in
                        Section {
                            ForEach(run.cards) { row($0) }
                        } header: {
                            header(run.collection)
                        }
                    }
                }
                .task {
                    if let face = session.face {
                        proxy.scrollTo(session.cards[face.cardIndex][0].record.prayerCardId, anchor: .center)
                    }
                }
            }
            .pageColor()
            .navigationTitle("Cards")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button(role: .close) { dismiss() }
                }
            }
        }
    }

    private func header(_ collection: CardBoxRecord?) -> some View {
        Group {
            if let collection {
                ForEach(CollectionProtection.listed([collection], isSessionUnlocked: isSessionUnlocked)) {
                    CollectionNameLabel(name: $0.name, isLocked: $0.isLocked)
                }
            } else {
                Text("Loose Cards")
            }
        }
        .foregroundStyle(.secondaryText)
        .accessibilityAddTraits(.isHeader)
    }

    private func row(_ card: PrayerSession.SessionCard) -> some View {
        let isCurrent = card.index == session.face?.cardIndex
        return Button {
            choose(card.index)
            dismiss()
        } label: {
            HStack {
                VStack(alignment: .leading) {
                    Text(verbatim: card.title)
                        .primaryRowStyle()
                    if session.isPrayed(card: card.index) {
                        Text("Prayed")
                            .font(.subheadline)
                            .secondaryRowStyle()
                    }
                }
                Spacer()
                if isCurrent {
                    Image(systemName: "checkmark").accessibilityHidden(true)
                }
            }
        }
        .accessibilityAddTraits(isCurrent ? .isSelected : [])
    }
}
