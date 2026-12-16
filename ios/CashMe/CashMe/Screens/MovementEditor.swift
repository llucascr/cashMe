import CashMeCore
import SwiftUI

/// Novo lançamento / edição (Figma "Novo lançamento · iOS"): valor grande, categoria, descrição, conta, data,
/// tags e repetir. As tags são escolhidas na tela seguinte (Figma "Escolher tags · iOS").
struct MovementEditor: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    let request: ComposeRequest

    /// A categoria define o tipo e de onde sai o dinheiro, com as mesmas regras da web (store.ts):
    /// entrada = receita numa conta; saída = gasto fora da carteira; diário = gasto na carteira;
    /// economia = transferência para (ou de) uma reserva; cartão = compra no cartão.
    @State private var category: Category = .saida
    @State private var cents: Int64 = 0
    /// Dígitos digitados no campo do valor ("4590" = R$ 45,90), como nos apps de banco.
    @State private var digits = ""
    @State private var text = ""
    @State private var source: Source?
    @State private var destination: ID?
    @State private var date = LocalDate.today()
    @State private var tagIds: [ID] = []
    @State private var repeatFrequency: Frequency?
    @State private var pickingDate = false
    @State private var pickingTags = false
    @State private var confirmDelete = false
    @State private var saving = false
    @State private var error: String?
    @FocusState private var focus: Field?

    enum Field { case amount, description }

    private var editing: Movement? { request.movement }
    private var data: AppData { model.data }

    var body: some View {
        NavigationStack {
            FigmaTop {
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    ModalTitle(title: editing == nil ? "Novo lançamento" : "Editar lançamento")
                    amountBlock
                    categoryPicker
                    mainGroup
                    extraGroup
                    Text("Toque em Tags para escolher ou criar uma tag")
                        .font(.inter(13))
                        .foregroundStyle(Theme.textoSuave)
                        .padding(.leading, 4)
                    if editing != nil {
                        // Apaga direto, sem perguntar de novo. Só parcelados perguntam: esta parcela ou todas?
                        Button(role: .destructive) {
                            if editing?.installmentGroupId != nil {
                                confirmDelete = true
                            } else {
                                Task { await delete(group: false) }
                            }
                        } label: {
                            Text("Apagar lançamento")
                                .font(.inter(16, .medium))
                                .foregroundStyle(Theme.negativo)
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 12)
                                .cardBox(radius: 14)
                        }
                        .accessibilityIdentifier("editor.apagar")
                    }
                }
                .padding(.horizontal, 16)
                .padding(.top, 8)
                .padding(.bottom, 24)
            }
            .scrollDismissesKeyboard(.interactively)
            .scrollIndicators(.hidden)
            }
            .safeAreaInset(edge: .bottom, spacing: 0) {
                ModalActions(confirmEnabled: canSave && !saving,
                             onCancel: { dismiss() }, onConfirm: { Task { await save() } })
            }
            .toolbar(.hidden, for: .navigationBar)
            .navigationDestination(isPresented: $pickingTags) {
                TagPicker(selection: $tagIds)
            }
        }
        .sheet(isPresented: $pickingDate) { datePicker }
        .confirmationDialog("Apagar lançamento parcelado", isPresented: $confirmDelete, titleVisibility: .visible) {
            Button("Apagar só esta parcela", role: .destructive) { Task { await delete(group: false) } }
            Button("Apagar todas as parcelas", role: .destructive) { Task { await delete(group: true) } }
        }
        .errorAlert($error)
        .onAppear(perform: load)
    }

    // MARK: Valor

    private var amountBlock: some View {
        VStack(spacing: 4) {
            ZStack {
                Text(Fmt.money(cents))
                    .font(.mono(44, .semibold))
                    .foregroundStyle(cents == 0 ? Theme.textoApagado : Theme.texto)
                    .lineLimit(1)
                    .minimumScaleFactor(0.6)
                    .overlay(alignment: .bottom) {
                        if focus == .amount { Rectangle().fill(Theme.marca).frame(height: 2).offset(y: 4) }
                    }
                // Campo invisível que recebe os dígitos; o valor formatado aparece no Text acima.
                TextField("", text: $digits)
                    .keyboardType(.numberPad)
                    .foregroundStyle(.clear)
                    .tint(.clear)
                    .focused($focus, equals: .amount)
                    .accessibilityIdentifier("editor.valor")
                    .onChange(of: digits) { _, new in
                        let clean = String(new.filter(\.isNumber).prefix(11))
                        if clean != new { digits = clean }
                        cents = Int64(clean) ?? 0
                    }
            }
            Text(balanceHint)
                .font(.inter(13))
                .foregroundStyle(Theme.textoSuave)
        }
        .frame(maxWidth: .infinity)
        .padding(.top, 12)
        .padding(.bottom, 4)
    }

    /// Saldo projetado no fim do dia escolhido, já contando este lançamento.
    private var balanceHint: String {
        let base = data.balances[date] ?? data.today?.balanceTodayCents ?? 0
        var effect: Int64 = 0
        if source?.cardId == nil {
            let reserves = data.reserveIds
            switch kind {
            case .income: effect = cents
            case .expense: effect = -cents
            case .transfer:
                let from = source?.accountId.map { !reserves.contains($0) } ?? false
                let to = destination.map { !reserves.contains($0) } ?? false
                effect = (to ? cents : 0) - (from ? cents : 0)
            }
            if let a = source?.accountId, reserves.contains(a), kind != .transfer { effect = 0 }
        }
        if let old = editing { effect -= data.balanceEffect(data.entry(old)) }
        if source?.cardId != nil { return "entra na fatura do cartão" }
        return "saldo do dia depois: \(Fmt.money(base + effect))"
    }

    // MARK: Categoria

    static let categories: [Category] = [.entrada, .saida, .diario, .economia, .cartao]

    private var kind: MovementKind {
        switch category {
        case .entrada: .income
        case .economia, .neutro: .transfer
        case .saida, .diario, .cartao: .expense
        }
    }

    private var categoryPicker: some View {
        HStack(spacing: 0) {
            ForEach(Self.categories, id: \.self) { c in
                let on = category == c
                Button {
                    guard c != category else { return }
                    category = c
                    normalizeSource()
                } label: {
                    // A categoria escolhida fica em verde-escuro (cor da marca) para se destacar.
                    Text(c.label)
                        .font(.inter(14, on ? .semibold : .medium))
                        .foregroundStyle(on ? Color.white : Theme.textoSuave)
                        .lineLimit(1)
                        .minimumScaleFactor(0.75)
                        .padding(.horizontal, 3)
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 12)
                        .background(on ? Theme.marca : Color.clear, in: RoundedRectangle(cornerRadius: 10, style: .continuous))
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("editor.categoria." + c.rawValue)
            }
        }
        .padding(4)
        .cardBox(radius: 13, fill: Theme.superficieSutil)
    }

    /// Contas que valem como origem para a categoria escolhida.
    private var sourceAccounts: [Account] {
        let active = data.accounts.filter { !$0.archived }
        let reserves = data.reserveIds
        switch category {
        case .entrada: return active.filter { !reserves.contains($0.id) }
        case .saida: return active.filter { $0.type != .wallet && !reserves.contains($0.id) }
        case .diario: return active.filter { $0.type == .wallet }
        case .economia, .neutro: return active
        case .cartao: return []
        }
    }

    /// Destinos de uma economia: guardar (conta → reserva) ou resgatar (reserva → conta).
    private var destinationAccounts: [Account] {
        let active = data.accounts.filter { !$0.archived && $0.id != source?.accountId }
        guard category == .economia else { return active }
        let fromReserve = source?.accountId.map { data.reserveIds.contains($0) } ?? false
        return active.filter { data.reserveIds.contains($0.id) != fromReserve }
    }

    // MARK: Campos

    private var mainGroup: some View {
        VStack(spacing: 0) {
            row(first: true) {
                Text("Descrição").font(.inter(16)).foregroundStyle(Theme.texto)
                TextField("", text: $text, prompt: Text("Opcional").foregroundColor(Theme.textoApagado))
                    .font(.inter(16))
                    .foregroundStyle(Theme.textoSuave)
                    .multilineTextAlignment(.trailing)
                    .submitLabel(.done)
                    .focused($focus, equals: .description)
                    .onSubmit { focus = nil }
                    .accessibilityIdentifier("editor.descricao")
            }
            Menu {
                if category == .cartao {
                    ForEach(data.cards.filter { !$0.archived }) { c in
                        Button(c.name) { source = .card(c.id) }
                    }
                } else {
                    ForEach(sourceAccounts) { a in
                        Button(a.name) {
                            source = .account(a.id)
                            if let d = destination, !destinationAccounts.contains(where: { $0.id == d }) { destination = nil }
                            normalizeSource()
                        }
                    }
                }
            } label: {
                row { valueRow(sourceLabel, sourceName) }
            }
            .accessibilityIdentifier("editor.conta")
            if kind == .transfer {
                Menu {
                    ForEach(destinationAccounts) { a in
                        Button(a.name) { destination = a.id }
                    }
                } label: {
                    row { valueRow("Para", data.account(destination)?.name ?? "Escolha") }
                }
                .accessibilityIdentifier("editor.destino")
            }
            Button { pickingDate = true } label: {
                row { valueRow("Data", dateLabel) }
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("editor.data")
        }
        .cardBox(radius: 14)
    }

    private var extraGroup: some View {
        let tags = tagIds.compactMap { data.tag($0) }
        return VStack(spacing: 0) {
            Button { focus = nil; pickingTags = true } label: {
                HStack(spacing: 10) {
                    Text("Tags").font(.inter(16)).foregroundStyle(Theme.texto)
                    Spacer(minLength: 0)
                    if tags.isEmpty {
                        Text("Nenhuma").font(.inter(16)).foregroundStyle(Theme.textoSuave)
                    } else {
                        ForEach(tags.prefix(2)) { TagPill(name: $0.name, color: $0.color) }
                        if tags.count > 2 {
                            Text("+\(tags.count - 2)").font(.inter(13, .medium)).foregroundStyle(Theme.textoSuave)
                        }
                    }
                    chevron
                }
                .padding(.leading, 16)
                .padding(.trailing, 14)
                .padding(.vertical, 10)
                .frame(minHeight: 43)
                .background(Theme.marcaSuave)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("editor.tags")
            if editing == nil {
                Menu {
                    Button("Não") { repeatFrequency = nil }
                    Button("Toda semana") { repeatFrequency = .weekly }
                    Button("Todo mês") { repeatFrequency = .monthly }
                    Button("Todo ano") { repeatFrequency = .yearly }
                } label: {
                    row { valueRow("Repetir", repeatLabel) }
                }
                .accessibilityIdentifier("editor.repetir")
            }
        }
        .cardBox(radius: 14)
    }

    private func row<C: View>(first: Bool = false, @ViewBuilder _ content: () -> C) -> some View {
        HStack(spacing: 10) { content() }
            .padding(.leading, 16)
            .padding(.trailing, 14)
            .padding(.vertical, 12)
            .contentShape(Rectangle())
            .topDivider(!first)
    }

    private func valueRow(_ label: String, _ value: String) -> some View {
        Group {
            Text(label).font(.inter(16)).foregroundStyle(Theme.texto)
            Spacer(minLength: 0)
            Text(value).font(.inter(16)).foregroundStyle(Theme.textoSuave).lineLimit(1)
            chevron
        }
    }

    private var chevron: some View {
        Text("›").font(.inter(18, .medium)).foregroundStyle(Theme.textoApagado)
    }

    private var sourceLabel: String {
        switch category {
        case .cartao: "Cartão"
        case .economia, .neutro: "De"
        default: "Conta"
        }
    }

    private var sourceName: String {
        switch source {
        case .account(let id): data.account(id)?.name ?? "Escolha"
        case .card(let id): data.card(id)?.name ?? "Escolha"
        case nil: "Escolha"
        }
    }

    private var dateLabel: String {
        let today = data.todayDate
        let d = Fmt.dayMonthSpace(date)
        if date == today { return "Hoje, " + d }
        if date == today.adding(days: 1) { return "Amanhã, " + d }
        if date == today.adding(days: -1) { return "Ontem, " + d }
        return Fmt.weekdayShort(date).capitalized + ", " + d
    }

    private var repeatLabel: String {
        switch repeatFrequency {
        case .weekly: "Toda semana"
        case .monthly: "Todo mês"
        case .yearly: "Todo ano"
        case nil: "Não"
        }
    }

    private var datePicker: some View {
        NavigationStack {
            DatePicker("Data", selection: Binding(get: { date.date() }, set: { date = LocalDate($0) }),
                       displayedComponents: .date)
                .datePickerStyle(.graphical)
                .tint(Theme.marca)
                .environment(\.locale, Locale(identifier: "pt_BR"))
                .padding()
                .navigationTitle("Data")
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .confirmationAction) { Button("OK") { pickingDate = false } }
                }
            Spacer()
        }
        .presentationDetents([.medium, .large])
    }

    // MARK: Carregar e salvar

    private var canSave: Bool {
        guard cents > 0, source != nil else { return false }
        if kind == .transfer { return destination != nil && destination != source?.accountId }
        if category == .cartao { return source?.cardId != nil }
        return source?.accountId != nil
    }

    private func load() {
        if let m = editing {
            // A categoria vem da mesma regra da web. Gasto ou entrada direto numa reserva aparece como
            // economia na lista, mas aqui é editado pelo tipo dele.
            let c = data.entry(m).category
            category = switch c {
            case .economia where m.kind == .income: .entrada
            case .economia where m.kind == .expense: .saida
            case .cartao where m.cardId == nil: .saida
            default: c
            }
            cents = m.amountCents
            digits = String(m.amountCents)
            text = (m.description ?? "").isEmpty ? "" : AppData.baseTitle(m)
            source = Source(accountId: m.accountId, cardId: m.cardId)
            destination = m.destinationAccountId
            date = m.occurredOn
            tagIds = m.tagIds
        } else {
            date = request.date ?? data.todayDate
            if let c = request.category, Self.categories.contains(c) { category = c }
            if let d = request.destinationAccountId {
                category = .economia
                destination = d
            }
            normalizeSource()
        }
    }

    /// Mantém origem e destino válidos para a categoria, escolhendo um padrão quando falta.
    private func normalizeSource() {
        if category == .cartao {
            if source?.cardId == nil { source = data.cards.first { !$0.archived }.map { .card($0.id) } }
        } else {
            let options = sourceAccounts
            if source?.accountId == nil || !options.contains(where: { $0.id == source?.accountId }) {
                let preferred: Account? = switch category {
                case .entrada, .saida, .economia: options.first { $0.type == .checking }
                default: nil
                }
                source = (preferred ?? options.first).map { .account($0.id) }
            }
        }
        if kind == .transfer {
            if destination == nil || !destinationAccounts.contains(where: { $0.id == destination }) {
                destination = destinationAccounts.first?.id
            }
        } else {
            destination = nil
        }
    }

    private func save() async {
        guard canSave, let source else { return }
        saving = true
        defer { saving = false }
        let description = text.trimmingCharacters(in: .whitespaces).isEmpty ? nil : text.trimmingCharacters(in: .whitespaces)
        await perform($error) {
            if let m = editing, m.kind != kind {
                // A API não troca o tipo de um lançamento: grava um novo com a categoria nova e apaga o antigo.
                try await model.api.createMovement(MovementInput(
                    kind: kind, status: m.status, amountCents: cents, occurredOn: date, description: description,
                    accountId: source.accountId, cardId: source.cardId,
                    destinationAccountId: kind == .transfer ? destination : nil, tagIds: tagIds, installments: nil))
                try await model.api.deleteMovement(m.id)
            } else if let m = editing {
                var input = MovementInput(m)
                input.amountCents = cents
                input.description = description
                input.accountId = source.accountId
                input.cardId = source.cardId
                input.destinationAccountId = kind == .transfer ? destination : nil
                input.occurredOn = date
                input.tagIds = tagIds
                try await model.api.updateMovement(m.id, input)
            } else if let freq = repeatFrequency {
                try await model.api.saveRecurrence(RecurrenceInput(
                    kind: kind, amountCents: cents, description: description ?? category.label,
                    accountId: source.accountId, cardId: source.cardId,
                    destinationAccountId: kind == .transfer ? destination : nil, frequency: freq,
                    startDate: date, tagIds: tagIds))
            } else {
                try await model.api.createMovement(MovementInput(
                    kind: kind, amountCents: cents, occurredOn: date, description: description,
                    accountId: source.accountId, cardId: source.cardId,
                    destinationAccountId: kind == .transfer ? destination : nil, tagIds: tagIds,
                    installments: nil))
            }
            try await model.reload()
            dismiss()
        }
    }

    private func delete(group: Bool) async {
        guard let m = editing else { return }
        await perform($error) {
            if group, let g = m.installmentGroupId {
                try await model.api.deleteInstallmentGroup(g)
            } else {
                try await model.api.deleteMovement(m.id)
            }
            try await model.reload()
            dismiss()
        }
    }
}
