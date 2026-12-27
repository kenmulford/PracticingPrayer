import SwiftUI

extension View {
    /// For a name typed into a field with a vertical axis, which wraps but must stay one line of text. Return ends
    /// editing as it does in a one-line field, and pasted line breaks become spaces.
    func nameField(_ text: Binding<String>) -> some View {
        modifier(NameFieldEditing(text: text))
    }
}

private extension UIResponder {
    // Sent with no target, so it reaches whichever field is being typed in.
    @objc func moveCaretToEnd() {
        guard let input = self as? any UITextInput else { return }
        input.selectedTextRange = input.textRange(from: input.endOfDocument, to: input.endOfDocument)
    }
}

private struct NameFieldEditing: ViewModifier {
    @Binding var text: String
    @FocusState private var isFocused: Bool

    func body(content: Content) -> some View {
        content
            .focused($isFocused)
            // The tap that focuses a field with a vertical axis leaves the caret at the start of the text, where a
            // one-line field puts it at the end. A later tap places it where the person tapped.
            .onChange(of: isFocused) {
                guard isFocused else { return }
                Task {
                    UIApplication.shared.sendAction(#selector(UIResponder.moveCaretToEnd), to: nil, from: nil, for: nil)
                }
            }
            // Only a change is looked at, so opening a record never rewrites its name.
            .onChange(of: text) { old, new in
                let prefix = zip(old, new).prefix { $0 == $1 }.count
                let suffix = zip(old.dropFirst(prefix).reversed(), new.dropFirst(prefix).reversed())
                    .prefix { $0 == $1 }.count
                let inserted = new.dropFirst(prefix).dropLast(suffix)
                guard inserted.contains(where: \.isNewline) else { return }
                // A Return can arrive with the autocorrection it applied, so its break is only the last character.
                let isReturn = inserted.firstIndex(where: \.isNewline) == inserted.indices.last
                let kept: String
                if inserted.count == 1 {
                    // A Return alone may have replaced a selection that has to come back.
                    kept = old
                } else {
                    let typed = isReturn ? String(inserted.dropLast()) : Self.joined(inserted)
                    kept = String(new.prefix(prefix)) + typed + String(new.suffix(suffix))
                }
                // A field with a vertical axis can ignore a value written while it is still reporting its own change.
                Task {
                    text = kept
                    if isReturn { isFocused = false }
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
