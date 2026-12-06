# CashMe iOS (app de teste)

App SwiftUI nativo **só para testar** a API, com as mesmas telas do front web: Hoje, Lançamentos, Projeção (Swift Charts), Contas, Cartões (faturas), Recorrências e Tags. Nenhuma regra de cálculo fica no app: tudo vem pronto da API.

| Pasta | O que é |
|---|---|
| `CashMeKit/` | Pacote Swift sem UI. `CashMeAPI` é o **cliente gerado do OpenAPI** (swift-openapi-generator, a partir de `Sources/CashMeAPI/openapi.json`, a cada build). `CashMeCore` tem os modelos do app, a sessão (Bearer, refresh rotativo com um único refresh por vez, tokens no Keychain) e a formatação de reais e datas. Compila e testa no Linux. |
| `CashMe/` | O app SwiftUI (iOS 17+). O projeto Xcode é gerado pelo XcodeGen a partir de `project.yml`. |
| `scripts/` | `bootstrap.sh` gera e abre o projeto; `update-openapi.sh` baixa o contrato novo da API. |

## Rodando no Mac

Pré-requisitos: Xcode 16 ou mais novo, Homebrew, e a API rodando (veja o README da raiz: `docker compose up -d` e `cd backend && mvn spring-boot:run`).

```bash
ios/scripts/bootstrap.sh     # instala o XcodeGen se faltar, gera CashMe.xcodeproj e abre no Xcode
```

No Xcode, escolha um simulador de iPhone e dê **Run** (⌘R). Na primeira vez o Xcode pede para confiar no plugin `OpenAPIGenerator` do pacote: clique em **Trust & Enable**. Depois é só criar uma conta na tela de login.

- **Simulador:** `http://localhost:8080` funciona direto (é o padrão).
- **iPhone de verdade:** em Signing & Capabilities escolha seu time (Apple ID pessoal serve). Na tela de login, em "Servidor da API", use o IP do Mac na mesma rede, por exemplo `http://192.168.0.10:8080`. O app de teste libera http (ATS) só por ser de teste.

## Testes

```bash
cd ios/CashMeKit
swift test                                          # unitários (dinheiro, datas, refresh de token, erros)
CASHME_API_URL=http://localhost:8080 swift test     # + fluxo completo contra a API rodando
```

O fluxo completo cria um usuário, contas, cartão, compra parcelada, recorrência, meta, confere Hoje/projeção/resumo, paga e desfaz fatura e testa o refresh com um access token inválido.

O GitHub Actions (`.github/workflows/ios.yml`) roda o `swift test` no Linux e compila o app no simulador num runner macOS a cada mudança em `ios/`.

## Quando a API mudar

1. Suba a API e rode `ios/scripts/update-openapi.sh`.
2. Compile: o cliente em `CashMeAPI` é regerado. Ajuste `CashMeCore/Models.swift` e `CashMeService.swift` se algum campo mudou.

Os `operationId` vêm do backend (`OpenApiConfig`): prefixo do controller + nome do método, por exemplo `accountList`, `movementCreate`. As respostas não marcam campos obrigatórios, por isso os tipos gerados têm tudo opcional e `Models.swift` converte para modelos com valores padrão.
