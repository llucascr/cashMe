import CashMeCore
import SwiftUI

/// Cria (com parcelas) ou edita um lançamento. As regras (fatura, parcelas, status automático) ficam na API.
struct MovementFormView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss

    let editing: Movement?
    var onSaved: () -> Void = {}

    @State private var kind: MovementKind = .expense
    @State private var amount = ""
    @State private var date = LocalDate.today()
    @State private var source: Source?
    @State private var destination: ID?
    @State private var description = ""
    @State private var installments = 1
    /// nil = automático (só na criação).
    @State private var status: MovementStatus?
    @State private var tagIds: [ID] = []
    @State private var busy = false
    @State private var error: String?

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    Picker("Tipo", selection: $kind) {
                        ForEach(MovementKind.allCases) { Text($0.label).tag($0) }
                    }
                    .pickerStyle(.segmented)
                    .disabled(editing != nil)
                    AmountField(title: installments > 1 ? "Valor total" : "Valor", text: $amount)
                    LocalDatePicker(title: "Data", date: $date)
                    SourcePicker(title: kind == .transfer ? "De" : "Conta ou cartão", allowCards: kind == .expense,
                                 selection: $source)
                    if kind == .transfer {
                        AccountPicker(title: "Para", selection: $destination)
                    }
                    TextField("Descrição", text: $description)
                }

                Section {
                    if editing == nil && kind == .expense {
                        Stepper(installments > 1 ? "\(installments) parcelas" : "À vista", value: $installments, in: 1...120)
                    }
                    Picker("Status", selection: $status) {
                        if editing == nil { Text("Automático").tag(MovementStatus?.none) }
                        Text("Realizado").tag(MovementStatus?.some(.done))
                        Text("Previsto").tag(MovementStatus?.some(.planned))
                    }
                } footer: {
                    if editing == nil {
                        Text("Automático: realizado se a data já chegou, previsto se é futura. Compra no cartão entra na fatura.")
                    } else if editing?.installmentGroupId != nil {
                        Text("A alteração vale só para esta parcela.")
                    }
                }

                TagSelector(selection: $tagIds)
            }
            .navigationTitle(editing == nil ? "Novo lançamento" : "Editar lançamento")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancelar") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button(editing == nil ? "Lançar" : "Salvar") { Task { await save() } }.disabled(busy)
                }
            }
            .onAppear(perform: fill)
            .onChange(of: kind) { _, newKind in
                if newKind != .expense, source?.cardId != nil { source = defaultSource() }
                if newKind != .expense { installments = 1 }
            }
            .errorAlert($error)
        }
    }

    private func defaultSource() -> Source? {
        let main = model.activeAccounts.first { $0.type != .reserve } ?? model.activeAccounts.first
        return main.map { .account($0.id) }
    }

    private func fill() {
        if let m = editing {
            kind = m.kind
            amount = Money.editText(m.amountCents)
            date = m.occurredOn
            source = Source(accountId: m.accountId, cardId: m.cardId)
            destination = m.destinationAccountId
            description = m.description ?? ""
            status = m.status
            tagIds = m.tagIds
        } else if source == nil {
            source = defaultSource()
            destination = model.activeAccounts.first { $0.id != source?.accountId }?.id
        }
    }

    private func save() async {
        guard let cents = Money.parse(amount), cents > 0 else {
            error = "Informe um valor maior que zero"
            return
        }
        guard let source else {
            error = "Escolha uma conta"
            return
        }
        if kind == .transfer && destination == nil {
            error = "Escolha a conta de destino"
            return
        }
        let input = MovementInput(
            kind: kind, status: status, amountCents: cents, occurredOn: date,
            description: description.isEmpty ? nil : description,
            accountId: source.accountId, cardId: kind == .expense ? source.cardId : nil,
            destinationAccountId: kind == .transfer ? destination : nil, tagIds: tagIds,
            installments: installments > 1 ? installments : nil)
        busy = true
        defer { busy = false }
        await perform($error) {
            if let m = editing {
                var update = input
                update.status = status ?? m.status
                try await model.api.updateMovement(m.id, update)
            } else {
                try await model.api.createMovement(input)
            }
            onSaved()
            dismiss()
        }
    }
}
