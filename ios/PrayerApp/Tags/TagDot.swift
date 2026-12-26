import SwiftUI

struct TagDot: View {
    let hex: String?
    @ScaledMetric(relativeTo: .body) private var size = 14

    var body: some View {
        // The ring keeps dark colors visible on dark paper and yellow on light paper.
        Circle()
            .fill(Color.tag(hex))
            .strokeBorder(.secondaryText, lineWidth: 1)
            .frame(width: size, height: size)
            .accessibilityHidden(true)
    }
}
