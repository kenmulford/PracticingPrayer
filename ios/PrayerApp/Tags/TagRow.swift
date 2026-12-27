import PrayerKit
import SwiftUI

struct TagRow: View {
    let summary: TagSummary
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        let isLargeText = dynamicTypeSize.isAccessibilitySize
        // The dot has no text baseline, so baseline alignment sits it beside the first line of a long name.
        HStack(alignment: isLargeText ? .firstTextBaseline : .center) {
            TagDot(hex: summary.tag.color)
            VStack(alignment: .leading) {
                Text(summary.tag.name)
                    .font(.body)
                    .foregroundStyle(Color.primary)
                if summary.tag.isSystem == true {
                    Text("System")
                        .font(.subheadline)
                        .secondaryRowStyle()
                }
                if isLargeText {
                    Text(Self.countText(summary.prayerCount))
                        .font(.subheadline)
                        .secondaryRowStyle()
                }
            }
            Spacer()
            if !isLargeText {
                Text(summary.prayerCount, format: .number)
                    .secondaryRowStyle()
                    .monospacedDigit()
                    .accessibilityLabel(Self.countText(summary.prayerCount))
            }
        }
        .accessibilityElement(children: .combine)
    }

    static func countText(_ count: Int) -> String {
        switch count {
        case 1: String(localized: "1 prayer")
        default: String(localized: "\(count) prayers")
        }
    }
}
