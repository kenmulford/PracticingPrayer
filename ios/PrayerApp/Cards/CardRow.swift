import PrayerKit
import SwiftUI

struct CardRow: View {
    let item: CardListItem
    var isHidden = false

    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    private var count: Int { item.activePrayerCount ?? 0 }

    var body: some View {
        Group {
            if dynamicTypeSize.isAccessibilitySize {
                VStack(alignment: .leading) {
                    HStack { name }
                    if isHidden || item.card.isFavorite || count > 0 {
                        HStack {
                            symbols
                            if count > 0 {
                                Text(TagRow.countText(count))
                                    .monospacedDigit()
                                    .secondaryRowStyle()
                            }
                        }
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            } else {
                HStack {
                    name
                    symbols
                    Spacer()
                    if count > 0 {
                        Text(count, format: .number)
                            .monospacedDigit()
                            .secondaryRowStyle()
                    }
                }
            }
        }
        .foregroundStyle(Color.primary)
        .contentShape(Rectangle())
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(accessibilityText)
        .accessibilityInputLabels(inputLabels)
    }

    var inputLabels: [String] { [item.isMasked ? ProtectedCardName.inputLabel : item.card.title] }

    @ViewBuilder
    private var name: some View {
        if item.isMasked {
            ProtectedCardName()
        } else {
            Text(verbatim: item.card.title)
        }
    }

    @ViewBuilder
    private var symbols: some View {
        if isHidden {
            Image(systemName: "eye.slash")
                .secondaryRowStyle()
                .accessibilityHidden(true)
        }
        if item.card.isFavorite {
            Image(systemName: "star.fill").foregroundStyle(.favoriteStar)
        }
    }

    private var accessibilityText: String {
        var parts = [item.isMasked ? ProtectedCardName.voiceOverLabel : item.card.title]
        if isHidden { parts.append(String(localized: "Hidden")) }
        if item.card.isFavorite { parts.append(String(localized: "Favorite")) }
        if count > 0 { parts.append(String(localized: "\(count) active prayers")) }
        return parts.joined(separator: ", ")
    }
}

/// What a masked card shows for its name. The symbol and the word are siblings, so the row's stack lays them out.
struct ProtectedCardName: View {
    static var voiceOverLabel: String { String(localized: "Protected, locked") }
    static var inputLabel: String { String(localized: "Protected") }

    var body: some View {
        Image(systemName: "lock.fill")
            .secondaryRowStyle()
            .accessibilityHidden(true)
        Text("Protected")
            .foregroundStyle(Color.primary)
    }
}
