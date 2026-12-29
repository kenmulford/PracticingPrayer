import PrayerKit
import SwiftUI
import Testing
import UIKit
@testable import PrayerApp

private struct PinEntryHost: View {
    let isLocked: Bool
    @FocusState private var focused: Bool

    var body: some View {
        PinEntry(pin: .constant(""), isLocked: isLocked, focused: $focused)
    }
}

/// Sizes are taken at the smallest text size, where a control is at its shortest.
@MainActor
struct TouchTargetTests {
    @Test(arguments: ["Try Again", "New Tag"])
    func `An empty or error state's button is at least 44 by 44 pt`(title: String) {
        let size = smallestSize(of: Button(title) {}.stateButtonStyle().prominentLabel())

        #expect(size.width >= 44 && size.height >= 44, "\(size)")
    }

    @Test func `A kept row's Get Back is at least 44 by 44 pt`() {
        let size = smallestSize(of: GetBackButton(date: "Dec 20, 2026 at 8:14 AM") {})

        #expect(size.width >= 44 && size.height >= 44, "\(size)")
    }

    @Test(arguments: [false, true])
    func `The PIN entry is at least 44 by 44 pt, locked or not`(isLocked: Bool) {
        let size = smallestSize(of: PinEntryHost(isLocked: isLocked))

        #expect(size.width >= 44 && size.height >= 44, "\(size)")
    }

    // The whole page is hosted, because a row's height depends on the order of the modifiers the page puts on it.
    @Test func `The lines of an opened card are at least 44 pt tall`() async throws {
        let path = FileManager.default.temporaryDirectory
            .appendingPathComponent("TouchTargetTests-\(UUID().uuidString).db").path
        defer {
            for suffix in ["", "-journal", "-wal", "-shm"] {
                try? FileManager.default.removeItem(atPath: path + suffix)
            }
        }
        let preferences = AppPreferences(
            defaults: UserDefaults(suiteName: "TouchTargetTests-\(UUID().uuidString)")!)
        let card = try seedCard(at: path, preferences: preferences)
        let services = AppServices(preferences: preferences, databasePath: path)
        await services.open()
        try #require(services.phase == .open)
        let page = NavigationStack {
            CardDetailView(cardId: card, prayerRoute: PrayersRoute.prayer(id:), onChange: {}, onClose: {})
        }
        .detailEditorSheets()
        .environment(services)
        .environment(services.onboarding)
        .environment(\.dynamicTypeSize, .xSmall)
        let window = try hostedWindow(
            UIHostingController(rootView: page), frame: CGRect(x: 0, y: 0, width: 440, height: 956),
            sizeClass: .compact)
        defer { window.isHidden = true }

        // The card's section is its header, the one active prayer and the "1 Answered" line.
        var found: (list: UICollectionView, section: Int)?
        for _ in 0..<100 where found == nil {
            try await Task.sleep(for: .milliseconds(20))
            found = views(UICollectionView.self, in: window).lazy.compactMap { list in
                (0..<list.numberOfSections).first { list.numberOfItems(inSection: $0) == 3 }.map { (list, $0) }
            }.first
        }
        try await Task.sleep(for: .milliseconds(500))
        window.layoutIfNeeded()
        let (list, section) = try #require(found)

        for item in 1...2 {
            let row = try #require(list.layoutAttributesForItem(at: IndexPath(item: item, section: section)))
            #expect(row.frame.height >= 44, "line \(item) is \(row.frame.height) pt")
        }
    }

    private func smallestSize(of view: some View) -> CGSize {
        UIHostingController(rootView: view.environment(\.dynamicTypeSize, .xSmall))
            .sizeThatFits(in: CGSize(width: 1000, height: 1000))
    }

    private func seedCard(at path: String, preferences: AppPreferences) throws -> Int64 {
        let database = try PrayerDatabase.openOrCreate(path: path)
        defer { try? database.close() }
        try SchemaUpkeep.runAtLaunch(on: database)
        let card = try CardMutations(database: database, preferences: preferences)
            .create(CardDraft(title: "Card"), now: .now).id
        let prayers = PrayerStore(database: database)
        _ = try prayers.create(PrayerDraft(prayerCardId: card, title: "Active"), now: .now)
        let answered = try prayers.create(PrayerDraft(prayerCardId: card, title: "Done"), now: .now)
        try prayers.markAnswered(id: answered, now: .now)
        return card
    }
}
