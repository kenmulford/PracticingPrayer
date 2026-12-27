import PrayerKit
import SwiftUI

struct ChooseCollectionSheet: View {
    let launcher: PrayerTimeLauncher
    let isSessionUnlocked: Bool
    let onStart: (PrayerTimeScope) -> Void

    @Environment(\.dismiss) private var dismiss
    @State private var loader = ScopeLoader<[PrayerTimeOption]>()
    @State private var selected: Int64?

    init(launcher: PrayerTimeLauncher, isSessionUnlocked: Bool, onStart: @escaping (PrayerTimeScope) -> Void) {
        self.launcher = launcher
        self.isSessionUnlocked = isSessionUnlocked
        self.onStart = onStart
    }

    var body: some View {
        NavigationStack {
            ScopeLoadView(loader: loader, retry: { Task { await load() } }) { options in
                if options.isEmpty {
                    ContentUnavailableView("No Collections", systemImage: "rectangle.stack")
                } else {
                    List(options) { option in
                        ScopeOptionRow(option: option, isSelected: selected == option.id) {
                            selected = option.id
                        }
                    }
                    .accessibilityIdentifier("PrayerTimeScope_CollectionList")
                }
            }
            .pageColor()
            .navigationTitle("By Collection")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button(role: .close) { dismiss() }
                        .accessibilityIdentifier("PrayerTimeScope_Cancel")
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button(role: .confirm) {
                        if let selected { onStart(.collection(selected)) }
                    } label: {
                        ConfirmSymbol()
                    }
                    .accessibilityLabel("Start")
                    .disabled(selected == nil || !loader.isLoaded)
                    .accessibilityIdentifier("PrayerTimeScope_Start")
                }
            }
            // Keyed, because a lock under the open sheet takes Hidden choices away.
            .task(id: isSessionUnlocked) { await load() }
        }
    }

    private func load() async {
        let launcher = launcher
        let isSessionUnlocked = isSessionUnlocked
        await loader.load { try launcher.collectionOptions(isSessionUnlocked: isSessionUnlocked) }
        if case .loaded(let options) = loader.state, !options.contains(where: { $0.id == selected }) {
            selected = nil
        }
    }
}
