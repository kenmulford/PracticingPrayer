import Foundation
import Testing

struct ShareExtensionFailureTests {
    @Test func `A failed save stays open until close cancels it`() {
        let context = RecordingExtensionContext()
        let controller = ShareViewController()
        controller.requestContext = context

        controller.finish(written: false)
        #expect(context.completions == 0)
        #expect(context.cancellations.isEmpty)

        controller.close()
        #expect(context.completions == 0)
        #expect(context.cancellations.count == 1)
        #expect((context.cancellations.first as? CocoaError)?.code == .userCancelled)
    }

    @Test func `A successful save completes the request`() {
        let context = RecordingExtensionContext()
        let controller = ShareViewController()
        controller.requestContext = context

        controller.finish(written: true)

        #expect(context.completions == 1)
        #expect(context.cancellations.isEmpty)
    }
}

private nonisolated final class RecordingExtensionContext: NSExtensionContext {
    private(set) var completions = 0
    private(set) var cancellations: [any Error] = []

    override func completeRequest(returningItems items: [Any]?, completionHandler: (@Sendable (Bool) -> Void)?) {
        completions += 1
    }

    override func cancelRequest(withError error: any Error) {
        cancellations.append(error)
    }
}
