import Foundation
import HTTPTypes
import OpenAPIRuntime

/// O que fica guardado entre aberturas do app: tokens e o usuário.
public struct AuthTokens: Codable, Hashable, Sendable {
    public var accessToken: String
    public var refreshToken: String
    public var user: User

    public init(accessToken: String, refreshToken: String, user: User) {
        self.accessToken = accessToken
        self.refreshToken = refreshToken
        self.user = user
    }
}

/// Onde os tokens ficam guardados. No iPhone: KeychainTokenStore.
public protocol TokenStore: Sendable {
    func load() -> AuthTokens?
    func save(_ tokens: AuthTokens)
    func clear()
}

public final class InMemoryTokenStore: TokenStore, @unchecked Sendable {
    private let lock = NSLock()
    private var tokens: AuthTokens?

    public init(_ tokens: AuthTokens? = nil) { self.tokens = tokens }

    public func load() -> AuthTokens? { lock.withLock { tokens } }
    public func save(_ tokens: AuthTokens) { lock.withLock { self.tokens = tokens } }
    public func clear() { lock.withLock { tokens = nil } }
}

/// Estado da sessão. Garante um único refresh por vez: se várias chamadas tomam 401 juntas,
/// todas esperam a mesma troca de token (o refresh token é rotativo e só vale uma vez).
public actor SessionState {
    private let store: TokenStore
    private var tokens: AuthTokens?
    private var refreshing: Task<AuthTokens, Error>?
    private var onExpired: (@Sendable () -> Void)?

    public init(store: TokenStore) {
        self.store = store
        self.tokens = store.load()
    }

    public var current: AuthTokens? { tokens }

    public func setOnExpired(_ handler: (@Sendable () -> Void)?) { onExpired = handler }

    public func set(_ tokens: AuthTokens) {
        self.tokens = tokens
        store.save(tokens)
    }

    public func clear() {
        tokens = nil
        store.clear()
    }

    /// Troca o refresh token por um novo par. `failedAccess` é o access token que tomou 401: se outro refresh
    /// já trocou o token nesse meio tempo, devolve o novo sem chamar a API de novo.
    func refresh(after failedAccess: String,
                 using call: @escaping @Sendable (String) async throws -> AuthTokens) async throws -> AuthTokens {
        if let tokens, tokens.accessToken != failedAccess { return tokens }
        if let refreshing { return try await refreshing.value }
        guard let refreshToken = tokens?.refreshToken else {
            throw APIError(status: 401, message: "Sessão expirada. Entre de novo.")
        }
        let task = Task { try await call(refreshToken) }
        refreshing = task
        defer { refreshing = nil }
        do {
            let new = try await task.value
            set(new)
            return new
        } catch {
            // Refresh recusado: a sessão acabou. Erro de rede não derruba a sessão.
            if (error as? APIError)?.status != nil {
                clear()
                onExpired?()
            }
            throw error
        }
    }
}

/// Põe o Bearer em toda chamada fora de /api/auth/ e, num 401, troca o refresh token uma vez e repete a chamada.
struct AuthMiddleware: ClientMiddleware {
    let session: SessionState
    let refresh: @Sendable (String) async throws -> AuthTokens

    func intercept(_ request: HTTPRequest, body: HTTPBody?, baseURL: URL, operationID: String,
                   next: (HTTPRequest, HTTPBody?, URL) async throws -> (HTTPResponse, HTTPBody?))
        async throws -> (HTTPResponse, HTTPBody?) {
        if request.path?.hasPrefix("/api/auth/") == true {
            return try await next(request, body, baseURL)
        }
        guard let access = await session.current?.accessToken else {
            return try await next(request, body, baseURL)
        }
        let (response, responseBody) = try await next(authorized(request, access), body, baseURL)
        guard response.status == .unauthorized else { return (response, responseBody) }

        let new = try await session.refresh(after: access, using: refresh)
        return try await next(authorized(request, new.accessToken), body, baseURL)
    }

    private func authorized(_ request: HTTPRequest, _ token: String) -> HTTPRequest {
        var r = request
        r.headerFields[.authorization] = "Bearer \(token)"
        return r
    }
}

#if canImport(Security)
import Security

/// Guarda os tokens no Keychain do aparelho.
public final class KeychainTokenStore: TokenStore {
    private let service: String
    private let account = "auth"

    public init(service: String = "com.cashme.app") { self.service = service }

    private var query: [String: Any] {
        [kSecClass as String: kSecClassGenericPassword,
         kSecAttrService as String: service,
         kSecAttrAccount as String: account]
    }

    public func load() -> AuthTokens? {
        var q = query
        q[kSecReturnData as String] = true
        q[kSecMatchLimit as String] = kSecMatchLimitOne
        var item: CFTypeRef?
        guard SecItemCopyMatching(q as CFDictionary, &item) == errSecSuccess, let data = item as? Data else { return nil }
        return try? JSONDecoder().decode(AuthTokens.self, from: data)
    }

    public func save(_ tokens: AuthTokens) {
        guard let data = try? JSONEncoder().encode(tokens) else { return }
        SecItemDelete(query as CFDictionary)
        var q = query
        q[kSecValueData as String] = data
        q[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        SecItemAdd(q as CFDictionary, nil)
    }

    public func clear() {
        SecItemDelete(query as CFDictionary)
    }
}
#endif
