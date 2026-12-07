import CashMeAPI
import Foundation

// Modelos do app, convertidos dos tipos gerados do OpenAPI (Components.Schemas). Os tipos gerados têm todos os
// campos opcionais porque o contrato não marca `required` nas respostas; aqui os campos ganham valor padrão e
// as datas viram LocalDate. Nenhuma regra de cálculo: tudo vem pronto da API.

public typealias ID = String

public enum AccountType: String, CaseIterable, Codable, Sendable, Identifiable {
    case checking = "CHECKING", wallet = "WALLET", savings = "SAVINGS", reserve = "RESERVE"
    public var id: String { rawValue }
    public var label: String {
        switch self {
        case .checking: "Corrente"
        case .wallet: "Carteira"
        case .savings: "Poupança"
        case .reserve: "Reserva"
        }
    }
}

public enum MovementKind: String, CaseIterable, Codable, Sendable, Identifiable {
    case income = "INCOME", expense = "EXPENSE", transfer = "TRANSFER"
    public var id: String { rawValue }
    public var label: String {
        switch self {
        case .income: "Entrada"
        case .expense: "Saída"
        case .transfer: "Transferência"
        }
    }
}

public enum MovementStatus: String, CaseIterable, Codable, Sendable, Identifiable {
    case planned = "PLANNED", done = "DONE"
    public var id: String { rawValue }
    public var label: String { self == .done ? "realizado" : "previsto" }
}

public enum Frequency: String, CaseIterable, Codable, Sendable, Identifiable {
    case weekly = "WEEKLY", monthly = "MONTHLY", yearly = "YEARLY"
    public var id: String { rawValue }
    public var label: String {
        switch self {
        case .weekly: "Semanal"
        case .monthly: "Mensal"
        case .yearly: "Anual"
        }
    }
}

public enum InvoiceStatus: String, CaseIterable, Codable, Sendable {
    case open = "OPEN", closed = "CLOSED", paid = "PAID"
    public var label: String {
        switch self {
        case .open: "aberta"
        case .closed: "fechada"
        case .paid: "paga"
        }
    }
}

/// Converte entre enums de String com os mesmos valores (os gerados e os do app).
func convert<A: RawRepresentable, B: RawRepresentable>(_ a: A?, default value: B) -> B
where A.RawValue == String, B.RawValue == String {
    a.flatMap { B(rawValue: $0.rawValue) } ?? value
}

func convert<A: RawRepresentable, B: RawRepresentable>(_ a: A?) -> B?
where A.RawValue == String, B.RawValue == String {
    a.flatMap { B(rawValue: $0.rawValue) }
}

public struct User: Hashable, Codable, Sendable {
    public var id: ID
    public var name: String
    public var email: String
    public var timezone: String
    public var currency: String

    public init(id: ID, name: String, email: String, timezone: String, currency: String) {
        self.id = id
        self.name = name
        self.email = email
        self.timezone = timezone
        self.currency = currency
    }

    init(_ d: Components.Schemas.UserResponse) {
        self.init(id: d.id ?? "", name: d.name ?? "", email: d.email ?? "", timezone: d.timezone ?? "",
                  currency: d.currency ?? "BRL")
    }
}

public struct Account: Identifiable, Hashable, Sendable {
    public var id: ID
    public var name: String
    public var type: AccountType
    public var initialBalanceCents: Int64
    public var initialBalanceDate: LocalDate?
    public var archived: Bool
    public var balanceTodayCents: Int64
    /// Meta de valor (contas de reserva); nil se não tem.
    public var goalCents: Int64?
    /// Texto livre, ex.: "Poupança · rende 100% do CDI".
    public var description: String?

    init(_ d: Components.Schemas.AccountResponse) {
        id = d.id ?? ""
        name = d.name ?? ""
        type = convert(d._type, default: .checking)
        initialBalanceCents = d.initialBalanceCents ?? 0
        initialBalanceDate = LocalDate(iso: d.initialBalanceDate)
        archived = d.archived ?? false
        balanceTodayCents = d.balanceTodayCents ?? 0
        goalCents = d.goalCents
        description = d.description
    }
}

