import Foundation
import PrayerKit
import Testing
@testable import PrayerApp

private let iosDirectory = URL(fileURLWithPath: #filePath)
    .deletingLastPathComponent().deletingLastPathComponent()

private func saysRequest(_ text: String) -> Bool {
    text.range(of: "request", options: .caseInsensitive) != nil
}

/// Every translated string under a catalog entry, however plural, device and substitution variations nest it.
private func localizedValues(_ node: Any) -> [String] {
    guard let dictionary = node as? [String: Any] else { return [] }
    return dictionary.flatMap { key, child -> [String] in
        if key == "value", let value = child as? String { return [value] }
        if key == "values", let values = child as? [String] { return values }
        return localizedValues(child)
    }
}

private func userFacingValues(_ node: Any, under key: String = "") -> [String] {
    if let dictionary = node as? [String: Any] {
        return dictionary.flatMap { userFacingValues($0.value, under: $0.key) }
    }
    if let array = node as? [Any] { return array.flatMap { userFacingValues($0, under: key) } }
    let shown = ["CFBundleDisplayName", "CFBundleName", "CFBundleTypeName", "UTTypeDescription"].contains(key)
        || key.hasSuffix("UsageDescription")
    guard shown, let value = node as? String else { return [] }
    return [value]
}

@Suite struct PrayerWordingTests {
    @Test func `No string catalog says request`() throws {
        // Hidden folders hold package build output.
        let files = try #require(FileManager.default.enumerator(
            at: iosDirectory, includingPropertiesForKeys: nil, options: .skipsHiddenFiles))
        let catalogs = files.compactMap { $0 as? URL }.filter { $0.pathExtension == "xcstrings" }
        try #require(!catalogs.isEmpty, "no string catalog under \(iosDirectory.path)")

        var matches: [String] = []
        for catalog in catalogs {
            let root = try #require(
                try JSONSerialization.jsonObject(with: Data(contentsOf: catalog)) as? [String: Any])
            let strings = try #require(root["strings"] as? [String: Any])
            for (key, entry) in strings {
                let localizations = (entry as? [String: Any])?["localizations"] ?? [String: Any]()
                matches += ([key] + localizedValues(localizations))
                    .filter(saysRequest)
                    .map { "\(catalog.lastPathComponent): \($0)" }
            }
        }
        #expect(matches.sorted() == [])
    }

    @Test(arguments: ["PrayerApp-Info.plist", "ShareExtension-Info.plist"])
    func `No user-facing plist string says request`(name: String) throws {
        let data = try Data(contentsOf: iosDirectory.appendingPathComponent("Configuration/\(name)"))
        let plist = try PropertyListSerialization.propertyList(from: data, format: nil)
        #expect(userFacingValues(plist).filter(saysRequest) == [])
    }

    @Test(arguments: [1, 2])
    func `Shared card text does not say request`(count: Int) throws {
        let card = PrayerCardRecord(
            id: 1, title: "Family", canNotify: false, prayerFrequency: .daily, isAnswered: false, isFavorite: false,
            isSystem: nil, isImported: nil, protectionMode: nil, boxId: nil, preArchiveBoxId: nil, systemKey: nil,
            createdAtTicks: 0, updatedAtTicks: 0)
        let prayers = (1...count).map { index in
            PrayerRequestRecord(
                id: Int64(index), prayerCardId: 1, title: "Healing \(index)", details: nil, canNotify: false,
                prayerFrequency: .daily, isAnswered: false, answeredAtTicks: nil, notifyHour: nil, notifyMinute: nil,
                notifyDayOfWeek: nil, notifyDayOfMonth: nil, notifyDateTicks: nil, isImported: nil,
                createdAtTicks: 0, updatedAtTicks: 0)
        }
        let item = try #require(try ShareItemBuilder.card(card, prayers: prayers))
        guard case .text(let body) = item.content else {
            Issue.record("expected shared text")
            return
        }
        #expect(!saysRequest(body), "\(body)")
    }
}
