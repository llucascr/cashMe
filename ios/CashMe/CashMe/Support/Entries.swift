import CashMeCore
import Foundation

/// Item das listas: um lançamento ou uma fatura ainda não paga (que vira saída no vencimento).
/// Espelha o `Store` do front web, para as duas interfaces mostrarem as mesmas categorias e valores.
struct Entry: Identifiable, Hashable {
    let id: String
    let date: LocalDate
    let movement: Movement?
    let invoice: Invoice?
    let category: Category
    /// Valor com sinal do ponto de vista do saldo (entrada +, saída −).
    let signedCents: Int64
    let planned: Bool
    let title: String
    let subtitle: String
    let tagIds: [ID]
}

/// Dados carregados de uma vez da API (são poucos) e o que as telas calculam a partir deles.
struct AppData {
    var accounts: [Account] = []
    var cards: [Card] = []
    var tags: [Tag] = []
    var recurrences: [Recurrence] = []
    var movements: [Movement] = []
    var invoices: [Invoice] = []
    var today: Today?
    var projection: Projection?
    /// Saldo no fim de cada dia dos meses anteriores ao atual que já foram abertos em Saldos (a projeção começa no
    /// mês atual). Carregado sob demanda por `AppModel.loadPastMonth`.
    var pastBalances: [LocalDate: Int64] = [:]

    var todayDate: LocalDate { today?.today ?? .today() }
    var currentMonth: String { todayDate.yearMonth }

    func account(_ id: ID?) -> Account? { id.flatMap { id in accounts.first { $0.id == id } } }
    func card(_ id: ID?) -> Card? { id.flatMap { id in cards.first { $0.id == id } } }
    func invoice(_ id: ID?) -> Invoice? { id.flatMap { id in invoices.first { $0.id == id } } }
    func tag(_ id: ID) -> Tag? { tags.first { $0.id == id } }

    var reserveIds: Set<ID> { Set(accounts.filter { $0.type == .reserve }.map(\.id)) }

    /// Saldo projetado no fim de cada dia (contas fora da reserva).
    var balances: [LocalDate: Int64] {
        Dictionary((projection?.days ?? []).map { ($0.date, $0.balanceCents) }, uniquingKeysWith: { a, _ in a })
            .merging(pastBalances) { current, _ in current }
    }

    /// Lançamentos e faturas em aberto, em ordem de data.
    var entries: [Entry] {
        var out = movements.map(entry)
        for inv in invoices where inv.status != .paid && inv.totalCents > 0 {
            out.append(invoiceEntry(inv))
        }
        return out.sorted { ($0.date, $0.title) < ($1.date, $1.title) }
    }

    /// "Fatura do cartão principal"
    static func invoiceTitle(_ card: Card?) -> String {
        guard let name = card?.name, !name.isEmpty else { return "Fatura do cartão" }
        if name.lowercased().hasPrefix("cartão") { return "Fatura do " + name.prefix(1).lowercased() + name.dropFirst() }
        return "Fatura do cartão " + name
    }

    func invoiceEntry(_ inv: Invoice) -> Entry {
        let card = self.card(inv.cardId)
        let account = self.account(card?.paymentAccountId)
        return Entry(
            id: "i:" + inv.id, date: inv.dueDate ?? todayDate, movement: nil, invoice: inv, category: .cartao,
            signedCents: -inv.totalCents, planned: true, title: Self.invoiceTitle(card),
            subtitle: "\(account?.name ?? "Conta") · fecha dia \(inv.closingDate?.day ?? card?.closingDay ?? 1)",
            tagIds: [])
    }

