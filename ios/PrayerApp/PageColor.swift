import SwiftUI

extension View {
    // Goes on a screen's, column's or sheet's own root and never on a container of screens, because the
    // hidden scroll background reaches every scrollable view inside, the Prayer Time cover included.
    func pageColor() -> some View {
        scrollContentBackground(.hidden)
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .pageBackdrop()
    }

    // A background view that ignores the safe area reaches behind the keyboard, which a shape style's
    // `ignoresSafeAreaEdges` leaves undrawn.
    func pageBackdrop(_ color: Color = .pageBackground) -> some View {
        background { color.ignoresSafeArea() }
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
            .listRowBackground(PaperRowBackground(isSelected: isSelected))
    }

    /// A row's main text, where the list fills a chosen row with the accent and not with paper.
    func primaryRowStyle() -> some View {
        modifier(RowTextStyle(color: .primary))
    }

    /// Goes on a menu picker in a form, whose value the system draws in a gray that is too faint on a white row.
    /// A tint is what reaches that text, and a foreground style does not.
    func pickerValueColor() -> some View {
        tint(.secondaryText)
    }

    /// Secondary text in a row, on card paper or straight on the page color.
    func secondaryRowStyle() -> some View {
        modifier(RowTextStyle(color: .secondaryText))
    }
}

/// Whether a chosen card or row also takes an accent border, for a reader who can't rely on its tint.
nonisolated func showsChosenBorder(
    isSelected: Bool, differentiateWithoutColor: Bool, contrast: ColorSchemeContrast
) -> Bool {
    isSelected && (differentiateWithoutColor || contrast == .increased)
}

private struct PaperRowBackground: View {
    let isSelected: Bool
    @Environment(\.accessibilityDifferentiateWithoutColor) private var differentiateWithoutColor
    @Environment(\.colorSchemeContrast) private var contrast

    var body: some View {
        (isSelected ? Color.selectedPaper : Color.cardPaper)
            .overlay {
                if showsChosenBorder(
                    isSelected: isSelected, differentiateWithoutColor: differentiateWithoutColor, contrast: contrast)
                {
                    ChosenRowBorder()
                        .accessibilityHidden(true)
                }
            }
    }
}

// The row's corners differ by its place in its group. `ConcentricRectangle` does not find them from a row's
// background, so the border takes them from the list cell.
private struct ChosenRowBorder: UIViewRepresentable {
    func makeUIView(context: Context) -> ChosenRowBorderView { ChosenRowBorderView() }

    func updateUIView(_ view: ChosenRowBorderView, context: Context) {}
}

private final class ChosenRowBorderView: UIView {
    override func didMoveToWindow() {
        super.didMoveToWindow()
        setNeedsLayout()
    }

    // UIKit calls this again when a radius or a trait read here changes.
    override func layoutSubviews() {
        super.layoutSubviews()
        let cell = sequence(first: self as UIView, next: \.superview).lazy
            .compactMap { $0 as? UICollectionViewCell }.first
        guard let cell else { return }
        cornerConfiguration = .corners(
            topLeftRadius: .fixed(cell.effectiveRadius(corner: .topLeft)),
            topRightRadius: .fixed(cell.effectiveRadius(corner: .topRight)),
            bottomLeftRadius: .fixed(cell.effectiveRadius(corner: .bottomLeft)),
            bottomRightRadius: .fixed(cell.effectiveRadius(corner: .bottomRight)))
        layer.borderWidth = 2
        layer.borderColor = UIColor(resource: .accent).resolvedColor(with: traitCollection).cgColor
    }
}

private struct RowTextStyle: ViewModifier {
    let color: Color
    @Environment(\.backgroundProminence) private var prominence

    func body(content: Content) -> some View {
        // A selected row is filled with the accent, where the system's own text colors are too faint to read.
        content.foregroundStyle(prominence == .increased ? Color.onAccent : color)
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

/// The filled Pray button pinned below a list.
struct PrayButton: View {
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Label("Pray", image: .prayingHands)
                // The custom symbol vanishes from a button at accessibility sizes without this.
                .imageScale(.medium)
                .bold()
                .frame(maxWidth: .infinity)
                .prominentLabel()
        }
        .buttonStyle(.glassProminent)
        .controlSize(.large)
        .dynamicTypeSize(...DynamicTypeSize.accessibility1)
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
