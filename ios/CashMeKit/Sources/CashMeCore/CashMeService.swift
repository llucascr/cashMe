import CashMeAPI
import Foundation
import HTTPTypes
import OpenAPIRuntime
#if canImport(OpenAPIURLSession)
import OpenAPIURLSession
#endif

/// Fachada sobre o cliente gerado do OpenAPI (`CashMeAPI.Client`): cuida do token, do refresh e dos erros,
/// e devolve os modelos do app. Toda regra de cálculo fica na API.
public final class CashMeService: Sendable {
    public let serverURL: URL
    public let session: SessionState
    private let client: Client

    /// - Parameters:
    ///   - serverURL: endereço da API, ex.: http://localhost:8080 (simulador) ou http://192.168.0.10:8080 (iPhone).
    ///   - transport: URLSessionTransport no app; um transporte falso nos testes.
    public init(serverURL: URL, store: TokenStore, transport: any ClientTransport) {
        self.serverURL = serverURL
        let session = SessionState(store: store)
        self.session = session
        // Cliente sem token, só para o refresh (evita o middleware de auth chamar a si mesmo).
        let plain = Client(serverURL: serverURL, transport: transport, middlewares: [ErrorMiddleware()])
        let refresh: @Sendable (String) async throws -> AuthTokens = { refreshToken in
            do {
                let out = try await plain.authRefresh(body: .json(.init(refreshToken: refreshToken)))
                return try AuthTokens(out.ok.body.json)
            } catch {
                throw APIError.wrap(error, serverURL: serverURL)
            }
        }
        client = Client(serverURL: serverURL, transport: transport,
                        middlewares: [ErrorMiddleware(), AuthMiddleware(session: session, refresh: refresh)])
    }

    #if canImport(OpenAPIURLSession)
    public convenience init(serverURL: URL, store: TokenStore) {
        self.init(serverURL: serverURL, store: store, transport: URLSessionTransport())
    }
    #endif

    /// Executa a chamada e devolve erros com mensagem legível (APIError).
    private func call<T>(_ body: () async throws -> T) async throws -> T {
        do {
            return try await body()
        } catch {
            throw APIError.wrap(error, serverURL: serverURL)
        }
    }

    // MARK: - Autenticação

    public func login(email: String, password: String) async throws -> User {
        let tokens = try await call {
            try AuthTokens(try await client.authLogin(body: .json(.init(email: email, password: password))).ok.body.json)
        }
        await session.set(tokens)
        return tokens.user
    }

    public func register(name: String, email: String, password: String,
                         timezone: String = TimeZone.current.identifier) async throws -> User {
        let tokens = try await call {
            try AuthTokens(try await client.authRegister(body: .json(.init(
                name: name, email: email, password: password, timezone: timezone))).created.body.json)
        }
        await session.set(tokens)
        return tokens.user
    }

    /// Revoga o refresh token na API (melhor esforço) e limpa a sessão local.
    public func logout() async {
        if let refreshToken = await session.current?.refreshToken {
            _ = try? await client.authLogout(body: .json(.init(refreshToken: refreshToken)))
        }
        await session.clear()
    }

    public func me() async throws -> User {
        try await call { User(try await client.authMe().ok.body.json) }
    }

    // MARK: - Contas

    public func accounts() async throws -> [Account] {
        try await call { try await client.accountList().ok.body.json.map(Account.init) }
    }

    @discardableResult
    public func saveAccount(_ input: AccountInput, id: ID? = nil) async throws -> Account {
        let body = Components.Schemas.AccountRequest(
            name: input.name, _type: convert(input.type, default: .checking),
            initialBalanceCents: input.initialBalanceCents, initialBalanceDate: input.initialBalanceDate?.iso,
            archived: input.archived, goalCents: input.goalCents, description: input.description)
        return try await call {
            if let id {
                return Account(try await client.accountUpdate(path: .init(id: id), body: .json(body)).ok.body.json)
            }
            return Account(try await client.accountCreate(body: .json(body)).created.body.json)
        }
    }

    public func archiveAccount(_ id: ID) async throws {
        _ = try await call { try await client.accountArchive(path: .init(id: id)).noContent }
    }

    // MARK: - Cartões e faturas

