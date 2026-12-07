import CashMeCore
import Foundation

/// Formatação no padrão do design: "R$ 3.434,10", "−R$ 528,00" (menos tipográfico), "+1.800,00", "1,2k".
enum Fmt {
    enum Sign { case auto, always, none }

    static let minus = "−"
    static let monthsShort = ["jan", "fev", "mar", "abr", "mai", "jun", "jul", "ago", "set", "out", "nov", "dez"]
    static let months = ["janeiro", "fevereiro", "março", "abril", "maio", "junho", "julho", "agosto", "setembro",
                         "outubro", "novembro", "dezembro"]
    static let weekdays = ["dom", "seg", "ter", "qua", "qui", "sex", "sáb"]

    private static let number: NumberFormatter = {
        let f = NumberFormatter()
        f.locale = Locale(identifier: "pt_BR")
        f.numberStyle = .decimal
        f.minimumFractionDigits = 2
        f.maximumFractionDigits = 2
        return f
    }()

    private static let integer: NumberFormatter = {
        let f = NumberFormatter()
        f.locale = Locale(identifier: "pt_BR")
        f.numberStyle = .decimal
        f.maximumFractionDigits = 0
        return f
    }()

    private static func abs(_ cents: Int64) -> String {
        number.string(from: NSDecimalNumber(value: cents.magnitude).dividing(by: 100)) ?? "0,00"
    }

    private static func signed(_ cents: Int64, _ body: String, _ sign: Sign) -> String {
        if sign == .none { return body }
        if cents < 0 { return minus + body }
        if sign == .always && cents > 0 { return "+" + body }
        return body
    }

    /// "R$ 3.434,10"
    static func money(_ cents: Int64, sign: Sign = .auto) -> String { signed(cents, "R$ " + abs(cents), sign) }

    /// "3.434,10" sem o R$.
    static func num(_ cents: Int64, sign: Sign = .auto) -> String { signed(cents, abs(cents), sign) }

    /// Como num, mas sem os centavos quando são zero: "+7.000", "−4.210,65".
    static func numShort(_ cents: Int64, sign: Sign = .auto) -> String {
        guard cents % 100 == 0 else { return num(cents, sign: sign) }
        let body = integer.string(from: NSNumber(value: cents.magnitude / 100)) ?? "0"
        return signed(cents, body, sign)
    }

    /// "1,2k", "−0,5k"
    static func compact(_ cents: Int64) -> String {
        let v = Double(cents.magnitude) / 100_000
        let body = String(format: "%.1f", v).replacingOccurrences(of: ".", with: ",") + "k"
        return cents < 0 ? minus + body : body
    }

    // MARK: Datas

    static func weekday(_ d: LocalDate) -> Int {
        Calendar(identifier: .gregorian).component(.weekday, from: d.date()) - 1
    }

    static func weekdayShort(_ d: LocalDate) -> String { weekdays[weekday(d)] }

    /// "20/jan"
    static func dayMonth(_ d: LocalDate) -> String { "\(d.day)/\(monthsShort[d.month - 1])" }

    /// "12 dez"
    static func dayMonthSpace(_ d: LocalDate) -> String { "\(d.day) \(monthsShort[d.month - 1])" }

    /// "2026-12" -> "Dezembro"
    static func monthName(_ ym: String) -> String { months[monthIndex(ym)].capitalized }

    /// "2026-12" -> "Dezembro 2026"
    static func monthTitle(_ ym: String) -> String { "\(monthName(ym)) \(ym.prefix(4))" }

    /// "2026-12" -> "dez"
    static func monthShort(_ ym: String) -> String { monthsShort[monthIndex(ym)] }

    /// "2027-01" -> "jan/27"
    static func monthShortYY(_ ym: String) -> String { "\(monthShort(ym))/\(ym.dropFirst(2).prefix(2))" }

    private static func monthIndex(_ ym: String) -> Int {
        let m = Int(ym.dropFirst(5).prefix(2)) ?? 1
        return min(max(m, 1), 12) - 1
    }
}

/// Contas com meses no formato "AAAA-MM".
enum YM {
    static func add(_ ym: String, _ n: Int) -> String {
        let y = Int(ym.prefix(4)) ?? 2000
        let m = Int(ym.dropFirst(5).prefix(2)) ?? 1
        let t = y * 12 + (m - 1) + n
        return String(format: "%04d-%02d", t / 12, t % 12 + 1)
    }

    static func days(_ ym: String) -> Int {
        let y = Int(ym.prefix(4)) ?? 2000
        let m = Int(ym.dropFirst(5).prefix(2)) ?? 1
        let date = Calendar(identifier: .gregorian).date(from: DateComponents(year: y, month: m, day: 1))!
        return Calendar(identifier: .gregorian).range(of: .day, in: .month, for: date)?.count ?? 30
    }

    static func day(_ ym: String, _ d: Int) -> LocalDate {
        LocalDate(year: Int(ym.prefix(4)) ?? 2000, month: Int(ym.dropFirst(5).prefix(2)) ?? 1, day: d)
    }

    static func first(_ ym: String) -> LocalDate { day(ym, 1) }
    static func last(_ ym: String) -> LocalDate { day(ym, days(ym)) }
}

extension LocalDate {
    func adding(days n: Int) -> LocalDate {
        LocalDate(Calendar(identifier: .gregorian).date(byAdding: .day, value: n, to: date())!)
    }
}
