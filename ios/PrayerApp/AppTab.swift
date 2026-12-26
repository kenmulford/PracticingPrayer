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
enum TagsRoute: Hashable { case tagPrayers(id: Int64), prayer(id: Int64), card(id: Int64) }
enum SettingsRoute: Hashable { case appSettings, collections, backup, help, about }
