import PrayerKit
import SwiftUI
import Testing
import UIKit
@testable import PrayerApp

private enum Appearance: CaseIterable {
    case light, dark

    var style: UIUserInterfaceStyle { self == .light ? .light : .dark }
    var secondaryText: String { RowColors(style).secondary }
    var primaryText: String { self == .light ? "000000" : "FFFFFF" }
}

private enum EmptyForm: CaseIterable {
    case card, collection, tag, prayer, quickAdd, confirmImport, setPin

    /// How many of its fields are named by a placeholder.
    var fields: Int {
        switch self {
        case .card, .collection, .tag: 1
        case .prayer, .setPin: 2
        case .quickAdd, .confirmImport: 3
        }
    }
}

private struct Editor: View {
    let form: EmptyForm
    let database: PrayerDatabase
    let services: AppServices

    var body: some View {
        switch form {
        case .card:
            CardEditorView(card: nil, database: database, preferences: services.preferences, onFinish: { _ in })
        case .collection:
            CollectionEditorView(database: database, collection: nil, onFinish: {})
        case .tag:
            TagEditorView(database: database, tag: nil)
        case .prayer:
            PrayerEditorView(
                prayerId: nil, database: database, preferences: services.preferences, reminders: services.reminders)
        case .quickAdd:
            // Without the preselected Quick Add card, so Card Title is on screen.
            QuickAddView(database: database, model: QuickAddModel(database: database), title: "Quick Add") {
                EmptyView()
            }
        case .confirmImport:
            ConfirmImportView(
                database: database, payload: .card(title: "", requests: [SharedPrayer(title: "", notes: nil)]),
                cardTitle: "")
        case .setPin:
            SetPinSheet(flow: pinFlow())
        }
    }

    private func pinFlow() -> PinFallbackFlow {
        let store = InMemorySecItemStore()
        return PinFallbackFlow(
            record: PinRecord(store: store),
            tracker: PinAttemptTracker(store: PinAttemptStore(store: store), now: { .now }))
    }
}

/// An image's pixels in sRGB.
private struct Bitmap {
    let scale: CGFloat
    private let width: Int
    private let height: Int
    private let pixels: [UInt8]

    init(_ image: UIImage) throws {
        let source = try #require(image.cgImage)
        self.scale = image.scale
        self.width = source.width
        self.height = source.height
        self.pixels = try rgba(of: source)
    }

    func matches(_ color: String, x: Int, y: Int) -> Bool {
        !points(of: color, in: CGRect(x: x, y: y, width: 1, height: 1)).isEmpty
    }

    /// The smallest rect of pixels around every pixel of `color` within `rect` and outside `skipped`, both in points.
    func bounds(of color: String, in rect: CGRect, skipping skipped: CGRect) -> CGRect? {
        let excluded = skipped.applying(CGAffineTransform(scaleX: scale, y: scale))
        // Matched closer than elsewhere, because the chosen swatch's black edge blends with light paper into a gray
        // that is 3 levels from the gray swatch.
        let found = points(of: color, in: rect.applying(CGAffineTransform(scaleX: scale, y: scale)), tolerance: 1)
            .filter { !excluded.contains($0) }
            .reduce(CGRect.null) { $0.union(CGRect(origin: $1, size: CGSize(width: 1, height: 1))) }
        return found.isNull ? nil : found
    }

    /// Whether any pixel within `rect`, which is in points, is `color`.
    func draws(_ color: String, in rect: CGRect) -> Bool {
        !points(of: color, in: rect.applying(CGAffineTransform(scaleX: scale, y: scale))).isEmpty
    }

