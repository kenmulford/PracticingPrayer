import SwiftUI

struct CollectionNameLabel: View {
    let name: String
    let isLocked: Bool

    var body: some View {
        if isLocked {
            Label(name, systemImage: "lock.fill")
                .accessibilityLabel(String(localized: "\(name), locked"))
        } else {
            Text(verbatim: name)
        }
    }
}

/// A menu picker of collections. At accessibility sizes the word sits above the chosen value, which then has the row's
/// whole width and wraps. `value` draws the chosen collection there.
struct CollectionPicker<Choices: View, Value: View>: View {
    @Binding var selection: Int64
    @ViewBuilder let choices: Choices
    @ViewBuilder let value: Value

    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        if dynamicTypeSize.isAccessibilitySize {
            // The menu style's own label is cut once it wraps, so the menu draws the row.
            Menu {
                Picker("Collection", selection: $selection) {
                    choices
                }
                .pickerStyle(.inline)
                .labelsHidden()
            } label: {
                HStack {
                    VStack(alignment: .leading) {
                        Text("Collection")
                            .foregroundStyle(Color.primary)
                        value
                    }
                    .multilineTextAlignment(.leading)
                    Spacer()
                    Image(systemName: "chevron.up.chevron.down")
                        .imageScale(.small)
                        .accessibilityHidden(true)
                }
            }
        } else {
            Picker("Collection", selection: $selection) {
                choices
            }
            .pickerStyle(.menu)
        }
    }
}
