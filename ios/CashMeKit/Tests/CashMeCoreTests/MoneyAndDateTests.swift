import XCTest
@testable import CashMeCore

final class MoneyAndDateTests: XCTestCase {
    func testFormatBRL() {
        XCTAssertEqual(Money.brl(123456), "R$ 1.234,56")
        XCTAssertEqual(Money.brl(0), "R$ 0,00")
        XCTAssertTrue(Money.brl(-5050).contains("50,50"))
    }

    func testParse() {
        XCTAssertEqual(Money.parse("1.234,56"), 123456)
        XCTAssertEqual(Money.parse("1234.56"), 123456)
        XCTAssertEqual(Money.parse("R$ 12"), 1200)
        XCTAssertEqual(Money.parse("12,5"), 1250)
        XCTAssertEqual(Money.parse("0,01"), 1)
        XCTAssertNil(Money.parse(""))
        XCTAssertNil(Money.parse("abc"))
        XCTAssertNil(Money.parse("12abc"))
    }

    func testEditText() {
        XCTAssertEqual(Money.editText(123456), "1234,56")
        XCTAssertEqual(Money.editText(5), "0,05")
        XCTAssertEqual(Money.parse(Money.editText(98765)), 98765)
    }

    func testLocalDate() throws {
        let d = try XCTUnwrap(LocalDate(iso: "2026-02-09"))
        XCTAssertEqual(d.iso, "2026-02-09")
        XCTAssertEqual(d.br, "09/02/2026")
        XCTAssertEqual(d.yearMonth, "2026-02")
        XCTAssertNil(LocalDate(iso: "2026-13-01"))
        XCTAssertNil(LocalDate(iso: nil))
        XCTAssertLessThan(d, LocalDate(year: 2026, month: 3, day: 1))
        XCTAssertEqual(LocalDate(d.date()), d)
        XCTAssertEqual(YearMonth.label("2026-12"), "dez/2026")
    }

    func testMonthFilter() {
        let f = MovementFilter.month(2028, 2)
        XCTAssertEqual(f.from?.iso, "2028-02-01")
        XCTAssertEqual(f.to?.iso, "2028-02-29")
    }
}
