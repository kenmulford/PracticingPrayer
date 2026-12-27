import SwiftUI

struct AboutView: View {
    #if DEBUG
    static let seedArgument = "-seedDiagnosticLog"
    #endif

    private static let privacyURL = URL(string: "https://practicingprayerapp.com/privacy")!
    private static let websiteURL = URL(string: "https://practicingprayerapp.com")!

    private let log: DiagnosticLog
    @State private var logs: [URL] = []

    private var version: String {
        Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? ""
    }

    private var build: String {
        Bundle.main.object(forInfoDictionaryKey: "CFBundleVersion") as? String ?? ""
    }

    init(log: DiagnosticLog = .shared) {
        self.log = log
    }

    var body: some View {
        List {
            Section {
                header
                    .scrollRow(1)
            }
            Section {
                linkRow("Privacy Policy", url: Self.privacyURL, identifier: "about.privacy")
                    .scrollRow(2)
                linkRow("Website", url: Self.websiteURL, identifier: "about.website")
                    .scrollRow(3)
            }
            if !logs.isEmpty {
                Section {
                    ShareLink(items: logs, preview: { _ in SharePreview(Text("Diagnostic Log")) }) {
                        Text("Send Diagnostic Info")
                    }
                    .accessibilityIdentifier("about.sendDiagnostics")
                    .scrollRow(4)
                }
            }
        }
        .listStyle(.insetGrouped)
        .keepsScroll("about", rows: logs.isEmpty ? [1, 2, 3] : [1, 2, 3, 4])
        .frame(maxWidth: 700)
        .pageColor()
        .navigationTitle(Text("About"))
        .navigationBarTitleDisplayMode(.inline)
        .task {
            let log = log
            #if DEBUG
            let seed = ProcessInfo.processInfo.arguments.contains(Self.seedArgument)
            #else
            let seed = false
            #endif
            logs = await Task.detached {
                if seed { log.log(category: "UITest", message: "seed") }
                log.trim()
                return log.logsToSend
            }.value
        }
    }

    private var header: some View {
        VStack(spacing: 8) {
            Image(.aboutIcon)
                .resizable()
                .scaledToFit()
                .frame(width: 64, height: 64)
                .clipShape(RoundedRectangle(cornerRadius: 64 * 22 / 96, style: .continuous))
                .accessibilityHidden(true)
            Text("Practicing Prayer")
                .font(.title2.bold())
            Text("Version \(version) (\(build))")
                .font(.subheadline)
                .foregroundStyle(.secondaryText)
            Text("A personal worship tool for organizing your prayer life. Create prayer cards, track prayers, set reminders, and spend focused time in prayer.")
                .font(.body)
        }
        .frame(maxWidth: .infinity)
        .multilineTextAlignment(.center)
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("about.header")
    }

    private func linkRow(_ title: LocalizedStringKey, url: URL, identifier: String) -> some View {
        Link(destination: url) {
            HStack {
                Text(title)
                Spacer()
                Image(systemName: "arrow.up.right")
                    .accessibilityHidden(true)
            }
        }
        .accessibilityIdentifier(identifier)
    }
}
