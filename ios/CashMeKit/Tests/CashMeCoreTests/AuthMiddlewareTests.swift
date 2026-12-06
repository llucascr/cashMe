import Foundation
import HTTPTypes
import OpenAPIRuntime
import XCTest
@testable import CashMeCore

/// Transporte falso: responde de acordo com uma função e registra as chamadas.
final class FakeTransport: ClientTransport, @unchecked Sendable {
    struct Call { var method: HTTPRequest.Method; var path: String; var authorization: String?; var body: String? }
    private let lock = NSLock()
    private(set) var calls: [Call] = []
    let handler: @Sendable (Call) -> (Int, String)

    init(_ handler: @escaping @Sendable (Call) -> (Int, String)) { self.handler = handler }

    func send(_ request: HTTPRequest, body: HTTPBody?, baseURL: URL, operationID: String) async throws
        -> (HTTPResponse, HTTPBody?) {
        var text: String?
        if let body { text = try await String(collecting: body, upTo: 1 << 20) }
        let call = Call(method: request.method, path: request.path ?? "",
                        authorization: request.headerFields[.authorization], body: text)
        lock.withLock { calls.append(call) }
        let (status, json) = handler(call)
        var fields = HTTPFields()
        fields[.contentType] = status >= 400 ? "application/problem+json" : "application/json"
        return (HTTPResponse(status: .init(code: status), headerFields: fields), HTTPBody(json))
    }
}

private func authJSON(_ access: String, _ refresh: String) -> String {
    """
    {"accessToken":"\(access)","refreshToken":"\(refresh)","expiresIn":900,
     "user":{"id":"u1","name":"Lucas","email":"l@x.com","timezone":"America/Sao_Paulo","currency":"BRL"}}
    """
}

private let user = User(id: "u1", name: "Lucas", email: "l@x.com", timezone: "America/Sao_Paulo", currency: "BRL")

final class AuthMiddlewareTests: XCTestCase {
    let url = URL(string: "http://localhost:8080")!

    func testLoginSavesTokensAndSendsBearer() async throws {
        let transport = FakeTransport { call in
            switch call.path {
            case "/api/auth/login": return (200, authJSON("A1", "R1"))
            case "/api/tags": return (200, ##"[{"id":"t1","name":"Mercado","color":"#22C55E"}]"##)
            default: return (404, "{}")
            }
        }
        let store = InMemoryTokenStore()
        let service = CashMeService(serverURL: url, store: store, transport: transport)
        let me = try await service.login(email: "l@x.com", password: "12345678")
        XCTAssertEqual(me.name, "Lucas")
        XCTAssertEqual(store.load()?.refreshToken, "R1")

        let tags = try await service.tags()
        XCTAssertEqual(tags.map(\.name), ["Mercado"])
        XCTAssertNil(transport.calls[0].authorization, "login não leva Bearer")
        XCTAssertEqual(transport.calls[1].authorization, "Bearer A1")
    }

    func testRefreshOnceOn401AndRetry() async throws {
        let transport = FakeTransport { call in
            switch (call.path, call.authorization) {
            case ("/api/auth/refresh", _):
                return call.body?.contains("R1") == true ? (200, authJSON("A2", "R2")) : (401, "{}")
            case ("/api/accounts", "Bearer A2"):
                return (200, #"[{"id":"a1","name":"Nubank","type":"CHECKING","initialBalanceCents":1000,"initialBalanceDate":"2026-12-01","archived":false,"balanceTodayCents":2500}]"#)
            case ("/api/accounts", _): return (401, "{}")
            default: return (404, "{}")
            }
        }
        let store = InMemoryTokenStore(AuthTokens(accessToken: "A1", refreshToken: "R1", user: user))
        let service = CashMeService(serverURL: url, store: store, transport: transport)

        // Três chamadas simultâneas tomam 401: só um refresh pode acontecer (o refresh token é rotativo).
        async let a = service.accounts()
        async let b = service.accounts()
        async let c = service.accounts()
        let results = try await [a, b, c]
        XCTAssertEqual(results.map { $0.first?.balanceTodayCents }, [2500, 2500, 2500])
        XCTAssertEqual(results[0].first?.initialBalanceDate?.iso, "2026-12-01")
        XCTAssertEqual(transport.calls.filter { $0.path == "/api/auth/refresh" }.count, 1)
        XCTAssertEqual(store.load()?.accessToken, "A2")
        XCTAssertEqual(store.load()?.refreshToken, "R2")
    }

    func testRefreshRejectedEndsSession() async throws {
        let transport = FakeTransport { call in
            call.path == "/api/auth/refresh"
                ? (401, #"{"title":"Unauthorized","status":401,"detail":"Refresh token inválido"}"#)
                : (401, "{}")
        }
        let store = InMemoryTokenStore(AuthTokens(accessToken: "A1", refreshToken: "R1", user: user))
        let service = CashMeService(serverURL: url, store: store, transport: transport)
        let expired = expectation(description: "sessão expirada")
        await service.session.setOnExpired { expired.fulfill() }

        do {
            _ = try await service.today()
            XCTFail("deveria falhar")
        } catch let error as APIError {
            XCTAssertEqual(error.message, "Refresh token inválido")
        }
        await fulfillment(of: [expired], timeout: 1)
        XCTAssertNil(store.load())
    }

    func testProblemDetailBecomesMessage() async throws {
        let transport = FakeTransport { _ in
            (422, #"{"type":"about:blank","title":"Unprocessable Content","status":422,"detail":"A fatura está vazia"}"#)
        }
        let service = CashMeService(serverURL: url,
                                    store: InMemoryTokenStore(AuthTokens(accessToken: "A", refreshToken: "R", user: user)),
                                    transport: transport)
        do {
            try await service.payInvoice("i1")
            XCTFail("deveria falhar")
        } catch let error as APIError {
            XCTAssertEqual(error.status, 422)
            XCTAssertEqual(error.message, "A fatura está vazia")
        }
    }

    func testMovementRequestBody() async throws {
        let transport = FakeTransport { call in
            (201, #"[{"id":"m1","kind":"EXPENSE","status":"PLANNED","amountCents":5000,"occurredOn":"2027-01-10","description":"TV","accountId":null,"cardId":"c1","installmentGroupId":"g1","installmentNumber":1,"installmentsCount":2,"tagIds":[]},{"id":"m2","kind":"EXPENSE","status":"PLANNED","amountCents":5000,"occurredOn":"2027-02-10","description":"TV","cardId":"c1","installmentGroupId":"g1","installmentNumber":2,"installmentsCount":2,"tagIds":[]}]"#)
        }
        let service = CashMeService(serverURL: url,
                                    store: InMemoryTokenStore(AuthTokens(accessToken: "A", refreshToken: "R", user: user)),
                                    transport: transport)
        let created = try await service.createMovement(MovementInput(
            kind: .expense, amountCents: 10000, occurredOn: LocalDate(year: 2027, month: 1, day: 10),
            description: "TV", cardId: "c1", installments: 2))
        XCTAssertEqual(created.map(\.title), ["TV (1/2)", "TV (2/2)"])
        let body = try XCTUnwrap(transport.calls.first?.body)
        let json = try JSONSerialization.jsonObject(with: Data(body.utf8)) as? [String: Any]
        XCTAssertEqual(json?["kind"] as? String, "EXPENSE")
        XCTAssertEqual(json?["amountCents"] as? Int, 10000)
        XCTAssertEqual(json?["occurredOn"] as? String, "2027-01-10")
        XCTAssertEqual(json?["installments"] as? Int, 2)
        XCTAssertEqual(json?["cardId"] as? String, "c1")
    }
}
