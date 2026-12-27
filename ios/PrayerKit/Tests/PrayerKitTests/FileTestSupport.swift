import Foundation

func setImmutable(_ immutable: Bool, _ url: URL) throws {
    var url = url
    var values = URLResourceValues()
    values.isUserImmutable = immutable
    try url.setResourceValues(values)
}

func fileNames(in directory: URL) throws -> Set<String> {
    Set(try FileManager.default.contentsOfDirectory(atPath: directory.path))
}

func keptNames(in directory: URL) throws -> [String] {
    try fileNames(in: directory).filter { $0.hasPrefix("prayer_app_kept_") && $0.hasSuffix(".db") }
}
