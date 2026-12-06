import CashMeCore
import SwiftUI

struct TagsView: View {
    @Environment(AppModel.self) private var model
    @State private var editing: Tag?
    @State private var showingNew = false
    @State private var error: String?

    var body: some View {
        List {
            if model.tags.isEmpty {
                Text("Nenhuma tag ainda.").foregroundStyle(.secondary)
            }
            ForEach(model.tags) { t in
                HStack {
                    Circle().fill(Color(hex: t.color)).frame(width: 12, height: 12)
                    Text(t.name)
                    Spacer()
                    Text(t.color).font(.caption.monospaced()).foregroundStyle(.secondary)
                }
                .contentShape(Rectangle())
                .onTapGesture { editing = t }
                .swipeActions {
                    Button("Apagar", role: .destructive) {
                        Task { await run { try await model.api.deleteTag(t.id) } }
                    }
                }
            }
        }
        .navigationTitle("Tags")
        .toolbar {
            Button { showingNew = true } label: { Image(systemName: "plus") }
        }
        .refreshable { await run {} }
        .task { await run {} }
        .sheet(isPresented: $showingNew) { TagFormView(tag: nil) }
        .sheet(item: $editing) { TagFormView(tag: $0) }
        .errorAlert($error)
    }

    private func run(_ action: @escaping () async throws -> Void) async {
        await perform($error) {
            try await action()
            try await model.loadReference()
        }
    }
}

struct TagFormView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    let tag: Tag?

    @State private var name = ""
    @State private var color = Color(hex: "#22C55E")
    @State private var error: String?

    var body: some View {
        NavigationStack {
            Form {
                TextField("Nome", text: $name)
                ColorPicker("Cor", selection: $color, supportsOpacity: false)
                HStack {
                    Text("Prévia")
                    Spacer()
                    TagChip(name: name.isEmpty ? "tag" : name, color: color.hex)
                }
            }
            .navigationTitle(tag == nil ? "Nova tag" : "Editar tag")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancelar") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Salvar") {
                        Task {
                            await perform($error) {
                                try await model.api.saveTag(name: name, color: color.hex, id: tag?.id)
                                try await model.loadReference()
                                dismiss()
                            }
                        }
                    }
                    .disabled(name.isEmpty)
                }
            }
            .onAppear {
                if let tag {
                    name = tag.name
                    color = Color(hex: tag.color)
                }
            }
            .errorAlert($error)
        }
    }
}
