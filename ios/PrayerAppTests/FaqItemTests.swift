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
        ("How do I create a prayer card?",
         "Tap the \"Cards\" tab, tap the plus button, \"Add\", then choose \"New Card\". Inside a collection, tap \"Add Card\" instead. Enter a \"Title\" for a person, topic or place, then tap the checkmark, \"Save\". Tap \"Save and Add Another\" to save it and start another card in the same collection."),
        ("How do I add a prayer?",
         "Open a card and tap \"New Prayer\". Enter a \"Title\" and any \"Details\", then tap the checkmark, \"Save\". Tap \"Save and Add Another\" to save it and add another prayer to the same card."),
        ("What is Quick Add?",
         "Tap \"Quick Add\" on the \"Home\" tab to save a prayer without picking a card first. \"Existing Card\" is already chosen with your \"Quick Add\" card, so enter a \"Title\" and tap the checkmark, \"Save\". To use a different card, tap \"Card\" and choose one, or choose \"New Card\". You can move the prayer later."),
        ("Can I move a prayer to a different card?",
         "Yes. Open the prayer, tap the pencil, \"Edit Prayer\", then tap \"Card\". Pick a card on \"Select Card\", then tap the checkmark, \"Save\"."),
        ("Can I filter Prayer Time by tags?",
         "Yes. On the \"Home\" tab, tap \"Prayer Time\" and choose \"By Tags…\". Select one or more tags, then tap the checkmark, \"Start\". \"By Tags…\" appears once at least one unanswered prayer has a tag."),
        ("How do I set up prayer reminders?",
         "When you add a prayer, or after tapping \"Edit Prayer\" on one, turn on \"Remind Me\". Set \"Repeat\" to \"Never\", \"Daily\", \"Weekly\", \"Monthly\" or \"Yearly\". \"Never\" reminds you once. Choose the \"Time\", and the \"Date\", \"Day\" or \"Day of Month\" if shown, then tap the checkmark, \"Save\"."),
        ("How do I organize prayers with tags?",
         "Tags are labels you can attach to any prayer. On the \"Tags\" tab, tap \"New Tag\", enter a \"Name\", pick a \"Color\", then tap the checkmark, \"Save\". When you add a prayer, or after tapping \"Edit Prayer\" on one, tap \"Tags\" and select the tags you want. On a prayer's page, tap a tag to open that tag's prayers. To edit or delete your tags, use the \"Tags\" tab."),
    ])
    func `Answer reads word for word`(question: String, answer: String) throws {
        let item = try #require(FaqItem.all.first { String(localized: $0.question) == question })
        #expect(String(localized: item.answer) == answer)
    }

    @Test(arguments: ["Add Prayer", "expanded card", "beside a card", "tap \"Save\"", "tap \"Start\""])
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
