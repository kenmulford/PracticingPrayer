import SwiftUI

/// The sizes of the Welcome sheet, which has less room beside a Duo's fold.
nonisolated struct WelcomeMetrics: Equatable, Sendable {
    let iconSide: CGFloat
    let titleFont: Font
    /// Nil leaves the width to the system.
    let maxSheetWidth: CGFloat?

    static func pick(isBesideFold: Bool) -> WelcomeMetrics {
        isBesideFold
            ? WelcomeMetrics(iconSide: 80, titleFont: .title.bold(), maxSheetWidth: 440)
            : WelcomeMetrics(iconSide: 96, titleFont: .largeTitle.bold(), maxSheetWidth: nil)
    }
}

struct WelcomeSheet: View {
    let getStarted: () -> Void
    let skip: () -> Void
    @Environment(\.isTrailingFoldSheet) private var isTrailingFoldSheet

    var body: some View {
        let metrics = WelcomeMetrics.pick(isBesideFold: isTrailingFoldSheet)
        ScrollView {
            VStack(spacing: 24) {
                VStack(spacing: 18) {
                    Image("WelcomeIcon")
                        .resizable()
                        .scaledToFit()
                        .frame(width: metrics.iconSide, height: metrics.iconSide)
                        .clipShape(RoundedRectangle(cornerRadius: metrics.iconSide * 22 / 96, style: .continuous))
                        .accessibilityHidden(true)
                    Text("Welcome to Practicing Prayer")
                        .font(metrics.titleFont)
                        .multilineTextAlignment(.center)
                        .accessibilityAddTraits(.isHeader)
                }
                .padding(.bottom, 10)
                WelcomeRow(message: "Let's set up your first prayer card.", systemImage: "rectangle.stack.badge.plus")
                WelcomeRow(message: "Got a shared prayer? Tap the link again to open it here.", systemImage: "link")
            }
            .padding(.horizontal, 28)
            .padding(.top, 44)
            .frame(maxWidth: 600)
            .frame(maxWidth: .infinity)
        }
        .bottomFade { buttons }
        .pageColor()
        .presentationSizing(WelcomeSizing(maxWidth: metrics.maxSheetWidth))
        .interactiveDismissDisabled()
    }

    private var buttons: some View {
        VStack(spacing: 6) {
            Button(action: getStarted) {
                Text("Get Started")
                    .prominentLabel()
                    .frame(maxWidth: .infinity)
            }
            .buttonStyle(.glassProminent)
            .controlSize(.large)
            Button(action: skip) {
                // Bold because the light accent measures 4.40:1 on the page color.
                Text("Skip Tour")
                    .bold()
                    .foregroundStyle(.tint)
                    .frame(minWidth: 44, minHeight: 44)
                    .contentShape(.rect)
            }
            .buttonStyle(.plain)
        }
    }
}

private struct WelcomeRow: View {
    let message: LocalizedStringResource
    let systemImage: String

    var body: some View {
        HStack(spacing: 16) {
            WelcomeRowSymbol(systemImage: systemImage)
                // The words need the width at the largest text sizes.
                .dynamicTypeSize(...DynamicTypeSize.accessibility1)
            Text(message)
                .frame(maxWidth: .infinity, alignment: .leading)
        }
    }
}

private struct WelcomeRowSymbol: View {
    let systemImage: String
    // The two symbols differ in width, and the messages share one leading edge.
    @ScaledMetric(relativeTo: .title) private var width = 40

    var body: some View {
        Image(systemName: systemImage)
            .font(.title)
            .foregroundStyle(.tint)
            .frame(width: width)
            .accessibilityHidden(true)
    }
}

// The system makes a trailing sheet on a flat Duo wider than its half, so the width is capped there.
private struct WelcomeSizing: PresentationSizing {
    let maxWidth: CGFloat?

    func proposedSize(for root: PresentationSizingRoot, context: PresentationSizingContext) -> ProposedViewSize {
        var size = AutomaticPresentationSizing.automatic.proposedSize(for: root, context: context)
        if let maxWidth { size.width = min(size.width ?? maxWidth, maxWidth) }
        return size
    }
}
