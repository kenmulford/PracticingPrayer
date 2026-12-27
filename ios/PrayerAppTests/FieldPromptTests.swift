import PrayerKit
import SwiftUI
import Testing
import UIKit
@testable import PrayerApp

private enum Appearance: CaseIterable {
    case light, dark

    var style: UIUserInterfaceStyle { self == .light ? .light : .dark }
    var secondaryText: String { self == .light ? "5F5A4C" : "C4BCA8" }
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
    private let rgba: [UInt8]

    init(_ image: UIImage) throws {
        let source = try #require(image.cgImage)
        let width = source.width
        let height = source.height
        var data = [UInt8](repeating: 0, count: width * height * 4)
        try data.withUnsafeMutableBytes { buffer in
            let context = try #require(
                CGContext(
                    data: buffer.baseAddress, width: width, height: height, bitsPerComponent: 8,
                    bytesPerRow: width * 4, space: CGColorSpace(name: CGColorSpace.sRGB)!,
                    bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue))
            context.draw(source, in: CGRect(x: 0, y: 0, width: width, height: height))
        }
        self.scale = image.scale
        self.width = width
        self.height = height
        self.rgba = data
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
        rgba.withUnsafeBufferPointer { pixels in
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
private func withData(_ body: (PrayerDatabase, AppServices) async throws -> Void) async throws {
    let path = FileManager.default.temporaryDirectory
        .appendingPathComponent("FieldPromptTests-\(UUID().uuidString).db").path
    defer {
        for suffix in ["", "-journal", "-wal", "-shm"] { try? FileManager.default.removeItem(atPath: path + suffix) }
    }
    let database = try PrayerDatabase.openOrCreate(path: path)
    defer { try? database.close() }
    try SchemaUpkeep.runAtLaunch(on: database)
    let services = AppServices(
        preferences: AppPreferences(defaults: UserDefaults(suiteName: "FieldPromptTests-\(UUID().uuidString)")!),
        databasePath: path, reminderCenter: StubReminderCenter())
    try await body(database, services)
}

@MainActor
private func show(_ view: some View, _ appearance: Appearance) async throws -> UIWindow {
    let controller = UIHostingController(rootView: view)
    controller.overrideUserInterfaceStyle = appearance.style
    let window = try hostedWindow(
        controller, frame: CGRect(x: 0, y: 0, width: 440, height: 956), sizeClass: .compact)
    window.overrideUserInterfaceStyle = appearance.style
    try await Task.sleep(for: .milliseconds(900))
    window.layoutIfNeeded()
    return window
}

@MainActor
private func close(_ window: UIWindow) {
    window.rootViewController?.dismiss(animated: false)
    window.isHidden = true
}

@MainActor
@Suite(.serialized) struct FieldPromptTests {
    @Test(arguments: EmptyForm.allCases, Appearance.allCases)
    fileprivate func `An empty field draws its placeholder in the secondary text color`(
        form: EmptyForm, appearance: Appearance
    ) async throws {
        try await withData { database, services in
            let window = try await show(
                Editor(form: form, database: database, services: services).environment(services), appearance)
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

    @Test(arguments: [PassphraseSheet.Use.protectBackup, .enterPassphrase], Appearance.allCases)
    fileprivate func `Both passphrase fields draw their placeholder in the secondary text color`(
        use: PassphraseSheet.Use, appearance: Appearance
    ) async throws {
        let window = try await show(PassphraseSheet(use: use, onConfirm: { _ in }, onClose: {}), appearance)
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
        try await withData { database, _ in
            let custom = try UserColorStore(database: database).saveColor(hex: "#123456", now: .now).hexValue
            let window = try await show(TagEditorView(database: database, tag: nil), appearance)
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
}
