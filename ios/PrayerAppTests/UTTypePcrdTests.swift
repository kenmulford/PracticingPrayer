import Foundation
import Testing
import UniformTypeIdentifiers
@testable import PrayerApp

struct UTTypePcrdTests {
    @Test func `A pcrd file conforms to the backup type`() throws {
        let url = FileManager.default.temporaryDirectory.appendingPathComponent("\(UUID().uuidString).pcrd")
        try Data().write(to: url)
        defer { try? FileManager.default.removeItem(at: url) }

        let type = try #require(url.resourceValues(forKeys: [.contentTypeKey]).contentType)

        #expect(type.conforms(to: .pcrd), "\(type.identifier) is not selectable as \(UTType.pcrd.identifier)")
    }
}
