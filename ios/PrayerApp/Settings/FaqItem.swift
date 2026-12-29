import Foundation

struct FaqItem: Identifiable {
    let id: Int
    let question: LocalizedStringResource
    let answer: LocalizedStringResource

    static let all: [FaqItem] = [
        FaqItem(
            id: 1,
            question: "How do I create a prayer card?",
            answer: "Tap the \"Cards\" tab, tap the plus button, \"Add\", then choose \"New Card\". Inside a collection, tap \"Add Card\" instead. Enter a \"Title\" for a person, topic or place, then tap the checkmark, \"Save\". Tap \"Save and Add Another\" to save it and start another card in the same collection."
        ),
        FaqItem(
            id: 2,
            question: "How do I add a prayer?",
            answer: "Open a card and tap \"New Prayer\". Enter a \"Title\" and any \"Details\", then tap the checkmark, \"Save\". Tap \"Save and Add Another\" to save it and add another prayer to the same card."
        ),
        FaqItem(
            id: 3,
            question: "What is Quick Add?",
            answer: "Tap \"Quick Add\" on the \"Home\" tab to save a prayer without picking a card first. \"Existing Card\" is already chosen with your \"Quick Add\" card, so enter a \"Title\" and tap the checkmark, \"Save\". To use a different card, tap \"Card\" and choose one, or choose \"New Card\". You can move the prayer later."
        ),
        FaqItem(
            id: 4,
            question: "How do I organize prayers with tags?",
            answer: "Tags are labels you can attach to any prayer. On the \"Tags\" tab, tap \"New Tag\", enter a \"Name\", pick a \"Color\", then tap the checkmark, \"Save\". When you add a prayer, or after tapping \"Edit Prayer\" on one, tap \"Tags\" and select the tags you want. On a prayer's page, tap a tag to open that tag's prayers. To edit or delete your tags, use the \"Tags\" tab."
        ),
        FaqItem(
            id: 5,
            question: "Can I move a prayer to a different card?",
            answer: "Yes. Open the prayer, tap the pencil, \"Edit Prayer\", then tap \"Card\". Pick a card on \"Select Card\", then tap the checkmark, \"Save\"."
        ),
        FaqItem(
            id: 14,
            question: "Can I merge cards?",
            answer: "Yes. Open a collection on the \"Cards\" tab, tap \"Select Cards\", which is under \"More\" in your own collections, select two or more cards, then tap \"Merge…\". Enter a \"Name\", then tap the checkmark, \"Merge\". Their prayers move to the new card and the original cards are deleted, which can't be undone."
        ),
        FaqItem(
            id: 6,
            question: "What does the star icon do?",
            answer: "The star marks a card as a favorite. Open a collection on the \"Cards\" tab, then swipe a card to the right, or touch and hold it, and choose \"Favorite\". Choose \"Unfavorite\" the same way to remove the star. Favorite cards sort to the top of their collection."
        ),
        FaqItem(
            id: 7,
            question: "How does Prayer Time work?",
            answer: "Tap \"Prayer Time\" on the \"Home\" tab, then choose \"All Prayers\", \"Choose Cards…\", \"By Tags…\" or \"By Collection…\". The last two appear when a tag or collection has prayers to pray. One card shows at a time with its prayers. A card whose prayers don't fit on one face goes on to another, marked beside its name as in 1 of 2. Tap the collection name at the top to see your cards by collection and go to any of them. Moving on counts every prayer on the card as prayed. If you prayed for only some, check \"I Prayed\" under those. When a prayer has been answered, tap the more button beside it, then \"Mark Answered\". Tap \"Next\" or swipe left to move on, tap \"Previous\" or swipe right to go back, and tap the X to leave. At the end, tap \"Done\". On iPhone, Prayer Time opens in landscape, and you can turn it to portrait. To keep it in portrait, turn off \"Landscape Mode\" in \"App Settings\" on the \"Settings\" tab."
        ),
        FaqItem(
            id: 8,
            question: "What is Auto Advance in Prayer Time?",
            answer: "Auto Advance moves to the next card face on a timer. In Prayer Time, tap the timer button, \"Auto Advance\", and turn on \"Auto Advance\". Set \"Interval\" to \"30 Seconds\", \"1 Minute\" or \"2 Minutes\". Tap \"Pause\" to stop the timer and \"Resume\" to start it again."
        ),
        FaqItem(
            id: 9,
            question: "Can I filter Prayer Time by tags?",
            answer: "Yes. On the \"Home\" tab, tap \"Prayer Time\" and choose \"By Tags…\". Select one or more tags, then tap the checkmark, \"Start\". \"By Tags…\" appears once at least one unanswered prayer has a tag."
        ),
        FaqItem(
            id: 10,
            question: "How do I set up prayer reminders?",
            answer: "When you add a prayer, or after tapping \"Edit Prayer\" on one, turn on \"Remind Me\". Set \"Repeat\" to \"Never\", \"Daily\", \"Weekly\", \"Monthly\" or \"Yearly\". \"Never\" reminds you once. Choose the \"Time\", and the \"Date\", \"Day\" or \"Day of Month\" if shown, then tap the checkmark, \"Save\"."
        ),
        FaqItem(
            id: 11,
            question: "Why am I not receiving notifications?",
            answer: "Check that \"Allow Notifications\" is on in \"App Settings\" and that \"Remind Me\" is on for the prayer. If \"App Settings\" says notifications are turned off, tap \"Open Settings\" and allow them. Also check that a Focus isn't silencing them."
        ),
        FaqItem(
            id: 12,
            question: "How do I back up my data?",
            answer: "On the \"Settings\" tab, tap \"Backup & Restore\", then \"Back Up Now\" to create a file you can save or share. To restore, tap \"Restore from Backup…\" on the same screen. Restoring replaces all your current data."
        ),
        FaqItem(
            id: 13,
            question: "Is my data private?",
            answer: "Yes. All your data stays on your device. There are no accounts, no cloud sync, and no way for anyone else to see your prayers. Backups are files you control."
        ),
    ]
}