    /// The pixels of `color` within `area`, give or take the rounding of a color space change.
    private func points(of color: String, in area: CGRect, tolerance: Int = 3) -> [CGPoint] {
        let area = area.integral.intersection(CGRect(x: 0, y: 0, width: width, height: height))
        guard !area.isNull, let value = Int(color, radix: 16) else { return [] }
        let (red, green, blue) = (value >> 16, value >> 8 & 0xFF, value & 0xFF)
        var found: [CGPoint] = []
        // A plain loop over the buffer, because a debug build takes minutes to scan an image any other way.
        pixels.withUnsafeBufferPointer { pixels in
            var y = Int(area.minY)
            while y < Int(area.maxY) {
                var x = Int(area.minX)
                while x < Int(area.maxX) {
                    let offset = (y &* width &+ x) &* 4
                    if abs(Int(pixels[offset]) &- red) <= tolerance,
                        abs(Int(pixels[offset &+ 1]) &- green) <= tolerance,
                        abs(Int(pixels[offset &+ 2]) &- blue) <= tolerance
                    {
                        found.append(CGPoint(x: x, y: y))
                    }
                    x &+= 1
                }
                y &+= 1
            }
        }
        return found
    }
}

@MainActor
@Suite(.serialized) struct FieldPromptTests {
    @Test(arguments: EmptyForm.allCases, Appearance.allCases)
    fileprivate func `An empty field draws its placeholder in the secondary text color`(
        form: EmptyForm, appearance: Appearance
    ) async throws {
        try await withTemporaryServices(reminderCenter: StubReminderCenter()) { services in
            let window = try await show(
                Editor(form: form, database: services.database, services: services), services, style: appearance.style)
            defer { close(window) }
            // A field with a vertical axis is a text view.
            let fields: [UIView] = views(UITextField.self, in: window) + views(UITextView.self, in: window)
            try #require(fields.count == form.fields)
            let image = try Bitmap(snapshot(window))

            // Each result is read ahead of its `#expect`, which would print every pixel of a failing image.
            for field in fields {
                let frame = field.convert(field.bounds, to: window)
                let isDrawn = image.draws(appearance.secondaryText, in: frame)
                #expect(isDrawn, "\(type(of: field)) at \(frame)")
            }
        }
    }

    // The name fields are the first in their form, ahead of any Details field, which keeps its line breaks.
    @Test(arguments: [(EmptyForm.card, 1), (.collection, 1), (.tag, 1), (.prayer, 1), (.quickAdd, 2)])
    fileprivate func `A name takes no line break, and Return ends editing`(form: EmptyForm, names: Int) async throws {
        try await withTemporaryServices(reminderCenter: StubReminderCenter()) { services in
            let window = try await show(Editor(form: form, database: services.database, services: services), services)
            defer { close(window) }
            let fields = views(UITextView.self, in: window)
                .sorted { $0.convert($0.bounds, to: window).minY < $1.convert($1.bounds, to: window).minY }
                .prefix(names)
            try #require(fields.count == names)

            for field in fields {
                try #require(field.becomeFirstResponder())
                try await pause()
                field.insertText("Ann\r\n\nBo")
                try await pause()
                #expect(field.text == "Ann Bo")
                #expect(field.isFirstResponder)

                field.insertText("\n")
                try await pause()
                #expect(field.text == "Ann Bo")
                #expect(!field.isFirstResponder)
            }
        }
    }

    // An autocorrection can arrive in the same update as the Return that applied it.
    @Test func `A Return that also corrects the last word ends editing`() async throws {
        try await withTemporaryServices(reminderCenter: StubReminderCenter()) { services in
            let window = try await show(
                Editor(form: .collection, database: services.database, services: services), services)
            defer { close(window) }
            let field = try #require(views(UITextView.self, in: window).first)
            try #require(field.becomeFirstResponder())
            try await pause()
            field.insertText("teh")
            try await pause()
            field.selectedRange = NSRange(location: 0, length: 3)

            field.insertText("the\n")
            try await pause()

            #expect(field.text == "the")
            #expect(!field.isFirstResponder)
        }
    }

