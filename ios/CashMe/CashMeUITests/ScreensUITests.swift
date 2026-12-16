import XCTest

/// Percorre as telas do Figma com a API real (usuário demo criado por web/scripts/seed-demo.mjs) e salva um
/// screenshot de cada uma, para comparar com os frames iPhone do Figma.
///
/// Os PNGs vão para a pasta em SCREENSHOT_DIR (no xcodebuild: TEST_RUNNER_SCREENSHOT_DIR=...) e também ficam
/// como anexos no .xcresult. O único lançamento que o teste grava é apagado logo depois (apagarSemConfirmar).
final class ScreensUITests: XCTestCase {
    private var app: XCUIApplication!

    override func setUpWithError() throws {
        continueAfterFailure = false
        app = XCUIApplication()
        app.launchArguments += ["-uiTestReset", "-AppleLanguages", "(pt-BR)", "-AppleLocale", "pt_BR"]
        app.launch()
    }

    func testTelasDoFigma() throws {
        telasDeEntrada()
        login()

        // Saldos
        // Espera o topo fixo de Saldos: o cartão verde ("saldos.diario") fica numa LazyVStack e, como o app já
        // abre rolado até hoje, ele sai da árvore de acessibilidade e não serve para saber se a tela carregou.
        XCTAssertTrue(app.descendants(matching: .any)["saldos.hoje"].waitForExistence(timeout: 30), "Saldos não carregou")
        waitForData()
        // O app abre já rolado até o dia de hoje
        snap("01-saldos")
        app.swipeDown()
        app.swipeDown()
        settle()
        snap("00-saldos-topo")

        // Mês seguinte: no seed o saldo fica negativo em janeiro e só a coluna de saldo fica vermelha
        let proximo = app.buttons["saldos.mes.proximo"]
        if proximo.isEnabled {
            proximo.tap()
            settle()
            snap("10-saldos-mes-seguinte")
            app.swipeUp()
            app.swipeUp()
            settle()
            snap("11-saldos-negativo")
            // Tela do dia: lançamentos do dia e o botão de adicionar
            let linha = app.buttons.matching(NSPredicate(format: "identifier MATCHES 'saldos\\.dia\\.[0-9-]+'")).element(boundBy: 2)
            if linha.exists {
                linha.tap()
                if app.buttons["dia.adicionar"].waitForExistence(timeout: 5) {
                    settle()
                    snap("12-dia")
                    app.buttons["header.leading"].tap()
                    settle()
                }
            }
        }

        // Toque numa categoria do dia: com lançamento, abre só os dessa categoria; sem, abre o novo lançamento nela.
        // Volta para hoje antes, para procurar só entre os blocos visíveis (abaixo do cabeçalho preso da tabela).
        app.buttons["saldos.hoje"].tap()
        settle()
        if let comSaida = visibleButton("identifier BEGINSWITH 'saldos.dia.' AND identifier ENDSWITH '.saida' AND NOT (label CONTAINS 'R$ 0,00')") {
            comSaida.tap()
            if app.buttons["dia.adicionar"].waitForExistence(timeout: 5) {
                settle()
                snap("18-dia-saidas")
                app.buttons["header.leading"].tap()
                settle()
            }
        }
        if let vazia = visibleButton("identifier BEGINSWITH 'saldos.dia.' AND identifier ENDSWITH '.entrada' AND label CONTAINS 'R$ 0,00'") {
            vazia.tap()
            if app.textFields["editor.valor"].waitForExistence(timeout: 5) {
                settle()
                snap("19-novo-pela-entrada")
                XCTAssertFalse(app.buttons["acao.confirmar"].isEnabled, "Salvar deveria ficar desativado sem valor")
                app.buttons["acao.cancelar"].tap()  // Cancelar, sem gravar
                settle()
            }
        }

        // Calendário ao lado do avatar: volta para o mês atual e rola até hoje
        app.buttons["saldos.hoje"].tap()
        settle()
        snap("16-saldos-hoje")

        // Filtro de categoria do cabeçalho da tabela
        app.buttons["saldos.filtro"].tap()
        let diario = app.buttons["Diário"]
        if diario.waitForExistence(timeout: 5) {
            diario.tap()
            settle()
            snap("17-saldos-filtro-diario")
            app.buttons["saldos.filtro"].tap()
            let todas = app.buttons["Todas"]
            if todas.waitForExistence(timeout: 5) { todas.tap() }
        }
        app.swipeDown()
        app.swipeDown()
        settle()

        // Lançamentos
        dismissSavePassword(tries: 2)
        app.buttons["tab.lancamentos"].tap()
        XCTAssertTrue(app.staticTexts["PREVISTOS"].waitForExistence(timeout: 10))
        snap("02-lancamentos")

        // Cartões e detalhe do cartão da frente
        app.buttons["tab.cartoes"].tap()
        XCTAssertTrue(app.staticTexts["Próximas faturas"].waitForExistence(timeout: 10))
        snap("03-cartoes")
        app.buttons["card.front"].tap()
        XCTAssertTrue(app.buttons["detalhe.voltar"].waitForExistence(timeout: 10))
        settle()
        snap("04-cartao-detalhe")
        // Nova assinatura direto no cartão (issue 15): abre já vinculada a ele e cancela sem gravar.
        let novaAssinatura = app.buttons["detalhe.nova-assinatura"]
        XCTAssertTrue(novaAssinatura.waitForExistence(timeout: 5), "Falta o + Nova assinatura no detalhe do cartão")
        novaAssinatura.tap()
        XCTAssertTrue(app.textFields["assinatura.nome"].waitForExistence(timeout: 5), "Nova assinatura não abriu")
        settle()
        snap("21-nova-assinatura")
        app.buttons["acao.cancelar"].tap()
        XCTAssertTrue(app.textFields["assinatura.nome"].waitForNonExistence(timeout: 5), "Cancelar não fechou a assinatura")
        app.buttons["detalhe.voltar"].tap()

        // Economias
        app.buttons["tab.economias"].tap()
        XCTAssertTrue(app.staticTexts["Onde está o dinheiro"].waitForExistence(timeout: 10))
        snap("05-economias")

        // "+" da caixinha abre uma economia já com aquele destino (não o primeiro da lista)
        let guardarViagem = app.buttons["economias.guardar.Viagem 2027"]
        XCTAssertTrue(guardarViagem.waitForExistence(timeout: 10), "Caixinha da Viagem 2027 com botão +")
        guardarViagem.tap()
        let destino = app.buttons["editor.destino"]
        XCTAssertTrue(destino.waitForExistence(timeout: 10), "Guardar no destino abre uma economia")
        XCTAssertTrue(destino.label.contains("Viagem 2027") || destino.staticTexts["Viagem 2027"].exists,
                      "Destino já escolhido: \(destino.label)")
        settle()
        snap("05b-economias-guardar-no-destino")
        app.buttons["acao.cancelar"].tap()  // Cancelar, sem gravar

        // Novo lançamento: R$ 45,90 na Carteira, Padaria, tag alimentação
        app.buttons["tab.novo"].tap()
        let valor = app.textFields["editor.valor"]
        XCTAssertTrue(valor.waitForExistence(timeout: 10))
        digitar(valor, "4590")
        let descricao = app.textFields["editor.descricao"]
        digitar(descricao, "Padaria\n")

        // As cinco categorias da web, sem a opção de parcelar
        for c in ["entrada", "saida", "diario", "economia", "cartao"] {
            XCTAssertTrue(app.buttons["editor.categoria." + c].exists, "Falta a categoria \(c)")
        }
        XCTAssertFalse(app.buttons["editor.parcelar"].exists, "Parcelar deveria ter saído")
        app.buttons["editor.categoria.economia"].tap()
        XCTAssertTrue(app.buttons["editor.destino"].waitForExistence(timeout: 5), "Economia precisa do destino")
        snap("08-categoria-economia")
        app.buttons["editor.categoria.cartao"].tap()
        XCTAssertFalse(app.buttons["editor.destino"].exists)
        snap("09-categoria-cartao")
        app.buttons["editor.categoria.diario"].tap()
        app.buttons["editor.conta"].tap()
        let carteira = app.buttons["Carteira"]
        if carteira.waitForExistence(timeout: 5) { carteira.tap() }

        app.buttons["editor.tags"].tap()
        let alimentacao = app.buttons["tag.alimentação"]
        XCTAssertTrue(alimentacao.waitForExistence(timeout: 10))
        alimentacao.tap()
        settle()
        snap("07-tags")
        app.buttons["header.trailing"].tap()  // OK
        XCTAssertTrue(app.staticTexts["Novo lançamento"].waitForExistence(timeout: 10))
        settle()
        snap("06-novo-lancamento")
        botoesDoRodape(confirmar: "Salvar")
        app.buttons["acao.cancelar"].tap()  // Cancelar, sem gravar
        XCTAssertTrue(app.textFields["editor.valor"].waitForNonExistence(timeout: 5), "Cancelar não fechou o lançamento")

        apagarSemConfirmar()
    }

