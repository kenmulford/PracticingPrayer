import SwiftUI

extension View {
    // Goes on a screen's, column's or sheet's own root and never on a container of screens, because the
    // hidden scroll background reaches every scrollable view inside, the Prayer Time cover included.
    func pageColor() -> some View {
        scrollContentBackground(.hidden)
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(.pageBackground, ignoresSafeAreaEdges: .all)
    }

    // The system draws a navigation subtitle in a gray that is too faint on the page color and ignores a
    // style on its text, so toolbar items draw it.
    func pageSubtitle(_ subtitle: String) -> some View {
        navigationSubtitle(subtitle)
            .toolbar {
                if !subtitle.isEmpty {
                    ToolbarItem(placement: .largeSubtitle) {
                        Text(subtitle)
                            .font(.subheadline)
                            .foregroundStyle(.secondaryText)
                            .frame(maxWidth: .infinity, alignment: .leading)
                    }
                    ToolbarItem(placement: .subtitle) {
                        Text(subtitle)
                            .font(.caption)
                            .foregroundStyle(.secondaryText)
                    }
                }
            }
    }

    /// A row of an inset grouped list on card paper. The paper covers the system's highlight, so the row is told
    /// when it is chosen. A chosen row turns unstyled text white, so the row's content states its own colors.
    func paperRow(isSelected: Bool = false) -> some View {
        environment(\.backgroundProminence, .standard)
            .listRowBackground(isSelected ? Color.selectedPaper : Color.cardPaper)
    }

    /// Secondary text in a row, on card paper or straight on the page color.
    func secondaryRowStyle() -> some View {
        modifier(SecondaryRowStyle())
    }
}

private struct SecondaryRowStyle: ViewModifier {
    @Environment(\.backgroundProminence) private var prominence

    func body(content: Content) -> some View {
        // A selected row is filled with the accent, where only the system's own style stays readable.
        content.foregroundStyle(prominence == .increased ? AnyShapeStyle(.secondary) : AnyShapeStyle(.secondaryText))
    }
}

/// A text button that sits straight on the page color.
struct PageActionButton: View {
    let title: LocalizedStringResource
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            // Bold because the light accent measures 4.40:1 on the page color.
            Text(title)
                .bold()
                .frame(minWidth: 44, minHeight: 44)
                .contentShape(.rect)
        }
    }
}

extension View {
    /// The filled button of an empty or error state.
    func stateButtonStyle() -> some View {
        buttonStyle(.borderedProminent)
            // The regular size is shorter than 44 pt.
            .controlSize(.large)
    }
}

// `ContentUnavailableView.search` takes a color for its description only by recoloring its title too.
struct PageSearchEmptyState: View {
    let text: String

    static func title(for text: String) -> String {
        text.isEmpty ? String(localized: "No Results") : String(localized: "No Results for “\(text)”")
    }

    var body: some View {
        ContentUnavailableView {
            Label(Self.title(for: text), systemImage: "magnifyingglass")
        } description: {
            Text("Check the spelling or try a new search.")
                .foregroundStyle(.secondaryText)
        }
    }
}
