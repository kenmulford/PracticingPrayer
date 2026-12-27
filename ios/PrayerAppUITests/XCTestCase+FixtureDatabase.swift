import SQLite3
import XCTest

extension XCTestCase {
    /// A private copy of the shared fixture database with `statements` applied. The caller removes it.
    func copyFixtureDatabase(_ statements: [String] = [], assertingUpdates: Bool = false) throws -> URL {
        let source = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
            .appendingPathComponent("contracts/db/long-upgraded.db")
        let copy = FileManager.default.temporaryDirectory
            .appendingPathComponent("\(type(of: self))-\(UUID().uuidString).db")
        try FileManager.default.copyItem(at: source, to: copy)
        runSQL(statements, at: copy.path, assertingUpdates: assertingUpdates)
        return copy
    }

    /// `assertingUpdates` fails an UPDATE that matches no row.
    func runSQL(_ statements: [String], at path: String, assertingUpdates: Bool = false) {
        var handle: OpaquePointer?
        XCTAssertEqual(sqlite3_open(path, &handle), SQLITE_OK)
        defer { sqlite3_close(handle) }
        for statement in statements {
            var message: UnsafeMutablePointer<CChar>?
            let result = sqlite3_exec(handle, statement, nil, nil, &message)
            XCTAssertEqual(result, SQLITE_OK, "\(statement): \(message.map { String(cString: $0) } ?? "")")
            if assertingUpdates && statement.hasPrefix("UPDATE") {
                XCTAssertGreaterThan(sqlite3_changes(handle), 0, "\(statement) changed no rows")
            }
            sqlite3_free(message)
        }
    }
}
