import CashMeCore
import SwiftUI

struct AccountsView: View {
    @Environment(AppModel.self) private var model
    @State private var editing: Account?
    @State private var showingNew = false
    @State private var error: String?

    var body: some View {
        List {
            Section {
                if model.accounts.isEmpty {
                    Text("Nenhuma conta ainda.").foregroundStyle(.secondary)
                }
                ForEach(model.accounts) { a in
                    HStack {
                        VStack(alignment: .leading, spacing: 3) {
                            HStack {
                                Text(a.name)
                                if a.archived { Badge(text: "arquivada") }
                            }
                            Text("\(a.type.label) · inicial \(Money.brl(a.initialBalanceCents)) em \(a.initialBalanceDate?.br ?? "—")")
                                .font(.caption)
                                .foregroundStyle(.secondary)
                        }
                        Spacer()
                        MoneyText(cents: a.balanceTodayCents)
                    }
                    .foregroundStyle(a.archived ? .secondary : .primary)
                    .contentShape(Rectangle())
                    .onTapGesture { editing = a }
                    .swipeActions {
                        if !a.archived {
                            Button("Arquivar", role: .destructive) {
                                Task { await run { try await model.api.archiveAccount(a.id) } }
                            }
                        }
                    }
                }
            } footer: {
                Text("O saldo inicial vale no começo da data; lançamentos anteriores a ela não contam. Contas do tipo Reserva ficam fora do saldo projetado.")
            }
        }
        .navigationTitle("Contas")
        .toolbar {
            Button { showingNew = true } label: { Image(systemName: "plus") }
        }
        .refreshable { await run {} }
        .task { await run {} }
        .sheet(isPresented: $showingNew) { AccountFormView(account: nil) }
        .sheet(item: $editing) { AccountFormView(account: $0) }
        .errorAlert($error)
    }

    private func run(_ action: @escaping () async throws -> Void) async {
        await perform($error) {
            try await action()
            try await model.loadReference()
        }
    }
}

struct AccountFormView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    let account: Account?
    /// Tipo já escolhido numa conta nova (ex.: "Novo destino" em Economias cria uma reserva).
    var newType: AccountType = .checking

    @State private var name = ""
    @State private var type: AccountType = .checking
    @State private var balance = ""
    @State private var hasDate = false
    @State private var date = LocalDate.today()
    @State private var archived = false
    @State private var goal = ""
    @State private var note = ""
    @State private var error: String?

    var body: some View {
        NavigationStack {
            Form {
                TextField("Nome", text: $name)
                Picker("Tipo", selection: $type) {
                    ForEach(AccountType.allCases) { Text($0.label).tag($0) }
                }
                AmountField(title: "Saldo inicial", text: $balance)
                Toggle("Informar a data do saldo", isOn: $hasDate)
                if hasDate {
                    LocalDatePicker(title: "Na data", date: $date)
                }
                if type == .reserve {
                    AmountField(title: "Meta", text: $goal)
                    TextField("Descrição (ex.: rende 100% do CDI)", text: $note)
                }
                if account != nil {
                    Toggle("Arquivada", isOn: $archived)
                }
            }
            .navigationTitle(account == nil ? "Nova conta" : "Editar conta")
            .navigationBarTitleDisplayMode(.inline)
            .safeAreaInset(edge: .bottom, spacing: 0) {
                ModalActions(confirmEnabled: !name.isEmpty, background: Color(.systemGroupedBackground),
                             onCancel: { dismiss() }, onConfirm: { Task { await save() } })
            }
            .onAppear {
                guard let a = account else {
                    type = newType
                    return
                }
                name = a.name
                type = a.type
                balance = Money.editText(a.initialBalanceCents)
                if let d = a.initialBalanceDate {
                    hasDate = true
                    date = d
                }
                archived = a.archived
                goal = a.goalCents.map(Money.editText) ?? ""
                note = a.description ?? ""
            }
            .errorAlert($error)
        }
    }

    private func save() async {
        guard let cents = Money.parse(balance.isEmpty ? "0" : balance) else {
            error = "Saldo inválido"
            return
        }
        let goalCents = goal.isEmpty ? nil : Money.parse(goal)
        let input = AccountInput(name: name, type: type, initialBalanceCents: cents,
                                 initialBalanceDate: hasDate ? date : nil, archived: archived,
                                 goalCents: type == .reserve ? goalCents : nil,
                                 description: type == .reserve && !note.isEmpty ? note : nil)
        await perform($error) {
            try await model.api.saveAccount(input, id: account?.id)
            try await model.loadReference()
            dismiss()
        }
    }
}
