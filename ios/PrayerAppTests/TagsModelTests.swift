import Foundation
import PrayerKit
import Testing
@testable import PrayerApp

private let fixtureURL = URL(fileURLWithPath: #filePath)
    .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    .appendingPathComponent("contracts/db/long-upgraded.db")

@MainActor
private func withModel(
    announce: @escaping @MainActor (String) -> Void = { _ in },
    _ body: (TagsModel, TagStore) async throws -> Void
) async throws {
    let copy = FileManager.default.temporaryDirectory
        .appendingPathComponent("TagsModelTests-\(UUID().uuidString).db")
    try FileManager.default.copyItem(at: fixtureURL, to: copy)
    defer {
        for suffix in ["", "-journal", "-wal", "-shm"] {
            try? FileManager.default.removeItem(atPath: copy.path + suffix)
        }
    }
    let database = try PrayerDatabase(path: copy.path)
    defer { try? database.close() }
    let store = TagStore(database: database)
    try store.seedSystemTags(now: .now)
    let model = TagsModel(database: database, announce: announce)
    try await body(model, store)
}

@MainActor
@Suite struct TagsModelTests {
    private func summaries(_ model: TagsModel) throws -> [TagSummary] {
        try #require(model.load).get()
    }

    @Test func reloadOrdersSystemTagFirst() async throws {
        try await withModel { model, store in
            _ = try store.createTag(name: "Zeta TagsModelTests", color: "#112233", now: .now)
            _ = try store.createTag(name: "Alpha TagsModelTests", color: "#112233", now: .now)
            model.reload()
            let list = try summaries(model)
            #expect(list.first?.tag.isSystem == true)
            let names = list.map(\.tag.name)
            let alpha = try #require(names.firstIndex(of: "Alpha TagsModelTests"))
            let zeta = try #require(names.firstIndex(of: "Zeta TagsModelTests"))
            #expect(alpha < zeta)
        }
    }

    @Test func confirmDeleteRemovesTag() async throws {
        try await withModel { model, store in
            let tag = try store.createTag(name: "Doomed TagsModelTests", color: "#112233", now: .now)
            model.reload()
            model.pendingDelete = tag
            #expect(model.confirmDelete())
            #expect(model.summary(id: tag.id) == nil)
            #expect(model.pendingDelete == nil)
        }
    }

    @Test func `Deleting a tag from the list announces it`() async throws {
        let announced = RecordedAnnouncements()
        try await withModel(announce: announced.record) { model, store in
            model.pendingDelete = try store.createTag(name: "Announced TagsModelTests", color: "#112233", now: .now)
            #expect(model.confirmDelete())
            #expect(announced.messages == ["Tag deleted"])
        }
    }

    @Test func confirmDeleteSystemTagKeepsRowAndSetsError() async throws {
        let announced = RecordedAnnouncements()
        try await withModel(announce: announced.record) { model, _ in
            model.reload()
            let system = try #require(try summaries(model).first { $0.tag.isSystem == true }).tag
            model.pendingDelete = system
            #expect(!model.confirmDelete())
            #expect(model.errorMessage != nil)
            #expect(model.summary(id: system.id) != nil)
            #expect(announced.messages.isEmpty)
        }
    }

    @Test func `Choosing a tag opens it`() {
        #expect(TagsModel.path([], choosing: .tagPrayers(id: 3)) == [.tagPrayers(id: 3)])
        #expect(TagsModel.chosenTagId(in: [.tagPrayers(id: 3), .prayer(id: 5)]) == 3)
        #expect(TagsModel.chosenTagId(in: []) == nil)
    }

    @Test func `Choosing another tag closes what is open over the last one`() {
        let open: [TagsRoute] = [.tagPrayers(id: 3), .prayer(id: 5)]

        #expect(TagsModel.path(open, choosing: .tagPrayers(id: 4)) == [.tagPrayers(id: 4)])
        #expect(TagsModel.path(open, choosing: nil) == [])
        // The list sets the selection again on a tap on the selected row.
        #expect(TagsModel.path(open, choosing: .tagPrayers(id: 3)) == open)
    }

    @Test func `A prayer opens over the chosen tag`() {
        let chosen: [TagsRoute] = [.tagPrayers(id: 3)]

        #expect(TagsModel.path(chosen, openingOver: [.prayer(id: 5)]) == [.tagPrayers(id: 3), .prayer(id: 5)])
        #expect(TagsModel.path([.tagPrayers(id: 3), .prayer(id: 5)], openingOver: []) == chosen)
        #expect(TagsModel.path([], openingOver: []) == [])
    }

    @Test func `A page that takes the chosen tag away leaves nothing open over it`() {
        #expect(TagsModel.keepingChosenTag([.prayer(id: 5)]) == [])
        #expect(TagsModel.keepingChosenTag([]) == [])
        let open: [TagsRoute] = [.tagPrayers(id: 3), .prayer(id: 5)]
        #expect(TagsModel.keepingChosenTag(open) == open)
    }

    @Test func `Deleting the chosen tag closes it and deleting another does not`() async throws {
        try await withModel { model, store in
            let chosen = try store.createTag(name: "Chosen TagsModelTests", color: "#112233", now: .now)
            let other = try store.createTag(name: "Other TagsModelTests", color: "#112233", now: .now)
            let open: [TagsRoute] = [.tagPrayers(id: chosen.id), .prayer(id: 5)]
            model.reload()

            model.pendingDelete = other
            #expect(model.confirmDelete())
            #expect(TagsModel.path(open, among: model.load) == open)

            model.pendingDelete = chosen
            #expect(model.confirmDelete())
            #expect(TagsModel.path(open, among: model.load) == [])
        }
    }

    @Test func `A list that did not load closes nothing`() {
        let open: [TagsRoute] = [.tagPrayers(id: 3)]

        #expect(TagsModel.path(open, among: nil) == open)
        #expect(TagsModel.path(open, among: .failure(CocoaError(.fileReadUnknown))) == open)
    }

    @Test func `The tags column is 420 pt without a fold`() {
        #expect(TagsColumns.pick(fold: nil) == TagsColumns(leadingWidth: 420, foldMargin: 0))
    }

    // The fold is 40 pt around x 475, and the system's margin is 16 pt, so 4 pt more keeps 20 pt from its middle.
    // Half folded, the system adds 20 pt of its own, and the column takes it back.
    @Test(arguments: [(false, 4.0), (true, -16.0)])
    func `Held wide, the columns meet in the middle of the fold`(isHalfFolded: Bool, margin: CGFloat) {
        let fold = FoldLayout.Fold(frame: CGRect(x: 455, y: 0, width: 40, height: 669), isHalfFolded: isHalfFolded)

        #expect(TagsColumns.pick(fold: fold) == TagsColumns(leadingWidth: 475, foldMargin: margin))
    }

    @Test func canDeleteIsFalseForSystemTag() async throws {
        try await withModel { model, store in
            let tag = try store.createTag(name: "Plain TagsModelTests", color: "#112233", now: .now)
            model.reload()
            let system = try #require(try summaries(model).first { $0.tag.isSystem == true }).tag
            #expect(!TagsModel.canDelete(system))
            #expect(TagsModel.canDelete(tag))
        }
    }
}
