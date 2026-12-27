import PrayerKit
import SwiftUI
import Testing
@testable import PrayerApp

private func tag(_ id: Int64, _ name: String) -> PrayerTagRecord {
    PrayerTagRecord(id: id, name: name, color: nil, isSystem: false, createdAtTicks: 0, updatedAtTicks: 0)
}

struct TagFilterMenuTests {
    @Test func prunedDropsDeletedTag() {
        #expect(TagFilterMenu.pruned([1, 9], to: [tag(1, "Work")]) == [1])
    }

    @Test func selectedNamesFollowMenuOrder() {
        let tags = [tag(3, "Work"), tag(2, "Family")]
        #expect(TagFilterMenu.selectedNames([2, 3], in: tags) == ["Work", "Family"])
    }

    @Test func tagColorFallsBackForNilAndInvalidHex() {
        let fallback = Color(hex: UserColorStore.defaultPaletteHexValues[0])
        #expect(Color.tag(nil) == fallback)
        #expect(Color.tag("zz") == fallback)
    }

    @Test func `Menu dot keeps its own colors`() throws {
        let image = try #require(TagFilterMenu.dotImage(
            hex: "#1E7870", colorScheme: .dark, displayScale: 3, dynamicTypeSize: .large))
        #expect(image.renderingMode == .alwaysOriginal)
    }

    @Test func `Menu dot grows with the text size`() throws {
        let sizes = try [DynamicTypeSize.large, .accessibility5].map { size in
            try #require(TagFilterMenu.dotImage(
                hex: nil, colorScheme: .light, displayScale: 2, dynamicTypeSize: size)).size.width
        }
        #expect(sizes[0] == 14)
        #expect(sizes[1] > sizes[0])
    }
}
