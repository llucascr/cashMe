import Foundation

/// Cor do saldo previsto na tela de Saldos (issue #20): só a coluna de saldo muda de cor.
/// - `negativo`: saldo abaixo de zero (vermelho).
/// - `caindo`: positivo, mas abaixo de metade do maior saldo dos 30 dias anteriores (amarelo).
/// - `bom`: o resto (verde).
/// A mesma regra está na web (`web/src/app/tom.ts`).
public enum BalanceTone: String, Sendable, Hashable {
    case bom, caindo, negativo

    /// Quantos dias antes do dia entram no pico.
    public static let windowDays = 30
    /// Abaixo desta fração do pico, o saldo está "caindo muito".
    public static let peakFraction = 0.5

    public static func of(_ balance: Int64, peak: Int64?) -> BalanceTone {
        if balance < 0 { return .negativo }
        if let peak, peak > 0, Double(balance) < Double(peak) * peakFraction { return .caindo }
        return .bom
    }

    /// Cor de cada dia de uma série de saldos diários.
    public static func tones(_ balances: [LocalDate: Int64]) -> [LocalDate: BalanceTone] {
        let days = balances.map { (date: $0.key, n: $0.key.dayNumber, value: $0.value) }.sorted { $0.n < $1.n }
        var out: [LocalDate: BalanceTone] = [:]
        // Janela deslizante com máximo monotônico.
        var queue: [(n: Int, value: Int64)] = []
        var head = 0
        for d in days {
            while head < queue.count, queue[head].n < d.n - windowDays { head += 1 }
            out[d.date] = of(d.value, peak: head < queue.count ? queue[head].value : nil)
            while queue.count > head, queue[queue.count - 1].value <= d.value { queue.removeLast() }
            queue.append((d.n, d.value))
        }
        return out
    }
}

extension LocalDate {
    /// Dias desde 1970-01-01 (calendário gregoriano), para contar a distância entre datas.
    public var dayNumber: Int {
        let y = month <= 2 ? year - 1 : year
        let era = (y >= 0 ? y : y - 399) / 400
        let yoe = y - era * 400
        let mp = (month + 9) % 12
        let doy = (153 * mp + 2) / 5 + day - 1
        let doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146_097 + doe - 719_468
    }
}
