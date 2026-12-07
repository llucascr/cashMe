import CashMeCore
import SwiftUI

/// Tela principal (Figma "A · iOS — Saldos"): diário disponível, alerta de saldo negativo, meses à frente e o
/// saldo de cada dia do mês escolhido com os movimentos por categoria.
struct SaldosView: View {
    @Environment(AppModel.self) private var model
    /// Dia tocado na tabela: abre a tela com tudo o que foi lançado nele.
    @State private var openDay: DayRow?
    @State private var selected: String?

    private var data: AppData { model.data }
    private var month: String { selected ?? data.currentMonth }

    /// A tela não rola: o topo fica fixo e só a tabela de dias rola (como na web, onde a lista para em 20 dias).
    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            if let error = model.loadError, data.today == nil {
                Text(error)
                    .font(.inter(13, .medium))
                    .foregroundStyle(Theme.negativo)
                    .padding(12)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(Theme.negativoSuave, in: RoundedRectangle(cornerRadius: 12))
            }
            header
            brandCard
            if let alert { alertBox(alert) }
            monthStrip
            table
        }
        .padding(.horizontal, 16)
        .padding(.top, 8)
        .padding(.bottom, 12)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
    }

    // MARK: Cabeçalho

    private var header: some View {
        HStack(alignment: .center) {
            VStack(alignment: .leading, spacing: 0) {
                Menu {
                    ForEach(months, id: \.month) { m in
                        Button(Fmt.monthTitle(m.month)) { selected = m.month }
                    }
                } label: {
                    HStack(spacing: 5) {
                        Text(Fmt.monthName(month)).font(.inter(15))
                        DownChevron(size: 8)
                    }
                    .foregroundStyle(Theme.textoSuave)
                }
                .accessibilityIdentifier("saldos.mes")
                Text("Saldos")
                    .font(.inter(34, .bold))
                    .foregroundStyle(Theme.texto)
            }
            Spacer()
            ProfileMenu()
        }
    }

    private var brandCard: some View {
        let t = data.today
        return VStack(alignment: .leading, spacing: 12) {
            Text("Diário disponível")
                .font(.inter(13, .medium))
                .foregroundStyle(Theme.sobreMarca)
            HStack(alignment: .firstTextBaseline, spacing: 4) {
                Text(Fmt.money(t?.dailyAvailableCents ?? 0))
                    .font(.mono(32, .semibold))
                    .foregroundStyle(.white)
                Text("/dia")
                    .font(.inter(15, .medium))
                    .foregroundStyle(Theme.sobreMarca)
            }
            HStack(alignment: .top, spacing: 12) {
                stat("Saldo hoje", t?.balanceTodayCents ?? 0)
                stat("Fim do mês", t?.endOfMonthBalanceCents ?? 0)
                stat("Meta de sobra", t?.savingsGoalCents ?? 0)
            }
        }
        .lineLimit(1)
        .padding(.horizontal, 18)
        .padding(.vertical, 16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Theme.marca, in: RoundedRectangle(cornerRadius: 20, style: .continuous))
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("saldos.diario")
    }

    private func stat(_ label: String, _ cents: Int64) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(label).font(.inter(11)).foregroundStyle(Theme.sobreMarca)
            Text(Fmt.money(cents)).font(.mono(13, .semibold)).foregroundStyle(.white).minimumScaleFactor(0.8)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    // MARK: Alerta

    private struct NegAlert {
        let date: LocalDate
        let min: Int64
    }

    private var alert: NegAlert? {
        guard let p = data.projection, let neg = p.firstNegativeDate, let min = p.days.min(by: { $0.balanceCents < $1.balanceCents })
        else { return nil }
        return NegAlert(date: neg, min: min.balanceCents)
    }

    private func alertBox(_ a: NegAlert) -> some View {
        HStack(spacing: 8) {
            Text("⚠︎").font(.inter(14, .semibold))
            Text("Fica negativo em \(Fmt.dayMonth(a.date)) · mínimo \(Fmt.money(a.min))")
                .font(.inter(13, .medium))
                .lineLimit(1)
                .minimumScaleFactor(0.8)
        }
        .foregroundStyle(Theme.negativo)
        .padding(.horizontal, 12)
        .padding(.vertical, 10)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Theme.negativoSuave, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
    }

    // MARK: Meses

    private var months: [MonthBalance] { Array((data.projection?.months ?? []).prefix(12)) }

    private var monthStrip: some View {
        ScrollView(.horizontal) {
            HStack(spacing: 8) {
                ForEach(months, id: \.month) { m in
                    let on = m.month == month
                    Button {
                        selected = m.month
                    } label: {
                        VStack(spacing: 2) {
                            Text(Fmt.monthShort(m.month))
                                .font(.inter(12, .semibold))
                                .foregroundStyle(on ? .white : Theme.texto)
                            Text(Fmt.compact(m.endBalanceCents))
                                .font(.mono(11, .medium))
                                .foregroundStyle(on ? Theme.sobreMarca : m.endBalanceCents < 0 ? Theme.negativo : Theme.textoSuave)
                        }
                        .padding(.horizontal, 10)
                        .padding(.vertical, 8)
                        .background(on ? Theme.texto : Theme.superficie, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                        .overlay {
                            if !on { RoundedRectangle(cornerRadius: 12, style: .continuous).strokeBorder(Theme.borda) }
                        }
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("saldos.mes." + m.month)
                }
            }
            .padding(.horizontal, 16)
        }
        .scrollIndicators(.hidden)
        .padding(.horizontal, -16)
    }

    // MARK: Tabela de dias

    private struct CatValue: Identifiable {
        let category: Category
        let cents: Int64
        var id: Category { category }
    }

    private struct DayRow: Identifiable {
        let date: LocalDate
        let isToday: Bool
        let values: [CatValue]
        let balance: Int64?
        var id: LocalDate { date }
    }

    private var rows: [DayRow] {
        let today = data.todayDate
        let balances = data.balances
        var byDay: [LocalDate: [Entry]] = [:]
        for e in data.saldoEntries where e.date.yearMonth == month { byDay[e.date, default: []].append(e) }
        let start = 1
        let past = pastBalances(today: today, balances: balances)
        let order: [Category] = [.entrada, .saida, .diario, .economia, .cartao]
        return (start...max(start, YM.days(month))).map { d in
            let date = YM.day(month, d)
            let entries = byDay[date] ?? []
            let values = order.compactMap { c -> CatValue? in
                let sum = entries.filter { $0.category == c }.reduce(Int64(0)) { $0 + $1.signedCents }
                return sum == 0 ? nil : CatValue(category: c, cents: sum)
            }
            return DayRow(date: date, isToday: date == today, values: values, balance: balances[date] ?? past[date])
        }
    }

    /// A projeção da API começa hoje. Para os dias que já passaram, o saldo no fim do dia é o de hoje menos o
    /// efeito do que foi lançado depois daquele dia (até hoje).
    private func pastBalances(today: LocalDate, balances: [LocalDate: Int64]) -> [LocalDate: Int64] {
        guard YM.first(month) < today, let end = balances[today] ?? data.today?.balanceTodayCents else { return [:] }
        var effectByDay: [LocalDate: Int64] = [:]
        for e in data.entries where e.movement != nil && !e.planned && e.date <= today && e.date >= YM.first(month) {
            effectByDay[e.date, default: 0] += data.balanceEffect(e)
        }
        var out: [LocalDate: Int64] = [:]
        var running = end
        var d = today
        while d > YM.first(month) {
            running -= effectByDay[d] ?? 0
            d = d.adding(days: -1)
            if d.yearMonth == month { out[d] = running }
        }
        return out
    }

    private var table: some View {
        VStack(spacing: 0) {
            HStack(spacing: 0) {
                Text("DIA")
                Spacer()
                Text("MOVIMENTO")
                Spacer().frame(width: 40)
                Text("SALDO")
            }
            .font(.inter(11, .semibold))
            .foregroundStyle(Theme.textoSuave)
            .padding(.horizontal, 14)
            .padding(.top, 10)
            .padding(.bottom, 8)
            ScrollViewReader { proxy in
                ScrollView {
                    LazyVStack(spacing: 0) {
                        ForEach(rows) { row in
                            Button {
                                openDay = row
                            } label: {
                                dayRow(row)
                            }
                            .buttonStyle(.plain)
                            // Fundo fora do botão e num retângulo: a linha inteira fica colorida, sem cantos arredondados.
                            .background {
                                Rectangle().fill(row.isToday ? Theme.marcaSuave : (row.balance ?? 0) < 0 ? Theme.negativoSuave : Color.clear)
                            }
                            .id(row.date)
                        }
                    }
                }
                .scrollIndicators(.visible)
                .refreshable { try? await model.reload() }
                .onAppear { scrollToToday(proxy) }
                .onChange(of: month) { _, _ in scrollToToday(proxy) }
            }
            // No máximo 20 linhas de altura; num iPhone o espaço que sobra costuma ser menor que isso.
            .frame(maxHeight: 20 * 44)
        }
        .cardBox(radius: 16)
        .accessibilityIdentifier("saldos.tabela")
        .sheet(item: $openDay) { row in
            DiaView(date: row.date)
                .presentationDragIndicator(.visible)
        }
    }

    /// Abre no dia 1; mais para o fim do mês, rola até hoje para ele aparecer.
    private func scrollToToday(_ proxy: ScrollViewProxy) {
        let today = data.todayDate
        if month == data.currentMonth, today.day > 8 {
            proxy.scrollTo(today, anchor: .center)
        } else {
            proxy.scrollTo(YM.first(month), anchor: .top)
        }
    }

    private func dayRow(_ row: DayRow) -> some View {
        HStack(spacing: 10) {
            VStack(alignment: .leading, spacing: 0) {
                Text("\(row.date.day)")
                    .font(.inter(16, .semibold))
                    .foregroundStyle(row.isToday ? Theme.marca : Theme.texto)
                Text(row.isToday ? "hoje" : Fmt.weekdayShort(row.date))
                    .font(.inter(10))
                    .foregroundStyle(row.isToday ? Theme.marca : Theme.textoApagado)
            }
            .frame(width: 34, height: 30, alignment: .topLeading)
            HStack(spacing: 4) {
                Spacer(minLength: 0)
                if !row.values.isEmpty {
                    ViewThatFits(in: .horizontal) {
                        HStack(spacing: 4) {
                            ForEach(row.values) { MovementChip(category: $0.category, cents: $0.cents) }
                        }
                        HStack(spacing: 4) {
                            MovementChip(category: row.values[0].category, cents: row.values[0].cents)
                            Text("+\(row.values.count - 1)").font(.inter(11, .semibold)).foregroundStyle(Theme.textoSuave)
                        }
                    }
                }
            }
            .frame(maxWidth: .infinity)
            Text(row.balance.map { Fmt.money($0) } ?? "")
                .font(.mono(14, .semibold))
                .foregroundStyle((row.balance ?? 0) < 0 ? Theme.negativo : Theme.texto)
                .lineLimit(1)
                .frame(minWidth: 96, alignment: .trailing)
        }
        .padding(.horizontal, 14)
        .frame(height: 44)
        .topDivider()
        .contentShape(Rectangle())
    }
}
