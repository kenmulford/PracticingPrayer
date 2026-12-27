import Accessibility
import Foundation
import Testing
@testable import PrayerApp

/// Stands in for `HighPriorityAnnouncement.post`, so a test reads what would have been spoken.
@MainActor
final class RecordedAnnouncements {
    private(set) var messages: [String] = []

    func record(_ message: String) {
        messages.append(message)
    }
}

@MainActor
@Suite struct HighPriorityAnnouncementTests {
    @Test func `The announcement carries high priority`() {
        let text = HighPriorityAnnouncement.text("Confidential cards locked")
        #expect(String(text.characters) == "Confidential cards locked")
        #expect(text.accessibilitySpeechAnnouncementPriority == .high)
    }
}
