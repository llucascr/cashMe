import CashMeCore
import SwiftUI

/// Detalhe de um cartão (Figma "Cartões · iOS (detalhe)"): fatura atual com o limite, assinaturas e parcelas.
struct CartaoDetalheView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    let cardId: ID

    @State private var editing = false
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
                        RecurringItem(kind: .subscription, title: s.recurrence.description, detail: s.detail,
                                      value: Fmt.money(s.recurrence.amountCents), footer: s.footer)
                            .topDivider(i > 0)
                    }
                }
                .cardBox(radius: 16)
            }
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
                Text(title).font(.geist(14, .medium)).foregroundStyle(Theme.texto)
                Text(detail).font(.geist(12)).foregroundStyle(Theme.textoSuave)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            VStack(alignment: .trailing, spacing: 2) {
                Text(value).font(.mono(14, .semibold)).foregroundStyle(Theme.texto)
                Text(footer).font(.geist(11)).foregroundStyle(Theme.textoApagado)
            }
            .fixedSize()
        }
        .lineLimit(1)
        .padding(.horizontal, 16)
        .padding(.vertical, 10)
    }
}
