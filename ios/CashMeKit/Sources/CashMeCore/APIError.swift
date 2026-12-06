import Foundation
import HTTPTypes
import OpenAPIRuntime

/// Erro com mensagem legível. A API devolve ProblemDetail ({ "title", "detail", "status" }) nos erros.
public struct APIError: Error, LocalizedError, Equatable, Sendable {
    public var status: Int?
    public var message: String

    public init(status: Int?, message: String) {
        self.status = status
        self.message = message
    }

    public var errorDescription: String? { message }

    static func from(status: Int, body: Data?) -> APIError {
        struct Problem: Decodable { var title: String?; var detail: String? }
        let problem = body.flatMap { try? JSONDecoder().decode(Problem.self, from: $0) }
        if let detail = problem?.detail, !detail.isEmpty {
            return APIError(status: status, message: detail)
        }
        switch status {
        case 401: return APIError(status: status, message: "Sessão expirada. Entre de novo.")
        case 403: return APIError(status: status, message: "Sem permissão para isso.")
        case 404: return APIError(status: status, message: "Não encontrado.")
        default: return APIError(status: status, message: problem?.title ?? "Erro \(status) da API.")
        }
    }

    /// Tira o erro de dentro do ClientError do runtime e traduz falha de rede.
    static func wrap(_ error: Error, serverURL: URL) -> Error {
        if let api = error as? APIError { return api }
        if let client = error as? ClientError { return wrap(client.underlyingError, serverURL: serverURL) }
        if let url = error as? URLError {
            if url.code == .cancelled { return url }
            return APIError(status: nil, message:
                "Não consegui falar com a API em \(serverURL.absoluteString). Ela está rodando? (\(url.localizedDescription))")
        }
        if error is CancellationError { return error }
        return APIError(status: nil, message: String(describing: error))
    }
}

/// Transforma qualquer resposta que não seja 2xx num APIError, com a mensagem do ProblemDetail.
/// Assim o código gerado só vê respostas de sucesso.
struct ErrorMiddleware: ClientMiddleware {
    func intercept(_ request: HTTPRequest, body: HTTPBody?, baseURL: URL, operationID: String,
                   next: (HTTPRequest, HTTPBody?, URL) async throws -> (HTTPResponse, HTTPBody?))
        async throws -> (HTTPResponse, HTTPBody?) {
        let (response, responseBody) = try await next(request, body, baseURL)
        guard response.status.kind == .successful else {
            var data: Data?
            if let responseBody { data = try? await Data(collecting: responseBody, upTo: 64 * 1024) }
            throw APIError.from(status: response.status.code, body: data)
        }
        return (response, responseBody)
    }
}
