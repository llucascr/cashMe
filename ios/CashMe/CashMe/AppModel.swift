import CashMeCore
import Foundation
import Observation

/// Estado global do app: endereço da API, sessão e os cadastros que os formulários usam (contas, cartões, tags).
@MainActor
@Observable
final class AppModel {
    /// Backend de produção no Railway (serviço "api"). É o padrão sempre que nada mais for configurado.
    static let defaultServer = "https://backend-production-46a81dee.up.railway.app"

    /// Endereço da API, definido no Xcode (sem ele, o backend do Railway):
    /// 1. variável de ambiente CASHME_API_URL do scheme (Edit Scheme > Run > Arguments), só quando roda pelo Xcode;
    /// 2. CASHME_API_URL do Config/API.xcconfig (Railway) ou do Config/Local.xcconfig (API local),
    ///    gravado no Info.plist (vale também abrindo o app pelo iPhone).
    static var configuredServer: String? {
        let candidates = [
            ProcessInfo.processInfo.environment["CASHME_API_URL"],
            Bundle.main.object(forInfoDictionaryKey: "CashMeAPIURL") as? String,
        ]
        return candidates
            .compactMap { $0?.trimmingCharacters(in: .whitespacesAndNewlines) }
            .first { !$0.isEmpty && !$0.contains("$(") }
    }

    private(set) var api: CashMeService
    private(set) var serverURL: URL
    var user: User?

    /// Tudo o que as telas mostram, carregado de uma vez por `reload()`.
    var data = AppData()
    var loading = false
    /// Editor de lançamento aberto (novo ou edição), apresentado pela RootView.
    var composer: ComposeRequest?
    var loadError: String?
    /// Muda a cada recarga, para as telas atualizarem.
    private(set) var version = 0

    var accounts: [Account] {
        get { data.accounts }
        set { data.accounts = newValue }
    }
    var cards: [Card] {
        get { data.cards }
        set { data.cards = newValue }
    }
    var tags: [Tag] {
        get { data.tags }
        set { data.tags = newValue }
    }

    var activeAccounts: [Account] { accounts.filter { !$0.archived } }
    var activeCards: [Card] { cards.filter { !$0.archived } }

    init() {
        let url = URL(string: Self.configuredServer ?? Self.defaultServer) ?? URL(string: Self.defaultServer)!
        let store = KeychainTokenStore()
        // Testes de interface começam sempre sem sessão (o Keychain do simulador sobrevive entre execuções).
        if ProcessInfo.processInfo.arguments.contains("-uiTestReset") { store.clear() }
        serverURL = url
        user = store.load()?.user
        api = CashMeService(serverURL: url, store: store)
        watchSession()
    }

    func login(email: String, password: String) async throws {
        user = try await api.login(email: email, password: password)
    }

    func register(name: String, email: String, password: String) async throws {
        user = try await api.register(name: name, email: email, password: password)
    }

    func logout() async {
        await api.logout()
        user = nil
        data = AppData()
    }

    /// Recarrega tudo depois de uma gravação (os formulários antigos chamam este nome).
    func loadReference() async throws {
        try await reload()
    }

    /// Carrega contas, cartões, tags, recorrências, lançamentos, faturas, Hoje e a projeção de 12 meses.
    func reload() async throws {
        loading = true
        defer { loading = false }
        do {
            async let a = api.accounts()
            async let c = api.cards()
            async let t = api.tags()
            async let r = api.recurrences()
            async let m = api.movements()
            async let today = api.today()
            // A projeção começa no dia 1 do mês atual (como na web), para Saldos ter o saldo certo dos dias que já passaram.
            let now = LocalDate.today()
            async let p = api.projection(from: LocalDate(year: now.year, month: now.month, day: 1))
            var next = AppData()
            next.accounts = try await a
            next.cards = try await c
            next.tags = try await t
            next.recurrences = try await r
            next.movements = try await m
            next.today = try await today
            next.projection = try await p
            let service = api
            let cardIds = next.cards.map(\.id)
            next.invoices = try await withThrowingTaskGroup(of: [Invoice].self) { group in
                for id in cardIds { group.addTask { try await service.invoices(cardId: id) } }
                var all: [Invoice] = []
                for try await list in group { all += list }
                return all
            }
            data = next
            loadError = nil
            version += 1
        } catch {
            loadError = error.localizedDescription
            throw error
        }
    }

    /// Busca na API o saldo dia a dia de um mês anterior ao atual, para Saldos mostrar meses que já passaram.
    /// Fica guardado até a próxima recarga (`reload()` começa um `AppData` novo).
    func loadPastMonth(_ month: String) async {
        guard month < data.currentMonth, data.pastBalances[YM.first(month)] == nil else { return }
        let started = version
        guard let p = try? await api.projection(from: YM.first(month), to: YM.last(month)), started == version else { return }
        for d in p.days { data.pastBalances[d.date] = d.balanceCents }
    }

    func accountName(_ id: ID?) -> String {
        guard let id else { return "—" }
        return accounts.first { $0.id == id }?.name ?? "—"
    }

    func cardName(_ id: ID?) -> String {
        guard let id else { return "—" }
        return cards.first { $0.id == id }?.name ?? "—"
    }

    func tag(_ id: ID) -> Tag? { tags.first { $0.id == id } }

    /// "Nubank", "💳 Roxinho" ou "Nubank → Caixinha".
    func whereText(accountId: ID?, cardId: ID?, destinationAccountId: ID?) -> String {
        if let cardId { return "💳 " + cardName(cardId) }
        if let destinationAccountId { return accountName(accountId) + " → " + accountName(destinationAccountId) }
        return accountName(accountId)
    }

    private func watchSession() {
        let api = self.api
        let onExpired: @Sendable () -> Void = { [weak self] in
            Task { @MainActor in
                guard let self, self.api === api else { return }
                self.user = nil
            }
        }
        Task { await api.session.setOnExpired(onExpired) }
    }
}
