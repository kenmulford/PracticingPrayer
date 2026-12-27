import Foundation
import Testing
import UIKit

struct PrayingHandsSymbolTests {
    @Test func `The praying hands load as a symbol image`() throws {
        let image = try #require(UIImage(named: "PrayingHands"))
        #expect(image.isSymbolImage)
    }

    @Test func `No app file holds the hand washing symbol`() throws {
        let app = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent().deletingLastPathComponent()
            .appendingPathComponent("PrayerApp")
        let files = try #require(
            FileManager.default.enumerator(at: app, includingPropertiesForKeys: [.isRegularFileKey]))
        let washing = Data("hands.and.sparkles".utf8)
        var filesRead = 0
        var holders: [String] = []
        for case let file as URL in files {
            guard try file.resourceValues(forKeys: [.isRegularFileKey]).isRegularFile == true else { continue }
            let contents = try Data(contentsOf: file)
            filesRead += 1
            if contents.range(of: washing) != nil { holders.append(file.lastPathComponent) }
        }
        #expect(filesRead > 0)
        #expect(holders == [])
    }
}
