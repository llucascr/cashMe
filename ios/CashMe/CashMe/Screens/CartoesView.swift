import CashMeCore
import SwiftUI

/// Cartões (Figma "Cartões · iOS (lista)"): resumo, cartões empilhados e próximas faturas.
/// Tocar num cartão abre o detalhe com assinaturas e parcelas.
struct CartoesView: View {
    @Environment(AppModel.self) private var model
    @State private var path: [ID] = []
    @State private var creating = false

    private var data: AppData { model.data }
    private var cards: [Card] { data.cards.filter { !$0.archived } }

    var body: some View {
        NavigationStack(path: $path) {
            ScreenScroll {
                ScreenTitle(title: "Cartões") {
                    Button { creating = true } label: {
                        Text("+")
                            .font(.inter(20, .medium))
                            .foregroundStyle(Theme.texto)
                            .frame(width: 36, height: 36)
                            .background(Theme.superficie, in: Circle())
                            .overlay(Circle().strokeBorder(Theme.borda))
                    }
                    .accessibilityLabel("Novo cartão")
                    .accessibilityIdentifier("cartoes.novo")
                }
                summary
                stack
                if !cards.isEmpty {
                    Text("Toque num cartão para ver assinaturas e parcelas")
                        .font(.inter(12))
                        .foregroundStyle(Theme.textoSuave)
                        .frame(maxWidth: .infinity)
                    nextInvoices
                }
            }
            .padding(.top, RootView.topInset(SafeArea.top)).ignoresSafeArea(.container, edges: .top)
            .background(Theme.fundo)
            .toolbar(.hidden, for: .navigationBar)
            .navigationDestination(for: ID.self) { id in
                CartaoDetalheView(cardId: id)
            }
        }
        .sheet(isPresented: $creating) { CardFormView(card: nil) }
    }

    private var summary: some View {
        let month = data.currentMonth
        let dueThisMonth = CardMath.nextInvoices(data).filter { $0.due.yearMonth == month }.reduce(Int64(0)) { $0 + $1.total }
        let recurring = cards.reduce(Int64(0)) { sum, c in
            sum + CardMath.subscriptions(data, card: c).reduce(0) { $0 + $1.monthlyCents }
                + CardMath.installments(data, card: c).reduce(0) { $0 + $1.amountCents }
        }
        return HStack(alignment: .top, spacing: 12) {
            stat("Faturas de \(Fmt.monthShort(month))", dueThisMonth)
            stat("Recorrente/mês", recurring)
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 12)
        .cardBox(radius: 14)
    }

    private func stat(_ label: String, _ cents: Int64) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(label).font(.inter(12, .medium)).foregroundStyle(Theme.textoSuave)
            Text(Fmt.money(cents)).font(.mono(16, .semibold)).foregroundStyle(Theme.texto)
        }
        .lineLimit(1)
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    /// Pilha: o primeiro cartão fica na frente, inteiro; os outros mostram só o topo (57pt).
    private var stack: some View {
        VStack(spacing: -170) {
            ForEach(Array(cards.enumerated().reversed()), id: \.element.id) { i, card in
                Button {
                    path.append(card.id)
                } label: {
                    CardFace(card: card)
                        .shadow(color: .black.opacity(0.18), radius: 8, x: 0, y: -4)
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier(i == 0 ? "card.front" : "card.\(i)")
            }
        }
        // No Figma a pilha recorta as sombras: só aparecem sobre os cartões de trás.
        .clipShape(Rectangle())
    }

    private var nextInvoices: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text("Próximas faturas")
                .font(.inter(14, .semibold))
                .foregroundStyle(Theme.texto)
                .padding(.horizontal, 14)
                .padding(.top, 12)
                .padding(.bottom, 8)
            ForEach(CardMath.nextInvoices(data), id: \.card.id) { n in
                Button { path.append(n.card.id) } label: {
                    HStack {
                        VStack(alignment: .leading, spacing: 1) {
                            Text(n.card.name).font(.inter(14, .medium)).foregroundStyle(Theme.texto)
                            Text("vence \(Fmt.dayMonth(n.due))").font(.inter(12)).foregroundStyle(Theme.textoSuave)
                        }
                        Spacer()
                        Text(Fmt.money(n.total)).font(.mono(14, .semibold)).foregroundStyle(Theme.texto)
                    }
                    .padding(.horizontal, 14)
                    .padding(.vertical, 10)
                    .topDivider()
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
            }
        }
        .cardBox(radius: 16)
    }
}

