import PrayerKit
import SwiftUI

struct TagFilterMenu: View {
    let tags: [PrayerTagRecord]
    @Binding var selection: Set<Int64>
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.displayScale) private var displayScale
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        Menu {
            if !selection.isEmpty {
                Button("Clear Filter") { selection = [] }
            }
            ForEach(tags, id: \.id) { tag in
                Toggle(isOn: binding(for: tag.id)) {
                    Label {
                        Text(verbatim: tag.name)
                    } icon: {
                        if let dot = Self.dotImage(
                            hex: tag.color, colorScheme: colorScheme, displayScale: displayScale,
                            dynamicTypeSize: dynamicTypeSize)
                        {
                            Image(uiImage: dot)
                                .accessibilityHidden(true)
                        }
                    }
                }
            }
        } label: {
            // The title names this menu where it is a submenu; a toolbar item draws the symbol alone.
            Label("Filter", systemImage: "line.3.horizontal.decrease")
        }
        .accessibilityLabel(Text("Filter"))
        .accessibilityValue(Text(verbatim: Self.selectedNames(selection, in: tags).joined(separator: ", ")))
        .disabled(tags.isEmpty)
    }

    private func binding(for id: Int64) -> Binding<Bool> {
        Binding(
            get: { selection.contains(id) },
            set: { isOn in
                if isOn { selection.insert(id) } else { selection.remove(id) }
            })
    }

    // A menu ignores a symbol's foreground style, so it needs the dot as an image that keeps its colors.
    static func dotImage(
        hex: String?, colorScheme: ColorScheme, displayScale: CGFloat, dynamicTypeSize: DynamicTypeSize
    ) -> UIImage? {
        let renderer = ImageRenderer(
            content: TagDot(hex: hex)
                .environment(\.colorScheme, colorScheme)
                .environment(\.dynamicTypeSize, dynamicTypeSize))
        renderer.scale = displayScale
        return renderer.uiImage?.withRenderingMode(.alwaysOriginal)
    }

    static func pruned(_ selection: Set<Int64>, to tags: [PrayerTagRecord]) -> Set<Int64> {
        selection.intersection(tags.map(\.id))
    }

    static func selectedNames(_ selection: Set<Int64>, in tags: [PrayerTagRecord]) -> [String] {
        tags.filter { selection.contains($0.id) }.map(\.name)
    }
}