    /// Cancelar e Salvar no rodapé: grandes (>= 44pt, o mínimo da Apple), lado a lado e Salvar mais largo.
    private func botoesDoRodape(confirmar: String) {
        let cancelar = app.buttons["acao.cancelar"]
        let salvar = app.buttons["acao.confirmar"]
        XCTAssertTrue(cancelar.waitForExistence(timeout: 5), "Falta o Cancelar do rodapé")
        XCTAssertTrue(salvar.exists, "Falta o \(confirmar) do rodapé")
        XCTAssertEqual(cancelar.label, "Cancelar")
        XCTAssertEqual(salvar.label, confirmar)
        XCTAssertTrue(cancelar.isHittable && salvar.isHittable)
        XCTAssertGreaterThanOrEqual(cancelar.frame.height, 44)
        XCTAssertGreaterThanOrEqual(salvar.frame.height, 44)
        XCTAssertGreaterThan(salvar.frame.width, cancelar.frame.width)
        XCTAssertEqual(cancelar.frame.midY, salvar.frame.midY, accuracy: 1)
        // No rodapé, na metade de baixo da tela
        XCTAssertGreaterThan(cancelar.frame.minY, app.frame.height / 2)
    }

    /// Cria um lançamento, abre para editar e toca em "Apagar lançamento": apaga direto, sem perguntar de novo.
    private func apagarSemConfirmar() {
        let nome = "Apagar direto"
        app.buttons["tab.novo"].tap()
        let valor = app.textFields["editor.valor"]
        XCTAssertTrue(valor.waitForExistence(timeout: 10))
        digitar(valor, "100")
        let descricao = app.textFields["editor.descricao"]
        digitar(descricao, nome + "\n")
        app.buttons["editor.categoria.diario"].tap()
        app.buttons["editor.conta"].tap()
        let carteira = app.buttons["Carteira"]
        if carteira.waitForExistence(timeout: 5) { carteira.tap() }
        XCTAssertTrue(app.buttons["acao.confirmar"].isEnabled)
        app.buttons["acao.confirmar"].tap()
        XCTAssertTrue(valor.waitForNonExistence(timeout: 15), "Salvar não fechou o lançamento")

        app.buttons["tab.lancamentos"].tap()
        let busca = app.textFields["lancamentos.busca"]
        if busca.waitForExistence(timeout: 10) {
            digitar(busca, nome)
        }
        let linha = app.staticTexts[nome].firstMatch
        XCTAssertTrue(linha.waitForExistence(timeout: 10), "O lançamento criado não apareceu")
        linha.tap()
        let apagar = app.buttons["editor.apagar"]
        XCTAssertTrue(apagar.waitForExistence(timeout: 10), "Editar lançamento sem o Apagar")
        XCTAssertTrue(app.staticTexts["Editar lançamento"].exists)
        settle()
        snap("20-editar-lancamento")
        botoesDoRodape(confirmar: "Salvar")
        apagar.tap()
        XCTAssertFalse(app.sheets.firstMatch.waitForExistence(timeout: 1), "Apagar ainda pede confirmação")
        XCTAssertTrue(apagar.waitForNonExistence(timeout: 15), "Apagar não fechou a edição")
        XCTAssertTrue(app.staticTexts[nome].waitForNonExistence(timeout: 10), "O lançamento não foi apagado")
    }

