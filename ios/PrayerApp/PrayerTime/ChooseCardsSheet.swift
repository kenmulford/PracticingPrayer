import PrayerKit
import SwiftUI

struct ChooseCardsSheet: View {
    let launcher: PrayerTimeLauncher
    let onStart: (PrayerTimeScope) -> Void

    @Environment(\.dismiss) private var dismiss
    @State private var searchText = ""
    @State private var loader = ScopeLoader<[PrayerTimeSection]>()
    @State private var selected = Set<Int64>()

    init(launcher: PrayerTimeLauncher, onStart: @escaping (PrayerTimeScope) -> Void) {
        self.launcher = launcher
        self.onStart = onStart
    }

    static func subtitle(forSelected count: Int) -> String {
        count == 0 ? "" : String(localized: "\(count) selected")
    }

    var body: some View {
        NavigationStack {
            ScopeLoadView(loader: loader, retry: { Task { await load() } }) { list($0) }
            .pageColor()
            .navigationTitle("Choose Cards")
            .pageSubtitle(Self.subtitle(forSelected: selected.count))
            .navigationBarTitleDisplayMode(.inline)
            .searchable(text: $searchText, prompt: "Search Cards")
            // Search otherwise hides the navigation bar on iPhone Duo, and the selected count with it.
            .searchPresentationToolbarBehavior(.avoidHidingContent)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button(role: .close) { dismiss() }
                        .accessibilityIdentifier("PrayerTimeScope_Cancel")
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button(role: .confirm) { onStart(.cards(selected)) } label: { ConfirmSymbol() }
                        .accessibilityLabel("Start")
                        .disabled(selected.isEmpty)
                        .accessibilityIdentifier("PrayerTimeScope_Start")
                }
            }
            .task(id: searchText) { await load() }
        }
    }

    private func list(_ sections: [PrayerTimeSection]) -> some View {
        List(selection: $selected) {
            ForEach(sections, id: \.boxId) { section in
                Section {
                    ForEach(section.cards, id: \.card.id) { item in
                        HStack {
                            Text(item.card.title)
                                .primaryRowStyle()
                            Spacer()
                            Text(item.activePrayerCount ?? 0, format: .number)
                                .secondaryRowStyle()
                                .monospacedDigit()
                                .accessibilityLabel(TagRow.countText(item.activePrayerCount ?? 0))
                        }
                        .accessibilityElement(children: .combine)
                    }
                } header: {
                    Group {
                        if section.boxId == 0 {
                            Text("Loose Cards")
                        } else {
                            Text(section.box?.name ?? "")
                        }
                    }
                    .foregroundStyle(.secondaryText)
                }
            }
        }
        .environment(\.editMode, .constant(.active))
        .accessibilityIdentifier("PrayerTimeScope_CardsList")
        .overlay {
            if sections.isEmpty, !searchText.isEmpty {
                PageSearchEmptyState(text: searchText)
            } else if sections.isEmpty {
                ContentUnavailableView("No Cards", systemImage: "rectangle.stack")
            }
        }
    }

    private func load() async {
        let launcher = launcher
        let search = searchText
        await loader.load { try launcher.eligibleCards(search: search) }
    }
}
