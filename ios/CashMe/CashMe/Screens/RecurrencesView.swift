import CashMeCore
import SwiftUI

struct RecurrencesView: View {
    @Environment(AppModel.self) private var model
    @State private var list: [Recurrence] = []
    @State private var editing: Recurrence?
    @State private var showingNew = false
    @State private var ending: Recurrence?
    @State private var error: String?

    var body: some View {
        List {
            Section {
                if list.isEmpty {
                    Text("Nenhuma recorrência ainda.").foregroundStyle(.secondary)
                }
                ForEach(list) { r in
                    HStack {
                        VStack(alignment: .leading, spacing: 3) {
                            HStack {
                                Text(r.description)
                                if !r.active { Badge(text: "encerrada") }
                            }
                            Text(frequencyText(r)).font(.caption)
                            Text(periodText(r)).font(.caption).foregroundStyle(.secondary)
                        }
                        Spacer()
                        VStack(alignment: .trailing) {
                            MoneyText(cents: r.amountCents, kind: r.kind)
                            Text(r.kind.label).font(.caption2).foregroundStyle(.secondary)
                        }
                    }
                    .contentShape(Rectangle())
                    .onTapGesture { editing = r }
                    .swipeActions {
                        Button("Encerrar", role: .destructive) { ending = r }
                    }
                }
            } footer: {
                Text("A API gera os lançamentos previstos dos próximos 12 meses. Ocorrências com data passada aparecem em \"Previstos para confirmar\" na aba Hoje.")
            }
        }
        .navigationTitle("Recorrências")
        .toolbar {
            Button { showingNew = true } label: { Image(systemName: "plus") }
                .disabled(model.activeAccounts.isEmpty)
        }
        .refreshable { await load() }
        .task { await load() }
        .sheet(isPresented: $showingNew) { RecurrenceFormView(recurrence: nil) { Task { await load() } } }
        .sheet(item: $editing) { r in RecurrenceFormView(recurrence: r) { Task { await load() } } }
        .confirmationDialog("Encerrar recorrência?", isPresented: Binding(get: { ending != nil },
                                                                          set: { if !$0 { ending = nil } }),
                            titleVisibility: .visible, presenting: ending) { r in
            Button("Encerrar e apagar previstos futuros", role: .destructive) {
                Task {
                    await perform($error) {
                        try await model.api.deleteRecurrence(r.id)
                        await load()
                    }
                }
            }
        } message: { r in
            Text(r.description)
        }
        .errorAlert($error)
    }

    private func frequencyText(_ r: Recurrence) -> String {
        var text = r.frequency.label
        if r.intervalCount > 1 { text += " (a cada \(r.intervalCount))" }
        text += " · " + model.whereText(accountId: r.accountId, cardId: r.cardId, destinationAccountId: r.destinationAccountId)
        return text
    }

    private func periodText(_ r: Recurrence) -> String {
        var text = "Desde \(r.startDate.br)"
        if let end = r.endDate { text += " até \(end.br)" }
        if let next = r.nextOccurrence { text += " · próxima \(next.br)" }
        return text
    }

    private func load() async {
        await perform($error) {
            if model.accounts.isEmpty { try await model.loadReference() }
            list = try await model.api.recurrences()
        }
    }
}

struct RecurrenceFormView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    let recurrence: Recurrence?
    var onSaved: () -> Void = {}

    @State private var kind: MovementKind = .expense
    @State private var description = ""
    @State private var amount = ""
    @State private var source: Source?
    @State private var destination: ID?
    @State private var frequency: Frequency = .monthly
    @State private var interval = 1
    @State private var startDate = LocalDate.today()
    @State private var hasEnd = false
    @State private var endDate = LocalDate.today()
    @State private var tagIds: [ID] = []
    @State private var error: String?

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    Picker("Tipo", selection: $kind) {
                        ForEach(MovementKind.allCases) { Text($0.label).tag($0) }
                    }
                    .pickerStyle(.segmented)
                    TextField("Descrição", text: $description)
                    AmountField(title: "Valor", text: $amount)
                    SourcePicker(title: kind == .transfer ? "De" : "Conta ou cartão", allowCards: kind == .expense,
                                 selection: $source)
                    if kind == .transfer {
                        AccountPicker(title: "Para", selection: $destination)
                    }
                }
                Section {
                    Picker("Frequência", selection: $frequency) {
                        ForEach(Frequency.allCases) { Text($0.label).tag($0) }
                    }
                    Stepper("A cada \(interval)", value: $interval, in: 1...52)
                    LocalDatePicker(title: "Início", date: $startDate)
                    Toggle("Tem data de fim", isOn: $hasEnd)
                    if hasEnd {
                        LocalDatePicker(title: "Fim", date: $endDate)
                    }
                } footer: {
                    if recurrence != nil {
                        Text("Alterar vale desta ocorrência em diante: os previstos de hoje em diante são refeitos.")
                    }
                }
                TagSelector(selection: $tagIds)
            }
            .navigationTitle(recurrence == nil ? "Nova recorrência" : "Editar recorrência")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancelar") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Salvar") { Task { await save() } }.disabled(description.isEmpty)
                }
            }
            .onAppear(perform: fill)
            .onChange(of: kind) { _, newKind in
                if newKind != .expense, source?.cardId != nil {
                    source = model.activeAccounts.first.map { .account($0.id) }
                }
            }
            .errorAlert($error)
        }
    }

    private func fill() {
        if let r = recurrence {
            kind = r.kind
            description = r.description
            amount = Money.editText(r.amountCents)
            source = Source(accountId: r.accountId, cardId: r.cardId)
            destination = r.destinationAccountId
            frequency = r.frequency
            interval = r.intervalCount
            startDate = r.startDate
            if let end = r.endDate {
                hasEnd = true
                endDate = end
            }
            tagIds = r.tagIds
        } else if source == nil {
            let main = model.activeAccounts.first { $0.type != .reserve } ?? model.activeAccounts.first
            source = main.map { .account($0.id) }
            destination = model.activeAccounts.first { $0.id != main?.id }?.id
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
        let input = RecurrenceInput(
            kind: kind, amountCents: cents, description: description, accountId: source.accountId,
            cardId: kind == .expense ? source.cardId : nil, destinationAccountId: kind == .transfer ? destination : nil,
            frequency: frequency, intervalCount: interval, startDate: startDate, endDate: hasEnd ? endDate : nil,
            tagIds: tagIds)
        await perform($error) {
            try await model.api.saveRecurrence(input, id: recurrence?.id)
            onSaved()
            dismiss()
        }
    }
}
