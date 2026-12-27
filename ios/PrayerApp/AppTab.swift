import Foundation

enum AppTab: Hashable, CaseIterable {
    case home, cards, prayers, tags, settings
}

extension AppTab {
    var label: LocalizedStringResource {
        switch self {
        case .home: "Home"
        case .cards: "Cards"
        case .prayers: "Prayers"
        case .tags: "Tags"
        case .settings: "Settings"
        }
    }

    var title: LocalizedStringResource {
        switch self {
        case .cards: "Collections"
        default: label
        }
    }

    var systemImage: String {
        switch self {
        case .home: "house"
        case .cards: "rectangle.stack"
        case .prayers: "list.bullet"
        case .tags: "tag"
        case .settings: "gearshape"
        }
    }
}

enum HomeRoute: Hashable {
    case overdue, unanswered, activeCards, answeredOnThisDay
    case prayer(id: Int64), card(id: Int64), tagPrayers(id: Int64)
}
enum CardsRoute: Hashable {
    case card(id: Int64)
    case prayer(id: Int64)
    case tagPrayers(id: Int64)
}
enum PrayersRoute: Hashable { case prayer(id: Int64), card(id: Int64), tagPrayers(id: Int64) }
/// `openedTag` is a tag's page opened over another page. Only the chosen tag's page is `tagPrayers`.
enum TagsRoute: Hashable { case tagPrayers(id: Int64), openedTag(id: Int64), prayer(id: Int64), card(id: Int64) }
enum SettingsRoute: Hashable { case appSettings, collections, backup, help, about }

// A page can ask to close while others cover it, as a card's page does when the app locks.
extension Array where Element: Equatable {
    /// Closes the page that asked and every page over it. A page already gone closes nothing.
    mutating func close(_ page: Element) {
        if last == page {
            removeLast()
        } else if let index = firstIndex(of: page) {
            removeSubrange(index...)
        }
    }

    /// Closes the first matching page and every page over it.
    mutating func close(where matches: (Element) -> Bool) {
        if let index = firstIndex(where: matches) { removeSubrange(index...) }
    }

    /// The same for a stack whose first page is held apart in `root`.
    mutating func close(_ page: Element, under root: inout Element?) {
        if last != page, root == page {
            root = nil
            removeAll()
        } else {
            close(page)
        }
    }
}
