import CashMeCore
import SwiftUI

@main
struct CashMeApp: App {
    @State private var model = AppModel()

    var body: some Scene {
        WindowGroup {
            Group {
                if model.user != nil {
                    RootView()
                } else {
                    LoginView()
                }
            }
            .environment(model)
            .tint(Theme.marca)
            .preferredColorScheme(.light)
        }
    }
}
