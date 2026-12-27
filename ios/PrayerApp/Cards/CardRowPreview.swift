import SwiftUI

struct CardRowPreview: View {
    let title: String
    let prayerTitles: [String]

    var body: some View {
        // Whole prayers drop from the end until the rest fits. With none left, the name truncates at a whole line.
        ViewThatFits(in: .vertical) {
            ForEach((0...prayerTitles.count).reversed(), id: \.self) { count in
                VStack(alignment: .leading, spacing: 6) {
                    Text(verbatim: title).font(.headline)
                    ForEach(prayerTitles.prefix(count), id: \.self) { prayer in
                        Text(verbatim: prayer).font(.subheadline).foregroundStyle(.secondaryText)
                    }
                }
            }
        }
        .padding()
    }
}
