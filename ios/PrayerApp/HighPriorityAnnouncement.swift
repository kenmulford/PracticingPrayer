import Accessibility
import Foundation

/// For a message posted as focus moves, which VoiceOver would cut off at the default priority.
enum HighPriorityAnnouncement {
    static func text(_ message: String) -> AttributedString {
        var text = AttributedString(message)
        text.accessibilitySpeechAnnouncementPriority = .high
        return text
    }

    static func post(_ message: String) {
        AccessibilityNotification.Announcement(text(message)).post()
    }
}
