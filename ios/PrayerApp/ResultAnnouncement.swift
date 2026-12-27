import SwiftUI

/// What VoiceOver says for a narrowed list. It counts and never names a card, so a masked card stays unnamed.
enum ResultAnnouncement {
    /// Nil when the list is not narrowed, so there is nothing to say.
    static func text(
        isNarrowed: Bool, count: Int, unit: HomeCountUnit, emptyTitle: String, tagNames: [String]
    ) -> String? {
        guard isNarrowed else { return nil }
        let result = count == 0 ? emptyTitle : HomeModel.countText(count, of: unit)
        return tagNames.isEmpty ? result : "\(result). \(filteredBy(tagNames))"
    }

    /// Empty with no names.
    static func filteredBy(_ tagNames: [String]) -> String {
        guard !tagNames.isEmpty else { return "" }
        let names = tagNames.joined(separator: ", ")
        return String(localized: "Filtered by \(names)")
    }
}

extension View {
    /// Speaks `text` a second after it or `search` last changed, and never the same pair twice in a row.
    /// Goes on a screen's root and never on a column, because swapping the columns on a fold would forget
    /// what was said.
    func announcesResult(
        _ text: String?, for search: some Equatable,
        announce: @escaping @MainActor (String) -> Void = HighPriorityAnnouncement.post
    ) -> some View {
        modifier(ResultAnnouncer(key: ResultKey(search: search, text: text), announce: announce))
    }
}

private struct ResultKey<Search: Equatable>: Equatable {
    let search: Search
    let text: String?
}

private struct ResultAnnouncer<Search: Equatable>: ViewModifier {
    let key: ResultKey<Search>
    let announce: @MainActor (String) -> Void
    @State private var spoken: ResultKey<Search>?

    func body(content: Content) -> some View {
        content.task(id: key) {
            guard let text = key.text else {
                spoken = nil
                return
            }
            guard key != spoken else { return }
            try? await Task.sleep(for: .seconds(1))
            guard !Task.isCancelled else { return }
            spoken = key
            announce(text)
        }
    }
}
