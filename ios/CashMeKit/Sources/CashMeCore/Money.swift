import Foundation

/// Valores sempre em centavos (Int64), como na API. Aqui só formatação e leitura do que o usuário digita.
public enum Money {
    private static let formatter: NumberFormatter = {
        let f = NumberFormatter()
        f.locale = Locale(identifier: "pt_BR")
        f.numberStyle = .currency
        f.currencyCode = "BRL"
        f.currencySymbol = "R$"
        f.minimumFractionDigits = 2
        f.maximumFractionDigits = 2
        return f
    }()

    /// 123456 -> "R$ 1.234,56" (espaço normal, não o espaço duro do formatter).
    public static func brl(_ cents: Int64) -> String {
        let value = NSDecimalNumber(value: cents).dividing(by: 100)
        let text = formatter.string(from: value) ?? "R$ \(cents / 100)"
        return text.replacingOccurrences(of: "\u{00A0}", with: " ").replacingOccurrences(of: "\u{202F}", with: " ")
    }

    /// 123456 -> "1234,56", para preencher um campo de edição.
    public static func editText(_ cents: Int64) -> String {
        let sign = cents < 0 ? "-" : ""
        let abs = cents.magnitude
        return "\(sign)\(abs / 100),\(String(format: "%02d", Int(abs % 100)))"
    }

    /// Lê "1.234,56", "1234.56", "R$ 12" ou "12,5" em centavos. Texto inválido devolve nil.
    public static func parse(_ text: String) -> Int64? {
        var s = text.trimmingCharacters(in: .whitespacesAndNewlines)
            .replacingOccurrences(of: "R$", with: "")
            .replacingOccurrences(of: " ", with: "")
            .replacingOccurrences(of: "\u{00A0}", with: "")
        if s.isEmpty { return nil }
        if s.contains(",") {
            s = s.replacingOccurrences(of: ".", with: "").replacingOccurrences(of: ",", with: ".")
        }
        guard let value = Decimal(string: s, locale: Locale(identifier: "en_US_POSIX")) else { return nil }
        // Decimal(string:) aceita prefixos válidos ("12abc" vira 12); recusa texto com lixo.
        let allowed = CharacterSet(charactersIn: "0123456789.-")
        guard s.unicodeScalars.allSatisfy({ allowed.contains($0) }) else { return nil }
        var cents = value * 100
        var rounded = Decimal()
        NSDecimalRound(&rounded, &cents, 0, .plain)
        return NSDecimalNumber(decimal: rounded).int64Value
    }
}
