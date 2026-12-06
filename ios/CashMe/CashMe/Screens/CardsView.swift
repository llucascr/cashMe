import CashMeCore
import SwiftUI

struct CardsView: View {
    @Environment(AppModel.self) private var model
    @State private var showingNew = false
    @State private var error: String?

    var body: some View {
        List {
            Section {
                if model.cards.isEmpty {
                    Text("Nenhum cartão ainda.").foregroundStyle(.secondary)
                }
                ForEach(model.cards) { c in
                    NavigationLink {
                        CardDetailView(cardId: c.id)
                    } label: {
                        VStack(alignment: .leading, spacing: 3) {
                            HStack {
                                Text(c.name)
                                if c.archived { Badge(text: "arquivado") }
                            }
                            Text("Disponível \(Money.brl(c.availableLimitCents)) de \(Money.brl(c.limitCents))")
                                .font(.caption)
                            Text("Fecha dia \(c.closingDay) · vence dia \(c.dueDay) · paga com \(model.accountName(c.paymentAccountId))")
                                .font(.caption)
                                .foregroundStyle(.secondary)
                        }
                    }
                    .swipeActions {
                        if !c.archived {
                            Button("Arquivar", role: .destructive) {
                                Task { await run { try await model.api.archiveCard(c.id) } }
                            }
                        }
                    }
                }
            } footer: {
                Text("Compra antes do dia de fechamento entra na fatura do mês; no dia ou depois, na do mês seguinte. A fatura em aberto sai da conta de pagamento no vencimento.")
            }
        }
        .navigationTitle("Cartões")
        .toolbar {
            Button { showingNew = true } label: { Image(systemName: "plus") }
                .disabled(model.activeAccounts.isEmpty)
        }
        .refreshable { await run {} }
        .task { await run {} }
        .sheet(isPresented: $showingNew) { CardFormView(card: nil) }
        .errorAlert($error)
    }

    private func run(_ action: @escaping () async throws -> Void) async {
        await perform($error) {
            try await action()
            try await model.loadReference()
        }
    }
}

/// Faturas do cartão; cada fatura abre os itens e permite pagar ou desfazer o pagamento.
struct CardDetailView: View {
    @Environment(AppModel.self) private var model
    let cardId: ID
    @State private var invoices: [Invoice] = []
    @State private var expanded: ID?
    @State private var items: [Movement] = []
    @State private var editing = false
    @State private var error: String?

    private var card: Card? { model.cards.first { $0.id == cardId } }

    var body: some View {
        List {
            if let c = card {
                Section {
                    LabeledContent("Limite") { MoneyText(cents: c.limitCents) }
                    LabeledContent("Disponível") { MoneyText(cents: c.availableLimitCents) }
                    LabeledContent("Fechamento / vencimento", value: "dia \(c.closingDay) / dia \(c.dueDay)")
                    LabeledContent("Paga com", value: model.accountName(c.paymentAccountId))
                }
            }
            Section("Faturas") {
                if invoices.isEmpty {
                    Text("Nenhuma fatura ainda: lance uma compra no cartão.").foregroundStyle(.secondary)
                }
                ForEach(invoices) { i in
                    invoiceRow(i)
                    if expanded == i.id {
                        ForEach(items) { m in
                            HStack {
                                Text("\(m.occurredOn.shortBR) · \(m.title)").font(.caption)
                                Spacer()
                                Text(Money.brl(m.amountCents)).font(.caption).monospacedDigit()
                            }
                            .foregroundStyle(.secondary)
                            .padding(.leading, 12)
                        }
                    }
                }
            }
        }
        .navigationTitle(card?.name ?? "Cartão")
        .toolbar {
            Button("Editar") { editing = true }.disabled(card == nil)
        }
        .refreshable { await load() }
        .task { await load() }
        .sheet(isPresented: $editing) { CardFormView(card: card) }
        .errorAlert($error)
    }

