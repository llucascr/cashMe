import CashMeCore
import Foundation
import Observation

/// Estado global do app: endereço da API, sessão e os cadastros que os formulários usam (contas, cartões, tags).
@MainActor
@Observable
final class AppModel {
    static let defaultServer = "http://localhost:8080"
    private static let serverKey = "cashme.serverURL"

    private(set) var api: CashMeService
    private(set) var serverURL: URL
    var user: User?

    var accounts: [Account] = []
    var cards: [Card] = []
    var tags: [Tag] = []

    var activeAccounts: [Account] { accounts.filter { !$0.archived } }
    var activeCards: [Card] { cards.filter { !$0.archived } }

    init() {
        let saved = UserDefaults.standard.string(forKey: Self.serverKey)
        let url = URL(string: saved ?? Self.defaultServer) ?? URL(string: Self.defaultServer)!
        let store = KeychainTokenStore()
        serverURL = url
        user = store.load()?.user
        api = CashMeService(serverURL: url, store: store)
        watchSession()
    }

    /// Troca o endereço da API. Os tokens são de um servidor só, então a sessão é encerrada.
    func setServer(_ text: String) async throws {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard let url = URL(string: trimmed), url.scheme?.hasPrefix("http") == true, url.host != nil else {
            throw APIError(status: nil, message: "Endereço inválido. Exemplo: http://192.168.0.10:8080")
        }
        guard url != serverURL else { return }
        await api.logout()
        UserDefaults.standard.set(url.absoluteString, forKey: Self.serverKey)
        serverURL = url
        api = CashMeService(serverURL: url, store: KeychainTokenStore())
        user = nil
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
        accounts = []
        cards = []
        tags = []
    }

    /// Recarrega contas, cartões e tags (usados nos formulários e para mostrar nomes).
    func loadReference() async throws {
        async let a = api.accounts()
        async let c = api.cards()
        async let t = api.tags()
        (accounts, cards, tags) = try await (a, c, t)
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
