import CashMeCore
import SwiftUI

/// Economias (Figma "Economias · iOS"): total nas reservas, quanto foi guardado por mês e onde está o dinheiro.
struct EconomiasView: View {
    @Environment(AppModel.self) private var model
    @State private var span = 12
    @State private var editing: Account?
    @State private var creating = false

    private var data: AppData { model.data }
    private var reserves: [Account] {
        data.accounts.filter { $0.type == .reserve && !$0.archived }.sorted { $0.balanceTodayCents > $1.balanceTodayCents }
    }

    var body: some View {
        ScreenScroll {
            ScreenTitle("Economias")
            brandCard
            chart
            Text("Onde está o dinheiro")
                .font(.inter(17, .bold))
                .foregroundStyle(Theme.texto)
                .padding(.top, 2)
            places
        }
        .sheet(item: $editing) { AccountFormView(account: $0) }
        .sheet(isPresented: $creating) { AccountFormView(account: nil, newType: .reserve) }
    }

    // MARK: Guardado por mês

    private struct MonthSaved: Identifiable {
        let month: String
        let cents: Int64
        let planned: Bool
        var id: String { month }
    }

    /// Quanto entrou (líquido) nas reservas em cada mês, até o mês atual; o mês atual inclui os previstos.
    private func saved(months n: Int) -> [MonthSaved] {
        let cur = data.currentMonth
        let ids = Set(reserves.map(\.id))
        var sums: [String: Int64] = [:]
        var planned: Set<String> = []
        for m in data.movements {
            let ym = m.occurredOn.yearMonth
            guard ym <= cur else { continue }
            let into = m.destinationAccountId.map(ids.contains) ?? false
            let from = m.accountId.map(ids.contains) ?? false
            var delta: Int64 = 0
            switch m.kind {
            case .transfer: delta = (into ? m.amountCents : 0) - (from ? m.amountCents : 0)
            case .income: delta = from ? m.amountCents : 0
            case .expense: delta = from ? -m.amountCents : 0
            }
            guard delta != 0 else { continue }
            sums[ym, default: 0] += delta
            if m.status == .planned { planned.insert(ym) }
        }
        return (0..<n).reversed().map { i in
            let ym = YM.add(cur, -i)
            return MonthSaved(month: ym, cents: sums[ym] ?? 0, planned: planned.contains(ym))
        }
    }

    private var brandCard: some View {
        let total = reserves.reduce(Int64(0)) { $0 + $1.balanceTodayCents }
        let year = saved(months: 12)
        let current = year.last
        return VStack(alignment: .leading, spacing: 12) {
            Text("Total economizado")
                .font(.inter(13, .medium))
                .foregroundStyle(.white.opacity(0.75))
            Text(Fmt.money(total))
                .font(.mono(30, .semibold))
                .foregroundStyle(.white)
            HStack(alignment: .top, spacing: 12) {
                stat("Últimos 12 meses", Fmt.money(year.reduce(0) { $0 + $1.cents }, sign: .always))
                stat("Em \(Fmt.months[(current.map { Int($0.month.suffix(2)) ?? 1 } ?? 1) - 1])",
                     Fmt.money(current?.cents ?? 0) + ((current?.planned ?? false) ? " · prev." : ""))
            }
        }
        .lineLimit(1)
        .padding(.horizontal, 18)
        .padding(.vertical, 16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Theme.marca, in: RoundedRectangle(cornerRadius: 20, style: .continuous))
    }

    private func stat(_ label: String, _ value: String) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(label).font(.inter(11)).foregroundStyle(.white.opacity(0.75))
            Text(value).font(.mono(13, .semibold)).foregroundStyle(.white).minimumScaleFactor(0.8)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private var chart: some View {
        let months = saved(months: span)
        let maxValue = max(1, months.map { abs($0.cents) }.max() ?? 1)
        let cur = data.currentMonth
        return VStack(alignment: .leading, spacing: 8) {
            HStack {
                Text("Guardado por mês").font(.inter(14, .semibold)).foregroundStyle(Theme.texto)
                Spacer()
                Menu {
                    Button("6 meses") { span = 6 }
                    Button("12 meses") { span = 12 }
                } label: {
                    HStack(spacing: 4) {
                        Text("\(span) meses").font(.inter(12, .medium))
                        DownChevron(size: 7)
                    }
                    .foregroundStyle(Theme.textoSuave)
                }
            }
            HStack(alignment: .bottom, spacing: 6) {
                ForEach(months) { m in
                    VStack(spacing: 4) {
                        RoundedRectangle(cornerRadius: 4, style: .continuous)
                            .fill(m.cents < 0 ? Category.saida.color : Category.economia.color)
                            .opacity(m.month == cur && m.planned ? 0.45 : 1)
                            .frame(width: 18, height: max(4, CGFloat(abs(m.cents)) / CGFloat(maxValue) * 64))
                        Text(Fmt.monthShort(m.month).prefix(1).uppercased())
                            .font(.inter(10, m.month == cur ? .semibold : .regular))
                            .foregroundStyle(m.month == cur ? Theme.texto : Theme.textoSuave)
                    }
                    .frame(maxWidth: .infinity)
                }
            }
        }
        .padding(.horizontal, 14)
        .padding(.top, 12)
        .padding(.bottom, 10)
        .cardBox(radius: 16)
    }

