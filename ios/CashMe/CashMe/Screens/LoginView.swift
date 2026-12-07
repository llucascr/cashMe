import CashMeCore
import SwiftUI

struct LoginView: View {
    @Environment(AppModel.self) private var model
    @State private var registering = false
    @State private var name = ""
    @State private var email = ""
    @State private var password = ""
    @State private var server = ""
    @State private var busy = false
    @State private var error: String?
    /// Nos testes de interface o iOS não deve oferecer salvar a senha (o alerta cobre as telas).
    private let uiTest = ProcessInfo.processInfo.arguments.contains("-uiTestReset")

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    Picker("Modo", selection: $registering) {
                        Text("Entrar").tag(false)
                        Text("Criar conta").tag(true)
                    }
                    .pickerStyle(.segmented)
                } footer: {
                    Text(registering ? "Crie uma conta de teste." : "Entre para testar a API.")
                }

                Section {
                    if registering {
                        TextField("Nome", text: $name).textContentType(.name)
                    }
                    TextField("Email", text: $email)
                        .accessibilityIdentifier("login.email")
                        .textContentType(uiTest ? nil : .emailAddress)
                        .keyboardType(.emailAddress)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                    SecureField("Senha (mínimo 8)", text: $password)
                        .accessibilityIdentifier("login.senha")
                        .textContentType(uiTest ? nil : registering ? UITextContentType.newPassword : UITextContentType.password)
                }

                Section {
                    Button {
                        Task { await submit() }
                    } label: {
                        HStack {
                            Spacer()
                            if busy { ProgressView() } else { Text(registering ? "Criar conta" : "Entrar").bold() }
                            Spacer()
                        }
                    }
                    .disabled(busy || email.isEmpty || password.count < 8 || (registering && name.isEmpty))
                    .accessibilityIdentifier("login.entrar")
                }

                Section {
                    TextField("http://localhost:8080", text: $server)
                        .keyboardType(.URL)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                    Button("Usar este endereço") {
                        Task { await perform($error) { try await model.setServer(server) } }
                    }
                    .disabled(server == model.serverURL.absoluteString)
                } header: {
                    Text("Servidor da API")
                } footer: {
                    Text("No simulador, localhost funciona. No iPhone, use o IP do Mac na mesma rede, ex.: http://192.168.0.10:8080.")
                }
            }
            .navigationTitle("CashMe")
            .onAppear { server = model.serverURL.absoluteString }
            .errorAlert($error)
        }
    }

    private func submit() async {
        busy = true
        defer { busy = false }
        await perform($error) {
            if registering {
                try await model.register(name: name, email: email, password: password)
            } else {
                try await model.login(email: email, password: password)
            }
        }
    }
}
