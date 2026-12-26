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

    @Test(arguments: [
        ("How do I add a prayer?",
         "Open a card and tap \"New Prayer\". Enter a \"Title\" and any \"Details\", then tap \"Save\". Tap \"Save and Add Another\" to save it and add another prayer to the same card."),
        ("How do I organize prayers with tags?",
         "Tags are labels you can attach to any prayer. On the \"Tags\" tab, tap \"New Tag\", enter a \"Name\", pick a \"Color\", then tap the checkmark, \"Save\". When you add a prayer, or after tapping \"Edit Prayer\" on one, tap \"Tags\" and select the tags you want. On a prayer's page, tap a tag to open that tag's prayers. To edit or delete your tags, use the \"Tags\" tab."),
    ])
    func `Answer reads word for word`(question: String, answer: String) throws {
        let item = try #require(FaqItem.all.first { String(localized: $0.question) == question })
        #expect(String(localized: item.answer) == answer)
    }

    @Test(arguments: ["Add Prayer", "expanded card", "beside a card"])
    func `No answer names a removed control`(phrase: String) {
        for item in FaqItem.all {
            let question = String(localized: item.question)
            let answer = String(localized: item.answer)
            #expect(answer.range(of: phrase, options: .caseInsensitive) == nil, "\(question) says \"\(phrase)\"")
        }
    }

    @Test func `Answers are catalog keys`() throws {
        let catalog = try JSONDecoder().decode(Catalog.self, from: Data(contentsOf: catalogURL))

        for item in FaqItem.all {
            let question = String(localized: item.question)
            #expect(catalog.strings[item.answer.key] != nil, "\(question) has an answer that is not in the catalog")
        }
    }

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