    @Test(arguments: [PassphraseSheet.Use.protectBackup, .enterPassphrase], Appearance.allCases)
    fileprivate func `Both passphrase fields draw their placeholder in the secondary text color`(
        use: PassphraseSheet.Use, appearance: Appearance
    ) async throws {
        let window = try await show(
            PassphraseSheet(use: use, onConfirm: { _ in }, onClose: {}), style: appearance.style)
        defer { close(window) }
        let fields = views(UITextField.self, in: window)
        try #require(fields.count == 2)

        for field in fields {
            // One of the two is clear until Show is tapped, so each is drawn from its own layer.
            let drawn = UIGraphicsImageRenderer(bounds: field.bounds).image { field.layer.render(in: $0.cgContext) }
            let isDrawn = try Bitmap(drawn)
                .draws(appearance.secondaryText, in: CGRect(origin: .zero, size: field.bounds.size))
            #expect(isDrawn, "secure: \(field.isSecureTextEntry)")
        }
    }

    @Test(arguments: Appearance.allCases)
    fileprivate func `Each unselected swatch has a ring and the selected one keeps its edge`(
        appearance: Appearance
    ) async throws {
        try await withTemporaryServices(reminderCenter: StubReminderCenter()) { services in
            let database = services.database
            let custom = try UserColorStore(database: database).saveColor(hex: "#123456", now: .now).hexValue
            let window = try await show(
                TagEditorView(database: database, tag: nil), services, style: appearance.style)
            defer { close(window) }
            let image = try Bitmap(snapshot(window))
            // The system's color well holds a wheel of every hue.
            let well = try #require(views(UIColorWell.self, in: window).first)
            let skipped = well.convert(well.bounds, to: window)
            // Only the swatches' own row is scanned, because a whole window takes minutes in a debug build.
            let row = try #require(
                views(UICollectionViewListCell.self, in: window).first { well.isDescendant(of: $0) })
            let grid = row.convert(row.bounds, to: window)

            // A new tag starts with the first default color chosen.
            for (index, swatch) in (UserColorStore.defaultPaletteHexValues + [custom]).enumerated() {
                let fill = try #require(
                    image.bounds(of: String(swatch.dropFirst()), in: grid, skipping: skipped), "\(swatch) is drawn")
                // 21.5 pt above the center is the outer point of a 44 pt circle, where the ring lies. It is measured
                // from the center, because the antialiased edge of a fill moves its bounds by a pixel.
                let x = Int(fill.midX)
                let y = Int(fill.midY - 21.5 * image.scale)
                let isEdge = image.matches(index == 0 ? appearance.primaryText : appearance.secondaryText, x: x, y: y)
                #expect(isEdge, "\(swatch) has its \(index == 0 ? "3 pt edge" : "ring")")
            }
        }
    }

    @Test(arguments: [("#0000FF", true), ("#2e5a9a", false)], Appearance.allCases)
    fileprivate func `The color well is marked only for a color outside the choices, and saves no swatch`(
        tag: (color: String, isMarked: Bool), appearance: Appearance
    ) async throws {
        try await withTemporaryServices(reminderCenter: StubReminderCenter()) { services in
            let database = services.database
            let tags = TagStore(database: database)
            let created = try tags.createTag(name: "Blue", color: tag.color, now: .now)
            let colors = try UserColorStore(database: database).colors().map(\.hexValue)
            let window = try await show(
                TagEditorView(database: database, tag: created), services, style: appearance.style)
            defer { close(window) }
            // Longer than the editor's pause before it saves a picked color.
            try await Task.sleep(for: .seconds(1))
            #expect(try UserColorStore(database: database).colors().map(\.hexValue) == colors)
            #expect(try tags.tags().first { $0.tag.id == created.id }?.tag.color == tag.color)

            let well = try #require(views(UIColorWell.self, in: window).first)
            let frame = well.convert(well.bounds, to: window)
            let image = try Bitmap(snapshot(window))
            // 21.5 pt above the center is the outer point of a 44 pt circle, where the ring lies.
            let isRinged = image.matches(
                appearance.primaryText, x: Int(frame.midX * image.scale), y: Int((frame.midY - 21.5) * image.scale))
            #expect(isRinged == tag.isMarked)
            // Inside the well's color disc, where only the white checkmark for this blue can draw white.
            let isChecked = image.draws("FFFFFF", in: frame.insetBy(dx: 9, dy: 9))
            #expect(isChecked == tag.isMarked)
        }
    }
}