public struct Card: Identifiable, Hashable, Sendable {
    public var id: ID
    public var name: String
    public var limitCents: Int64
    public var availableLimitCents: Int64
    public var closingDay: Int
    public var dueDay: Int
    public var paymentAccountId: ID
    public var archived: Bool
    /// Final do número, ex.: "3108".
    public var lastDigits: String?
    /// Cor do cartão no design: VIOLET, GREEN ou GRAPHITE.
    public var color: String
    public var virtual: Bool

    init(_ d: Components.Schemas.CardResponse) {
        id = d.id ?? ""
        name = d.name ?? ""
        limitCents = d.limitCents ?? 0
        availableLimitCents = d.availableLimitCents ?? 0
        closingDay = Int(d.closingDay ?? 1)
        dueDay = Int(d.dueDay ?? 1)
        paymentAccountId = d.paymentAccountId ?? ""
        archived = d.archived ?? false
        lastDigits = d.lastDigits
        color = d.color ?? "VIOLET"
        virtual = d.virtual ?? false
    }
}

public struct Invoice: Identifiable, Hashable, Sendable {
    public var id: ID
    public var cardId: ID
    /// "2026-12"
    public var referenceMonth: String
    public var closingDate: LocalDate?
    public var dueDate: LocalDate?
    public var status: InvoiceStatus
    public var totalCents: Int64
    public var paymentMovementId: ID?

    init(_ d: Components.Schemas.InvoiceResponse) {
        id = d.id ?? ""
        cardId = d.cardId ?? ""
        referenceMonth = d.referenceMonth ?? ""
        closingDate = LocalDate(iso: d.closingDate)
        dueDate = LocalDate(iso: d.dueDate)
        status = convert(d.status, default: .open)
        totalCents = d.totalCents ?? 0
        paymentMovementId = d.paymentMovementId
    }
}

public struct Movement: Identifiable, Hashable, Sendable {
    public var id: ID
    public var kind: MovementKind
    public var status: MovementStatus
    public var amountCents: Int64
    public var occurredOn: LocalDate
    public var description: String?
    public var accountId: ID?
    public var cardId: ID?
    public var invoiceId: ID?
    public var destinationAccountId: ID?
    public var paidInvoiceId: ID?
    public var recurrenceId: ID?
    public var installmentGroupId: ID?
    public var installmentNumber: Int?
    public var installmentsCount: Int?
    public var tagIds: [ID]

    init(_ d: Components.Schemas.MovementResponse) {
        id = d.id ?? ""
        kind = convert(d.kind, default: .expense)
        status = convert(d.status, default: .planned)
        amountCents = d.amountCents ?? 0
        occurredOn = LocalDate(iso: d.occurredOn) ?? .today()
        description = d.description
        accountId = d.accountId
        cardId = d.cardId
        invoiceId = d.invoiceId
        destinationAccountId = d.destinationAccountId
        paidInvoiceId = d.paidInvoiceId
        recurrenceId = d.recurrenceId
        installmentGroupId = d.installmentGroupId
        installmentNumber = d.installmentNumber.map(Int.init)
        installmentsCount = d.installmentsCount.map(Int.init)
        tagIds = d.tagIds ?? []
    }

    /// Descrição para a lista. A API já grava "Fone (1/3)" nas parcelas; só completa se faltar.
    public var title: String {
        let base = (description?.isEmpty == false ? description! : "—")
        if let n = installmentNumber, let total = installmentsCount, !base.hasSuffix("(\(n)/\(total))") {
            return "\(base) (\(n)/\(total))"
        }
        return base
    }
}

public struct Recurrence: Identifiable, Hashable, Sendable {
    public var id: ID
    public var kind: MovementKind
    public var amountCents: Int64
    public var description: String
    public var accountId: ID?
    public var cardId: ID?
    public var destinationAccountId: ID?
    public var frequency: Frequency
    public var intervalCount: Int
    public var startDate: LocalDate
    public var endDate: LocalDate?
    public var generatedUntil: LocalDate?
    public var active: Bool
    public var tagIds: [ID]
    public var nextOccurrence: LocalDate?

