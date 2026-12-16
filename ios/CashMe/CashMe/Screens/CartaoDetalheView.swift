import CashMeCore
import SwiftUI

/// Detalhe de um cartão (Figma "Cartões · iOS (detalhe)"): fatura atual com o limite, assinaturas e parcelas.
struct CartaoDetalheView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    let cardId: ID

    @State private var editing = false
    @State private var newSubscription = false
    @State private var editingSubscription: Recurrence?
    @State private var invoiceAction = false
    @State private var error: String?

    private var data: AppData { model.data }

    var body: some View {
        Group {
            if let card = data.card(cardId) {
                content(card).padding(.top, RootView.topInset(SafeArea.top)).ignoresSafeArea(.container, edges: .top)
            } else {
                Color.clear
            }
        }
        .background(Theme.fundo)
        .toolbar(.hidden, for: .navigationBar)
        .errorAlert($error)
    }

    private func content(_ card: Card) -> some View {
        let next = CardMath.nextInvoices(data).first { $0.card.id == card.id }
        let subs = CardMath.subscriptions(data, card: card)
        let parts = CardMath.installments(data, card: card)
        return ScreenScroll {
            HStack {
                Button { dismiss() } label: {
                    Text("‹ Cartões").font(.inter(17, .medium)).foregroundStyle(Theme.marca)
                }
                .accessibilityIdentifier("detalhe.voltar")
                Spacer()
                Button { editing = true } label: {
                    Text("Editar").font(.inter(17, .medium)).foregroundStyle(Theme.marca)
                }
            }
            CardFace(card: card)
            if let next { invoiceBox(card, next) }
            SectionCaption(title: "ASSINATURAS · \(subs.count)",
                           trailing: Fmt.money(subs.reduce(0) { $0 + $1.monthlyCents }) + "/mês")
            if subs.isEmpty {
                empty("Nenhuma assinatura neste cartão.")
            } else {
                VStack(spacing: 0) {
                    ForEach(Array(subs.enumerated()), id: \.element.id) { i, s in
                        Button { editingSubscription = s.recurrence } label: {
                            RecurringItem(kind: .subscription, title: s.recurrence.description, detail: s.detail,
                                          value: Fmt.money(s.recurrence.amountCents), footer: s.footer)
                                .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .topDivider(i > 0)
                    }
                }
                .cardBox(radius: 16)
            }
            Button { newSubscription = true } label: {
                Text("+ Nova assinatura")
                    .font(.inter(15, .medium))
                    .foregroundStyle(Theme.marca)
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 12)
                    .cardBox(radius: 16)
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("detalhe.nova-assinatura")
            SectionCaption(title: "PARCELAS · \(parts.count)",
                           trailing: Fmt.money(parts.reduce(0) { $0 + $1.amountCents }) + "/mês")
            if parts.isEmpty {
                empty("Nenhuma compra parcelada em aberto.")
            } else {
                VStack(spacing: 0) {
                    ForEach(Array(parts.enumerated()), id: \.element.id) { i, p in
                        RecurringItem(kind: .installment, title: p.title,
                                      detail: "parcela \(p.number) de \(p.count) · até \(Fmt.monthShortYY(p.lastMonth))",
                                      value: Fmt.money(p.amountCents),
                                      footer: p.remainingCents > 0 ? "faltam \(Fmt.money(p.remainingCents))" : "última")
                            .topDivider(i > 0)
                    }
                }
                .cardBox(radius: 16)
            }
        }
        .sheet(isPresented: $editing) { CardFormView(card: card) }
        .sheet(isPresented: $newSubscription) { SubscriptionFormView(card: card, subscription: nil) }
        .sheet(item: $editingSubscription) { r in SubscriptionFormView(card: card, subscription: r) }
        .confirmationDialog("Fatura", isPresented: $invoiceAction, titleVisibility: .hidden) {
            if let inv = next?.invoice {
                if inv.status == .paid {
                    Button("Desfazer pagamento", role: .destructive) { run { try await model.api.unpayInvoice(inv.id) } }
                } else if inv.totalCents > 0 {
                    Button("Pagar \(Fmt.money(inv.totalCents)) hoje") { run { try await model.api.payInvoice(inv.id) } }
                }
            }
        }
    }

    private func invoiceBox(_ card: Card, _ next: CardMath.NextInvoice) -> some View {
        let used = card.limitCents - card.availableLimitCents
        let monthName = Fmt.months[(Int(next.invoice?.referenceMonth.suffix(2) ?? "") ?? next.due.month) - 1]
        return Button { invoiceAction = next.invoice != nil } label: {
            VStack(alignment: .leading, spacing: 8) {
                HStack(alignment: .top) {
                    VStack(alignment: .leading, spacing: 1) {
                        Text("Fatura de \(monthName)").font(.inter(12, .medium)).foregroundStyle(Theme.textoSuave)
                        Text(Fmt.money(next.total)).font(.mono(20, .semibold)).foregroundStyle(Theme.texto)
                    }
                    Spacer()
                    VStack(alignment: .trailing, spacing: 1) {
                        Text("fecha dia \(next.invoice?.closingDate?.day ?? card.closingDay)").foregroundStyle(Theme.textoSuave)
                        Text("vence dia \(next.due.day)").font(.inter(12, .medium)).foregroundStyle(Theme.texto)
                    }
                    .font(.inter(12))
                    .padding(.top, 2)
                }
                ProgressLine(fraction: card.limitCents > 0 ? Double(used) / Double(card.limitCents) : 0)
                HStack {
                    Text("usado \(Fmt.money(used))").font(.inter(12)).foregroundStyle(Theme.textoSuave)
                    Spacer()
                    Text("livre \(Fmt.money(card.availableLimitCents))").font(.inter(12, .medium)).foregroundStyle(Theme.marca)
                }
            }
            .lineLimit(1)
            .padding(.horizontal, 14)
            .padding(.vertical, 12)
            .cardBox(radius: 16)
        }
        .buttonStyle(.plain)
    }

    private func empty(_ text: String) -> some View {
        Text(text)
            .font(.inter(13))
            .foregroundStyle(Theme.textoSuave)
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(14)
            .cardBox(radius: 16)
    }

    private func run(_ action: @escaping () async throws -> Void) {
        Task {
            await perform($error) {
                try await action()
                try await model.reload()
            }
        }
    }
}

