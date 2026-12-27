import PrayerKit
import SwiftUI

struct ChooseTagsSheet: View {
    let launcher: PrayerTimeLauncher
    let isSessionUnlocked: Bool
    let onStart: (PrayerTimeScope) -> Void

    @Environment(\.dismiss) private var dismiss
    @State private var loader = ScopeLoader<[PrayerTimeOption]>()
    @State private var selected = Set<Int64>()

    init(launcher: PrayerTimeLauncher, isSessionUnlocked: Bool, onStart: @escaping (PrayerTimeScope) -> Void) {
        self.launcher = launcher
        self.isSessionUnlocked = isSessionUnlocked
        self.onStart = onStart
    }

    var body: some View {
        NavigationStack {
            ScopeLoadView(loader: loader, retry: { Task { await load() } }) { options in
                if options.isEmpty {
                    ContentUnavailableView("No Tags", systemImage: "tag")
                } else {
                    List(options) { option in
                        ScopeOptionRow(option: option, isSelected: selected.contains(option.id)) {
                            if !selected.insert(option.id).inserted { selected.remove(option.id) }
                        }
                    }
                    .accessibilityIdentifier("PrayerTimeScope_TagsList")
                }
            }
            .pageColor()
            .navigationTitle("By Tags")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button(role: .close) { dismiss() }
                        .accessibilityIdentifier("PrayerTimeScope_Cancel")
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button(role: .confirm) { onStart(.tags(selected)) } label: { ConfirmSymbol() }
                        .accessibilityLabel("Start")
                        .disabled(selected.isEmpty || !loader.isLoaded)
                        .accessibilityIdentifier("PrayerTimeScope_Start")
                }
            }
            .task(id: isSessionUnlocked) { await load() }
        }
    }

    private func load() async {
        let launcher = launcher
        let isSessionUnlocked = isSessionUnlocked
        await loader.load { try launcher.tagOptions(isSessionUnlocked: isSessionUnlocked) }
        if case .loaded(let options) = loader.state { selected.formIntersection(options.map(\.id)) }
    }
}

struct ScopeOptionRow: View {
    let option: PrayerTimeOption
    let isSelected: Bool
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack {
                if let color = option.color {
                    TagDot(hex: color)
                }
                if option.isLocked {
                    Image(systemName: "lock.fill")
                        .foregroundStyle(.secondaryText)
                        .accessibilityHidden(true)
                }
                Text(option.name)
                    .foregroundStyle(Color.primary)
                Spacer()
                if !option.isLocked {
                    Text(option.activeCount, format: .number)
                        .foregroundStyle(.secondaryText)
                        .monospacedDigit()
                        .accessibilityLabel(TagRow.countText(option.activeCount))
                }
                if isSelected {
                    Image(systemName: "checkmark")
                        .accessibilityHidden(true)
                }
            }
        }
        .accessibilityElement(children: .combine)
        .accessibilityValue(option.isLocked ? Text("Locked") : Text(verbatim: ""))
        .accessibilityAddTraits(isSelected ? .isSelected : [])
    }
}
