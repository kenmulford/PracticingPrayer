import PrayerKit
import SwiftUI

/// What a card in a collection shows and says. A masked card takes nothing from its record.
struct CollectionCardContent: Equatable {
    struct Line: Equatable {
        let text: String
        /// A line that is not a prayer: the count of the rest, or why none show.
        var isSecondary = false
    }

    let isLocked: Bool
    let name: String
    let isHidden: Bool
    let isFavorite: Bool
    /// Active prayers, nil when locked.
    let count: Int?
    let lines: [Line]

    init(item: CardListItem, isHidden: Bool) {
        guard !item.isMasked else {
            isLocked = true
            name = String(localized: "Protected")
            self.isHidden = false
            isFavorite = false
            count = nil
            lines = [Line(text: String(localized: "Unlock to see prayers"), isSecondary: true)]
            return
        }
        let count = item.activePrayerCount ?? 0
        isLocked = false
        name = item.card.title
        self.isHidden = isHidden
        isFavorite = item.card.isFavorite
        self.count = count
        if count == 0 {
            let note =
                item.hasAnsweredPrayers == true
                ? String(localized: "No active prayers") : String(localized: "No prayers yet")
            lines = [Line(text: note, isSecondary: true)]
        } else {
            let previews = item.previewTitles.map { Line(text: $0) }
            let rest = count - previews.count
            lines =
                rest > 0
                ? previews + [Line(text: String(localized: "… and \(rest) more prayers"), isSecondary: true)]
                : previews
        }
    }

    var voiceOverLabel: String {
        if isLocked { return String(localized: "Protected, locked") }
        var parts = [name]
        if isHidden { parts.append(String(localized: "Hidden")) }
        if isFavorite { parts.append(String(localized: "Favorite")) }
        if let count, count > 0 {
            parts.append(String(localized: "\(count) active prayers"))
            parts += lines.filter { !$0.isSecondary }.map(\.text)
        } else {
            parts += lines.map(\.text)
        }
        return parts.joined(separator: ", ")
    }

    var inputLabels: [String] { [name] }
}

/// A card as one row of a plain `List` that takes `indexCardList()`, so the tap, swipe actions, long press,
/// selection and VoiceOver element cover the whole card.
struct CollectionCard: View {
    let content: CollectionCardContent
    var showsArrow = false
    var isSelected = false

    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            CollectionCardHeader(content: content, showsArrow: showsArrow)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(insets(isHeader: true))
                .overlay(alignment: .bottom) { IndexCardRule(rule: .red) }
            ForEach(Array(content.lines.enumerated()), id: \.offset) { index, line in
                Text(verbatim: line.text)
                    .foregroundStyle(line.isSecondary ? Color.secondaryText : Color.primary)
                    .lineLimit(dynamicTypeSize.isAccessibilitySize ? nil : 1)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(insets(isHeader: false))
                    .overlay(alignment: .bottom) {
                        if index < content.lines.count - 1 { IndexCardRule(rule: .blue) }
                    }
            }
        }
        // A chosen row turns unstyled text white, which the card's paper can't carry.
        .foregroundStyle(Color.primary)
        .contentShape(Rectangle())
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(content.voiceOverLabel)
        .accessibilityInputLabels(content.inputLabels)
        .accessibilityAddTraits(isSelected ? .isSelected : [])
    }

    private func insets(isHeader: Bool) -> EdgeInsets {
        IndexCardRow.pick(isHeader: isHeader, isFirst: isHeader, isLast: false)
            .contentInsets(isAccessibilitySize: dynamicTypeSize.isAccessibilitySize, isInCollection: true)
    }
}

private struct CollectionCardHeader: View {
    let content: CollectionCardContent
    let showsArrow: Bool

    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        if dynamicTypeSize.isAccessibilitySize, let count = content.count {
            VStack(alignment: .leading, spacing: 0) {
                HStack(alignment: .firstTextBaseline) { name }
                HStack {
                    Text(TagRow.countText(count))
                        .foregroundStyle(.secondaryText)
                    Spacer(minLength: 0)
                    arrow
                }
            }
        } else {
            HStack(alignment: .firstTextBaseline) {
                name
                Spacer(minLength: 0)
                if let count = content.count {
                    Text(count, format: .number)
                        .monospacedDigit()
                        .foregroundStyle(.secondaryText)
                }
                arrow
            }
        }
    }

    @ViewBuilder
    private var name: some View {
        if content.isLocked {
            CardSymbol(systemName: "lock.fill", color: .secondaryText)
        }
        Text(verbatim: content.name)
            .font(.title3.bold())
        if content.isHidden {
            CardSymbol(systemName: "eye.slash", color: .secondaryText)
        }
        if content.isFavorite {
            CardSymbol(systemName: "star.fill", color: .favoriteStar)
        }
    }

    @ViewBuilder
    private var arrow: some View {
        if showsArrow {
            CardSymbol(systemName: "chevron.forward", color: .secondaryText)
        }
    }
}

/// A symbol on a card, which stops growing where the words beside it need the width.
struct CardSymbol: View {
    let systemName: String
    let color: Color

    var body: some View {
        Image(systemName: systemName)
            .font(.subheadline.weight(.semibold))
            .foregroundStyle(color)
            .dynamicTypeSize(...DynamicTypeSize.accessibility1)
    }
}