/// Componente "Cartão" do Figma: sem marca de banco, com cor, apelido, tipo e final do número.
struct CardFace: View {
    let name: String
    let color: String
    let virtual: Bool
    let lastDigits: String?

    init(card: Card) {
        self.init(name: card.name, color: card.color, virtual: card.virtual, lastDigits: card.lastDigits)
    }

    init(name: String, color: String, virtual: Bool, lastDigits: String?) {
        self.name = name
        self.color = color
        self.virtual = virtual
        self.lastDigits = lastDigits
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 10) {
                Text("c")
                    .font(.geist(14, .bold))
                    .foregroundStyle(.white)
                    .frame(width: 24, height: 24)
                    .background(Color.white.opacity(0.2), in: RoundedRectangle(cornerRadius: 7, style: .continuous))
                Text(name)
                    .font(.geist(16, .semibold))
                    .foregroundStyle(.white)
                    .lineLimit(1)
                Spacer()
                Text(virtual ? "virtual" : "crédito")
                    .font(.geist(13, .medium))
                    .foregroundStyle(.white)
                    .opacity(0.75)
            }
            Spacer(minLength: 0)
            RoundedRectangle(cornerRadius: 6, style: .continuous)
                .fill(Color(red: 237 / 255, green: 212 / 255, blue: 140 / 255).opacity(0.9))
                .frame(width: 38, height: 28)
            Spacer(minLength: 0)
            HStack(alignment: .lastTextBaseline) {
                Text("•••• " + (lastDigits ?? "0000"))
                    .font(.mono(16, .medium))
                    .foregroundStyle(.white)
                Spacer()
                Text("cashme")
                    .font(.geist(14, .semibold))
                    .foregroundStyle(.white)
                    .opacity(0.7)
            }
        }
        .padding(.horizontal, 22)
        .padding(.vertical, 20)
        .frame(maxWidth: .infinity)
        .frame(height: 227)
        .background {
            ZStack(alignment: .topLeading) {
                CardPalette.color(color)
                LinearGradient(
                    stops: [.init(color: .white.opacity(0.16), location: 0.143), .init(color: .black.opacity(0.18), location: 0.857)],
                    startPoint: .topLeading, endPoint: .bottomTrailing)
                // "brilho": círculo claro no canto
                Circle()
                    .fill(Color.white.opacity(0.07))
                    .frame(width: 260, height: 260)
                    .offset(x: 170, y: -90)
            }
        }
        .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
    }
}

/// Cálculos da tela de cartões a partir dos lançamentos, recorrências e faturas da API.
enum CardMath {
    struct NextInvoice {
        let card: Card
        let invoice: Invoice?
        let due: LocalDate
        let total: Int64
    }

    struct Subscription: Identifiable {
        let recurrence: Recurrence
        var id: ID { recurrence.id }
        var monthlyCents: Int64 {
            switch recurrence.frequency {
            case .monthly: recurrence.amountCents / Int64(max(recurrence.intervalCount, 1))
            case .weekly: recurrence.amountCents * 52 / 12 / Int64(max(recurrence.intervalCount, 1))
            case .yearly: recurrence.amountCents / 12 / Int64(max(recurrence.intervalCount, 1))
            }
        }
        var detail: String {
            switch recurrence.frequency {
            case .monthly: "todo dia \(recurrence.startDate.day)"
            case .weekly: "toda \(Fmt.weekdayShort(recurrence.startDate))"
            case .yearly: "todo ano em \(Fmt.dayMonth(recurrence.startDate))"
            }
        }
        var footer: String {
            switch recurrence.frequency {
            case .monthly: "por mês"
            case .weekly: "por semana"
            case .yearly: "por ano"
            }
        }
    }

    struct Installment: Identifiable {
        let id: ID
        let title: String
        let number: Int
        let count: Int
        let amountCents: Int64
        let remainingCents: Int64
        let lastMonth: String
    }

