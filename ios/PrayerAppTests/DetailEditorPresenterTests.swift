import Testing
@testable import PrayerApp

private final class Log {
    var entries: [String] = []

    func actions(_ page: String) -> DetailPageActions {
        DetailPageActions(
            reload: { self.entries.append("reload \(page)") },
            close: { self.entries.append("close \(page)") })
    }
}

struct DetailEditorPresenterTests {
    @Test func `A result reaches the page the editor was opened from`() {
        let log = Log()
        let presenter = DetailEditorPresenter()

        presenter.open(.editCard(cardId: 5, card: nil), actions: log.actions("first"))
        presenter.closePage()
        presenter.editorDismissed()

        #expect(log.entries == ["close first", "reload first"])
    }

    @Test func `A page rebuilt under the open editor takes over the result`() {
        let log = Log()
        let presenter = DetailEditorPresenter()

        presenter.open(.editPrayer(10), actions: log.actions("first"))
        presenter.pageAppeared(.prayer(10), actions: log.actions("rebuilt"))
        presenter.closePage()
        presenter.editorDismissed()

        #expect(log.entries == ["close rebuilt", "reload rebuilt"])
    }

    @Test func `Another page that appears gets no result`() {
        let log = Log()
        let presenter = DetailEditorPresenter()

        presenter.open(.addPrayer(cardId: 5, card: nil), actions: log.actions("card"))
        presenter.pageAppeared(.card(6), actions: log.actions("other card"))
        presenter.pageAppeared(.prayer(5), actions: log.actions("prayer"))
        presenter.editorDismissed()

        #expect(log.entries == ["reload card"])
    }

    @Test func `A dismissed editor delivers nothing more`() {
        let log = Log()
        let presenter = DetailEditorPresenter()

        presenter.open(.editPrayer(10), actions: log.actions("first"))
        presenter.editorDismissed()
        presenter.pageAppeared(.prayer(10), actions: log.actions("later"))
        presenter.closePage()
        presenter.editorDismissed()

        #expect(log.entries == ["reload first"])
    }

    @Test func `A result reaches the tag page its prayer editor was opened from`() {
        let log = Log()
        let presenter = DetailEditorPresenter()

        presenter.open(.editPrayer(10), from: .tag(3), actions: log.actions("tag"))
        presenter.pageAppeared(.prayer(10), actions: log.actions("prayer"))
        presenter.closePage()
        presenter.editorDismissed()

        #expect(log.entries == ["close tag", "reload tag"])
    }

    @Test func `A tag page rebuilt under Edit Tag takes over the result`() {
        let log = Log()
        let presenter = DetailEditorPresenter()

        presenter.open(.editTag(tagId: 3, tag: nil), actions: log.actions("first"))
        presenter.pageAppeared(.tag(3), actions: log.actions("rebuilt"))
        presenter.editorDismissed()

        #expect(log.entries == ["reload rebuilt"])
    }

    @Test(arguments: [false, true])
    func `A lock takes the sheet of a page it closes only`(closes: Bool) {
        let presenter = DetailEditorPresenter()
        presenter.open(
            .moveCards(CardMove(currentBoxId: nil, select: { _ in })), from: .card(5), actions: Log().actions("card"))
        presenter.onLock(.card(5)) { closes }

        presenter.sessionLocked()

        #expect((presenter.request == nil) == closes)
    }

    @Test func `Each editor asks for its own sheet`() {
        let requests: [DetailEditorRequest] = [
            .editPrayer(5), .addPrayer(cardId: 5, card: nil), .editCard(cardId: 5, card: nil),
            .editTag(tagId: 5, tag: nil), .mergeCards(CardMerge(cards: [], merged: { _ in })),
        ]

        #expect(Set(requests.map(\.id)).count == 5)
        #expect(requests.map(\.page) == [.prayer(5), .card(5), .card(5), .tag(5), .list])
    }

    @Test @MainActor func `A lock takes a merge sheet that names a protected card`() async throws {
        try await withReminders { harness in
            let request = DetailEditorRequest.mergeCards(
                CardMerge(cards: [try harness.card(2), try harness.card(3)], merged: { _ in }))
            let content = ProtectedContent(database: harness.database)
            #expect(!request.namesCard(hiddenBy: content))

            try await harness.database.dbQueue.write { db in
                try db.execute(sql: "UPDATE PrayerCard SET ProtectionMode = 1 WHERE Id = 3")
            }

            #expect(request.namesCard(hiddenBy: content))
        }
    }
}
