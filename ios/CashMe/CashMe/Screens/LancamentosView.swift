import CashMeCore
import SwiftUI

/// Lista de lançamentos por mês (Figma "Lançamentos · iOS"): busca, filtros, realizados e previstos.
struct LancamentosView: View {
    @Environment(AppModel.self) private var model
    @State private var search = ""
    @State private var filter: Filter = .todos
    @State private var tagId: ID?
    @State private var showPast = false
    @State private var deleting: Movement?
    @State private var paying: Invoice?
    @State private var error: String?

    enum Filter: String, CaseIterable {
        case todos = "Todos", entradas = "Entradas", saidas = "Saídas", cartao = "Cartão"
    }

    private var data: AppData { model.data }

    var body: some View {
        ScreenScroll(spacing: 12) {
            ScreenTitle("Lançamentos")
            searchField
            filters
            ForEach(visibleMonths, id: \.self) { m in
                monthSection(m)
            }
            if !pastMonths.isEmpty {
                Button(showPast ? "Esconder meses anteriores" : "Ver meses anteriores") {
                    withAnimation { showPast.toggle() }
                }
                .font(.inter(14, .semibold))
                .foregroundStyle(Theme.marca)
                .frame(maxWidth: .infinity)
                .padding(.vertical, 8)
            }
        }
        .confirmationDialog("Apagar lançamento?", isPresented: Binding(get: { deleting != nil }, set: { if !$0 { deleting = nil } }),
                            titleVisibility: .visible, presenting: deleting) { m in
            Button(m.installmentGroupId != nil ? "Apagar só esta parcela" : "Apagar", role: .destructive) {
                run { try await model.api.deleteMovement(m.id) }
            }
            if let g = m.installmentGroupId {
                Button("Apagar todas as parcelas", role: .destructive) {
                    run { try await model.api.deleteInstallmentGroup(g) }
                }
            }
        }
        .confirmationDialog("Pagar a fatura?", isPresented: Binding(get: { paying != nil }, set: { if !$0 { paying = nil } }),
                            titleVisibility: .visible, presenting: paying) { inv in
            Button("Pagar \(Fmt.money(inv.totalCents)) hoje") {
                run { try await model.api.payInvoice(inv.id) }
            }
        }
        .errorAlert($error)
    }

    // MARK: Busca e filtros

    private var searchField: some View {
        HStack(spacing: 8) {
            Image(systemName: "magnifyingglass")
                .font(.system(size: 11, weight: .regular))
                .foregroundStyle(Theme.textoApagado)
            TextField("", text: $search, prompt: Text("Buscar").foregroundColor(Theme.textoApagado))
                .font(.inter(15))
                .foregroundStyle(Theme.texto)
                .autocorrectionDisabled()
                .submitLabel(.search)
                .accessibilityIdentifier("lancamentos.busca")
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 10)
        .cardBox(radius: 12)
    }

    private var filters: some View {
        ScrollView(.horizontal) {
            HStack(spacing: 8) {
                ForEach(Filter.allCases, id: \.self) { f in
                    Button {
                        filter = f
                    } label: {
                        pill(f.rawValue, on: filter == f)
                    }
                    .buttonStyle(.plain)
                }
                Menu {
                    Button("Todas as tags") { tagId = nil }
                    ForEach(data.tags) { t in
                        Button("#" + t.name) { tagId = t.id }
                    }
                } label: {
                    pill(tagId.flatMap { data.tag($0) }.map { "#" + $0.name } ?? "Tags", on: tagId != nil, chevron: true)
                }
            }
            .padding(.horizontal, 16)
        }
        .scrollIndicators(.hidden)
        .padding(.horizontal, -16)
    }

    private func pill(_ text: String, on: Bool, chevron: Bool = false) -> some View {
        HStack(spacing: 4) {
            Text(text)
            if chevron { DownChevron(size: 7) }
        }
            .font(.inter(13, .semibold))
            .foregroundStyle(on ? Theme.superficie : Theme.texto)
            .padding(.horizontal, 12)
            .padding(.vertical, 6)
            .background(on ? Theme.texto : Theme.superficie, in: Capsule())
            .overlay { if !on { Capsule().strokeBorder(Theme.borda) } }
    }

    // MARK: Dados

    private var filtered: [Entry] {
        let q = search.trimmingCharacters(in: .whitespaces).lowercased()
        return data.entries.filter { e in
            switch filter {
            case .todos: break
            case .entradas: if !(e.category == .entrada || (e.category == .economia && e.signedCents > 0)) { return false }
            case .saidas: if e.signedCents >= 0 || e.category == .cartao { return false }
            case .cartao: if e.category != .cartao { return false }
            }
            if let tagId, !e.tagIds.contains(tagId) { return false }
            if !q.isEmpty {
                let names = e.tagIds.compactMap { data.tag($0)?.name.lowercased() }
                if !e.title.lowercased().contains(q) && !e.subtitle.lowercased().contains(q) && !names.contains(where: { $0.contains(q) }) {
                    return false
                }
            }
            return true
        }
    }

    private var byMonth: [String: [Entry]] { Dictionary(grouping: filtered, by: { $0.date.yearMonth }) }

    /// Mês atual e os dois seguintes; os anteriores ficam atrás do botão.
    private var visibleMonths: [String] {
        let cur = data.currentMonth
        let groups = byMonth
        var out = (0...2).map { YM.add(cur, $0) }.filter { groups[$0] != nil || $0 == cur }
        if showPast { out += pastMonths }
        return out
    }