/// Nova assinatura / editar assinatura, aberto no detalhe do cartão: a assinatura já nasce vinculada a ele
/// (uma recorrência de saída no cartão). A API gera as cobranças previstas nas próximas faturas.
struct SubscriptionFormView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    let card: Card
    let subscription: Recurrence?

    @State private var name = ""
    @State private var amount = ""
    @State private var frequency: Frequency = .monthly
    @State private var startDate = LocalDate.today()
    @State private var hasEnd = false
    @State private var endDate = LocalDate.today()
    @State private var tagIds: [ID] = []
    @State private var confirmEnd = false
    @State private var error: String?

    /// Mensal primeiro: é o caso comum de assinatura.
    private let frequencies: [Frequency] = [.monthly, .yearly, .weekly]

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    TextField("Nome (ex.: Netflix)", text: $name)
                        .accessibilityIdentifier("assinatura.nome")
                    AmountField(title: "Valor", text: $amount)
                } footer: {
                    Text("No cartão \(card.name)")
                }
                Section {
                    Picker("Cobrança", selection: $frequency) {
                        ForEach(frequencies) { Text($0.label).tag($0) }
                    }
                    .pickerStyle(.segmented)
                    LocalDatePicker(title: "Primeira cobrança", date: $startDate)
                    Toggle("Tem data de fim", isOn: $hasEnd)
                    if hasEnd {
                        LocalDatePicker(title: "Termina em", date: $endDate)
                    }
                } footer: {
                    Text(subscription == nil
                         ? "As cobranças entram como previstas nas faturas deste cartão pelos próximos 12 meses."
                         : "A mudança vale de hoje em diante: as cobranças previstas a partir de hoje são refeitas.")
                }
                TagSelector(selection: $tagIds)
                if subscription != nil {
                    Section {
                        Button("Encerrar assinatura", role: .destructive) { confirmEnd = true }
                    }
                }
            }
            .navigationTitle(subscription == nil ? "Nova assinatura" : "Editar assinatura")
            .navigationBarTitleDisplayMode(.inline)
            .safeAreaInset(edge: .bottom, spacing: 0) {
                ModalActions(confirmTitle: subscription == nil ? "Adicionar" : "Salvar",
                             confirmEnabled: !name.trimmingCharacters(in: .whitespaces).isEmpty,
                             background: Color(.systemGroupedBackground),
                             onCancel: { dismiss() }, onConfirm: { Task { await save() } })
            }
            .onAppear(perform: fill)
            .confirmationDialog("Encerrar assinatura?", isPresented: $confirmEnd, titleVisibility: .visible) {
                Button("Encerrar e apagar previstos futuros", role: .destructive) { Task { await end() } }
            } message: {
                Text(subscription?.description ?? "")
            }
            .errorAlert($error)
        }
    }

    private func fill() {
        guard let r = subscription else { return }
        name = r.description
        amount = Money.editText(r.amountCents)
        frequency = r.frequency
        startDate = r.startDate
        if let end = r.endDate {
            hasEnd = true
            endDate = end
        }
        tagIds = r.tagIds
    }

    private func save() async {
        guard let cents = Money.parse(amount), cents > 0 else {
            error = "Informe um valor maior que zero"
            return
        }
        if hasEnd, endDate < startDate {
            error = "A data final é anterior à inicial"
            return
        }
        let input = RecurrenceInput(
            kind: .expense, amountCents: cents, description: name.trimmingCharacters(in: .whitespaces),
            accountId: nil, cardId: card.id, destinationAccountId: nil, frequency: frequency,
            intervalCount: subscription?.intervalCount ?? 1, startDate: startDate, endDate: hasEnd ? endDate : nil,
            tagIds: tagIds)
        await perform($error) {
            try await model.api.saveRecurrence(input, id: subscription?.id)
            try await model.reload()
            dismiss()
        }
    }

    private func end() async {
        guard let r = subscription else { return }
        await perform($error) {
            try await model.api.deleteRecurrence(r.id)
            try await model.reload()
            dismiss()
        }
    }
}

/// Componente "Item recorrente" do Figma: assinatura (↻) ou parcela (÷) de um cartão.
struct RecurringItem: View {
    enum Kind { case subscription, installment }
    let kind: Kind
    let title: String
    let detail: String
    let value: String
    let footer: String

    var body: some View {
        HStack(spacing: 12) {
            CategoryIcon(category: kind == .subscription ? .cartao : .diario,
                         symbol: kind == .subscription ? "↻" : "÷", font: .system(size: 18, weight: .regular))
            VStack(alignment: .leading, spacing: 2) {
                Text(title).font(.inter(14, .medium)).foregroundStyle(Theme.texto)
                Text(detail).font(.inter(12)).foregroundStyle(Theme.textoSuave)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            VStack(alignment: .trailing, spacing: 2) {
                Text(value).font(.mono(14, .semibold)).foregroundStyle(Theme.texto)
                Text(footer).font(.inter(11)).foregroundStyle(Theme.textoApagado)
            }
            .fixedSize()
        }
        .lineLimit(1)
        .padding(.horizontal, 16)
        .padding(.vertical, 10)
    }
}
