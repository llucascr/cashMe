import CashMeCore
import SwiftUI

/// Novo lançamento / edição (Figma "Novo lançamento · iOS"): valor grande, tipo, descrição, conta, data, tags,
/// repetir e parcelar. As tags são escolhidas na tela seguinte (Figma "Escolher tags · iOS").
struct MovementEditor: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    let request: ComposeRequest

    @State private var kind: MovementKind = .expense
    @State private var cents: Int64 = 0
    /// Dígitos digitados no campo do valor ("4590" = R$ 45,90), como nos apps de banco.
    @State private var digits = ""
    @State private var text = ""
    @State private var source: Source?
    @State private var destination: ID?
    @State private var date = LocalDate.today()
    @State private var tagIds: [ID] = []
    @State private var repeatFrequency: Frequency?
    @State private var installments = 1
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
                    ModalHeader(leading: "Cancelar", title: editing == nil ? "Novo lançamento" : "Editar lançamento",
                                trailing: "Salvar", trailingEnabled: canSave && !saving,
                                onLeading: { dismiss() }, onTrailing: { Task { await save() } })
                    amountBlock
                    kindPicker
                    mainGroup
                    extraGroup
                    Text("Toque em Tags para escolher ou criar uma tag")
                        .font(.inter(13))
                        .foregroundStyle(Theme.textoSuave)
                        .padding(.leading, 4)
                    if editing != nil {
                        Button(role: .destructive) { confirmDelete = true } label: {
                            Text("Apagar lançamento")
                                .font(.inter(16, .medium))
                                .foregroundStyle(Theme.negativo)
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 12)
                                .cardBox(radius: 14)
                        }
                    }
                }
                .padding(.horizontal, 16)
                .padding(.top, 8)
                .padding(.bottom, 24)
            }
            .scrollDismissesKeyboard(.interactively)
            .scrollIndicators(.hidden)
            }
            .toolbar(.hidden, for: .navigationBar)
            .navigationDestination(isPresented: $pickingTags) {
                TagPicker(selection: $tagIds)
            }
        }
        .sheet(isPresented: $pickingDate) { datePicker }
        .confirmationDialog("Apagar lançamento?", isPresented: $confirmDelete, titleVisibility: .visible) {
            Button("Apagar", role: .destructive) { Task { await delete(group: false) } }
            if editing?.installmentGroupId != nil {
                Button("Apagar todas as parcelas", role: .destructive) { Task { await delete(group: true) } }
            }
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

    // MARK: Tipo

    private var kindPicker: some View {
        HStack(spacing: 0) {
            ForEach([MovementKind.expense, .income, .transfer]) { k in
                let on = kind == k
                Button {
                    kind = k
                    normalizeSource()
                } label: {
                    Text(k.label)
                        .font(.inter(14, on ? .semibold : .medium))
                        .foregroundStyle(on ? Theme.texto : Theme.textoSuave)
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 7)
                        .background(on ? Theme.superficie : Color.clear, in: RoundedRectangle(cornerRadius: 8, style: .continuous))
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .disabled(editing != nil)
                .accessibilityIdentifier("editor.tipo." + k.rawValue)
            }
        }
        .padding(3)
        .cardBox(radius: 10, fill: Theme.superficieSutil)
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
                Section("Contas") {
                    ForEach(data.accounts.filter { !$0.archived }) { a in
                        Button(a.name) { source = .account(a.id) }
                    }
                }
                if kind == .expense {
                    Section("Cartões") {
                        ForEach(data.cards.filter { !$0.archived }) { c in
                            Button(c.name) { source = .card(c.id) }
                        }
                    }
                }
            } label: {
                row { valueRow(kind == .transfer ? "De" : "Conta", sourceName) }
            }
            .accessibilityIdentifier("editor.conta")
            if kind == .transfer {
                Menu {
                    ForEach(data.accounts.filter { !$0.archived && $0.id != source?.accountId }) { a in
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
        let isCard = source?.cardId != nil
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
                Menu {
                    Button("Não") { installments = 1 }
                    ForEach(2...12, id: \.self) { n in Button("\(n)x") { installments = n; repeatFrequency = nil } }
                } label: {
                    row { valueRow("Parcelar", installments > 1 ? "\(installments)x de \(Fmt.money(cents / Int64(installments)))" : "Não") }
                }
                .disabled(!isCard)
                .accessibilityIdentifier("editor.parcelar")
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
        return true
    }

    private func load() {
        if let m = editing {
            kind = m.kind
            cents = m.amountCents
            digits = String(m.amountCents)
            text = (m.description ?? "").isEmpty ? "" : AppData.baseTitle(m)
            source = Source(accountId: m.accountId, cardId: m.cardId)
            destination = m.destinationAccountId
            date = m.occurredOn
            tagIds = m.tagIds
        } else {
            date = request.date ?? data.todayDate
            normalizeSource()
        }
    }

    /// Escolhe uma conta padrão que combine com o tipo: carteira para saídas, corrente para entradas.
    private func normalizeSource() {
        let active = data.accounts.filter { !$0.archived }
        if kind != .expense, source?.cardId != nil { source = nil }
        if source == nil {
            let preferred: Account? = switch kind {
            case .expense: active.first { $0.type == .wallet } ?? active.first { $0.type == .checking }
            case .income, .transfer: active.first { $0.type == .checking }
            }
            source = (preferred ?? active.first).map { .account($0.id) }
        }
        if kind == .transfer, destination == nil {
            destination = (active.first { $0.type == .reserve && $0.id != source?.accountId }
                ?? active.first { $0.id != source?.accountId })?.id
        }
        if kind != .transfer { destination = nil }
        if source?.cardId == nil { installments = 1 }
    }

    private func save() async {
        guard canSave, let source else { return }
        saving = true
        defer { saving = false }
        let description = text.trimmingCharacters(in: .whitespaces).isEmpty ? nil : text.trimmingCharacters(in: .whitespaces)
        await perform($error) {
            if let m = editing {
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
                    kind: kind, amountCents: cents, description: description ?? kind.label,
                    accountId: source.accountId, cardId: source.cardId,
                    destinationAccountId: kind == .transfer ? destination : nil, frequency: freq,
                    startDate: date, tagIds: tagIds))
            } else {
                try await model.api.createMovement(MovementInput(
                    kind: kind, amountCents: cents, occurredOn: date, description: description,
                    accountId: source.accountId, cardId: source.cardId,
                    destinationAccountId: kind == .transfer ? destination : nil, tagIds: tagIds,
                    installments: installments > 1 ? installments : nil))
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