    // MARK: Ajudantes

    /// Login, cadastro e login com erro, com os mesmos textos do mockup aprovado. Não cria conta:
    /// o "lucas@email.com" não existe, então o login dá erro. No fim o app é reaberto limpo.
    private func telasDeEntrada() {
        let email = app.textFields["login.email"]
        guard email.waitForExistence(timeout: 15) else { return }
        let titulo = app.staticTexts["login.titulo"]
        digitar(email, "lucas@email.com")
        titulo.tap()  // fecha o teclado
        settle()
        snap("13-login")

        app.buttons["login.modo.cadastro"].tap()
        let nome = app.textFields["login.nome"]
        XCTAssertTrue(nome.waitForExistence(timeout: 5), "Cadastro sem o campo Nome")
        digitar(nome, "Lucas")
        let senha = app.secureTextFields["login.senha"]
        digitar(senha, "1234567890")
        titulo.tap()
        settle()
        snap("14-cadastro")

        app.buttons["login.modo.entrar"].tap()
        app.buttons["login.entrar"].tap()
        XCTAssertTrue(app.descendants(matching: .any)["login.erro"].waitForExistence(timeout: 15), "Login errado sem mensagem")
        dismissSavePassword(tries: 6)  // o iOS oferece salvar a senha mesmo com o login recusado
        settle()
        snap("15-login-erro")

        app.terminate()
        app.launch()
    }

