import CashMeCore
import SwiftUI

/// Cores e fontes do design do Figma (opção A). Os nomes seguem as variáveis do Figma e do front web.
enum Theme {
    static let fundo = Color(hex: "#F6F5F1")
    static let superficie = Color.white
    static let superficieSutil = Color(hex: "#FAFAF7")
    static let borda = Color(hex: "#E6E4DD")
    static let texto = Color(hex: "#16211C")
    static let textoSuave = Color(hex: "#7A847F")
    static let textoApagado = Color(hex: "#B9BEB9")
    static let vazio = Color(hex: "#D3D6D2")
    static let marca = Color(hex: "#0F6B4F")
    static let marcaSuave = Color(hex: "#E3F1EB")
    /// Texto claro sobre o cartão verde da marca.
    static let sobreMarca = Color(hex: "#CFE6DB")
    static let negativo = Color(hex: "#C93C2C")
    static let negativoSuave = Color(hex: "#FCEDEA")
    static let neutroSuave = Color(hex: "#EEEFEE")
    static let avatar = Color(hex: "#DCE3DF")

    // Tabela de Saldos (issue #20)
    static let bordaForte = Color(hex: "#CFD2CE")
    static let linhaSutil = Color(hex: "#F0EFEA")
    static let zerado = Color(hex: "#C6CAC5")
    static let glifoApagado = Color(hex: "#DFE2DE")

    /// Fundo da coluna de saldo previsto: verde (bom), amarelo (caindo muito), vermelho (negativo).
    static func saldo(_ tone: BalanceTone) -> Color {
        switch tone {
        case .bom: Color(hex: "#D3ECDF")
        case .caindo: Color(hex: "#F8E4B4")
        case .negativo: Color(hex: "#F3C9C3")
        }
    }
}

/// Categorias de um lançamento, com as cores do design.
enum Category: String, CaseIterable, Hashable {
    case entrada, saida, diario, economia, cartao, neutro

    var label: String {
        switch self {
        case .entrada: "Entrada"
        case .saida: "Saída"
        case .diario: "Diário"
        case .economia: "Economia"
        case .cartao: "Cartão"
        case .neutro: "Transferência"
        }
    }

    var color: Color {
        switch self {
        case .entrada: Color(hex: "#1F9D6B")
        case .saida: Color(hex: "#D9533B")
        case .diario: Color(hex: "#E0A100")
        case .economia: Color(hex: "#2F6FDE")
        case .cartao: Color(hex: "#7A4FD6")
        case .neutro: Theme.textoSuave
        }
    }

    var soft: Color {
        switch self {
        case .entrada: Color(hex: "#E2F2EC")
        case .saida: Color(hex: "#FAE9E6")
        case .diario: Color(hex: "#FBF3DE")
        case .economia: Color(hex: "#E4ECFB")
        case .cartao: Color(hex: "#EEE8FA")
        case .neutro: Theme.neutroSuave
        }
    }

    /// Letra do ícone de categoria.
    var symbol: String {
        switch self {
        case .entrada: "+"
        case .saida: "−"
        case .diario: "d"
        case .economia: "r"
        case .cartao: "c"
        case .neutro: "⇄"
        }
    }
}

/// Paleta das tags (nome, cor, fundo claro).
enum TagPalette {
    struct Swatch: Hashable {
        let name: String
        let hex: String
        let soft: String
    }

    static let colors: [Swatch] = [
        Swatch(name: "Verde", hex: "#1F9D6B", soft: "#E2F2EC"),
        Swatch(name: "Azul", hex: "#2F6FDE", soft: "#E4ECFB"),
        Swatch(name: "Roxo", hex: "#7A4FD6", soft: "#EEE8FA"),
        Swatch(name: "Laranja", hex: "#E0A100", soft: "#FBF3DE"),
        Swatch(name: "Vermelho", hex: "#D9533B", soft: "#FAE9E6"),
        Swatch(name: "Cinza", hex: "#7A847F", soft: "#EEEFEE"),
    ]

    /// Cor do texto e do fundo de uma tag. Cores fora da paleta ganham um fundo claro calculado.
    static func style(_ hex: String) -> (fg: Color, bg: Color) {
        let upper = hex.uppercased()
        if let p = colors.first(where: { $0.hex == upper }) { return (Color(hex: p.hex), Color(hex: p.soft)) }
        let c = Color(hex: upper)
        return (c, c.opacity(0.12))
    }
}

