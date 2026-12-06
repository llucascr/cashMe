import Foundation
import XCTest
@testable import CashMeCore

/// Fluxo completo contra a API de verdade. Só roda com CASHME_API_URL definido, por exemplo:
///   CASHME_API_URL=http://localhost:8080 swift test
final class LiveAPITests: XCTestCase {
    func testFullFlowAgainstRunningAPI() async throws {
        guard let base = ProcessInfo.processInfo.environment["CASHME_API_URL"], let url = URL(string: base) else {
            throw XCTSkip("Defina CASHME_API_URL para testar contra a API rodando")
        }
        let store = InMemoryTokenStore()
        let api = CashMeService(serverURL: url, store: store)
        let email = "ios-\(UUID().uuidString.prefix(8).lowercased())@teste.com"

        _ = try await api.register(name: "Teste iOS", email: email, password: "senha-segura-1", timezone: "America/Sao_Paulo")
        let today = try await api.today()

        let main = try await api.saveAccount(AccountInput(name: "Corrente", type: .checking, initialBalanceCents: 300_000))
        let reserve = try await api.saveAccount(AccountInput(name: "Caixinha", type: .reserve))
        XCTAssertEqual(main.balanceTodayCents, 300_000)

        let tag = try await api.saveTag(name: "Mercado", color: "#22C55E")
        let card = try await api.saveCard(CardInput(name: "Roxinho", limitCents: 500_000, closingDay: 5, dueDay: 12,
                                                    paymentAccountId: main.id))

        // compra parcelada no cartão: 3 parcelas, centavos que sobram na primeira
        let parcels = try await api.createMovement(MovementInput(
            kind: .expense, amountCents: 10_000, occurredOn: today.today, description: "Fone",
            cardId: card.id, tagIds: [tag.id], installments: 3))
        XCTAssertEqual(parcels.map(\.amountCents), [3_334, 3_333, 3_333])
        XCTAssertEqual(parcels.first?.title, "Fone (1/3)")

        // gasto em conta hoje e transferência para a reserva
        let spent = try await api.createMovement(MovementInput(kind: .expense, amountCents: 2_500, occurredOn: today.today,
                                                               description: "Padaria", accountId: main.id))
        XCTAssertEqual(spent.first?.status, .done)
        try await api.createMovement(MovementInput(kind: .transfer, amountCents: 50_000, occurredOn: today.today,
                                                   accountId: main.id, destinationAccountId: reserve.id))

        // recorrência mensal gera previstos
        let rec = try await api.saveRecurrence(RecurrenceInput(kind: .income, amountCents: 500_000, description: "Salário",
                                                               accountId: main.id, startDate: today.today))
        XCTAssertNotNil(rec.nextOccurrence)
        let planned = try await api.movements(MovementFilter(status: .planned, kind: .income))
        XCTAssertGreaterThanOrEqual(planned.count, 12)

        try await api.setSavingsGoal(month: today.today.yearMonth, cents: 10_000)
        let goal = try await api.savingsGoal(month: today.today.yearMonth)
        XCTAssertEqual(goal, 10_000)

        let now = try await api.today()
        XCTAssertEqual(now.spentTodayCents, 2_500 + 3_334, "gasto de hoje soma conta e cartão")
        XCTAssertEqual(now.balanceTodayCents, 300_000 - 2_500 - 50_000 + (rec.startDate == today.today ? 500_000 : 0))

        let projection = try await api.projection()
        XCTAssertFalse(projection.days.isEmpty)
        XCTAssertEqual(projection.months.count, 13)

        let summary = try await api.summary(month: today.today.yearMonth)
        XCTAssertEqual(summary.expensesByTag.first?.name, "Mercado")

        // fatura: pagar e desfazer
        let invoices = try await api.invoices(cardId: card.id)
        XCTAssertEqual(invoices.count, 3)
        let paid = try await api.payInvoice(invoices[0].id)
        XCTAssertEqual(paid.status, .paid)
        let items = try await api.invoiceMovements(invoices[0].id)
        XCTAssertEqual(items.count, 1)
        let reopened = try await api.unpayInvoice(invoices[0].id)
        XCTAssertNotEqual(reopened.status, .paid)

        // erro de regra vem com a mensagem da API
        do {
            try await api.payInvoice(invoices[0].id)
            try await api.payInvoice(invoices[0].id)
            XCTFail("pagar duas vezes deveria falhar")
        } catch let error as APIError {
            XCTAssertEqual(error.message, "Essa fatura já está paga")
        }

        // access token inválido: o app troca pelo refresh e segue
        var tokens = try XCTUnwrap(store.load())
        tokens.accessToken = "token-vencido"
        await api.session.set(tokens)
        let accounts = try await api.accounts()
        XCTAssertEqual(accounts.count, 2)
        XCTAssertNotEqual(store.load()?.accessToken, "token-vencido")
        XCTAssertNotEqual(store.load()?.refreshToken, tokens.refreshToken, "refresh é rotativo")

        try await api.deleteInstallmentGroup(try XCTUnwrap(parcels.first?.installmentGroupId))
        try await api.deleteRecurrence(rec.id)
        try await api.deleteTag(tag.id)
        try await api.archiveCard(card.id)
        try await api.archiveAccount(reserve.id)

        await api.logout()
        XCTAssertNil(store.load())
    }
}