    private func login() {
        let email = app.textFields["login.email"]
        guard email.waitForExistence(timeout: 15) else { return }  // já logado
        digitar(email, "demo@cashme.dev")
        let senha = app.secureTextFields["login.senha"]
        digitar(senha, "cashme123")
        app.buttons["login.entrar"].tap()
        dismissSavePassword()
    }

    /// O iOS oferece salvar a senha depois do login; o alerta cobre a tela.
    /// Às vezes o alerta só aparece depois que a primeira tela carrega, por isso é
    /// chamado de novo (com espera curta) antes de cada screenshot.
    private func dismissSavePassword(tries: Int = 10) {
        let springboard = XCUIApplication(bundleIdentifier: "com.apple.springboard")
        for _ in 0..<tries {
            for target in [app!, springboard] {
                let notNow = target.buttons["Not Now"].exists ? target.buttons["Not Now"] : target.buttons["Agora Não"]
                if notNow.exists {
                    notNow.tap()
                    return
                }
            }
            RunLoop.current.run(until: Date().addingTimeInterval(0.5))
        }
    }

    /// Espera a primeira carga da API (a projeção dos próximos meses).
    private func waitForData() {
        // O botão de mês seguinte só fica ativo quando a projeção chega.
        let proximo = app.buttons["saldos.mes.proximo"]
        let ativo = XCTNSPredicateExpectation(predicate: NSPredicate(format: "enabled == true"), object: proximo)
        XCTAssertEqual(XCTWaiter.wait(for: [ativo], timeout: 30), .completed, "A API não respondeu")
        dismissSavePassword(tries: 8)
        settle()
    }

    /// Primeiro botão do filtro que está na tela, abaixo do cabeçalho preso da tabela de Saldos.
    private func visibleButton(_ format: String) -> XCUIElement? {
        let header = app.buttons["saldos.filtro"].frame.maxY
        let screen = app.windows.firstMatch.frame.maxY - 120  // acima da barra de abas
        return app.buttons.matching(NSPredicate(format: format)).allElementsBoundByIndex.first {
            $0.exists && $0.frame.minY > header + 4 && $0.frame.maxY < screen
        }
    }

    /// Toca no campo e só digita quando ele está com o foco do teclado. Logo depois de abrir o app (ou de um
    /// alerta do sistema) o primeiro toque às vezes não foca o campo, e o typeText falha com
    /// "Neither element nor any descendant has keyboard focus".
    private func digitar(_ field: XCUIElement, _ text: String) {
        let focused = NSPredicate(format: "hasKeyboardFocus == true")
        for _ in 0..<4 {
            field.tap()
            let wait = XCTNSPredicateExpectation(predicate: focused, object: field)
            if XCTWaiter.wait(for: [wait], timeout: 3) == .completed { break }
            dismissSavePassword(tries: 2)
        }
        field.typeText(text)
    }

    private func settle() {
        RunLoop.current.run(until: Date().addingTimeInterval(1.0))
    }

    private func snap(_ name: String) {
        dismissSavePassword(tries: 1)
        let shot = XCUIScreen.main.screenshot()
        let attachment = XCTAttachment(screenshot: shot)
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
        if let dir = ProcessInfo.processInfo.environment["SCREENSHOT_DIR"], !dir.isEmpty {
            let url = URL(fileURLWithPath: dir).appendingPathComponent(name + ".png")
            try? FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
            try? shot.pngRepresentation.write(to: url)
        }
    }
}
