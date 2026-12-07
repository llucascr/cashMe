import CashMeCore
import SwiftUI

/// Tela de um dia, aberta ao tocar num dia de Saldos: tudo o que foi lançado no dia, cada item abre a edição
/// (valor, categoria, conta, data, tags) e, no fim, o botão para lançar algo novo nesse dia.
/// Aberta pela linha de uma categoria, mostra só os lançamentos dela e o botão já lança nessa categoria.
struct DiaView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    let date: LocalDate
    var category: Category? = nil
    @State private var compose: ComposeRequest?

    private var data: AppData { model.data }

    private var entries: [Entry] {
        let order: [Category] = [.entrada, .saida, .diario, .economia, .cartao, .neutro]
        return data.entries
            .filter { $0.date == date && (category == nil || $0.category == category) }
            .sorted { (order.firstIndex(of: $0.category) ?? 9, $0.title) < (order.firstIndex(of: $1.category) ?? 9, $1.title) }
    }

    private var title: String {
        let wd = ["domingo", "segunda", "terça", "quarta", "quinta", "sexta", "sábado"][Fmt.weekday(date)]
        let prefix = date == data.todayDate ? "Hoje" : wd.capitalized
        return "\(prefix), \(date.day) de \(Fmt.months[date.month - 1])"
    }

    var body: some View {
        let list = entries
        let balance = data.balances[date]
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                ModalHeader(leading: "Fechar", title: category.map { "\(Self.plural($0)) · dia \(date.day)" } ?? "Dia \(date.day)",
                            trailing: nil, onLeading: { dismiss() })
                VStack(alignment: .leading, spacing: 4) {
                    Text(title)
                        .font(.inter(22, .semibold))
                        .foregroundStyle(Theme.texto)
                    if let balance {
                        Text("Saldo no fim do dia: \(Fmt.money(balance))")
                            .font(.inter(14))
                            .foregroundStyle(balance < 0 ? Theme.negativo : Theme.textoSuave)
                    }
                }
                .padding(.horizontal, 4)

                SectionCaption(title: list.isEmpty ? "NADA LANÇADO NESTE DIA"
                                   : category.map { Self.plural($0).uppercased() + " DESTE DIA" } ?? "LANÇADO NESTE DIA",
                               trailing: list.isEmpty ? nil : "\(list.count)")
                if !list.isEmpty {
                    VStack(spacing: 0) {
                        ForEach(Array(list.enumerated()), id: \.element.id) { i, e in
                            if let m = e.movement, m.paidInvoiceId == nil {
                                Button { compose = ComposeRequest(movement: m) } label: {
                                    HStack(spacing: 0) {
                                        EntryRow(entry: e, today: data.todayDate, first: i == 0)
                                    }
                                    .contentShape(Rectangle())
                                }
                                .buttonStyle(.plain)
                                .accessibilityIdentifier("dia.item.\(i)")
                            } else {
                                // Fatura (a pagar ou paga): muda-se na tela do cartão.
                                EntryRow(entry: e, today: data.todayDate, first: i == 0)
                                    .opacity(0.8)
                            }
                        }
                    }
                    .cardBox(radius: 14)
                    Text("Toque num lançamento para mudar valor, categoria, conta, data ou tags.")
                        .font(.inter(13))
                        .foregroundStyle(Theme.textoSuave)
                        .padding(.horizontal, 4)
                }

                Button { compose = ComposeRequest(date: date, category: category) } label: {
                    Label(category.map { "Adicionar \(Self.singular($0)) neste dia" } ?? "Adicionar lançamento neste dia",
                          systemImage: "plus")
                        .font(.inter(16, .semibold))
                        .foregroundStyle(.white)
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 14)
                        .background(Theme.marca, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("dia.adicionar")
            }
            .padding(.horizontal, 16)
            .padding(.top, 16)
            .padding(.bottom, 24)
        }
        .scrollIndicators(.hidden)
        .background(Theme.fundo.ignoresSafeArea())
        .fullScreenCover(item: $compose) { request in
            MovementEditor(request: request)
        }
    }

    static func plural(_ c: Category) -> String {
        switch c {
        case .entrada: "Entradas"
        case .saida: "Saídas"
        case .diario: "Diários"
        case .economia: "Economias"
        case .cartao: "Cartão"
        case .neutro: "Transferências"
        }
    }

    static func singular(_ c: Category) -> String {
        switch c {
        case .entrada: "entrada"
        case .saida: "saída"
        case .diario: "diário"
        case .economia: "economia"
        case .cartao: "compra no cartão"
        case .neutro: "transferência"
        }
    }
}