    /// Para cada cartão, a próxima fatura ainda não paga (ou a do próximo vencimento, zerada).
    static func nextInvoices(_ data: AppData) -> [NextInvoice] {
        let today = data.todayDate
        return data.cards.filter { !$0.archived }.map { card -> NextInvoice in
            let open = data.invoices
                .filter { $0.cardId == card.id && $0.status != .paid && ($0.dueDate ?? today) >= today }
                .sorted { ($0.dueDate ?? today) < ($1.dueDate ?? today) }
                .first
            if let open, let due = open.dueDate {
                return NextInvoice(card: card, invoice: open, due: due, total: open.totalCents)
            }
            var month = today.yearMonth
            if today.day > min(card.dueDay, YM.days(month)) { month = YM.add(month, 1) }
            let due = YM.day(month, min(card.dueDay, YM.days(month)))
            let inv = data.invoices.first { $0.cardId == card.id && $0.dueDate == due }
            return NextInvoice(card: card, invoice: inv, due: due, total: inv?.totalCents ?? 0)
        }
        .sorted { $0.due < $1.due }
    }

    static func subscriptions(_ data: AppData, card: Card) -> [Subscription] {
        data.recurrences
            .filter { $0.cardId == card.id && $0.active && $0.kind == .expense }
            .sorted { $0.startDate.day < $1.startDate.day }
            .map(Subscription.init)
    }

    /// Compras parceladas com parcelas ainda por pagar; a parcela "atual" é a primeira de fatura não paga.
    static func installments(_ data: AppData, card: Card) -> [Installment] {
        let monthStart = YM.first(data.currentMonth)
        let groups = Dictionary(grouping: data.movements.filter { $0.cardId == card.id && $0.installmentGroupId != nil },
                                by: { $0.installmentGroupId! })
        return groups.compactMap { id, items -> Installment? in
            let sorted = items.sorted { ($0.installmentNumber ?? 0) < ($1.installmentNumber ?? 0) }
            guard let idx = sorted.firstIndex(where: { m in
                if let inv = data.invoice(m.invoiceId) { return inv.status != .paid }
                return m.occurredOn >= monthStart
            }) else { return nil }
            let current = sorted[idx]
            let rest = sorted[(idx + 1)...].reduce(Int64(0)) { $0 + $1.amountCents }
            return Installment(
                id: id, title: AppData.baseTitle(current), number: current.installmentNumber ?? idx + 1,
                count: current.installmentsCount ?? sorted.count, amountCents: current.amountCents,
                remainingCents: rest, lastMonth: sorted.last?.occurredOn.yearMonth ?? current.occurredOn.yearMonth)
        }
        .sorted { ($0.lastMonth, $0.title) < ($1.lastMonth, $1.title) }
    }
}

/// Formulário de cartão (sem frame no Figma): nome, cor, final, limite, fechamento e vencimento.
struct CardFormView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    let card: Card?

    @State private var name = ""
    @State private var limit = ""
    @State private var closingDay = 1
    @State private var dueDay = 10
    @State private var paymentAccountId: ID?
    @State private var lastDigits = ""
    @State private var color = "VIOLET"
    @State private var virtual = false
    @State private var archived = false
    @State private var error: String?

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    CardFace(name: name.isEmpty ? "Novo cartão" : name, color: color, virtual: virtual,
                             lastDigits: lastDigits.isEmpty ? nil : lastDigits)
                        .listRowInsets(EdgeInsets())
                        .listRowBackground(Color.clear)
                }
                Section {
                    TextField("Apelido", text: $name)
                    Picker("Cor", selection: $color) {
                        ForEach(CardPalette.all) { Text($0.label).tag($0.id) }
                    }
                    TextField("Final do número (4 dígitos)", text: $lastDigits)
                        .keyboardType(.numberPad)
                    Toggle("Cartão virtual", isOn: $virtual)
                }
                Section {
                    AmountField(title: "Limite", text: $limit)
                    Stepper("Fecha dia \(closingDay)", value: $closingDay, in: 1...31)
                    Stepper("Vence dia \(dueDay)", value: $dueDay, in: 1...31)
                    AccountPicker(title: "Paga com", selection: $paymentAccountId)
                    if card != nil {
                        Toggle("Arquivado", isOn: $archived)
                    }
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
                    lastDigits = c.lastDigits ?? ""
                    color = c.color
                    virtual = c.virtual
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
        let digits = lastDigits.filter(\.isNumber)
        guard digits.isEmpty || digits.count == 4 else {
            error = "O final do número tem 4 dígitos"
            return
        }
        let input = CardInput(name: name, limitCents: cents, closingDay: closingDay, dueDay: dueDay,
                              paymentAccountId: paymentAccountId, archived: archived,
                              lastDigits: digits.isEmpty ? nil : digits, color: color, virtual: virtual)
        await perform($error) {
            try await model.api.saveCard(input, id: card?.id)
            try await model.reload()
            dismiss()
        }
    }
}
