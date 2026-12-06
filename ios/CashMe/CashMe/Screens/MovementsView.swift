import CashMeCore
import SwiftUI

struct MovementsView: View {
    @Environment(AppModel.self) private var model
    @State private var month = LocalDate.today()
    @State private var source: Source?
    @State private var status: MovementStatus?
    @State private var tagId: ID?
    @State private var list: [Movement] = []
    @State private var editing: Movement?
    @State private var showingNew = false
    @State private var deleting: Movement?
    @State private var error: String?

    var body: some View {
        NavigationStack {
            List {
                Section {
                    HStack {
                        Button { shift(-1) } label: { Image(systemName: "chevron.left") }
                        Spacer()
                        Text(YearMonth.label(month.yearMonth)).font(.headline)
                        Spacer()
                        Button { shift(1) } label: { Image(systemName: "chevron.right") }
                    }
                    .buttonStyle(.borderless)
                }

                Section {
                    if list.isEmpty {
                        Text("Nenhum lançamento no período.").foregroundStyle(.secondary)
                    }
                    ForEach(list) { m in
                        row(m)
                            .contentShape(Rectangle())
                            .onTapGesture { if m.paidInvoiceId == nil { editing = m } }
                            .swipeActions(edge: .trailing) {
                                Button("Apagar", role: .destructive) { deleting = m }
                                if m.status == .planned {
                                    Button("Confirmar") { Task { await run { try await model.api.confirmMovement(m.id) } } }
                                        .tint(.green)
                                }
                            }
                    }
                } footer: {
                    Text("Entradas \(Money.brl(totals.income)) · Saídas \(Money.brl(totals.expense))")
                }
            }
            .navigationTitle("Lançamentos")
            .toolbar {
                ToolbarItem(placement: .topBarLeading) { filterMenu }
                ToolbarItem(placement: .topBarTrailing) {
                    Button { showingNew = true } label: { Image(systemName: "plus") }
                        .disabled(model.activeAccounts.isEmpty)
                }
            }
            .refreshable { await load() }
            .task { await load() }
            .onChange(of: source) { Task { await load() } }
            .onChange(of: status) { Task { await load() } }
            .onChange(of: tagId) { Task { await load() } }
            .sheet(isPresented: $showingNew) { MovementFormView(editing: nil) { Task { await load() } } }
            .sheet(item: $editing) { m in MovementFormView(editing: m) { Task { await load() } } }
            .confirmationDialog("Apagar lançamento?", isPresented: Binding(get: { deleting != nil },
                                                                           set: { if !$0 { deleting = nil } }),
                                titleVisibility: .visible, presenting: deleting) { m in
                Button(m.installmentGroupId != nil ? "Apagar só esta parcela" : "Apagar", role: .destructive) {
                    Task { await run { try await model.api.deleteMovement(m.id) } }
                }
                if let group = m.installmentGroupId {
                    Button("Apagar todas as parcelas", role: .destructive) {
                        Task { await run { try await model.api.deleteInstallmentGroup(group) } }
                    }
                }
            } message: { m in
                Text(m.title)
            }
            .errorAlert($error)
        }
    }

    private func row(_ m: Movement) -> some View {
        HStack(alignment: .top) {
            VStack(alignment: .leading, spacing: 3) {
                Text(m.title)
                HStack(spacing: 4) {
                    Text(m.occurredOn.shortBR)
                    Text("·")
                    Text(model.whereText(accountId: m.accountId, cardId: m.cardId,
                                         destinationAccountId: m.destinationAccountId))
                }
                .font(.caption)
                .foregroundStyle(.secondary)
                HStack(spacing: 4) {
                    Badge(text: m.status.label, color: m.status == .done ? .green : .orange)
                    if m.recurrenceId != nil { Badge(text: "recorrente") }
                    ForEach(m.tagIds, id: \.self) { id in
                        if let t = model.tag(id) { TagChip(name: t.name, color: t.color) }
                    }
                }
            }
            Spacer()
            VStack(alignment: .trailing) {
                MoneyText(cents: m.kind == .expense ? -m.amountCents : m.amountCents, kind: m.kind)
                Text(m.kind.label).font(.caption2).foregroundStyle(.secondary)
            }
        }
    }

    private var filterMenu: some View {
        Menu {
            Picker("Status", selection: $status) {
                Text("Todos").tag(MovementStatus?.none)
                Text("Realizados").tag(MovementStatus?.some(.done))
                Text("Previstos").tag(MovementStatus?.some(.planned))
            }
            Picker("Conta / cartão", selection: $source) {
                Text("Todas as contas e cartões").tag(Source?.none)
                ForEach(model.accounts) { a in Text(a.name).tag(Source?.some(.account(a.id))) }
                ForEach(model.cards) { c in Text("💳 " + c.name).tag(Source?.some(.card(c.id))) }
            }
            if !model.tags.isEmpty {
                Picker("Tag", selection: $tagId) {
                    Text("Todas as tags").tag(ID?.none)
                    ForEach(model.tags) { t in Text(t.name).tag(ID?.some(t.id)) }
                }
            }
        } label: {
            Image(systemName: hasFilter ? "line.3.horizontal.decrease.circle.fill" : "line.3.horizontal.decrease.circle")
        }
    }

    private var hasFilter: Bool { source != nil || status != nil || tagId != nil }

    private var totals: (income: Int64, expense: Int64) {
        var income: Int64 = 0
        var expense: Int64 = 0
        for m in list {
            if m.kind == .income { income += m.amountCents }
            if m.kind == .expense { expense += m.amountCents }
        }
        return (income, expense)
    }

    private func shift(_ months: Int) {
        let d = Calendar.current.date(byAdding: .month, value: months, to: month.date()) ?? month.date()
        month = LocalDate(d)
        Task { await load() }
    }

    private func load() async {
        var filter = MovementFilter.month(month.year, month.month)
        filter.accountId = source?.accountId
        filter.cardId = source?.cardId
        filter.status = status
        filter.tagId = tagId
        await perform($error) {
            if model.accounts.isEmpty { try await model.loadReference() }
            list = try await model.api.movements(filter)
        }
    }

    private func run(_ action: @escaping () async throws -> Void) async {
        await perform($error) {
            try await action()
            await load()
        }
    }
}
