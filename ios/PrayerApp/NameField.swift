import SwiftUI

extension View {
    /// For a name typed into a field with a vertical axis, which wraps but must stay one line of text. Return ends
    /// editing as it does in a one-line field, and pasted line breaks become spaces.
    func nameField(_ text: Binding<String>) -> some View {
        modifier(NameFieldEditing(text: text))
    }
}

private struct NameFieldEditing: ViewModifier {
    @Binding var text: String
    @FocusState private var isFocused: Bool

    func body(content: Content) -> some View {
        content
            .focused($isFocused)
            // Only a change is looked at, so opening a record never rewrites its name.
            .onChange(of: text) { old, new in
                let prefix = zip(old, new).prefix { $0 == $1 }.count
                let suffix = zip(old.dropFirst(prefix).reversed(), new.dropFirst(prefix).reversed())
                    .prefix { $0 == $1 }.count
                let inserted = new.dropFirst(prefix).dropLast(suffix)
                guard inserted.contains(where: \.isNewline) else { return }
                if inserted.count == 1 {
                    // A typed Return, which may have replaced a selection that has to come back.
                    text = old
                    isFocused = false
                } else {
                    text = String(new.prefix(prefix)) + Self.joined(inserted) + String(new.suffix(suffix))
                }
            }
    }

    private static func joined(_ inserted: Substring) -> String {
        var result = ""
        var followsBreak = false
        for character in inserted {
            if !character.isNewline {
                result.append(character)
            } else if !followsBreak {
                result.append(" ")
            }
            followsBreak = character.isNewline
        }
        return result
    }
}
