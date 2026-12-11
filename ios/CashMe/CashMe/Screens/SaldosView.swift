import CashMeCore
import SwiftUI

/// Tela principal (issue #20): o cartão "Diário disponível" e, abaixo, a tabela de dias do mês, numa rolagem só.
/// Cada dia mostra as cinco categorias, uma abaixo da outra, e o saldo previsto numa coluna pintada pela regra
/// de `BalanceTone` (vermelho, amarelo, verde). O calendário ao lado do avatar volta para hoje.
struct SaldosView: View {
    @Environment(AppModel.self) private var model
    /// Dia (e categoria) tocado na tabela: abre a tela com o que foi lançado nele.
    @State private var openDay: DayOpen?
    @State private var selected: String?
    /// Filtro de categoria do cabeçalho da tabela: nil mostra as cinco.
    @State private var filter: Category?
    /// Altura visível da rolagem, para parar o dia de hoje logo abaixo do cabeçalho preso.
    @State private var viewport: CGFloat = 0
    /// Já rolou até hoje desde que o app abriu (ou voltou do segundo plano).
    @State private var autoScrolled = false
    @Environment(\.scenePhase) private var scenePhase

    private var data: AppData { model.data }
    private var month: String { selected ?? data.currentMonth }

    /// Altura do cabeçalho da tabela, que fica preso no topo ao rolar.
    private static let tableHeaderHeight: CGFloat = 48

    var body: some View {
        ScrollViewReader { proxy in
            VStack(spacing: 0) {
                // O topo (mês, calendário e avatar) fica fixo; o cartão verde e a tabela rolam juntos.
                header(proxy)
                    .padding(.horizontal, 16)
                    .padding(.top, 8)
                    .padding(.bottom, 10)
                ScrollView {
                    LazyVStack(spacing: 0, pinnedViews: [.sectionHeaders]) {
                        VStack(alignment: .leading, spacing: 14) {
                            if let error = model.loadError, data.today == nil {
                                Text(error)
                                    .font(.inter(13, .medium))
                                    .foregroundStyle(Theme.negativo)
                                    .padding(12)
                                    .frame(maxWidth: .infinity, alignment: .leading)
                                    .background(Theme.negativoSuave, in: RoundedRectangle(cornerRadius: 12))
                            }
                            brandCard
                        }
                        .padding(.horizontal, 16)
                        .padding(.bottom, 14)
                        Section {
                            ForEach(rows) { row in
                                dayBlock(row)
                                    // Marca de 1pt no topo do bloco: é o alvo do scroll que para o dia logo abaixo
                                    // do cabeçalho preso (veja scrollToToday).
                                    .background(alignment: .top) {
                                        Color.clear.frame(height: 1).id("ancora." + row.date.iso)
                                    }
                            }
                        } header: {
                            tableHeader
                        }
                    }
                    .padding(.bottom, 24)
                }
                .scrollIndicators(.hidden)
                .refreshable { try? await model.reload() }
                .background {
                    GeometryReader { g in
                        Color.clear
                            .onAppear { viewport = g.size.height }
                            .onChange(of: g.size.height) { _, h in viewport = h }
                    }
                }
            }
            // Sempre que o app abre (ou volta do segundo plano), a tabela já começa no dia de hoje.
            .onAppear { autoScroll(proxy) }
            .onChange(of: data.projection != nil) { autoScroll(proxy) }
            .onChange(of: viewport) { autoScroll(proxy) }
            // Meses anteriores ao atual não estão na projeção carregada: busca o saldo deles ao abrir.
            .task(id: "\(month)|\(model.version)") { await model.loadPastMonth(month) }
            .onChange(of: scenePhase) { _, phase in
                if phase == .background { autoScrolled = false }
                if phase == .active { autoScroll(proxy) }
            }
        }
        .sheet(item: $openDay) { open in
            DiaView(date: open.date, category: open.category)
                .presentationDragIndicator(.visible)
        }
    }

    // MARK: Cabeçalho