    func entry(_ m: Movement) -> Entry {
        let reserves = reserveIds
        let account = self.account(m.accountId)
        var category: Category
        var signed = m.amountCents
        var subtitle = account?.name ?? ""
        var title = Self.baseTitle(m)
        if let n = m.installmentNumber, let total = m.installmentsCount {
            title += " · \(n) de \(total)"
        }

        if let cardId = m.cardId {
            let card = self.card(cardId)
            category = .cartao
            signed = -m.amountCents
            let inv = invoice(m.invoiceId)
            subtitle = (card?.name ?? "Cartão") + (inv.map { " · fatura de " + Fmt.monthShort($0.referenceMonth) } ?? "")
        } else if let paid = m.paidInvoiceId {
            let card = self.card(invoice(paid)?.cardId)
            category = .cartao
            signed = -m.amountCents
            if card != nil { title = Self.invoiceTitle(card) }
            subtitle = (account?.name ?? "") + " · paga"
        } else if m.kind == .transfer {
            let dest = self.account(m.destinationAccountId)
            subtitle = "\(account?.name ?? "") → \(dest?.name ?? "")"
            let toReserve = dest.map { reserves.contains($0.id) } ?? false
            let fromReserve = account.map { reserves.contains($0.id) } ?? false
            if toReserve && !fromReserve {
                category = .economia
                signed = -m.amountCents
            } else if fromReserve && !toReserve {
                category = .economia
            } else {
                category = .neutro
                signed = 0
            }
        } else if m.kind == .income {
            category = .entrada
        } else {
            signed = -m.amountCents
            // diários são os gastos do dia a dia, que saem da carteira; o resto é saída
            category = account?.type == .wallet ? .diario : .saida
        }
        if m.recurrenceId != nil {
            subtitle = m.cardId != nil ? "\(self.card(m.cardId)?.name ?? "Cartão") · todo mês" : subtitle + " · todo mês"
        }
        if let a = account, reserves.contains(a.id), m.kind != .transfer { category = .economia }
        return Entry(id: "m:" + m.id, date: m.occurredOn, movement: m, invoice: nil, category: category,
                     signedCents: signed, planned: m.status == .planned, title: title, subtitle: subtitle,
                     tagIds: m.tagIds)
    }

    /// Descrição sem o "(2/3)" que a API grava nas parcelas.
    static func baseTitle(_ m: Movement) -> String {
        var t = m.description ?? ""
        if let r = t.range(of: #"\s*\(\d+/\d+\)$"#, options: .regularExpression) { t.removeSubrange(r) }
        if t.isEmpty { return m.kind.label }
        return t
    }

    /// Efeito no saldo projetado: compras no cartão não contam (entram pela fatura).
    func balanceEffect(_ e: Entry) -> Int64 {
        guard let m = e.movement else { return e.signedCents }
        if m.cardId != nil { return 0 }
        let reserves = reserveIds
        if m.kind == .transfer {
            let from = m.accountId.map { !reserves.contains($0) } ?? false
            let to = m.destinationAccountId.map { !reserves.contains($0) } ?? false
            return (to ? m.amountCents : 0) - (from ? m.amountCents : 0)
        }
        if let a = m.accountId, reserves.contains(a) { return 0 }
        return m.kind == .income ? m.amountCents : -m.amountCents
    }

    /// Itens que mexem no saldo (Saldos): compras no cartão ficam de fora, transferências neutras também.
    var saldoEntries: [Entry] { entries.filter { $0.movement?.cardId == nil && $0.category != .neutro } }

    /// Quantos lançamentos usam cada tag.
    var tagCounts: [ID: Int] {
        var out: [ID: Int] = [:]
        for m in movements { for t in m.tagIds { out[t, default: 0] += 1 } }
        return out
    }

    /// Data do uso mais recente (até hoje) de cada tag, para ordenar a lista de tags.
    var tagLastUse: [ID: LocalDate] {
        let today = todayDate
        var out: [ID: LocalDate] = [:]
        for m in movements where m.occurredOn <= today {
            for t in m.tagIds where out[t].map({ m.occurredOn > $0 }) ?? true { out[t] = m.occurredOn }
        }
        return out
    }
}