    init(_ d: Components.Schemas.RecurrenceResponse) {
        id = d.id ?? ""
        kind = convert(d.kind, default: .expense)
        amountCents = d.amountCents ?? 0
        description = d.description ?? ""
        accountId = d.accountId
        cardId = d.cardId
        destinationAccountId = d.destinationAccountId
        frequency = convert(d.frequency, default: .monthly)
        intervalCount = Int(d.intervalCount ?? 1)
        startDate = LocalDate(iso: d.startDate) ?? .today()
        endDate = LocalDate(iso: d.endDate)
        generatedUntil = LocalDate(iso: d.generatedUntil)
        active = d.active ?? true
        tagIds = d.tagIds ?? []
        nextOccurrence = LocalDate(iso: d.nextOccurrence)
    }
}

public struct Tag: Identifiable, Hashable, Sendable {
    public var id: ID
    public var name: String
    /// "#RRGGBB"
    public var color: String

    init(_ d: Components.Schemas.TagResponse) {
        id = d.id ?? ""
        name = d.name ?? ""
        color = d.color ?? "#64748B"
    }
}

public struct UpcomingItem: Identifiable, Hashable, Sendable {
    public enum ItemType: String, Sendable { case movement = "MOVEMENT", invoice = "INVOICE" }
    public var id: String { "\(sourceId)-\(date.iso)" }
    public var sourceId: ID
    public var date: LocalDate
    public var type: ItemType
    public var description: String?
    public var amountCents: Int64
    public var kind: MovementKind

    init(_ d: Components.Schemas.UpcomingItem) {
        sourceId = d.id ?? ""
        date = LocalDate(iso: d.date) ?? .today()
        type = d._type.flatMap(ItemType.init(rawValue:)) ?? .movement
        description = d.description
        amountCents = d.amountCents ?? 0
        kind = d.kind.flatMap(MovementKind.init(rawValue:)) ?? .expense
    }
}

public struct Today: Hashable, Sendable {
    public var today: LocalDate
    public var balanceTodayCents: Int64
    public var endOfMonthBalanceCents: Int64
    public var savingsGoalCents: Int64
    public var daysRemaining: Int
    public var dailyAvailableCents: Int64
    public var spentTodayCents: Int64
    public var remainingTodayCents: Int64
    public var firstNegativeDate: LocalDate?
    public var pendingCount: Int
    public var upcoming: [UpcomingItem]

    init(_ d: Components.Schemas.TodayResponse) {
        today = LocalDate(iso: d.today) ?? .today()
        balanceTodayCents = d.balanceTodayCents ?? 0
        endOfMonthBalanceCents = d.endOfMonthBalanceCents ?? 0
        savingsGoalCents = d.savingsGoalCents ?? 0
        daysRemaining = Int(d.daysRemaining ?? 0)
        dailyAvailableCents = d.dailyAvailableCents ?? 0
        spentTodayCents = d.spentTodayCents ?? 0
        remainingTodayCents = d.remainingTodayCents ?? 0
        firstNegativeDate = LocalDate(iso: d.firstNegativeDate)
        pendingCount = Int(d.pendingCount ?? 0)
        upcoming = (d.upcoming ?? []).map(UpcomingItem.init)
    }
}

public struct DayBalance: Identifiable, Hashable, Sendable {
    public var id: LocalDate { date }
    public var date: LocalDate
    public var balanceCents: Int64
}

public struct MonthBalance: Identifiable, Hashable, Sendable {
    public var id: String { month }
    /// "2026-12"
    public var month: String
    public var endBalanceCents: Int64
    public var minBalanceCents: Int64
    public var minBalanceDate: LocalDate?
}

public struct Projection: Hashable, Sendable {
    public var from: LocalDate
    public var to: LocalDate
    public var days: [DayBalance]
    public var months: [MonthBalance]
    public var firstNegativeDate: LocalDate?

