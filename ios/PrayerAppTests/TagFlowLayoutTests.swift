import SwiftUI
import Testing
@testable import PrayerApp

@MainActor
@Suite struct TagFlowLayoutTests {
    private let sizes = [
        CGSize(width: 100, height: 44), CGSize(width: 80, height: 44), CGSize(width: 90, height: 44),
    ]

    @Test func `A tag that does not fit starts a new line`() {
        let result = TagFlowLayout.arrange(
            sizes: sizes, width: 200, spacing: 8, lineSpacing: 0, isOnePerLine: false)

        #expect(result.origins == [CGPoint(x: 0, y: 0), CGPoint(x: 108, y: 0), CGPoint(x: 0, y: 44)])
        #expect(result.size == CGSize(width: 188, height: 88))
    }

    @Test func `Lines of pills taller than 44 pt are 8 pt apart`() {
        let result = TagFlowLayout.arrange(
            sizes: [CGSize(width: 150, height: 80), CGSize(width: 150, height: 80)], width: 200, spacing: 8,
            lineSpacing: 0, isOnePerLine: false)

        #expect(result.origins == [CGPoint(x: 0, y: 0), CGPoint(x: 0, y: 88)])
        #expect(result.size == CGSize(width: 150, height: 168))
    }

    @Test func `A tag that ends at the row's edge stays on its line`() {
        let result = TagFlowLayout.arrange(
            sizes: sizes, width: 188, spacing: 8, lineSpacing: 0, isOnePerLine: false)

        #expect(result.origins == [CGPoint(x: 0, y: 0), CGPoint(x: 108, y: 0), CGPoint(x: 0, y: 44)])
    }

    @Test func `One tag per line puts each tag under the one before`() {
        let result = TagFlowLayout.arrange(
            sizes: sizes, width: 1000, spacing: 8, lineSpacing: 8, isOnePerLine: true)

        #expect(result.origins == [CGPoint(x: 0, y: 0), CGPoint(x: 0, y: 52), CGPoint(x: 0, y: 104)])
        #expect(result.size == CGSize(width: 100, height: 148))
    }

    @Test func `A name wider than the row grows in height within the row's width`() {
        func size(_ name: String) -> CGSize {
            UIHostingController(rootView: TagFlowLayout { Text(verbatim: name) })
                .sizeThatFits(in: CGSize(width: 200, height: 10_000))
        }

        let short = size("Family")
        let long = size("Missionaries serving far from home in places that are hard to reach")

        #expect(long.width <= 200)
        #expect(long.height >= short.height * 2)
    }
}