    public func cards() async throws -> [Card] {
        try await call { try await client.cardList().ok.body.json.map(Card.init) }
    }

    @discardableResult
    public func saveCard(_ input: CardInput, id: ID? = nil) async throws -> Card {
        let body = Components.Schemas.CardRequest(
            name: input.name, limitCents: input.limitCents, closingDay: Int32(input.closingDay),
            dueDay: Int32(input.dueDay), paymentAccountId: input.paymentAccountId, archived: input.archived,
            lastDigits: input.lastDigits, color: input.color, virtual: input.virtual)
        return try await call {
            if let id {
                return Card(try await client.cardUpdate(path: .init(id: id), body: .json(body)).ok.body.json)
            }
            return Card(try await client.cardCreate(body: .json(body)).created.body.json)
        }
    }

    public func archiveCard(_ id: ID) async throws {
        _ = try await call { try await client.cardArchive(path: .init(id: id)).noContent }
    }

    public func invoices(cardId: ID) async throws -> [Invoice] {
        try await call { try await client.cardInvoices(path: .init(id: cardId)).ok.body.json.map(Invoice.init) }
    }

    public func invoiceMovements(_ invoiceId: ID) async throws -> [Movement] {
        try await call {
            try await client.cardInvoiceMovements(path: .init(id: invoiceId)).ok.body.json.map(Movement.init)
        }
    }

    /// Paga a fatura inteira. Sem conta: a conta de pagamento do cartão. Sem data: hoje.
    @discardableResult
    public func payInvoice(_ invoiceId: ID, accountId: ID? = nil, paidOn: LocalDate? = nil) async throws -> Invoice {
        try await call {
            Invoice(try await client.cardPay(path: .init(id: invoiceId),
                                             body: .json(.init(accountId: accountId, paidOn: paidOn?.iso))).ok.body.json)
        }
    }

    @discardableResult
    public func unpayInvoice(_ invoiceId: ID) async throws -> Invoice {
        try await call { Invoice(try await client.cardUnpay(path: .init(id: invoiceId)).ok.body.json) }
    }

    // MARK: - Lançamentos

    public func movements(_ filter: MovementFilter = .init()) async throws -> [Movement] {
        let query = Operations.MovementList.Input.Query(
            from: filter.from?.iso, to: filter.to?.iso, accountId: filter.accountId, cardId: filter.cardId,
            status: convert(filter.status), kind: convert(filter.kind), tagId: filter.tagId)
        return try await call { try await client.movementList(query: query).ok.body.json.map(Movement.init) }
    }

    /// Previstos com data até hoje, esperando confirmação.
    public func pending() async throws -> [Movement] {
        try await call { try await client.movementPending().ok.body.json.map(Movement.init) }
    }

    /// Cria o lançamento; parcelado devolve uma linha por parcela.
    @discardableResult
    public func createMovement(_ input: MovementInput) async throws -> [Movement] {
        let body = Components.Schemas.MovementRequest(
            kind: convert(input.kind, default: .expense), status: convert(input.status),
            amountCents: input.amountCents, occurredOn: input.occurredOn.iso, description: input.description,
            accountId: input.accountId, cardId: input.cardId, destinationAccountId: input.destinationAccountId,
            tagIds: input.tagIds, installments: input.installments.map(Int32.init))
        return try await call { try await client.movementCreate(body: .json(body)).created.body.json.map(Movement.init) }
    }

    /// Altera um lançamento (uma parcela ou ocorrência só).
    @discardableResult
    public func updateMovement(_ id: ID, _ input: MovementInput) async throws -> Movement {
        let body = Components.Schemas.MovementUpdateRequest(
            status: convert(input.status, default: .done), amountCents: input.amountCents,
            occurredOn: input.occurredOn.iso, description: input.description, accountId: input.accountId,
            cardId: input.cardId, destinationAccountId: input.destinationAccountId, tagIds: input.tagIds)
        return try await call {
            Movement(try await client.movementUpdate(path: .init(id: id), body: .json(body)).ok.body.json)
        }
    }