    init(_ d: Components.Schemas.ProjectionResponse) {
        days = (d.days ?? []).compactMap { day in
            LocalDate(iso: day.date).map { DayBalance(date: $0, balanceCents: day.balanceCents ?? 0) }
        }
        months = (d.months ?? []).map {
            MonthBalance(month: $0.month ?? "", endBalanceCents: $0.endBalanceCents ?? 0,
                         minBalanceCents: $0.minBalanceCents ?? 0, minBalanceDate: LocalDate(iso: $0.minBalanceDate))
        }
        from = LocalDate(iso: d.from) ?? days.first?.date ?? .today()
        to = LocalDate(iso: d.to) ?? days.last?.date ?? .today()
        firstNegativeDate = LocalDate(iso: d.firstNegativeDate)
    }
}

public struct TagTotal: Identifiable, Hashable, Sendable {
    public var id: String { tagId }
    public var tagId: ID
    public var name: String
    public var color: String
    public var totalCents: Int64
}

public struct MonthSummary: Hashable, Sendable {
    public var month: String
    public var incomeCents: Int64
    public var expenseCents: Int64
    public var savedCents: Int64
    public var savingsGoalCents: Int64
    public var reserveNetCents: Int64
    public var expensesByTag: [TagTotal]
    public var untaggedExpenseCents: Int64

    init(_ d: Components.Schemas.MonthSummary) {
        month = d.month ?? ""
        incomeCents = d.incomeCents ?? 0
        expenseCents = d.expenseCents ?? 0
        savedCents = d.savedCents ?? 0
        savingsGoalCents = d.savingsGoalCents ?? 0
        reserveNetCents = d.reserveNetCents ?? 0
        expensesByTag = (d.expensesByTag ?? []).map {
            TagTotal(tagId: $0.tagId ?? "", name: $0.name ?? "", color: $0.color ?? "#64748B", totalCents: $0.totalCents ?? 0)
        }
        untaggedExpenseCents = d.untaggedExpenseCents ?? 0
    }
}

// MARK: - Entradas dos formulários

public struct AccountInput: Hashable, Sendable {
    public var name: String
    public var type: AccountType
    public var initialBalanceCents: Int64
    /// nil = hoje (a API decide no fuso do usuário).
    public var initialBalanceDate: LocalDate?
    public var archived: Bool
    public var goalCents: Int64?
    public var description: String?

    public init(name: String = "", type: AccountType = .checking, initialBalanceCents: Int64 = 0,
                initialBalanceDate: LocalDate? = nil, archived: Bool = false, goalCents: Int64? = nil,
                description: String? = nil) {
        self.name = name
        self.type = type
        self.initialBalanceCents = initialBalanceCents
        self.initialBalanceDate = initialBalanceDate
        self.archived = archived
        self.goalCents = goalCents
        self.description = description
    }

    public init(_ a: Account) {
        self.init(name: a.name, type: a.type, initialBalanceCents: a.initialBalanceCents,
                  initialBalanceDate: a.initialBalanceDate, archived: a.archived, goalCents: a.goalCents,
                  description: a.description)
    }
}

public struct CardInput: Hashable, Sendable {
    public var name: String
    public var limitCents: Int64
    public var closingDay: Int
    public var dueDay: Int
    public var paymentAccountId: ID
    public var archived: Bool
    public var lastDigits: String?
    public var color: String
    public var virtual: Bool

    public init(name: String = "", limitCents: Int64 = 0, closingDay: Int = 1, dueDay: Int = 10,
                paymentAccountId: ID = "", archived: Bool = false, lastDigits: String? = nil,
                color: String = "VIOLET", virtual: Bool = false) {
        self.name = name
        self.limitCents = limitCents
        self.closingDay = closingDay
        self.dueDay = dueDay
        self.paymentAccountId = paymentAccountId
        self.archived = archived
        self.lastDigits = lastDigits
        self.color = color
        self.virtual = virtual
    }

    public init(_ c: Card) {
        self.init(name: c.name, limitCents: c.limitCents, closingDay: c.closingDay, dueDay: c.dueDay,
                  paymentAccountId: c.paymentAccountId, archived: c.archived, lastDigits: c.lastDigits,
                  color: c.color, virtual: c.virtual)
    }
}

