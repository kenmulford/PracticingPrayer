import PrayerKit
import SwiftUI

struct PrayerListRow: View {
    let prayer: PrayerRequestRecord
    let cardTitle: String
    let isImported: Bool
    /// Shown and read in place of the card name, for a list whose headers already name the card.
    var line: String?

    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    private var answeredDate: String? {
        guard prayer.isAnswered else { return nil }
        return prayer.answeredAtTicks.flatMap { try? Date(ticks: $0) }?
            .formatted(date: .abbreviated, time: .omitted)
    }

    var body: some View {
        Group {
            if dynamicTypeSize.isAccessibilitySize {
                VStack(alignment: .leading) {
                    names
                    if prayer.isAnswered {
                        HStack(alignment: .firstTextBaseline) { answeredMark }
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            } else {
                HStack(alignment: .firstTextBaseline) {
                    VStack(alignment: .leading) { names }
                    if prayer.isAnswered {
                        Spacer()
                        answeredMark
                    }
                }
            }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(Text(verbatim: accessibilityText))
    }

    @ViewBuilder
    private var names: some View {
        Text(verbatim: prayer.title)
            .font(.body)
            .foregroundStyle(Color.primary)
        HStack(spacing: 4) {
            Text(verbatim: line ?? cardTitle)
            if isImported {
                Image(systemName: "tray.and.arrow.down")
            }
        }
        .font(.subheadline)
        .secondaryRowStyle()
    }

    @ViewBuilder
    private var answeredMark: some View {
        Image(systemName: "checkmark.circle.fill")
            .foregroundStyle(Color.accentColor)
        if let answeredDate {
            Text(verbatim: answeredDate)
                .font(.subheadline)
                .secondaryRowStyle()
        }
    }

    private var accessibilityText: String {
        var parts = [prayer.title, line ?? cardTitle]
        if let answeredDate { parts.append(String(localized: "Answered \(answeredDate)")) }
        if isImported { parts.append(String(localized: "Imported")) }
        return parts.joined(separator: ", ")
    }
}
