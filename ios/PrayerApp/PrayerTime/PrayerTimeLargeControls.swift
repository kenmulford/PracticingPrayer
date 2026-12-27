import SwiftUI

/// The lower side of a half folded Duo held tall: the bar's controls as large buttons.
struct PrayerTimeLargeControls: View {
    let controls: [PrayerSession.BarControl]
    let isFirst: Bool
    let isPaused: Bool
    let previous: () -> Void
    let pauseResume: () -> Void
    let next: () -> Void
    var focus: AccessibilityFocusState<PrayerCardFocus?>.Binding?

    var body: some View {
        HStack(spacing: 16) {
            Button(action: previous) {
                words("Previous", symbol: "chevron.left", symbolLeads: true)
            }
            .buttonStyle(.glass)
            .disabled(isFirst)
            .accessibilityLabel("Previous")
            .prayerCardFocus(focus, equals: .previous)
            .frame(maxWidth: 290)
            if controls.contains(.pauseResume) {
                Button(action: pauseResume) {
                    words(isPaused ? "Resume" : "Pause", symbol: isPaused ? "play.fill" : "pause.fill", symbolLeads: true)
                }
                .buttonStyle(.glass)
                .accessibilityLabel(isPaused ? "Resume" : "Pause")
                .accessibilityIdentifier("PrayerSession_PauseResume")
                .prayerCardFocus(focus, equals: .pauseResume)
                .frame(maxWidth: 290)
            }
            Button(action: next) {
                words("Next", symbol: "chevron.right", symbolLeads: false)
                    .prominentLabel()
            }
            .buttonStyle(.glassProminent)
            .accessibilityLabel("Next")
            .prayerCardFocus(focus, equals: .next)
            .frame(maxWidth: 290)
        }
        .buttonBorderShape(.capsule)
        .padding(.horizontal, 16)
    }

    // The buttons keep their size, so a word that does not fit beside its symbol goes under it.
    private func words(_ title: LocalizedStringKey, symbol: String, symbolLeads: Bool) -> some View {
        ViewThatFits(in: .horizontal) {
            HStack(spacing: 12) {
                if symbolLeads { Image(systemName: symbol) }
                Text(title)
                if !symbolLeads { Image(systemName: symbol) }
            }
            VStack(spacing: 4) {
                Image(systemName: symbol)
                Text(title)
            }
        }
        .font(.title.weight(.semibold))
        .lineLimit(1)
        .minimumScaleFactor(0.5)
        // Larger text would not fit the 120 pt height.
        .dynamicTypeSize(...DynamicTypeSize.accessibility2)
        .accessibilityShowsLargeContentViewer()
        // The glass button style adds the rest of the 120 pt.
        .frame(maxWidth: .infinity, minHeight: 106, maxHeight: 106)
    }
}
