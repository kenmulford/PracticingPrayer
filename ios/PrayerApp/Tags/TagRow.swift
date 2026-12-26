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
                if summary.tag.isSystem == true {
                    Text("System")
                        .font(.subheadline)
                        .foregroundStyle(.secondary)
                }
                if isLargeText {
                    Text(Self.countText(summary.prayerCount))
                        .font(.subheadline)
                        .foregroundStyle(.secondary)
                }
            }
            Spacer()
            if !isLargeText {
                Text(summary.prayerCount, format: .number)
                    .foregroundStyle(.secondary)
                    .monospacedDigit()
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
