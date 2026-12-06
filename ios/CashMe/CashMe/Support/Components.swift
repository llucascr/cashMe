import CashMeCore
import SwiftUI
import UIKit

extension Color {
    /// "#22C55E" -> Color.
    init(hex: String) {
        let s = hex.trimmingCharacters(in: CharacterSet(charactersIn: "#"))
        let v = UInt64(s, radix: 16) ?? 0x64748B
        self.init(red: Double((v >> 16) & 0xFF) / 255, green: Double((v >> 8) & 0xFF) / 255,
                  blue: Double(v & 0xFF) / 255)
    }

    /// Color -> "#22C55E".
    var hex: String {
        let ui = UIColor(self)
        var r: CGFloat = 0, g: CGFloat = 0, b: CGFloat = 0, a: CGFloat = 0
        ui.getRed(&r, green: &g, blue: &b, alpha: &a)
        func c(_ x: CGFloat) -> Int { max(0, min(255, Int((x * 255).rounded()))) }
        return String(format: "#%02X%02X%02X", c(r), c(g), c(b))
    }
}

/// Valor em reais; vermelho se negativo, verde para entradas quando `kind` é informado.
struct MoneyText: View {
    let cents: Int64
    var kind: MovementKind? = nil

    var body: some View {
        Text(Money.brl(cents))
            .monospacedDigit()
            .foregroundStyle(color)
    }

    private var color: Color {
        if cents < 0 { return .red }
        switch kind {
        case .income: return .green
        default: return .primary
        }
    }
}

struct TagChip: View {
    let name: String
    let color: String

    var body: some View {
        Text(name)
            .font(.caption2.weight(.semibold))
            .padding(.horizontal, 6)
            .padding(.vertical, 2)
            .background(Color(hex: color).opacity(0.2), in: Capsule())
            .foregroundStyle(Color(hex: color))
    }
}

struct Badge: View {
    let text: String
    var color: Color = .secondary

    var body: some View {
        Text(text)
            .font(.caption2)
            .padding(.horizontal, 6)
            .padding(.vertical, 2)
            .overlay(Capsule().stroke(color.opacity(0.6)))
            .foregroundStyle(color)
    }
}

/// Campo de valor em reais (aceita "1.234,56").
struct AmountField: View {
    let title: String
    @Binding var text: String

    var body: some View {
        HStack {
            Text(title)
            Spacer()
            Text("R$").foregroundStyle(.secondary)
            TextField("0,00", text: $text)
                .keyboardType(.decimalPad)
                .multilineTextAlignment(.trailing)
                .frame(maxWidth: 140)
        }
    }
}

/// Origem de um lançamento: uma conta ou um cartão.
enum Source: Hashable {
    case account(ID)
    case card(ID)

    var accountId: ID? { if case .account(let id) = self { return id } else { return nil } }
    var cardId: ID? { if case .card(let id) = self { return id } else { return nil } }

    init?(accountId: ID?, cardId: ID?) {
        if let cardId { self = .card(cardId) } else if let accountId { self = .account(accountId) } else { return nil }
    }
}

/// Escolha de conta (e de cartão, quando é saída).
struct SourcePicker: View {
    @Environment(AppModel.self) private var model
    let title: String
    let allowCards: Bool
    @Binding var selection: Source?

    var body: some View {
        Picker(title, selection: $selection) {
            Text("Escolha").tag(Source?.none)
            Section("Contas") {
                ForEach(model.activeAccounts) { a in
                    Text(a.name).tag(Source?.some(.account(a.id)))
                }
            }
            if allowCards && !model.activeCards.isEmpty {
                Section("Cartões") {
                    ForEach(model.activeCards) { c in
                        Text("💳 " + c.name).tag(Source?.some(.card(c.id)))
                    }
                }
            }
        }
    }
}

struct AccountPicker: View {
    @Environment(AppModel.self) private var model
    let title: String
    @Binding var selection: ID?

    var body: some View {
        Picker(title, selection: $selection) {
            Text("Escolha").tag(ID?.none)
            ForEach(model.activeAccounts) { a in
                Text(a.name).tag(ID?.some(a.id))
            }
        }
    }
}

/// Seleção de várias tags.
struct TagSelector: View {
    @Environment(AppModel.self) private var model
    @Binding var selection: [ID]

    var body: some View {
        if !model.tags.isEmpty {
            Section("Tags") {
                ForEach(model.tags) { t in
                    Button {
                        if let i = selection.firstIndex(of: t.id) { selection.remove(at: i) } else { selection.append(t.id) }
                    } label: {
                        HStack {
                            TagChip(name: t.name, color: t.color)
                            Spacer()
                            if selection.contains(t.id) { Image(systemName: "checkmark").foregroundStyle(.tint) }
                        }
                    }
                    .buttonStyle(.plain)
                }
            }
        }
    }
}

/// DatePicker que trabalha com LocalDate.
struct LocalDatePicker: View {
    let title: String
    @Binding var date: LocalDate

    var body: some View {
        DatePicker(title, selection: Binding(get: { date.date() }, set: { date = LocalDate($0) }),
                   displayedComponents: .date)
            .environment(\.locale, Locale(identifier: "pt_BR"))
    }
}

extension View {
    /// Alerta com a mensagem de erro (já legível, vinda da API).
    func errorAlert(_ message: Binding<String?>) -> some View {
        alert("Ops", isPresented: Binding(get: { message.wrappedValue != nil }, set: { if !$0 { message.wrappedValue = nil } })) {
            Button("OK", role: .cancel) {}
        } message: {
            Text(message.wrappedValue ?? "")
        }
    }
}

/// Executa uma ação assíncrona e guarda a mensagem de erro, se houver.
@MainActor
func perform(_ message: Binding<String?>, _ action: @escaping () async throws -> Void) async {
    do {
        try await action()
    } catch is CancellationError {
    } catch let e as URLError where e.code == .cancelled {
    } catch {
        message.wrappedValue = error.localizedDescription
    }
}
