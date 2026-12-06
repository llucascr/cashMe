import CashMeCore
import SwiftUI

struct RootView: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        TabView {
            TodayView()
                .tabItem { Label("Hoje", systemImage: "sun.max") }
            MovementsView()
                .tabItem { Label("Lançamentos", systemImage: "list.bullet.rectangle") }
            ProjectionView()
                .tabItem { Label("Projeção", systemImage: "chart.xyaxis.line") }
            MoreView()
                .tabItem { Label("Mais", systemImage: "ellipsis.circle") }
        }
    }
}

struct MoreView: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        NavigationStack {
            List {
                Section {
                    NavigationLink { AccountsView() } label: { Label("Contas", systemImage: "building.columns") }
                    NavigationLink { CardsView() } label: { Label("Cartões", systemImage: "creditcard") }
                    NavigationLink { RecurrencesView() } label: { Label("Recorrências", systemImage: "repeat") }
                    NavigationLink { TagsView() } label: { Label("Tags", systemImage: "tag") }
                }
                Section("Sessão") {
                    if let user = model.user {
                        LabeledContent("Usuário", value: user.name)
                        LabeledContent("Email", value: user.email)
                        LabeledContent("Fuso", value: user.timezone)
                    }
                    LabeledContent("API", value: model.serverURL.absoluteString)
                    Button("Sair", role: .destructive) {
                        Task { await model.logout() }
                    }
                }
            }
            .navigationTitle("Mais")
        }
    }
}
