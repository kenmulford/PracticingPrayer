import Observation
import SwiftUI
import Testing
import UIKit
@testable import PrayerApp

@MainActor
@Observable
private final class ListState {
    var search = ""
    var text: String?
    var isOpen = true
    var tab = 0

    func show(_ text: String?, for search: String) {
        self.search = search
        self.text = text
    }
}

private struct ListScreen: View {
    let state: ListState
    let announcements: RecordedAnnouncements

    var body: some View {
        Color.clear.announcesResult(state.text, for: state.search, announce: announcements.record)
    }
}

private struct ListTabs: View {
    @Bindable var state: ListState
    let announcements: RecordedAnnouncements

    var body: some View {
        TabView(selection: $state.tab) {
            Tab("List", systemImage: "list.bullet", value: 0) {
                if state.isOpen { ListScreen(state: state, announcements: announcements) }
            }
            Tab("Other", systemImage: "folder", value: 1) { Color.clear }
        }
    }
}

@MainActor
private func withListScreen(_ body: (ListState, RecordedAnnouncements) async throws -> Void) async throws {
    let state = ListState()
    let announcements = RecordedAnnouncements()
    let window = try hostedWindow(UIHostingController(rootView: ListTabs(state: state, announcements: announcements)))
    defer { window.isHidden = true }
    try await partOfTheWait()
    try await body(state, announcements)
}

/// Shorter than the wait before speaking.
private func partOfTheWait() async throws {
    try await Task.sleep(for: .milliseconds(600))
}

/// Longer than the wait, so a message that was coming has come.
private func outlastTheWait() async throws {
    try await Task.sleep(for: .milliseconds(1800))
}

@MainActor
@Suite(.serialized) struct ResultAnnouncementTests {
    @Test func `A list that is not narrowed says nothing`() {
        let text = ResultAnnouncement.text(
            isNarrowed: false, count: 5, unit: .cards, emptyTitle: "No Matching Cards", tagNames: [])
        #expect(text == nil)
    }

    @Test(arguments: [
        (HomeCountUnit.cards, 1, "1 card"), (.cards, 5, "5 cards"), (.prayers, 1, "1 prayer"),
        (.prayers, 4, "4 prayers"),
    ])
    func `Matches are counted in the list's unit`(unit: HomeCountUnit, count: Int, expected: String) {
        let text = ResultAnnouncement.text(
            isNarrowed: true, count: count, unit: unit, emptyTitle: "No Results", tagNames: [])
        #expect(text == expected)
    }

    @Test func `No match says the empty message's title`() {
        let text = ResultAnnouncement.text(
            isNarrowed: true, count: 0, unit: .cards, emptyTitle: "No Matching Cards", tagNames: [])
        #expect(text == "No Matching Cards")
    }

    @Test(arguments: [(5, "5 cards. Filtered by Work, Family"), (0, "No Matching Cards. Filtered by Work, Family")])
    func `The selected tags are named after the result`(count: Int, expected: String) {
        let text = ResultAnnouncement.text(
            isNarrowed: true, count: count, unit: .cards, emptyTitle: "No Matching Cards",
            tagNames: ["Work", "Family"])
        #expect(text == expected)
    }

    @Test func `No selected tag leaves the filter words out`() {
        #expect(ResultAnnouncement.filteredBy([]) == "")
        #expect(ResultAnnouncement.filteredBy(["Work"]) == "Filtered by Work")
    }

    @Test(arguments: [("", "No Results"), ("peace", "No Results for “peace”")])
    func `The search's empty title quotes the search text`(search: String, expected: String) {
        #expect(PageSearchEmptyState.title(for: search) == expected)
    }

    @Test(arguments: [
        ("", true, "No Matching Prayers"), ("  ", true, "No Matching Prayers"),
        ("peace", false, "No Results for “peace”"), ("peace", true, "No Results for “peace”"),
    ])
    func `Prayers' empty title names the tag filter only when it is on alone`(
        search: String, hasTagFilter: Bool, expected: String
    ) {
        #expect(PrayersView.emptyTitle(searchText: search, hasTagFilter: hasTagFilter) == expected)
    }

    @Test func `The result is spoken once, after the wait`() async throws {
        try await withListScreen { state, announcements in
            state.show("5 cards", for: "a")
            try await partOfTheWait()
            #expect(announcements.messages == [])
            try await outlastTheWait()
            #expect(announcements.messages == ["5 cards"])
        }
    }

    @Test func `A change within the wait replaces the message that was waiting`() async throws {
        try await withListScreen { state, announcements in
            state.show("5 cards", for: "a")
            try await partOfTheWait()
            state.show("1 card", for: "ab")
            try await partOfTheWait()
            #expect(announcements.messages == [])
            try await outlastTheWait()
            #expect(announcements.messages == ["1 card"])
        }
    }

    @Test func `A new search or a new result is spoken again`() async throws {
        try await withListScreen { state, announcements in
            state.show("1 card", for: "a")
            try await outlastTheWait()
            state.show("1 card", for: "b")
            try await outlastTheWait()
            state.show("No Results for “b”", for: "b")
            try await outlastTheWait()
            #expect(announcements.messages == ["1 card", "1 card", "No Results for “b”"])
        }
    }

    @Test func `Returning to a tab with nothing changed says nothing`() async throws {
        try await withListScreen { state, announcements in
            state.show("1 card", for: "a")
            try await outlastTheWait()
            state.tab = 1
            try await partOfTheWait()
            state.tab = 0
            try await outlastTheWait()
            #expect(announcements.messages == ["1 card"])
        }
    }

    @Test func `Clearing lets the same search speak again`() async throws {
        try await withListScreen { state, announcements in
            state.show("1 card", for: "a")
            try await outlastTheWait()
            state.show(nil, for: "")
            try await partOfTheWait()
            state.show("1 card", for: "a")
            try await outlastTheWait()
            #expect(announcements.messages == ["1 card", "1 card"])
        }
    }

    @Test func `A result that changes in a background tab is not spoken there`() async throws {
        try await withListScreen { state, announcements in
            state.show("5 cards", for: "a")
            try await partOfTheWait()
            state.tab = 1
            try await outlastTheWait()
            #expect(announcements.messages == [])
            state.show("4 cards", for: "a")
            try await outlastTheWait()
            #expect(announcements.messages == [])
        }
    }

    @Test func `A screen closed before the wait ends is not spoken`() async throws {
        try await withListScreen { state, announcements in
            state.show("5 cards", for: "a")
            try await partOfTheWait()
            state.isOpen = false
            try await outlastTheWait()
            #expect(announcements.messages == [])
        }
    }
}
