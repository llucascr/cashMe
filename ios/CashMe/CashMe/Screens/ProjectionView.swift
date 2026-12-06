import CashMeCore
import Charts
import SwiftUI

/// Saldo projetado dia a dia (Swift Charts), resumo por mês e resumo de gastos por tag.
struct ProjectionView: View {
    @Environment(AppModel.self) private var model
    @State private var projection: Projection?
    @State private var selectedDate: Date?
    @State private var month: String?
    @State private var summary: MonthSummary?
    @State private var error: String?

    var body: some View {
        NavigationStack {
            List {
                if let p = projection {
                    chartSection(p)
                    monthsSection(p)
                }
                if let s = summary {
                    summarySection(s)
                }
            }
            .navigationTitle("Projeção")
            .overlay { if projection == nil && error == nil { ProgressView() } }
            .refreshable { await load() }
            .task { await load() }
            .errorAlert($error)
        }
    }

    // MARK: gráfico

    private func chartSection(_ p: Projection) -> some View {
        Section {
            VStack(alignment: .leading, spacing: 8) {
                selectionHeader(p)
                Chart {
                    ForEach(p.days) { d in
                        AreaMark(x: .value("Dia", d.date.date()), y: .value("Saldo", Double(d.balanceCents) / 100))
                            .foregroundStyle(Color.teal.opacity(0.15))
                        LineMark(x: .value("Dia", d.date.date()), y: .value("Saldo", Double(d.balanceCents) / 100))
                            .foregroundStyle(Color.teal)
                            .interpolationMethod(.stepEnd)
                    }
                    RuleMark(y: .value("Zero", 0))
                        .foregroundStyle(Color.gray.opacity(0.5))
                        .lineStyle(StrokeStyle(lineWidth: 1, dash: [4, 4]))
                    if let negative = p.firstNegativeDate {
                        RuleMark(x: .value("Negativo", negative.date()))
                            .foregroundStyle(Color.red.opacity(0.6))
                    }
                    if let day = selectedDay(p) {
                        RuleMark(x: .value("Selecionado", day.date.date()))
                            .foregroundStyle(Color.secondary)
                        PointMark(x: .value("Dia", day.date.date()), y: .value("Saldo", Double(day.balanceCents) / 100))
                            .foregroundStyle(day.balanceCents < 0 ? Color.red : Color.teal)
                    }
                }
                .chartXSelection(value: $selectedDate)
                .chartYAxis {
                    AxisMarks { value in
                        AxisGridLine()
                        AxisValueLabel {
                            if let v = value.as(Double.self) { Text(Self.compact(v)) }
                        }
                    }
                }
                .chartXAxis {
                    AxisMarks(values: .stride(by: .month, count: 2)) { _ in
                        AxisGridLine()
                        AxisValueLabel(format: .dateTime.month(.abbreviated), centered: false)
                    }
                }
                .frame(height: 240)
                .environment(\.locale, Locale(identifier: "pt_BR"))
            }
            .padding(.vertical, 4)
        } header: {
            Text("Saldo dia a dia, \(p.from.br) a \(p.to.br)")
        } footer: {
            Text("Toque e arraste no gráfico para ver o saldo de cada dia.")
        }
    }

    @ViewBuilder
    private func selectionHeader(_ p: Projection) -> some View {
        if let day = selectedDay(p) {
            HStack {
                Text(day.date.br).foregroundStyle(.secondary)
                Spacer()
                MoneyText(cents: day.balanceCents).font(.headline)
            }
        } else if let negative = p.firstNegativeDate {
            Label("Fica negativo em \(negative.br)", systemImage: "exclamationmark.triangle.fill")
                .foregroundStyle(.red)
                .font(.subheadline)
        } else {
            Text("Não fica negativo no período").foregroundStyle(.secondary).font(.subheadline)
        }
    }

    private func selectedDay(_ p: Projection) -> DayBalance? {
        guard let selectedDate else { return nil }
        let target = LocalDate(selectedDate)
        return p.days.last { $0.date <= target } ?? p.days.first
    }

    /// 12500 -> "12,5 mil"
    static func compact(_ reais: Double) -> String {
        let absValue = abs(reais)
        if absValue >= 1_000_000 { return String(format: "%.1f mi", reais / 1_000_000).replacingOccurrences(of: ".", with: ",") }
        if absValue >= 1_000 { return String(format: "%.1f mil", reais / 1_000).replacingOccurrences(of: ".", with: ",") }
        return String(format: "%.0f", reais)
    }

    // MARK: meses

    private func monthsSection(_ p: Projection) -> some View {
        Section("Por mês (toque para ver o resumo)") {
            ForEach(p.months) { m in
                Button {
                    Task { await loadSummary(m.month) }
                } label: {
                    HStack {
                        VStack(alignment: .leading) {
                            Text(YearMonth.label(m.month)).bold()
                            if let minDate = m.minBalanceDate {
                                Text("Menor saldo \(Money.brl(m.minBalanceCents)) em \(minDate.shortBR)")
                                    .font(.caption)
                                    .foregroundStyle(m.minBalanceCents < 0 ? Color.red : Color.secondary)
                            }
                        }
                        Spacer()
                        MoneyText(cents: m.endBalanceCents)
                        if month == m.month { Image(systemName: "checkmark").foregroundStyle(.tint) }
                    }
                }
                .buttonStyle(.plain)
            }
        }
    }

    // MARK: resumo do mês

    private func summarySection(_ s: MonthSummary) -> some View {
        Group {
            Section("Resumo de \(YearMonth.label(s.month))") {
                LabeledContent("Entrou") { MoneyText(cents: s.incomeCents, kind: .income) }
                LabeledContent("Saiu (contas + cartão)") { MoneyText(cents: -s.expenseCents) }
                LabeledContent("Economizado") { MoneyText(cents: s.savedCents).bold() }
                LabeledContent("Meta de sobra") { MoneyText(cents: s.savingsGoalCents) }
                LabeledContent("Guardado em reservas") { MoneyText(cents: s.reserveNetCents) }
            }
            Section("Gastos por tag") {
                let rows = s.expensesByTag.map { TagRow(name: $0.name, color: $0.color, cents: $0.totalCents) }
                    + (s.untaggedExpenseCents > 0 ? [TagRow(name: "Sem tag", color: "#9CA3AF", cents: s.untaggedExpenseCents)] : [])
                if rows.isEmpty {
                    Text("Nenhum gasto no mês.").foregroundStyle(.secondary)
                } else {
                    Chart(rows) { row in
                        BarMark(x: .value("Total", Double(row.cents) / 100), y: .value("Tag", row.name))
                            .foregroundStyle(Color(hex: row.color))
                            .annotation(position: .trailing) {
                                Text(Money.brl(row.cents)).font(.caption2).foregroundStyle(.secondary)
                            }
                    }
                    .chartXAxis(.hidden)
                    .frame(height: CGFloat(rows.count) * 36 + 20)
                }
            }
        }
    }

    private struct TagRow: Identifiable {
        var id: String { name }
        var name: String
        var color: String
        var cents: Int64
    }

    private func load() async {
        await perform($error) {
            projection = try await model.api.projection()
        }
        if month == nil, let first = projection?.months.first?.month {
            await loadSummary(first)
        }
    }

    private func loadSummary(_ m: String) async {
        month = m
        await perform($error) {
            summary = try await model.api.summary(month: m)
        }
    }
}
