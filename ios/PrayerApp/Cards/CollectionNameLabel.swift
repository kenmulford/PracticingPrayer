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
            VStack(alignment: .leading) {
                // The picker keeps the word as its label, so VoiceOver reads it once, with the value.
                Text("Collection")
                    .accessibilityHidden(true)
                Picker(selection: $selection) {
                    choices
                } label: {
                    Text("Collection")
                } currentValueLabel: {
                    value
                        .multilineTextAlignment(.leading)
                        .fixedSize(horizontal: false, vertical: true)
                }
                .labelsHidden()
                .pickerStyle(.menu)
                .lineLimit(nil)
            }
        } else {
            Picker("Collection", selection: $selection) {
                choices
            }
            .pickerStyle(.menu)
        }
    }
}