    /// Marca um previsto como realizado, ajustando valor e data se preciso.
    @discardableResult
    public func confirmMovement(_ id: ID, amountCents: Int64? = nil, occurredOn: LocalDate? = nil) async throws -> Movement {
        try await call {
            Movement(try await client.movementConfirm(
                path: .init(id: id), body: .json(.init(amountCents: amountCents, occurredOn: occurredOn?.iso))).ok.body.json)
        }
    }

    public func deleteMovement(_ id: ID) async throws {
        _ = try await call { try await client.movementDelete(path: .init(id: id)).noContent }
    }

    /// Apaga todas as parcelas de uma compra parcelada.
    public func deleteInstallmentGroup(_ groupId: ID) async throws {
        _ = try await call { try await client.movementDeleteGroup(path: .init(id: groupId)).noContent }
    }

    // MARK: - Recorrências

    public func recurrences() async throws -> [Recurrence] {
        try await call { try await client.recurrenceList().ok.body.json.map(Recurrence.init) }
    }

    /// Criar gera os previstos dos próximos 12 meses; alterar vale "desta e das próximas".
    @discardableResult
    public func saveRecurrence(_ input: RecurrenceInput, id: ID? = nil) async throws -> Recurrence {
        let body = Components.Schemas.RecurrenceRequest(
            kind: convert(input.kind, default: .expense), amountCents: input.amountCents,
            description: input.description, accountId: input.accountId, cardId: input.cardId,
            destinationAccountId: input.destinationAccountId, frequency: convert(input.frequency, default: .monthly),
            intervalCount: Int32(input.intervalCount), startDate: input.startDate.iso, endDate: input.endDate?.iso,
            tagIds: input.tagIds)
        return try await call {
            if let id {
                return Recurrence(try await client.recurrenceUpdate(path: .init(id: id), body: .json(body)).ok.body.json)
            }
            return Recurrence(try await client.recurrenceCreate(body: .json(body)).created.body.json)
        }
    }

    /// Encerra a recorrência e apaga os previstos futuros.
    public func deleteRecurrence(_ id: ID) async throws {
        _ = try await call { try await client.recurrenceDelete(path: .init(id: id)).noContent }
    }

    // MARK: - Tags

    public func tags() async throws -> [Tag] {
        try await call { try await client.tagList().ok.body.json.map(Tag.init) }
    }

    @discardableResult
    public func saveTag(name: String, color: String, id: ID? = nil) async throws -> Tag {
        let body = Components.Schemas.TagRequest(name: name, color: color)
        return try await call {
            if let id {
                return Tag(try await client.tagUpdate(path: .init(id: id), body: .json(body)).ok.body.json)
            }
            return Tag(try await client.tagCreate(body: .json(body)).created.body.json)
        }
    }

    public func deleteTag(_ id: ID) async throws {
        _ = try await call { try await client.tagDelete(path: .init(id: id)).noContent }
    }

    // MARK: - Plano, Hoje, projeção e resumo

    /// Meta de sobra do mês ("2026-12"); 0 se não definida.
    public func savingsGoal(month: String) async throws -> Int64 {
        try await call { try await client.planGet(path: .init(month: month)).ok.body.json.savingsGoalCents ?? 0 }
    }

    public func setSavingsGoal(month: String, cents: Int64) async throws {
        _ = try await call {
            try await client.planPut(path: .init(month: month), body: .json(.init(savingsGoalCents: cents))).ok
        }
    }

    public func today() async throws -> Today {
        try await call { Today(try await client.projectionToday().ok.body.json) }
    }

    /// Sem datas: de hoje até o fim do 12º mês à frente.
    public func projection(from: LocalDate? = nil, to: LocalDate? = nil) async throws -> Projection {
        try await call {
            Projection(try await client.projectionProjection(query: .init(from: from?.iso, to: to?.iso)).ok.body.json)
        }
    }

    public func summary(month: String) async throws -> MonthSummary {
        try await call { MonthSummary(try await client.projectionSummary(path: .init(month: month)).ok.body.json) }
    }
}

extension AuthTokens {
    init(_ d: Components.Schemas.AuthResponse) throws {
        guard let access = d.accessToken, let refresh = d.refreshToken, let user = d.user else {
            throw APIError(status: nil, message: "Resposta de login incompleta da API.")
        }
        self.init(accessToken: access, refreshToken: refresh, user: User(user))
    }
}
