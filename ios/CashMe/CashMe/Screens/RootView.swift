import CashMeCore
import SwiftUI
import UIKit

enum AppTab: String, CaseIterable {
    case saldos, lancamentos, cartoes, economias
}

/// Pedido para abrir o editor de lançamento: novo (com data opcional) ou edição de um existente.
struct ComposeRequest: Identifiable {
    let id = UUID()
    var movement: Movement? = nil
    var date: LocalDate? = nil
    /// Categoria já escolhida no novo lançamento (toque numa categoria vazia em Saldos).
    var category: Category? = nil
    /// Destino já escolhido numa economia nova (botão "+" da caixinha em Economias).
    var destinationAccountId: ID? = nil
}

/// Estrutura das telas do Figma: conteúdo e a barra de abas com o botão "+" no centro.
struct RootView: View {
    @Environment(AppModel.self) private var model
    @State private var tab: AppTab = .saldos

    var body: some View {
        @Bindable var model = model
        VStack(spacing: 0) {
            ZStack {
                switch tab {
                case .saldos: SaldosView()
                case .lancamentos: LancamentosView()
                case .cartoes: CartoesView()
                case .economias: EconomiasView()
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            TabBar(tab: $tab) { model.composer = ComposeRequest() }
        }
        // O Figma desenha a barra de status com 41pt; o conteúdo começa logo abaixo da ilha dinâmica.
        .padding(.top, Self.topInset(SafeArea.top))
        .ignoresSafeArea(.container)
        .background(Theme.fundo.ignoresSafeArea())
        .fullScreenCover(item: $model.composer) { request in
            MovementEditor(request: request)
        }
        .task {
            if model.data.today == nil { try? await model.reload() }
        }
    }

    static func topInset(_ safeTop: CGFloat) -> CGFloat {
        safeTop >= 44 ? safeTop - 18 : safeTop
    }
}

/// Margem segura do topo da janela (ilha dinâmica / entalhe).
enum SafeArea {
    @MainActor static var top: CGFloat {
        let scene = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first
        return scene?.windows.first(where: \.isKeyWindow)?.safeAreaInsets.top ?? scene?.windows.first?.safeAreaInsets.top ?? 59
    }
}

/// Barra de abas do Figma (Tab bar): quatro abas e o botão de novo lançamento.
struct TabBar: View {
    @Binding var tab: AppTab
    let onAdd: () -> Void

    var body: some View {
        HStack(spacing: 0) {
            item(.saldos, "Saldos")
            Spacer(minLength: 0)
            item(.lancamentos, "Lançamentos")
            Spacer(minLength: 0)
            Button(action: onAdd) {
                Text("+")
                    .font(.inter(28, .medium))
                    .foregroundStyle(.white)
                    .frame(width: 52, height: 52)
                    .background(Theme.marca, in: RoundedRectangle(cornerRadius: 24, style: .continuous))
            }
            .frame(width: 64)
            .accessibilityLabel("Novo lançamento")
            .accessibilityIdentifier("tab.novo")
            Spacer(minLength: 0)
            item(.cartoes, "Cartões")
            Spacer(minLength: 0)
            item(.economias, "Economias")
        }
        .padding(.horizontal, 20)
        .padding(.top, 8)
        .padding(.bottom, 28)
        .background(Theme.superficie)
        .topDivider()
    }

    private func item(_ t: AppTab, _ label: String) -> some View {
        let selected = tab == t
        return Button {
            tab = t
        } label: {
            VStack(spacing: 2) {
                TabIcon(tab: t, filled: selected)
                    .foregroundStyle(selected ? Theme.marca : Theme.textoApagado)
                Text(label)
                    .font(.inter(10, .medium))
                    .foregroundStyle(selected ? Theme.marca : Theme.textoSuave)
                    .lineLimit(1)
                    .fixedSize()
            }
            .frame(width: 64)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(label)
        .accessibilityIdentifier("tab." + t.rawValue)
    }
}

/// Menu do avatar: contas, recorrências e sair (telas sem frame no Figma).
struct ProfileMenu: View {
    @Environment(AppModel.self) private var model
    @State private var sheet: Sheet?

    enum Sheet: String, Identifiable {
        case contas, recorrencias
        var id: String { rawValue }
    }

    var body: some View {
        Menu {
            if let user = model.user { Text(user.name + " · " + user.email) }
            Button { sheet = .contas } label: { Label("Contas", systemImage: "building.columns") }
            Button { sheet = .recorrencias } label: { Label("Recorrências", systemImage: "repeat") }
            Button(role: .destructive) {
                Task { await model.logout() }
            } label: { Label("Sair", systemImage: "rectangle.portrait.and.arrow.right") }
        } label: {
            Text(String(model.user?.name.prefix(1) ?? "?").uppercased())
                .font(.inter(15, .semibold))
                .foregroundStyle(Theme.texto)
                .frame(width: 36, height: 36)
                .background(Theme.avatar, in: Circle())
        }
        .accessibilityIdentifier("profile")
        .sheet(item: $sheet, onDismiss: { Task { try? await model.reload() } }) { s in
            NavigationStack {
                Group {
                    switch s {
                    case .contas: AccountsView().navigationTitle("Contas")
                    case .recorrencias: RecurrencesView().navigationTitle("Recorrências")
                    }
                }
                .toolbar {
                    ToolbarItem(placement: .confirmationAction) { Button("OK") { sheet = nil } }
                }
            }
        }
    }
}

/// Rolagem padrão das telas: margem de 16pt, espaço de 8pt no topo e puxar para atualizar.
struct ScreenScroll<Content: View>: View {
    @Environment(AppModel.self) private var model
    var spacing: CGFloat = 14
    @ViewBuilder var content: () -> Content

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: spacing) {
                if let error = model.loadError, model.data.today == nil {
                    Text(error)
                        .font(.inter(13, .medium))
                        .foregroundStyle(Theme.negativo)
                        .padding(12)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .background(Theme.negativoSuave, in: RoundedRectangle(cornerRadius: 12))
                }
                content()
            }
            .padding(.horizontal, 16)
            .padding(.top, 8)
            .padding(.bottom, 24)
        }
        .scrollIndicators(.hidden)
        .refreshable { try? await model.reload() }
    }
}

/// Coloca o conteúdo onde o Figma o desenha: logo abaixo da barra de status de 41pt, com fundo do app.
struct FigmaTop<Content: View>: View {
    @ViewBuilder var content: () -> Content

    var body: some View {
        content()
            .padding(.top, RootView.topInset(SafeArea.top))
            .ignoresSafeArea(.container, edges: .top)
            .background(Theme.fundo.ignoresSafeArea())
    }
}