    private func invoiceRow(_ i: Invoice) -> some View {
        HStack {
            VStack(alignment: .leading, spacing: 3) {
                HStack {
                    Text(YearMonth.label(i.referenceMonth)).bold()
                    Badge(text: i.status.label, color: i.status == .paid ? .green : (i.status == .closed ? .orange : .secondary))
                }
                Text("Fecha \(i.closingDate?.shortBR ?? "—") · vence \(i.dueDate?.br ?? "—")")
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }
            Spacer()
            MoneyText(cents: i.totalCents)
        }
        .contentShape(Rectangle())
        .onTapGesture { Task { await toggle(i) } }
        .swipeActions {
            if i.status == .paid {
                Button("Desfazer pagamento", role: .destructive) {
                    Task { await run { try await model.api.unpayInvoice(i.id) } }
                }
            } else {
                Button("Pagar") {
                    Task { await run { try await model.api.payInvoice(i.id) } }
                }
                .tint(.green)
            }
        }
        .contextMenu {
            Button(expanded == i.id ? "Esconder itens" : "Ver itens") { Task { await toggle(i) } }
            if i.status == .paid {
                Button("Desfazer pagamento", role: .destructive) {
                    Task { await run { try await model.api.unpayInvoice(i.id) } }
                }
            } else {
                Button("Pagar fatura (\(Money.brl(i.totalCents)))") {
                    Task { await run { try await model.api.payInvoice(i.id) } }
                }
            }
        }
    }

    private func toggle(_ i: Invoice) async {
        if expanded == i.id {
            expanded = nil
            return
        }
        await perform($error) {
            items = try await model.api.invoiceMovements(i.id)
            expanded = i.id
        }
    }

    private func load() async {
        await perform($error) {
            invoices = try await model.api.invoices(cardId: cardId)
        }
    }

    private func run(_ action: @escaping () async throws -> Void) async {
        await perform($error) {
            try await action()
            invoices = try await model.api.invoices(cardId: cardId)
            try await model.loadReference()
        }
    }
}

struct CardFormView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    let card: Card?

    @State private var name = ""
    @State private var limit = ""
    @State private var closingDay = 1
    @State private var dueDay = 10
    @State private var paymentAccountId: ID?
    @State private var archived = false
    @State private var error: String?

    var body: some View {
        NavigationStack {
            Form {
                TextField("Nome", text: $name)
                AmountField(title: "Limite", text: $limit)
                Stepper("Fecha dia \(closingDay)", value: $closingDay, in: 1...31)
                Stepper("Vence dia \(dueDay)", value: $dueDay, in: 1...31)
                AccountPicker(title: "Paga com", selection: $paymentAccountId)
                if card != nil {
                    Toggle("Arquivado", isOn: $archived)
                }
            }
            .navigationTitle(card == nil ? "Novo cartão" : "Editar cartão")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancelar") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Salvar") { Task { await save() } }.disabled(name.isEmpty || paymentAccountId == nil)
                }
            }
            .onAppear {
                if let c = card {
                    name = c.name
                    limit = Money.editText(c.limitCents)
                    closingDay = c.closingDay
                    dueDay = c.dueDay
                    paymentAccountId = c.paymentAccountId
                    archived = c.archived
                } else {
                    paymentAccountId = (model.activeAccounts.first { $0.type != .reserve } ?? model.activeAccounts.first)?.id
                }
            }
            .errorAlert($error)
        }
    }

    private func save() async {
        guard let cents = Money.parse(limit.isEmpty ? "0" : limit), let paymentAccountId else {
            error = "Limite inválido"
            return
        }
        let input = CardInput(name: name, limitCents: cents, closingDay: closingDay, dueDay: dueDay,
                              paymentAccountId: paymentAccountId, archived: archived)
        await perform($error) {
            try await model.api.saveCard(input, id: card?.id)
            try await model.loadReference()
            dismiss()
        }
    }
}