/// Lançamento novo ou alterado. Informe accountId ou cardId (cartão só em saída); transferência pede destino.
public struct MovementInput: Hashable, Sendable {
    public var kind: MovementKind
    /// nil na criação: a API decide (realizado se a data já chegou, previsto se é futura).
    public var status: MovementStatus?
    public var amountCents: Int64
    public var occurredOn: LocalDate
    public var description: String?
    public var accountId: ID?
    public var cardId: ID?
    public var destinationAccountId: ID?
    public var tagIds: [ID]
    /// Só na criação; com 2 ou mais, amountCents é o total da compra.
    public var installments: Int?

    public init(kind: MovementKind = .expense, status: MovementStatus? = nil, amountCents: Int64 = 0,
                occurredOn: LocalDate = .today(), description: String? = nil, accountId: ID? = nil,
                cardId: ID? = nil, destinationAccountId: ID? = nil, tagIds: [ID] = [], installments: Int? = nil) {
        self.kind = kind
        self.status = status
        self.amountCents = amountCents
        self.occurredOn = occurredOn
        self.description = description
        self.accountId = accountId
        self.cardId = cardId
        self.destinationAccountId = destinationAccountId
        self.tagIds = tagIds
        self.installments = installments
    }

    public init(_ m: Movement) {
        self.init(kind: m.kind, status: m.status, amountCents: m.amountCents, occurredOn: m.occurredOn,
                  description: m.description, accountId: m.accountId, cardId: m.cardId,
                  destinationAccountId: m.destinationAccountId, tagIds: m.tagIds)
    }
}

public struct RecurrenceInput: Hashable, Sendable {
    public var kind: MovementKind
    public var amountCents: Int64
    public var description: String
    public var accountId: ID?
    public var cardId: ID?
    public var destinationAccountId: ID?
    public var frequency: Frequency
    public var intervalCount: Int
    public var startDate: LocalDate
    public var endDate: LocalDate?
    public var tagIds: [ID]

    public init(kind: MovementKind = .expense, amountCents: Int64 = 0, description: String = "",
                accountId: ID? = nil, cardId: ID? = nil, destinationAccountId: ID? = nil,
                frequency: Frequency = .monthly, intervalCount: Int = 1, startDate: LocalDate = .today(),
                endDate: LocalDate? = nil, tagIds: [ID] = []) {
        self.kind = kind
        self.amountCents = amountCents
        self.description = description
        self.accountId = accountId
        self.cardId = cardId
        self.destinationAccountId = destinationAccountId
        self.frequency = frequency
        self.intervalCount = intervalCount
        self.startDate = startDate
        self.endDate = endDate
        self.tagIds = tagIds
    }

    public init(_ r: Recurrence) {
        self.init(kind: r.kind, amountCents: r.amountCents, description: r.description, accountId: r.accountId,
                  cardId: r.cardId, destinationAccountId: r.destinationAccountId, frequency: r.frequency,
                  intervalCount: r.intervalCount, startDate: r.startDate, endDate: r.endDate, tagIds: r.tagIds)
    }
}

public struct MovementFilter: Hashable, Sendable {
    public var from: LocalDate?
    public var to: LocalDate?
    public var accountId: ID?
    public var cardId: ID?
    public var status: MovementStatus?
    public var kind: MovementKind?
    public var tagId: ID?

    public init(from: LocalDate? = nil, to: LocalDate? = nil, accountId: ID? = nil, cardId: ID? = nil,
                status: MovementStatus? = nil, kind: MovementKind? = nil, tagId: ID? = nil) {
        self.from = from
        self.to = to
        self.accountId = accountId
        self.cardId = cardId
        self.status = status
        self.kind = kind
        self.tagId = tagId
    }

    /// Do dia 1 ao último dia do mês informado.
    public static func month(_ year: Int, _ month: Int) -> MovementFilter {
        let last = Calendar(identifier: .gregorian)
            .range(of: .day, in: .month, for: LocalDate(year: year, month: month, day: 1).date())?.count ?? 28
        return MovementFilter(from: LocalDate(year: year, month: month, day: 1),
                              to: LocalDate(year: year, month: month, day: last))
    }
}
