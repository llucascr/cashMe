# CashMe iOS (app de teste)

App SwiftUI nativo com as telas do Figma (estilo "opção A", frames iPhone): **Saldos**, **Lançamentos**, **Cartões** (pilha de cartões com detalhe de assinaturas e parcelas), **Economias** e o **novo lançamento** com as cinco categorias da web (entrada, saída, diário, economia e cartão) e a escolha de tags ("Criar nova tag" no fim da lista). Contas e recorrências ficam no menu do avatar, em Saldos. O saldo e a projeção vêm prontos da API; o app só agrupa os lançamentos por categoria, como o front web.

| Pasta | O que é |
|---|---|
| `CashMeKit/` | Pacote Swift sem UI. `CashMeAPI` é o **cliente gerado do OpenAPI** (swift-openapi-generator, a partir de `Sources/CashMeAPI/openapi.json`, a cada build). `CashMeCore` tem os modelos do app, a sessão (Bearer, refresh rotativo com um único refresh por vez, tokens no Keychain) e a formatação de reais e datas. Compila e testa no Linux. |
| `CashMe/` | O app SwiftUI (iOS 17+). O projeto Xcode é gerado pelo XcodeGen a partir de `project.yml`. Cores, fonte (Inter, licença OFL, em `CashMe/Fonts`) e componentes do Figma ficam em `CashMe/Support/Theme.swift`. |
| `CashMe/CashMeUITests/` | XCUITest que percorre as telas com a API real e salva um screenshot de cada uma. |
| `design/figma-iphone/` | Os frames iPhone do Figma exportados, para comparar com os screenshots. |
| `scripts/` | `bootstrap.sh` gera e abre o projeto; `update-openapi.sh` baixa o contrato novo da API. |

## Rodando no Mac

Pré-requisitos: Xcode 16 ou mais novo, Homebrew, e a API rodando (veja o README da raiz: `cd backend && docker compose up -d && mvn spring-boot:run`).

```bash
ios/scripts/bootstrap.sh     # instala o XcodeGen se faltar, gera CashMe.xcodeproj e abre no Xcode
```

No Xcode, escolha um simulador de iPhone e dê **Run** (⌘R). Na primeira vez o Xcode pede para confiar no plugin `OpenAPIGenerator` do pacote: clique em **Trust & Enable**. Depois é só criar uma conta na tela de login.

O app fala com o **backend de produção no Railway** (`https://backend-production-46a81dee.up.railway.app`), no simulador e no iPhone, sem configurar nada. Para o iPhone de verdade, só escolha seu time em Signing & Capabilities (Apple ID pessoal serve).

- **API local (desenvolvimento):** crie `CashMe/Config/Local.xcconfig` (fora do git; veja `Local.xcconfig.example`) e rode de novo (⌘R):

  ```
  CASHME_API_URL = http:/$()/localhost:8080        // simulador
  CASHME_API_URL = http:/$()/192.168.0.10:8080     // iPhone, IP do Mac na rede (ipconfig getifaddr en0)
  ```

  O `/$()/` é porque `//` começa um comentário em `.xcconfig`. Apague o arquivo para voltar ao Railway. Para trocar só numa execução, dá para pôr `CASHME_API_URL` em Edit Scheme > Run > Arguments > Environment Variables, que vence o xcconfig. O ATS fica ligado (Railway é HTTPS); só a rede local tem exceção para http.
- **Testes de interface no CI:** rodam contra uma API local com dados de demonstração (`CASHME_API_URL=http://localhost:8080` no `xcodebuild`).

## Testes

```bash
cd ios/CashMeKit
swift test                                          # unitários (dinheiro, datas, refresh de token, erros)
CASHME_API_URL=http://localhost:8080 swift test     # + fluxo completo contra a API rodando
```

O fluxo completo cria um usuário, contas, cartão, compra parcelada, recorrência, meta, confere Hoje/projeção/resumo, paga e desfaz fatura e testa o refresh com um access token inválido.

O GitHub Actions (`.github/workflows/ios.yml`) roda o `swift test` no Linux e compila o app no simulador num runner macOS a cada mudança em `ios/`.

### Telas contra o Figma (XCUITest)

O job **Telas (XCUITest + screenshots)** sobe o Postgres e a API no próprio Mac, cria o usuário demo com `web/scripts/seed-demo.mjs` (demo@cashme.dev / cashme123), roda `CashMeUITests` num iPhone 16 do simulador com a barra de status em 9:41 e compara cada screenshot com `design/figma-iphone/` (`scripts/compare-screens.py`). O artifact `telas-iphone` traz os PNGs e as comparações lado a lado (Figma | app | diferença). Os valores mudam com a data do dia, porque vêm da API.

Para rodar no Mac, com a API e os dados demo no ar:

```bash
cd ios/CashMe && xcodegen generate
TEST_RUNNER_SCREENSHOT_DIR=$PWD/screens xcodebuild test -project CashMe.xcodeproj -scheme CashMe \
  -destination 'platform=iOS Simulator,name=iPhone 16'
python3 ../scripts/compare-screens.py screens
```

## Quando a API mudar

1. Suba a API e rode `ios/scripts/update-openapi.sh`.
2. Compile: o cliente em `CashMeAPI` é regerado. Ajuste `CashMeCore/Models.swift` e `CashMeService.swift` se algum campo mudou.

Os `operationId` vêm do backend (`OpenApiConfig`): prefixo do controller + nome do método, por exemplo `accountList`, `movementCreate`. As respostas não marcam campos obrigatórios, por isso os tipos gerados têm tudo opcional e `Models.swift` converte para modelos com valores padrão.
