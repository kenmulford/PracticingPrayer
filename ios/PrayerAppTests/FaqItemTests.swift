import Foundation
import Testing
@testable import PrayerApp

private let catalogURL = URL(fileURLWithPath: #filePath)
    .deletingLastPathComponent().deletingLastPathComponent()
    .appendingPathComponent("PrayerApp/Localizable.xcstrings")

@Suite struct FaqItemTests {
    private struct Catalog: Decodable {
        struct Entry: Decodable {}
        let strings: [String: Entry]
    }

    /// Names no screen, so it has no label to quote.
    private static let privacyQuestion = "Is my data private?"

    @Test func `Quoted labels are catalog keys`() throws {
        let catalog = try JSONDecoder().decode(Catalog.self, from: Data(contentsOf: catalogURL))

        for item in FaqItem.all {
            let question = String(localized: item.question)
            let parts = String(localized: item.answer).components(separatedBy: "\"")
            #expect(parts.count % 2 == 1, "\(question) has an unpaired quote")
            let labels = parts.indices.filter { $0 % 2 == 1 }.map { parts[$0] }

            if question != Self.privacyQuestion {
                #expect(!labels.isEmpty, "\(question) quotes no label")
            }
            for label in labels {
                #expect(catalog.strings[label] != nil, "\(question) quotes \"\(label)\", which is not in the catalog")
            }
        }
    }
}