/// Cores dos cartões (campo `color` da API).
enum CardPalette {
    static func color(_ name: String) -> Color {
        switch name {
        case "GREEN": Color(red: 15 / 255, green: 90 / 255, blue: 67 / 255)
        case "GRAPHITE": Color(red: 38 / 255, green: 43 / 255, blue: 49 / 255)
        default: Color(red: 91 / 255, green: 52 / 255, blue: 196 / 255)
        }
    }

    struct Option: Hashable, Identifiable {
        let id: String
        let label: String
    }

    static let all: [Option] = [
        Option(id: "VIOLET", label: "Violeta"), Option(id: "GREEN", label: "Verde"), Option(id: "GRAPHITE", label: "Grafite"),
    ]
}

extension Font {
    /// Inter (textos), com o tamanho fixo do design. Fonte única do app (issue #18).
    static func inter(_ size: CGFloat, _ weight: Font.Weight = .regular) -> Font {
        .custom("Inter-" + weightName(weight), fixedSize: size)
    }

    /// Valores: a mesma Inter com algarismos tabulares, para alinhar colunas de dinheiro.
    static func mono(_ size: CGFloat, _ weight: Font.Weight = .semibold) -> Font {
        inter(size, weight).monospacedDigit()
    }

    private static func weightName(_ w: Font.Weight) -> String {
        switch w {
        case .medium: "Medium"
        case .semibold: "SemiBold"
        case .bold, .heavy, .black: "Bold"
        default: "Regular"
        }
    }
}

// MARK: - Componentes do Figma (página Componentes)

/// Fundo branco com borda e cantos arredondados, usado em quase todos os blocos.
struct CardBox: ViewModifier {
    var radius: CGFloat = 16
    var fill: Color = Theme.superficie

    func body(content: Content) -> some View {
        content
            .background(fill, in: RoundedRectangle(cornerRadius: radius, style: .continuous))
            .overlay(RoundedRectangle(cornerRadius: radius, style: .continuous).strokeBorder(Theme.borda, lineWidth: 1))
            .clipShape(RoundedRectangle(cornerRadius: radius, style: .continuous))
    }
}

extension View {
    func cardBox(radius: CGFloat = 16, fill: Color = Theme.superficie) -> some View {
        modifier(CardBox(radius: radius, fill: fill))
    }

    /// Linha de 1pt no topo (divisória entre linhas de uma lista).
    func topDivider(_ show: Bool = true) -> some View {
        overlay(alignment: .top) {
            if show { Rectangle().fill(Theme.borda).frame(height: 1) }
        }
    }
}

/// "Tag" do Figma: # nome, com a cor da tag.
struct TagPill: View {
    let name: String
    let color: String

    var body: some View {
        let s = TagPalette.style(color)
        HStack(spacing: 3) {
            Text("#").font(.inter(11, .medium))
            Text(name).font(.inter(12, .medium))
        }
        .lineLimit(1)
        .foregroundStyle(s.fg)
        .padding(.horizontal, 7)
        .padding(.top, 2)
        .padding(.bottom, 3)
        .background(s.bg, in: RoundedRectangle(cornerRadius: 6, style: .continuous))
    }
}

/// "Ícone de categoria" do Figma: quadrado de 32pt com a letra da categoria.
struct CategoryIcon: View {
    let category: Category
    var symbol: String? = nil
    var font: Font = .mono(15, .semibold)

    var body: some View {
        Text(symbol ?? category.symbol)
            .font(font)
            .foregroundStyle(category.color)
            .frame(width: 32, height: 32)
            .background(category.soft, in: RoundedRectangle(cornerRadius: 9, style: .continuous))
    }
}

/// "Chip de movimento" do Figma: valor de uma categoria numa linha de Saldos.
struct MovementChip: View {
    let category: Category
    let cents: Int64

    var body: some View {
        HStack(spacing: 4) {
            Circle().fill(category.color).frame(width: 6, height: 6)
            Text(Fmt.num(cents, sign: .always))
                .font(.mono(12, .medium))
                .foregroundStyle(category.color)
        }
        .lineLimit(1)
        .padding(.horizontal, 6)
        .padding(.vertical, 3)
        .background(category.soft, in: RoundedRectangle(cornerRadius: 8, style: .continuous))
    }
}

/// Rótulo de seção em maiúsculas ("ASSINATURAS · 3").
struct SectionCaption: View {
    let title: String
    var trailing: String? = nil

    var body: some View {
        HStack {
            Text(title).font(.inter(12, .semibold)).foregroundStyle(Theme.textoSuave)
            Spacer()
            if let trailing { Text(trailing).font(.mono(12, .semibold)).foregroundStyle(Theme.textoSuave) }
        }
        .padding(.horizontal, 4)
    }
}

