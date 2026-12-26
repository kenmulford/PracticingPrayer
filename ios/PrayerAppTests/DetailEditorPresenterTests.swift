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

    @Test func `Each editor asks for its own sheet`() {
        let requests: [DetailEditorRequest] = [
            .editPrayer(5), .addPrayer(cardId: 5, card: nil), .editCard(cardId: 5, card: nil),
        ]

        #expect(Set(requests.map(\.id)).count == 3)
        #expect(requests.map(\.page) == [.prayer(5), .card(5), .card(5)])
    }
}
