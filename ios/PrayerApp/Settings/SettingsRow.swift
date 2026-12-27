import SwiftUI

struct SettingsRow: View {
    let title: LocalizedStringResource
    let systemImage: String
    let tint: Color
    let symbolColor: Color

    @ScaledMetric(relativeTo: .body) private var tile = 30
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        Label {
            Text(title)
                .primaryRowStyle()
        } icon: {
            Image(systemName: systemImage)
                .font(.subheadline)
                .foregroundStyle(symbolColor)
                .frame(width: tile, height: tile)
                .background(tint, in: RoundedRectangle(cornerRadius: 8))
                // Text wraps under the tile at these sizes.
                .padding(.bottom, dynamicTypeSize.isAccessibilitySize ? 8 : 0)
                .accessibilityHidden(true)
        }
        .accessibilityElement(children: .combine)
    }
}