    /// Meses do seletor: os 12 anteriores ao atual e os 12 da projeção (do atual em diante).
    private var months: [String] {
        let ahead = (data.projection?.months ?? []).prefix(12).map(\.month)
        let past = (1...12).reversed().map { YM.add(data.currentMonth, -$0) }
        return past + ahead.filter { $0 >= data.currentMonth }
    }

    private func header(_ proxy: ScrollViewProxy) -> some View {
        HStack(alignment: .center, spacing: 8) {
            Button {
                selected = YM.add(month, -1)
            } label: {
                Image(systemName: "chevron.left").font(.system(size: 17, weight: .medium)).frame(width: 28, height: 36)
            }
            .accessibilityIdentifier("saldos.mes.anterior")
            Menu {
                ForEach(months, id: \.self) { m in
                    Button(Fmt.monthTitle(m)) { selected = m }
                }
            } label: {
                Text(Fmt.monthShortYY(month))
                    .font(.inter(24, .semibold))
                    .foregroundStyle(Theme.texto)
            }
            .accessibilityIdentifier("saldos.mes")
            Button {
                selected = YM.add(month, 1)
            } label: {
                Image(systemName: "chevron.right").font(.system(size: 17, weight: .medium)).frame(width: 28, height: 36)
            }
            .disabled(month >= (months.last ?? data.currentMonth))
            .accessibilityIdentifier("saldos.mes.proximo")
            Spacer()
            todayButton(proxy)
            ProfileMenu()
        }
        .foregroundStyle(Theme.textoSuave)
    }

    private func autoScroll(_ proxy: ScrollViewProxy) {
        guard !autoScrolled, data.projection != nil, viewport > 0 else { return }
        autoScrolled = true
        scrollToToday(proxy, animated: false)
    }

    /// Volta para o mês atual e rola até hoje, com o bloco do dia logo abaixo do cabeçalho preso da tabela.
    ///
    /// O `scrollTo` não sabe do cabeçalho preso: com âncora `.top` o dia fica escondido atrás dele. Por isso o
    /// alvo é a marca de 1pt no topo do bloco, com a âncora a 48pt do topo da área visível
    /// (y = 48 / altura visível): o ponto da marca vai exatamente para essa altura.
    private func scrollToToday(_ proxy: ScrollViewProxy, animated: Bool) {
        selected = nil
        let today = data.todayDate
        let anchor = UnitPoint(x: 0.5, y: viewport > 0 ? Self.tableHeaderHeight / viewport : 0)
        Task { @MainActor in
            // 1º passo: a identidade do ForEach, que a LazyVStack acha mesmo fora da tela (e cria o bloco).
            try? await Task.sleep(for: .milliseconds(60))
            proxy.scrollTo(today, anchor: .top)
            // 2º passo: a marca do bloco, já criado, na altura certa.
            try? await Task.sleep(for: .milliseconds(80))
            if animated {
                withAnimation(.easeInOut(duration: 0.25)) { proxy.scrollTo("ancora." + today.iso, anchor: anchor) }
            } else {
                proxy.scrollTo("ancora." + today.iso, anchor: anchor)
            }
        }
    }

