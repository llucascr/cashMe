import XCTest
@testable import CashMeCore

final class BalanceToneTests: XCTestCase {
    private func d(_ day: Int, month: Int = 12) -> LocalDate { LocalDate(year: 2026, month: month, day: day) }

    func testDayNumber() {
        XCTAssertEqual(LocalDate(year: 1970, month: 1, day: 1).dayNumber, 0)
        XCTAssertEqual(d(1, month: 1).dayNumber - LocalDate(year: 2025, month: 12, day: 31).dayNumber, 1)
        XCTAssertEqual(LocalDate(year: 2027, month: 3, day: 1).dayNumber - LocalDate(year: 2027, month: 2, day: 28).dayNumber, 1)
    }

    func testRegraSimples() {
        XCTAssertEqual(BalanceTone.of(-1, peak: nil), .negativo)
        XCTAssertEqual(BalanceTone.of(0, peak: nil), .bom)
        XCTAssertEqual(BalanceTone.of(100, peak: nil), .bom)
        XCTAssertEqual(BalanceTone.of(4_999, peak: 10_000), .caindo)
        XCTAssertEqual(BalanceTone.of(5_000, peak: 10_000), .bom)
        XCTAssertEqual(BalanceTone.of(-500, peak: 10_000), .negativo)
        // pico negativo não deixa amarelo
        XCTAssertEqual(BalanceTone.of(10, peak: -100), .bom)
    }

    func testSerieComSalarioEQueda() {
        let tones = BalanceTone.tones([
            d(1): 300_000, d(5): 800_000, d(10): 500_000, d(15): 390_000, d(20): 100, d(25): -2_000,
        ])
        XCTAssertEqual(tones[d(1)], .bom) // sem histórico
        XCTAssertEqual(tones[d(5)], .bom) // salário
        XCTAssertEqual(tones[d(10)], .bom) // 5.000 >= metade de 8.000
        XCTAssertEqual(tones[d(15)], .caindo) // 3.900 < 4.000
        XCTAssertEqual(tones[d(20)], .caindo)
        XCTAssertEqual(tones[d(25)], .negativo)
    }

    func testPicoSaiDaJanelaDepoisDe30Dias() {
        let tones = BalanceTone.tones([d(1): 1_000_000, d(31): 400_000])
        XCTAssertEqual(tones[d(31)], .caindo) // dia 1 está a 30 dias: ainda conta
        let depois = BalanceTone.tones([d(1): 1_000_000, LocalDate(year: 2027, month: 1, day: 1): 400_000])
        XCTAssertEqual(depois[LocalDate(year: 2027, month: 1, day: 1)], .bom) // 31 dias depois: fora da janela
    }
}