    // MARK: Onde está o dinheiro

    /// Destinos em caixinhas, duas por linha, como nos apps de banco. Tocar na caixinha edita o destino;
    /// o "+" abre um lançamento de economia já com ela como destino.
    private var places: some View {
        LazyVGrid(columns: [GridItem(.flexible(), spacing: 12), GridItem(.flexible(), spacing: 12)], spacing: 12) {
            ForEach(reserves) { a in
                box(a)
            }
            newBox
        }
    }

    private func box(_ a: Account) -> some View {
        let goal = a.goalCents.flatMap { $0 > 0 ? $0 : nil }
        let fraction = goal.map { Double(a.balanceTodayCents) / Double($0) } ?? 0
        return VStack(alignment: .leading, spacing: 0) {
            HStack(alignment: .top) {
                CategoryIcon(category: .economia)
                Spacer(minLength: 0)
                Button {
                    model.composer = ComposeRequest(destinationAccountId: a.id)
                } label: {
                    Text("+")
                        .font(.inter(20, .medium))
                        .foregroundStyle(.white)
                        .frame(width: 32, height: 32)
                        .background(Category.economia.color, in: RoundedRectangle(cornerRadius: 10, style: .continuous))
                }
                .buttonStyle(.plain)
                .accessibilityLabel("Guardar em \(a.name)")
                .accessibilityIdentifier("economias.guardar.\(a.name)")
            }
            Text(a.name)
                .font(.inter(15, .medium))
                .foregroundStyle(Theme.texto)
                .lineLimit(1)
                .padding(.top, 10)
            Text((a.description ?? "").isEmpty ? "Reserva" : a.description ?? "")
                .font(.inter(12))
                .foregroundStyle(Theme.textoSuave)
                .lineLimit(1)
            Spacer(minLength: 8)
            Text(Fmt.money(a.balanceTodayCents))
                .font(.mono(17, .semibold))
                .foregroundStyle(Theme.texto)
                .lineLimit(1)
                .minimumScaleFactor(0.7)
            VStack(alignment: .leading, spacing: 5) {
                if let goal {
                    ProgressLine(fraction: min(1, fraction), color: Category.economia.color, height: 4)
                    HStack(spacing: 4) {
                        Text("\(Int((fraction * 100).rounded()))%")
                            .font(.inter(11, .semibold))
                            .foregroundStyle(Category.economia.color)
                        Spacer(minLength: 0)
                        Text(fraction >= 1 ? "meta atingida" : "de \(Fmt.money(goal))")
                            .font(.inter(11))
                            .foregroundStyle(Theme.textoSuave)
                            .lineLimit(1)
                            .minimumScaleFactor(0.8)
                    }
                } else {
                    Text("sem meta").font(.inter(11)).foregroundStyle(Theme.textoSuave)
                }
            }
            .frame(minHeight: 24, alignment: .bottom)
            .padding(.top, 6)
        }
        .padding(14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .aspectRatio(1, contentMode: .fit)
        .cardBox(radius: 18)
        .contentShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
        .onTapGesture { editing = a }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("economias.destino.\(a.name)")
    }

    private var newBox: some View {
        Button { creating = true } label: {
            VStack(spacing: 8) {
                Text("+")
                    .font(.inter(22, .medium))
                    .foregroundStyle(Category.economia.color)
                    .frame(width: 38, height: 38)
                    .background(Category.economia.soft, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                Text(reserves.isEmpty ? "Crie um destino para começar a guardar" : "Novo destino")
                    .font(.inter(13, .medium))
                    .foregroundStyle(Theme.textoSuave)
                    .multilineTextAlignment(.center)
            }
            .padding(14)
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .aspectRatio(1, contentMode: .fit)
            .overlay(
                RoundedRectangle(cornerRadius: 18, style: .continuous)
                    .strokeBorder(Theme.borda, style: StrokeStyle(lineWidth: 1, dash: [5, 4]))
            )
            .contentShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("economias.novoDestino")
    }
}