    private var pastMonths: [String] {
        let cur = data.currentMonth
        return byMonth.keys.filter { $0 < cur }.sorted(by: >)
    }

    // MARK: Mês

    private func monthSection(_ m: String) -> some View {
        let entries = byMonth[m] ?? []
        let done = entries.filter { !$0.planned }
        let planned = entries.filter(\.planned)
        let saldo = entries.filter { $0.movement?.cardId == nil }
        let inc = saldo.filter { $0.signedCents > 0 }.reduce(Int64(0)) { $0 + $1.signedCents }
        let out = saldo.filter { $0.signedCents < 0 }.reduce(Int64(0)) { $0 + $1.signedCents }
        return VStack(alignment: .leading, spacing: 12) {
            HStack {
                Text(Fmt.monthTitle(m)).font(.inter(17, .bold)).foregroundStyle(Theme.texto)
                Spacer()
                Text("\(Fmt.numShort(inc, sign: .always)) · \(Fmt.numShort(out, sign: .always))")
                    .font(.mono(12, .medium))
                    .foregroundStyle(Theme.textoSuave)
            }
            .padding(.top, 4)
            if entries.isEmpty {
                Text("Nada lançado neste mês.")
                    .font(.inter(13))
                    .foregroundStyle(Theme.textoSuave)
            }
            if !done.isEmpty { list(done) }
            if !planned.isEmpty {
                if !done.isEmpty {
                    HStack(spacing: 8) {
                        Text("PREVISTOS").font(.inter(11, .semibold)).foregroundStyle(Theme.marca)
                        Rectangle().fill(Theme.marca.opacity(0.3)).frame(height: 1)
                    }
                }
                list(planned)
            }
        }
    }

    private func list(_ entries: [Entry]) -> some View {
        VStack(spacing: 0) {
            ForEach(Array(entries.enumerated()), id: \.element.id) { i, e in
                EntryRow(entry: e, today: data.todayDate, first: i == 0)
                    .contentShape(Rectangle())
                    .onTapGesture { open(e) }
                    .contextMenu { menu(e) }
            }
        }
        .cardBox(radius: 16)
    }

    @ViewBuilder
    private func menu(_ e: Entry) -> some View {
        if let m = e.movement {
            Button { model.composer = ComposeRequest(movement: m) } label: { Label("Editar", systemImage: "pencil") }
            if m.status == .planned {
                Button { run { try await model.api.confirmMovement(m.id) } } label: {
                    Label("Confirmar", systemImage: "checkmark.circle")
                }
            }
            Button(role: .destructive) { deleting = m } label: { Label("Apagar", systemImage: "trash") }
        } else if let inv = e.invoice {
            Button { paying = inv } label: { Label("Pagar fatura", systemImage: "creditcard") }
        }
    }

    private func open(_ e: Entry) {
        if let m = e.movement, m.paidInvoiceId == nil {
            model.composer = ComposeRequest(movement: m)
        } else if let inv = e.invoice {
            paying = inv
        }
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

/// Linha de lançamento: ícone da categoria, descrição com tags, valor e data.
struct EntryRow: View {
    @Environment(AppModel.self) private var model
    let entry: Entry
    let today: LocalDate
    var first = false

    var body: some View {
        let isToday = entry.date == today
        HStack(spacing: 10) {
            CategoryIcon(category: entry.category)
            VStack(alignment: .leading, spacing: 4) {
                Text(entry.title)
                    .font(.inter(15, .medium))
                    .foregroundStyle(Theme.texto)
                    .lineLimit(1)
                let tags = entry.tagIds.compactMap { model.data.tag($0) }
                if tags.isEmpty {
                    Text(entry.subtitle)
                        .font(.inter(12))
                        .foregroundStyle(Theme.textoSuave)
                        .lineLimit(1)
                } else {
                    HStack(spacing: 4) {
                        ForEach(tags.prefix(2)) { TagPill(name: $0.name, color: $0.color) }
                        if tags.count > 2 {
                            Text("+\(tags.count - 2)").font(.inter(11, .medium)).foregroundStyle(Theme.textoSuave)
                        }
                    }
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            VStack(alignment: .trailing, spacing: 3) {
                Text(amount)
                    .font(.mono(14, .semibold))
                    .foregroundStyle(amountColor)
                Text(dateLabel(isToday))
                    .font(.inter(11))
                    .foregroundStyle(isToday && !entry.planned ? Theme.marca : Theme.textoApagado)
            }
            .lineLimit(1)
            .fixedSize()
        }
        .padding(.leading, 12)
        .padding(.trailing, 14)
        .padding(.vertical, 10)
        .background(isToday && !entry.planned ? Theme.marcaSuave : Color.clear)
        .topDivider(!first)
        .accessibilityElement(children: .combine)
    }

    private var amount: String {
        if entry.category == .neutro { return Fmt.num(entry.movement?.amountCents ?? 0) }
        return Fmt.num(entry.signedCents, sign: .always)
    }

    private var amountColor: Color {
        if entry.category == .entrada || (entry.category == .economia && entry.signedCents > 0) {
            return Category.entrada.color
        }
        return entry.planned ? Theme.textoSuave : Theme.texto
    }

    private func dateLabel(_ isToday: Bool) -> String {
        if isToday { return entry.planned ? "hoje · previsto" : "hoje" }
        let d = Fmt.dayMonthSpace(entry.date)
        return entry.planned ? d + " · previsto" : d
    }
}
