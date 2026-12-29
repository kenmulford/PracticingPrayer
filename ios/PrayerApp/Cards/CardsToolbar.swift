import PrayerKit
import SwiftUI

struct CardsSelectState {
    let isSelecting: Bool
    let canSelect: Bool
    let hasSelection: Bool
    let hasMutable: Bool
    let canMerge: Bool
    let isWorking: Bool
    let start: () -> Void
    let done: () -> Void
    let moveTo: () -> Void
    let merge: () -> Void
    let archive: () -> Void
    let delete: () -> Void
}

struct CardsToolbar: ToolbarContent {
    let tags: [PrayerTagRecord]
    @Binding var selectedTagIds: Set<Int64>
    let addCard: () -> Void
    let addCollection: () -> Void
    let isUnlocked: Bool
    let toggleConfidential: () -> Void

    var body: some ToolbarContent {
        if #available(iOS 27, *) {
            ToolbarItemGroup(placement: .topBarTrailing) {
                filterMenu
                confidentialButton
            }
            .visibilityPriority(.high)
            ToolbarItem(placement: .topBarPinnedTrailing) { addMenu }
        } else {
            ToolbarItemGroup(placement: .topBarTrailing) { filterMenu }
            ToolbarItem(placement: .topBarTrailing) { confidentialButton }
            ToolbarItem(placement: .topBarTrailing) { addMenu }
        }
    }

    private var filterMenu: some View {
        TagFilterMenu(tags: tags, selection: $selectedTagIds)
    }

    private var confidentialButton: some View {
        ConfidentialButton(isUnlocked: isUnlocked, toggle: toggleConfidential)
    }

    private var addMenu: some View {
        Menu("Add", systemImage: "plus") {
            Button("New Card", systemImage: "rectangle.stack.badge.plus", action: addCard)
            Button("New Collection", systemImage: "folder.badge.plus", action: addCollection)
        }
        .accessibilityIdentifier("Cards_Add")
    }
}

/// The praying hands alone in a bar, with the title kept for VoiceOver and the overflow menu.
struct PrayingHandsBarButton: View {
    let title: LocalizedStringKey
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Label {
                Text(title)
            } icon: {
                // A bar draws the title of a symbol named from the asset catalog, but draws this image.
                Image(uiImage: UIImage(resource: .prayingHands))
            }
        }
    }
}

struct ConfidentialButton: View {
    let isUnlocked: Bool
    let toggle: () -> Void

    var body: some View {
        if isUnlocked {
            Button("Hide Confidential", systemImage: "lock.open", action: toggle)
        } else {
            Button("Show Confidential", systemImage: "lock", action: toggle)
        }
    }
}

/// What More offers in a person's own collection, beside Select Cards.
struct CollectionMenuState {
    /// Nil until the collection loads, which disables both items.
    let box: CardBoxRecord?
    let edit: (CardBoxRecord) -> Void
    let delete: (CardBoxRecord) -> Void
}

struct CollectionCardsToolbar: ToolbarContent {
    let canPray: Bool
    let pray: () -> Void
    let addCard: () -> Void
    /// Nil for Loose Cards and system collections, which get a Select Cards button in place of More.
    let menu: CollectionMenuState?
    let select: CardsSelectState

    var body: some ToolbarContent {
        if select.isSelecting {
            doneItem
            if #available(iOS 27, *) {
                ToolbarItemGroup(placement: .bottomBar) { bulkButtons }
                    .visibilityPriority(.high)
            } else {
                ToolbarItemGroup(placement: .bottomBar) { bulkButtons }
            }
        } else if #available(iOS 27, *) {
            ToolbarItemGroup(placement: .topBarTrailing) {
                prayButton
                if menu == nil { selectButton }
            }
            .visibilityPriority(.high)
            ToolbarItem(placement: .topBarPinnedTrailing) { addButton }
            if let menu {
                ToolbarOverflowMenu { collectionItems(menu) }
            }
        } else {
            ToolbarItem(placement: .topBarTrailing) { prayButton }
            ToolbarItem(placement: .topBarTrailing) { moreItem }
            ToolbarItem(placement: .topBarTrailing) { addButton }
        }
    }

    private var doneItem: some ToolbarContent {
        ToolbarItem(placement: .confirmationAction) {
            Button(role: .confirm, action: select.done) {
                if select.isWorking {
                    Text("Done")
                } else {
                    Text("Done").prominentLabel()
                }
            }
            .disabled(select.isWorking)
        }
    }

    @ViewBuilder
    private var bulkButtons: some View {
        Button("Move To…", action: select.moveTo)
            .disabled(!select.hasSelection || select.isWorking)
        Button("Merge…", action: select.merge)
            .disabled(!select.canMerge || select.isWorking)
        Button("Archive", action: select.archive)
            .disabled(!select.hasMutable || select.isWorking)
        Button("Delete", role: .destructive, action: select.delete)
            .disabled(!select.hasMutable || select.isWorking)
    }

    private var prayButton: some View {
        PrayingHandsBarButton(title: "Pray", action: pray)
            .disabled(!canPray)
    }

    @ViewBuilder
    private var moreItem: some View {
        if let menu {
            Menu("More", systemImage: "ellipsis") { collectionItems(menu) }
        } else {
            selectButton
        }
    }

    @ViewBuilder
    private func collectionItems(_ menu: CollectionMenuState) -> some View {
        selectButton
        Button("Edit Collection", systemImage: "pencil") {
            if let box = menu.box { menu.edit(box) }
        }
        .disabled(menu.box == nil)
        Button("Delete Collection…", systemImage: "trash", role: .destructive) {
            if let box = menu.box { menu.delete(box) }
        }
        .disabled(menu.box == nil)
    }

    private var selectButton: some View {
        Button("Select Cards", systemImage: "checkmark.circle", action: select.start)
            .disabled(!select.canSelect)
    }

    private var addButton: some View {
        Button(action: addCard) {
            Label("Add Card", systemImage: "plus")
        }
    }
}
