import CashMeCore
import SwiftUI

/// Login e cadastro (design aprovado na issue #11, ios/design/figma-iphone/13-login.png e 14-cadastro.png).
struct LoginView: View {
    @Environment(AppModel.self) private var model
    @State private var registering = false
    @State private var name = ""
    @State private var email = ""
    @State private var password = ""
    @State private var showPassword = false
    @State private var busy = false
    @State private var error: String?
    @State private var editingServer = false
    @FocusState private var focus: Field?
    /// Nos testes de interface o iOS não deve oferecer salvar a senha (o alerta cobre as telas).
    private let uiTest = ProcessInfo.processInfo.arguments.contains("-uiTestReset")

    private enum Field { case name, email, password }

    private var canSubmit: Bool {
        !busy && !email.trimmingCharacters(in: .whitespaces).isEmpty && password.count >= 8
            && (!registering || !name.trimmingCharacters(in: .whitespaces).isEmpty)
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 22) {
                header
                modePicker
                if let error {
                    ErrorBanner(message: error)
                }
                fields
                if registering {
                    PasswordHint(done: password.count >= 8)
                        .padding(.horizontal, 4)
                }
                submitButton
                switchLine
            }
            .padding(.horizontal, 20)
            .padding(.top, 28)
        }
        .scrollDismissesKeyboard(.interactively)
        .scrollBounceBehavior(.basedOnSize)
        .background(Theme.fundo.ignoresSafeArea())
        .safeAreaInset(edge: .bottom) { footer }
        .sheet(isPresented: $editingServer) {
            ServerSheet()
                .presentationDetents([.medium])
        }
    }

    // MARK: Partes

    private var header: some View {
        VStack(alignment: .leading, spacing: 18) {
            Image("LogoA")
                .resizable()
                .frame(width: 52, height: 52)
                .accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 6) {
                Text(registering ? "Criar conta" : "Entrar")
                    .font(.geist(34, .bold))
                    .kerning(-0.6)
                    .foregroundStyle(Theme.texto)
                    .accessibilityAddTraits(.isHeader)
                    .accessibilityIdentifier("login.titulo")
                Text(registering ? "Leva menos de um minuto." : "Bem-vindo de volta. Use seu email e senha.")
                    .font(.geist(15))
                    .foregroundStyle(Theme.textoSuave)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .contentShape(Rectangle())
        .onTapGesture { focus = nil }
    }

    private var modePicker: some View {
        HStack(spacing: 2) {
            modeButton("Entrar", register: false, id: "login.modo.entrar")
            modeButton("Criar conta", register: true, id: "login.modo.cadastro")
        }
        .padding(4)
        .cardBox(radius: 10)
    }

    private func modeButton(_ title: String, register: Bool, id: String) -> some View {
        let active = registering == register
        return Button {
            guard registering != register else { return }
            registering = register
            error = nil
        } label: {
            Text(title)
                .font(.geist(14, .medium))
                .foregroundStyle(active ? Theme.superficie : Theme.textoSuave)
                .frame(maxWidth: .infinity)
                .padding(.vertical, 8)
                .background(active ? Theme.texto : .clear, in: RoundedRectangle(cornerRadius: 7, style: .continuous))
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier(id)
        .accessibilityAddTraits(active ? .isSelected : [])
    }

    private var fields: some View {
        VStack(spacing: 0) {
            if registering {
                FieldRow(label: "Nome") {
                    TextField("", text: $name)
                        .textContentType(uiTest ? nil : .name)
                        .submitLabel(.next)
                        .focused($focus, equals: .name)
                        .onSubmit { focus = .email }
                        .accessibilityIdentifier("login.nome")
                }
            }
            FieldRow(label: "Email", divider: registering) {
                TextField("", text: $email)
                    .textContentType(uiTest ? nil : .emailAddress)
                    .keyboardType(.emailAddress)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                    .submitLabel(.next)
                    .focused($focus, equals: .email)
                    .onSubmit { focus = .password }
                    .accessibilityIdentifier("login.email")
            }
            FieldRow(label: "Senha", divider: true) {
                HStack {
                    Group {
                        if showPassword {
                            TextField("", text: $password, prompt: passwordPrompt)
                        } else {
                            SecureField("", text: $password, prompt: passwordPrompt)
                        }
                    }
                    .textContentType(uiTest ? nil : registering ? .newPassword : .password)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                    .submitLabel(.go)
                    .focused($focus, equals: .password)
                    .onSubmit { if canSubmit { Task { await submit() } } }
                    .accessibilityIdentifier("login.senha")
                    Button(showPassword ? "Ocultar" : "Mostrar") { showPassword.toggle() }
                        .font(.geist(14, .medium))
                        .foregroundStyle(Theme.marca)
                        .buttonStyle(.plain)
                        .accessibilityIdentifier("login.mostrar")
                }
            }
        }
        .cardBox(radius: 14)
    }

    private var passwordPrompt: Text {
        Text("••••••••").foregroundStyle(Theme.textoApagado)
    }

    private var submitButton: some View {
        Button {
            Task { await submit() }
        } label: {
            ZStack {
                if busy {
                    ProgressView().tint(.white)
                } else {
                    Text(registering ? "Criar conta" : "Entrar").font(.geist(17, .semibold))
                }
            }
            .foregroundStyle(.white)
            .frame(maxWidth: .infinity)
            .frame(height: 54)
            .background(Theme.marca, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
            .opacity(canSubmit || busy ? 1 : 0.55)
        }
        .buttonStyle(.plain)
        .disabled(!canSubmit)
        .accessibilityIdentifier("login.entrar")
    }

    private var switchLine: some View {
        HStack(spacing: 4) {
            Text(registering ? "Já tem conta?" : "Não tem conta?")
                .foregroundStyle(Theme.textoSuave)
            Button {
                registering.toggle()
                error = nil
            } label: {
                Text(registering ? "Entrar" : "Criar conta")
                    .font(.geist(15, .semibold))
                    .foregroundStyle(Theme.marca)
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("login.trocar")
        }
        .font(.geist(15))
        .frame(maxWidth: .infinity)
    }

    /// Rodapé: no cadastro, o fuso que vai para a API; sempre, o endereço da API (para usar num iPhone de verdade).
    private var footer: some View {
        VStack(spacing: 4) {
            if registering {
                Text("Fuso horário \(TimeZone.current.identifier), detectado no aparelho.")
            }
            Button {
                editingServer = true
            } label: {
                Text("Servidor da API: \(model.serverURL.host() ?? model.serverURL.absoluteString)")
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("login.servidor")
        }
        .font(.geist(12))
        .foregroundStyle(Theme.textoApagado)
        .frame(maxWidth: .infinity)
        .padding(.bottom, 8)
    }

    private func submit() async {
        focus = nil
        error = nil
        busy = true
        defer { busy = false }
        await perform($error) {
            let mail = email.trimmingCharacters(in: .whitespaces)
            if registering {
                try await model.register(name: name.trimmingCharacters(in: .whitespaces), email: mail, password: password)
            } else {
                try await model.login(email: mail, password: password)
            }
        }
    }
}

/// Uma linha do grupo de campos: rótulo pequeno em cima e o campo embaixo.
private struct FieldRow<Content: View>: View {
    let label: String
    var divider = false
    @ViewBuilder let content: Content

    var body: some View {
        VStack(alignment: .leading, spacing: 3) {
            Text(label)
                .font(.geist(12, .medium))
                .foregroundStyle(Theme.textoSuave)
            content
                .font(.geist(17))
                .foregroundStyle(Theme.texto)
        }
        .padding(.horizontal, 16)
        .padding(.top, 11)
        .padding(.bottom, 12)
        .frame(maxWidth: .infinity, alignment: .leading)
        .topDivider(divider)
    }
}

/// Faixa vermelha com a mensagem de erro da API (ex.: "Email ou senha incorretos").
private struct ErrorBanner: View {
    let message: String

    var body: some View {
        HStack(spacing: 10) {
            Text("!")
                .font(.geist(12, .bold))
                .foregroundStyle(.white)
                .frame(width: 18, height: 18)
                .background(Theme.negativo, in: Circle())
            Text(message)
                .font(.geist(14, .medium))
                .foregroundStyle(Theme.negativo)
            Spacer(minLength: 0)
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 11)
        .background(Theme.negativoSuave, in: RoundedRectangle(cornerRadius: 10, style: .continuous))
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("login.erro")
    }
}

/// "✓ Pelo menos 8 caracteres": verde quando a senha já tem o mínimo.
private struct PasswordHint: View {
    let done: Bool

    var body: some View {
        HStack(spacing: 6) {
            Text("✓")
                .font(.geist(9, .bold))
                .foregroundStyle(done ? Theme.marca : Theme.textoApagado)
                .frame(width: 14, height: 14)
                .background(done ? Theme.marcaSuave : Theme.neutroSuave, in: Circle())
            Text("Pelo menos 8 caracteres")
                .font(.geist(13))
                .foregroundStyle(Theme.textoSuave)
        }
    }
}

/// Endereço da API. No simulador localhost funciona; no iPhone, o IP do Mac na mesma rede.
private struct ServerSheet: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State private var server = ""
    @State private var error: String?

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    TextField("http://localhost:8080", text: $server)
                        .keyboardType(.URL)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                } footer: {
                    Text("No simulador, localhost funciona. No iPhone, use o IP do Mac na mesma rede, ex.: http://192.168.0.10:8080.")
                }
            }
            .navigationTitle("Servidor da API")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancelar") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Usar") {
                        Task {
                            await perform($error) {
                                try await model.setServer(server)
                                dismiss()
                            }
                        }
                    }
                    .disabled(server == model.serverURL.absoluteString)
                }
            }
            .onAppear { server = model.serverURL.absoluteString }
            .errorAlert($error)
        }
    }
}
