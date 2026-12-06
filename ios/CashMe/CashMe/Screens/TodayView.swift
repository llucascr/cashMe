import CashMeCore
import SwiftUI

struct TodayView: View {
    @Environment(AppModel.self) private var model
    @State private var today: Today?
    @State private var pending: [Movement] = []
    @State private var goalText = ""
    @State private var error: String?
    @State private var showingNew = false
    @State private var confirming: Movement?
    @State private var confirmText = ""
    @State private var loaded = false

    var body: some View {
        NavigationStack {
            List {
                if loaded && model.accounts.isEmpty {
                    Section {
                        Text("Comece cadastrando uma conta em Mais › Contas.")
                    }
                }
                if let t = today {
                    summary(t)
                    goalSection(t)
                }
                pendingSection
                upcomingSection
            }
            .navigationTitle("Hoje")
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button { showingNew = true } label: { Image(systemName: "plus") }
                        .disabled(model.activeAccounts.isEmpty)
                }
            }
            .overlay { if !loaded { ProgressView() } }
            .refreshable { await load() }
            .task { await load() }
            .sheet(isPresented: $showingNew) {
                MovementFormView(editing: nil) { Task { await load() } }
            }
            .alert("Valor realizado", isPresented: Binding(get: { confirming != nil }, set: { if !$0 { confirming = nil } })) {
                TextField("0,00", text: $confirmText).keyboardType(.decimalPad)
                Button("Confirmar") {
                    if let m = confirming { Task { await confirm(m, amount: Money.parse(confirmText)) } }
                }
                Button("Cancelar", role: .cancel) {}
            } message: {
                Text(confirming?.title ?? "")
            }
            .errorAlert($error)
        }
    }

    @ViewBuilder
    private func summary(_ t: Today) -> some View {
        Section {
            VStack(alignment: .leading, spacing: 6) {
                Text("Diário disponível").font(.subheadline).foregroundStyle(.secondary)
                Text(Money.brl(t.dailyAvailableCents))
                    .font(.system(size: 40, weight: .bold, design: .rounded))
                    .monospacedDigit()
                    .foregroundStyle(t.dailyAvailableCents < 0 ? Color.red : Color.primary)
                HStack(spacing: 4) {
                    Text("Ainda dá para gastar hoje:")
                    MoneyText(cents: t.remainingTodayCents).bold()
                }
                .font(.subheadline)
                Text("Gasto hoje \(Money.brl(t.spentTodayCents))").font(.caption).foregroundStyle(.secondary)
            }
            .padding(.vertical, 4)
        } header: {
            Text(t.today.br)
        }

        Section {
            LabeledContent("Saldo hoje") { MoneyText(cents: t.balanceTodayCents) }
            LabeledContent {
                MoneyText(cents: t.endOfMonthBalanceCents)
            } label: {
                Text("Previsto no fim do mês")
                Text("\(t.daysRemaining) dias restantes, contando hoje")
            }
            if let negative = t.firstNegativeDate {
                Label("O saldo fica negativo em \(negative.br). Veja a aba Projeção.", systemImage: "exclamationmark.triangle.fill")
                    .foregroundStyle(.red)
                    .font(.subheadline)
            }
        } footer: {
            Text("Saldo das contas fora de reserva.")
        }
    }

    private func goalSection(_ t: Today) -> some View {
        Section {
            HStack {
                AmountField(title: "Meta de sobra", text: $goalText)
                Button("Salvar") {
                    Task {
                        await perform($error) {
                            guard let cents = Money.parse(goalText.isEmpty ? "0" : goalText) else {
                                throw APIError(status: nil, message: "Valor inválido")
                            }
                            try await model.api.setSavingsGoal(month: t.today.yearMonth, cents: cents)
                            await load()
                        }
                    }
                }
                .buttonStyle(.borderless)
            }
        } footer: {
            Text("O diário disponível já desconta a meta de sobra do mês.")
        }
    }

    private var pendingSection: some View {
        Section("Previstos para confirmar (\(pending.count))") {
            if pending.isEmpty {
                Text("Nada pendente.").foregroundStyle(.secondary)
            }
            ForEach(pending) { m in
                HStack {
                    VStack(alignment: .leading) {
                        Text(m.title)
                        Text(m.occurredOn.br).font(.caption).foregroundStyle(.secondary)
                    }
                    Spacer()
                    MoneyText(cents: m.amountCents, kind: m.kind)
                }
                .swipeActions(edge: .trailing) {
                    Button("Confirmar") { Task { await confirm(m, amount: nil) } }.tint(.green)
                    Button("Outro valor") {
                        confirmText = Money.editText(m.amountCents)
                        confirming = m
                    }
                    .tint(.orange)
                }
                .contextMenu {
                    Button("Confirmar") { Task { await confirm(m, amount: nil) } }
                    Button("Confirmar com outro valor") {
                        confirmText = Money.editText(m.amountCents)
                        confirming = m
                    }
                }
            }
        }
    }

    private var upcomingSection: some View {
        Section("Próximos 7 dias") {
            let items = today?.upcoming ?? []
            if items.isEmpty {
                Text("Nenhum vencimento.").foregroundStyle(.secondary)
            }
            ForEach(items) { u in
                HStack {
                    VStack(alignment: .leading) {
                        HStack {
                            Text(u.description ?? "—")
                            if u.type == .invoice { Badge(text: "fatura", color: .purple) }
                        }
                        Text(u.date.br).font(.caption).foregroundStyle(.secondary)
                    }
                    Spacer()
                    MoneyText(cents: u.amountCents, kind: u.kind)
                }
            }
        }
    }

    private func load() async {
        await perform($error) {
            async let t = model.api.today()
            async let p = model.api.pending()
            async let ref: Void = model.loadReference()
            let (newToday, newPending, _) = try await (t, p, ref)
            today = newToday
            pending = newPending
            goalText = Money.editText(newToday.savingsGoalCents)
        }
        loaded = true
    }

    private func confirm(_ m: Movement, amount: Int64?) async {
        await perform($error) {
            try await model.api.confirmMovement(m.id, amountCents: amount)
            await load()
        }
    }
}
