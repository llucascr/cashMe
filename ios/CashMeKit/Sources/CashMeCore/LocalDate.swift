import Foundation

/// Data sem hora, como a API usa ("AAAA-MM-DD"). Converte de e para Date no calendário local.
public struct LocalDate: Hashable, Comparable, Sendable, Codable, CustomStringConvertible {
    public let year: Int
    public let month: Int
    public let day: Int

    public init(year: Int, month: Int, day: Int) {
        self.year = year
        self.month = month
        self.day = day
    }

    /// "2026-12-06" -> LocalDate. Formato inválido devolve nil.
    public init?(iso: String?) {
        guard let iso else { return nil }
        let parts = iso.split(separator: "-").compactMap { Int($0) }
        guard parts.count == 3, (1...12).contains(parts[1]), (1...31).contains(parts[2]) else { return nil }
        self.init(year: parts[0], month: parts[1], day: parts[2])
    }

    public init(_ date: Date, calendar: Calendar = .current) {
        let c = calendar.dateComponents([.year, .month, .day], from: date)
        self.init(year: c.year!, month: c.month!, day: c.day!)
    }

    public static func today(calendar: Calendar = .current) -> LocalDate { LocalDate(Date(), calendar: calendar) }

    /// "2026-12-06", como a API espera.
    public var iso: String { String(format: "%04d-%02d-%02d", year, month, day) }

    /// "06/12/2026".
    public var br: String { String(format: "%02d/%02d/%04d", day, month, year) }

    /// "06/12".
    public var shortBR: String { String(format: "%02d/%02d", day, month) }

    /// "2026-12" (YearMonth da API).
    public var yearMonth: String { String(format: "%04d-%02d", year, month) }

    /// Meio-dia no calendário local, para não escorregar de dia por causa de fuso.
    public func date(calendar: Calendar = .current) -> Date {
        calendar.date(from: DateComponents(year: year, month: month, day: day, hour: 12))!
    }

    public var description: String { iso }

    public static func < (lhs: LocalDate, rhs: LocalDate) -> Bool {
        (lhs.year, lhs.month, lhs.day) < (rhs.year, rhs.month, rhs.day)
    }

    public init(from decoder: Decoder) throws {
        let text = try decoder.singleValueContainer().decode(String.self)
        guard let value = LocalDate(iso: text) else {
            throw DecodingError.dataCorrupted(.init(codingPath: decoder.codingPath, debugDescription: "Data inválida: \(text)"))
        }
        self = value
    }

    public func encode(to encoder: Encoder) throws {
        var c = encoder.singleValueContainer()
        try c.encode(iso)
    }
}

public enum YearMonth {
    /// "2026-12" -> "dez/2026".
    public static func label(_ ym: String) -> String {
        let names = ["jan", "fev", "mar", "abr", "mai", "jun", "jul", "ago", "set", "out", "nov", "dez"]
        let parts = ym.split(separator: "-").compactMap { Int($0) }
        guard parts.count == 2, (1...12).contains(parts[1]) else { return ym }
        return "\(names[parts[1] - 1])/\(parts[0])"
    }
}
