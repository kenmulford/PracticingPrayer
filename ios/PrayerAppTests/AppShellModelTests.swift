import Foundation
import Testing
import UIKit
@testable import PrayerApp

private let fixtureURL = URL(fileURLWithPath: #filePath)
    .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    .appendingPathComponent("contracts/db/long-upgraded.db")

@Test func tabsAreInShellOrder() {
    #expect(AppTab.allCases.map(\.systemImage) == ["house", "rectangle.stack", "list.bullet", "tag", "gearshape"])
}

@Test func missingDatabaseFails() async {
    let services = AppServices(databasePath: "/nonexistent/prayer_app.db")
    await services.open()
    #expect(services.phase == .failed)
}

@Test func fixtureDatabaseOpens() async throws {
    let copy = FileManager.default.temporaryDirectory
        .appendingPathComponent("AppShellModelTests-\(UUID().uuidString).db")
    try FileManager.default.copyItem(at: fixtureURL, to: copy)
    defer { try? FileManager.default.removeItem(at: copy) }

    let services = AppServices(databasePath: copy.path)
    await services.open()
    #expect(services.phase == .open)
}

@Test(arguments: [
    ("AccentColor", UIUserInterfaceStyle.light, UIAccessibilityContrast.normal, "5A6E4B"),
    ("AccentColor", .dark, .normal, "9DB58A"),
    ("AccentColor", .light, .high, "415432"),
    ("AccentColor", .dark, .high, "B5CEA2"),
    ("CardBorder", .light, .high, "857A5E"),
    ("CardBorder", .dark, .high, "8C8168"),
] as [(String, UIUserInterfaceStyle, UIAccessibilityContrast, String)])
func `A color with a high contrast value takes it`(
    name: String, style: UIUserInterfaceStyle, contrast: UIAccessibilityContrast, hex: String
) throws {
    let color = try #require(UIColor(named: name))
    let traits = UITraitCollection(traitsFrom: [
        UITraitCollection(userInterfaceStyle: style),
        UITraitCollection(accessibilityContrast: contrast),
    ])
    var r: CGFloat = 0, g: CGFloat = 0, b: CGFloat = 0, a: CGFloat = 0
    color.resolvedColor(with: traits).getRed(&r, green: &g, blue: &b, alpha: &a)
    let resolved = String(format: "%02X%02X%02X", Int((r * 255).rounded()), Int((g * 255).rounded()), Int((b * 255).rounded()))
    #expect(resolved == hex)
}

@Test(arguments: [
    ("PageBackground", UIUserInterfaceStyle.light, "EBE4D3"),
    ("PageBackground", .dark, "12110B"),
    ("PrayerTimeBackground", .light, "E3E8DA"),
    ("PrayerTimeBackground", .dark, "1D2218"),
    ("CardPaper", .light, "FFFDF5"),
    ("CardPaper", .dark, "322C1F"),
    ("SelectedPaper", .light, "E1E4D2"),
    ("SelectedPaper", .dark, "454330"),
    ("CardStackPaper", .light, "F6F0DF"),
    ("CardStackPaper", .dark, "3D3626"),
    ("CardRedRule", .light, "CF5A52"),
    ("CardRedRule", .dark, "E58279"),
    ("CardBlueRule", .light, "A9C4DC"),
    ("CardBlueRule", .dark, "6F8BA3"),
    ("CardBorder", .light, "CFC5AC"),
    ("CardBorder", .dark, "5A5140"),
    ("OnAccent", .light, "FFFFFF"),
    ("OnAccent", .dark, "000000"),
    ("SecondaryText", .light, "5F5A4C"),
    ("SecondaryText", .dark, "C4BCA8"),
    ("FavoriteStar", .light, "9A6F00"),
    ("FavoriteStar", .dark, "E3B94A"),
] as [(String, UIUserInterfaceStyle, String)])
func `A palette color takes its value in light and dark`(
    name: String, style: UIUserInterfaceStyle, hex: String
) throws {
    let color = try #require(UIColor(named: name))
    var r: CGFloat = 0, g: CGFloat = 0, b: CGFloat = 0, a: CGFloat = 0
    color.resolvedColor(with: UITraitCollection(userInterfaceStyle: style)).getRed(&r, green: &g, blue: &b, alpha: &a)
    let resolved = String(format: "%02X%02X%02X", Int((r * 255).rounded()), Int((g * 255).rounded()), Int((b * 255).rounded()))
    #expect(resolved == hex)
}