    /// Calendário com o dia de hoje: volta para o mês atual e rola até hoje.
    private func todayButton(_ proxy: ScrollViewProxy) -> some View {
        Button {
            scrollToToday(proxy, animated: true)
        } label: {
            VStack(spacing: 0) {
                Rectangle().fill(Theme.marca).frame(height: 9)
                Text("\(data.todayDate.day)")
                    .font(.inter(15, .bold))
                    .foregroundStyle(Theme.texto)
                    .frame(maxHeight: .infinity)
            }
            .frame(width: 34, height: 36)
            .background(Theme.superficie)
            .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
            .overlay(RoundedRectangle(cornerRadius: 8, style: .continuous).strokeBorder(Theme.borda))
        }
        .buttonStyle(.plain)
        .accessibilityLabel("Voltar para hoje")
        .accessibilityIdentifier("saldos.hoje")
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

    // MARK: Tabela de dias

    private struct DayOpen: Identifiable {
        let date: LocalDate
        let category: Category?
        var id: String { date.iso + (category?.rawValue ?? "") }
    }

    private struct DayRow: Identifiable {
        let date: LocalDate
        let isToday: Bool
        /// Soma de cada categoria no dia.
        let values: [Category: Int64]
        /// Quantos lançamentos de cada categoria há no dia.
        let counts: [Category: Int]
        let balance: Int64?
        let tone: BalanceTone?
        var id: LocalDate { date }
    }

    private static let order: [Category] = [.entrada, .saida, .diario, .economia, .cartao]

    private var rows: [DayRow] {
        let today = data.todayDate
        let balances = data.balances
        var byDay: [LocalDate: [Entry]] = [:]
        for e in data.saldoEntries where e.date.yearMonth == month { byDay[e.date, default: []].append(e) }
        let past = pastBalances(today: today, balances: balances)
        let all = balances.merging(past) { a, _ in a }
        let tones = BalanceTone.tones(all)
        return (1...max(1, YM.days(month))).map { d in
            let date = YM.day(month, d)
            var values: [Category: Int64] = [:]
            var counts: [Category: Int] = [:]
            for e in byDay[date] ?? [] where Self.order.contains(e.category) {
                values[e.category, default: 0] += e.signedCents
                counts[e.category, default: 0] += 1
            }
            return DayRow(date: date, isToday: date == today, values: values, counts: counts, balance: all[date], tone: tones[date])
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

    private var tableHeader: some View {
        HStack(spacing: 0) {
            Text("dia")
                .font(.inter(14, .medium))
                .foregroundStyle(Theme.textoSuave)
                .padding(.leading, 14)
                .frame(width: 50, alignment: .leading)
            filterMenu
                .padding(.leading, 8)
            Spacer(minLength: 4)
            Text("saldo previsto")
                .font(.inter(13, .semibold))
                .foregroundStyle(Theme.texto)
                .padding(.trailing, 14)
        }
        .frame(height: Self.tableHeaderHeight)
        .background(Theme.superficie)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("saldos.tabela")
        .overlay(alignment: .top) { Rectangle().fill(Theme.borda).frame(height: 1) }
        .overlay(alignment: .bottom) { Rectangle().fill(Theme.borda).frame(height: 1) }
    }

    private var filterMenu: some View {
        Menu {
            Button("Todas") { filter = nil }
            ForEach(Self.order, id: \.self) { c in
                Button(c.label) { filter = c }
            }
        } label: {
            HStack(spacing: 7) {
                if let filter {
                    CategoryGlyph(category: filter, active: true, size: 18)
                    Text(filter.label.lowercased())
                } else {
                    Image(systemName: "circle.grid.cross.fill").font(.system(size: 10))
                    Text("todas")
                }
                Image(systemName: "chevron.down").font(.system(size: 10, weight: .semibold)).foregroundStyle(Theme.textoSuave)
            }
            .font(.inter(14, .semibold))
            .foregroundStyle(Theme.texto)
            .padding(.horizontal, 12)
            .frame(height: 32)
            .overlay(Capsule().strokeBorder(Theme.borda, lineWidth: 1.5))
        }
        .accessibilityIdentifier("saldos.filtro")
    }

    private func dayBlock(_ row: DayRow) -> some View {
        let cats = filter.map { [$0] } ?? Self.order
        return HStack(alignment: .top, spacing: 0) {
            // Dia e dia da semana: abre o dia inteiro. Hoje: o número dentro de um círculo verde.
            Button {
                openDay = DayOpen(date: row.date, category: nil)
            } label: {
                VStack(alignment: .leading, spacing: 2) {
                    Text("\(row.date.day)")
                        .font(.inter(row.isToday ? 14 : 16, .semibold))
                        .foregroundStyle(row.isToday ? Color.white : Theme.texto)
                        .frame(width: row.isToday ? 26 : nil, height: 26)
                        .background {
                            if row.isToday { Circle().fill(Theme.marca) }
                        }
                        .padding(.leading, row.isToday ? -4 : 0)
                    Text(Fmt.weekdayShort(row.date))
                        .font(.inter(10, .medium))
                        .foregroundStyle(Theme.textoApagado)
                }
                .padding(.leading, 14)
                .padding(.top, 6)
                .frame(width: 50, alignment: .leading)
                .frame(maxHeight: .infinity, alignment: .top)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(row.isToday ? "hoje, dia \(row.date.day)" : "dia \(row.date.day)")
            .accessibilityIdentifier("saldos.dia." + row.date.iso)
            Rectangle().fill(Theme.borda).frame(width: 1)
            VStack(spacing: 0) {
                ForEach(Array(cats.enumerated()), id: \.element) { i, c in
                    categoryButton(row, c)
                        .overlay(alignment: .bottom) {
                            if i < cats.count - 1 { Rectangle().fill(Theme.linhaSutil).frame(height: 1) }
                        }
                }
            }
            .frame(maxWidth: .infinity)
            Button {
                openDay = DayOpen(date: row.date, category: nil)
            } label: {
                Text(row.balance.map { Fmt.money($0) } ?? "")
                    .font(.mono(14, .semibold))
                    .foregroundStyle(Theme.texto)
                    .lineLimit(1)
                    .minimumScaleFactor(0.8)
                    .padding(.top, 10)
                    .padding(.trailing, 14)
                    .frame(width: 128, alignment: .topTrailing)
                    .frame(maxHeight: .infinity, alignment: .top)
                    .background(row.tone.map(Theme.saldo) ?? Color.clear)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel("saldo previsto " + (row.balance.map { Fmt.money($0) } ?? ""))
            .accessibilityValue(row.tone?.rawValue ?? "")
            .accessibilityIdentifier("saldos.saldo." + row.date.iso)
        }
        .fixedSize(horizontal: false, vertical: true)
        .background(Theme.superficie)
        .overlay(alignment: .bottom) { Rectangle().fill(Theme.bordaForte).frame(height: 1) }
    }

    /// Linha de uma categoria no dia. Sem lançamento: abre o novo lançamento já nessa categoria e nesse dia.
    /// Com lançamento: abre o dia só com os lançamentos dessa categoria e o botão para adicionar outro.
    private func categoryButton(_ row: DayRow, _ c: Category) -> some View {
        let cents = row.values[c] ?? 0
        return Button {
            if (row.counts[c] ?? 0) > 0 {
                openDay = DayOpen(date: row.date, category: c)
            } else {
                model.composer = ComposeRequest(date: row.date, category: c)
            }
        } label: {
            categoryLine(c, cents).contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel("\(c.label), \(Fmt.money(cents))")
        .accessibilityIdentifier("saldos.dia.\(row.date.iso).\(c.rawValue)")
    }

    private func categoryLine(_ c: Category, _ cents: Int64) -> some View {
        HStack(spacing: 8) {
            CategoryGlyph(category: c, active: cents != 0)
            Spacer(minLength: 4)
            Text(Fmt.money(cents))
                .font(.mono(14, .medium))
                .foregroundStyle(cents == 0 ? Theme.zerado : c == .entrada ? c.color : Theme.texto)
                .lineLimit(1)
                .minimumScaleFactor(0.8)
        }
        .padding(.leading, 8)
        .padding(.trailing, 10)
        .frame(height: 36)
    }
}

/// Ícone redondo de categoria da tabela de Saldos: setas para entrada e saída, letra para as outras.
/// Cinza quando a categoria não tem valor no dia.
struct CategoryGlyph: View {
    let category: Category
    var active = true
    var size: CGFloat = 20

    var body: some View {
        Group {
            switch category {
            case .entrada: Image(systemName: "arrow.down.left").font(.system(size: size * 0.5, weight: .bold))
            case .saida: Image(systemName: "arrow.up.right").font(.system(size: size * 0.5, weight: .bold))
            case .diario: Text("D")
            case .economia: Text("E")
            case .cartao: Text("C")
            case .neutro: Image(systemName: "arrow.left.arrow.right").font(.system(size: size * 0.45, weight: .bold))
            }
        }
        .font(.inter(size * 0.55, .bold))
        .foregroundStyle(.white)
        .frame(width: size, height: size)
        .background(active ? category.color : Theme.glifoApagado, in: Circle())
        .accessibilityHidden(true)
    }
}
