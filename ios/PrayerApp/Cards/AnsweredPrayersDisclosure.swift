import PrayerKit
import SwiftUI

/// A card's "{n} Answered" line, with the answered prayers as lines below it. The page holds `isExpanded`,
/// because a search with no answered match takes this line out.
struct AnsweredPrayersDisclosure<Row: View>: View {
    let prayers: [PrayerRequestRecord]
    @Binding private var isExpanded: Bool
    private let row: (PrayerRequestRecord) -> Row

    init(
        prayers: [PrayerRequestRecord], isExpanded: Binding<Bool>,
        @ViewBuilder row: @escaping (PrayerRequestRecord) -> Row
    ) {
        self.prayers = prayers
        _isExpanded = isExpanded
        self.row = row
    }

    var body: some View {
        Button {
            isExpanded.toggle()
        } label: {
            HStack(spacing: 10) {
                CardSymbol(systemName: "checkmark.circle.fill", color: .accentColor)
                    .accessibilityHidden(true)
                Text("\(prayers.count) Answered")
                Spacer(minLength: 0)
                CardSymbol(systemName: isExpanded ? "chevron.up" : "chevron.down", color: .secondaryText)
                    .accessibilityHidden(true)
            }
            .foregroundStyle(Color.primary)
        }
        .accessibilityValue(isExpanded ? Text("Expanded") : Text("Collapsed"))
        .indexCardControl()
        if isExpanded {
            ForEach(prayers, id: \.id) { row($0) }
        }
    }
}

struct PrayerRow: View {
    let prayer: PrayerRequestRecord

    private var answeredDate: Date? {
        prayer.answeredAtTicks.flatMap { try? Date(ticks: $0) }
    }

    var body: some View {
        HStack(spacing: 10) {
            VStack(alignment: .leading) {
                Text(verbatim: prayer.title)
                if prayer.isAnswered, let answeredDate {
                    Text(answeredDate.formatted(date: .abbreviated, time: .omitted))
                        .font(.subheadline)
                        .foregroundStyle(.secondaryText)
                }
            }
            Spacer(minLength: 0)
            if prayer.isAnswered {
                CardSymbol(systemName: "checkmark.circle.fill", color: .accentColor)
                    .accessibilityLabel("Answered")
            }
            CardSymbol(systemName: "chevron.forward", color: .secondaryText)
                .accessibilityHidden(true)
        }
        .accessibilityElement(children: .combine)
    }
}