/// Título grande das telas.
struct ScreenTitle<Trailing: View>: View {
    let title: String
    @ViewBuilder var trailing: () -> Trailing

    var body: some View {
        HStack {
            Text(title).font(.inter(32, .bold)).foregroundStyle(Theme.texto).lineLimit(1)
            Spacer()
            trailing()
        }
    }
}

extension ScreenTitle where Trailing == EmptyView {
    init(_ title: String) {
        self.title = title
        trailing = { EmptyView() }
    }
}

/// Cabeçalho de tela modal/empilhada: "Cancelar  Título  Salvar".
struct ModalHeader: View {
    let leading: String
    let title: String
    let trailing: String?
    var leadingWeight: Font.Weight = .regular
    var trailingEnabled = true
    let onLeading: () -> Void
    var onTrailing: () -> Void = {}

    var body: some View {
        ZStack {
            Text(title).font(.inter(17, .semibold)).foregroundStyle(Theme.texto)
            HStack {
                Button(action: onLeading) {
                    Text(leading).font(.inter(17, leadingWeight)).foregroundStyle(Theme.marca)
                }
                .accessibilityIdentifier("header.leading")
                Spacer()
                if let trailing {
                    Button(action: onTrailing) {
                        Text(trailing).font(.inter(17, .semibold))
                            .foregroundStyle(trailingEnabled ? Theme.marca : Theme.textoApagado)
                    }
                    .disabled(!trailingEnabled)
                    .accessibilityIdentifier("header.trailing")
                }
            }
        }
        .padding(.vertical, 4)
    }
}

/// Título centralizado das telas que gravam algo; os botões ficam no rodapé (`ModalActions`).
struct ModalTitle: View {
    let title: String

    var body: some View {
        Text(title)
            .font(.inter(17, .semibold))
            .foregroundStyle(Theme.texto)
            .frame(maxWidth: .infinity)
            .padding(.vertical, 4)
    }
}

/// Rodapé fixo com Cancelar (vermelho claro) e Salvar (verde cheio), grandes e perto do polegar.
/// Use com `.safeAreaInset(edge: .bottom)`, para ficar sempre visível e subir junto com o teclado.
struct ModalActions: View {
    var cancelTitle = "Cancelar"
    var confirmTitle = "Salvar"
    var confirmEnabled = true
    var background: Color = Theme.fundo
    let onCancel: () -> Void
    let onConfirm: () -> Void

    var body: some View {
        // Salvar um pouco mais largo que Cancelar (1 : 1,4), como no mockup aprovado.
        GeometryReader { g in
            let cancelWidth = (g.size.width - 12) / 2.4
            HStack(spacing: 12) {
                Button(action: onCancel) {
                    Text(cancelTitle)
                        .font(.inter(17, .semibold))
                        .foregroundStyle(Theme.negativo)
                        .frame(width: cancelWidth, height: 52)
                        .background(Theme.negativoSuave, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("acao.cancelar")
                Button(action: onConfirm) {
                    Text(confirmTitle)
                        .font(.inter(17, .semibold))
                        .foregroundStyle(.white)
                        .frame(maxWidth: .infinity, minHeight: 52, maxHeight: 52)
                        .background(Theme.marca, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                        .opacity(confirmEnabled ? 1 : 0.4)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .disabled(!confirmEnabled)
                .accessibilityIdentifier("acao.confirmar")
            }
        }
        .frame(height: 52)
        .padding(.horizontal, 16)
        .padding(.top, 12)
        .padding(.bottom, 8)
        .background(background.ignoresSafeArea(edges: .bottom))
        .topDivider()
    }
}

/// A setinha "⌄" dos rótulos de menu do Figma ("Dezembro ⌄", "Tags ⌄").
struct DownChevron: View {
    var size: CGFloat = 8

    var body: some View {
        Image(systemName: "chevron.down")
            .font(.system(size: size, weight: .medium))
            .padding(.top, 2)
    }
}

/// Barra de progresso fina (limite do cartão, meta de reserva).
struct ProgressLine: View {
    let fraction: Double
    var color: Color = Theme.marca
    var height: CGFloat = 6

    var body: some View {
        GeometryReader { g in
            ZStack(alignment: .leading) {
                Capsule().fill(Theme.superficieSutil)
                Capsule().fill(color).frame(width: g.size.width * min(max(fraction, 0), 1))
            }
        }
        .frame(height: height)
    }
}
