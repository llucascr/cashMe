import CashMeCore
import SwiftUI

/// Escolha de tags dentro do lançamento (Figma "Escolher tags · iOS"), com "Criar nova tag" no fim da lista.
/// No iPhone as tags existem só aqui; a gestão completa fica no web.
struct TagPicker: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @Binding var selection: [ID]

    @State private var draft: [ID] = []
    @State private var search = ""
    @State private var creating = false

    private var data: AppData { model.data }

    var body: some View {
        FigmaTop {
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    ModalHeader(leading: "‹ Voltar", title: "Tags", trailing: "OK",
                                onLeading: { dismiss() },
                                onTrailing: {
                                    selection = draft
                                    dismiss()
                                })
                    searchField
                    if !selectedTags.isEmpty {
                        HStack(spacing: 8) {
                            Text(selectedTags.count == 1 ? "Selecionada:" : "Selecionadas:")
                                .font(.inter(13))
                                .foregroundStyle(Theme.textoSuave)
                            ForEach(selectedTags) { TagPill(name: $0.name, color: $0.color) }
                        }
                        .lineLimit(1)
                        .padding(.leading, 4)
                    }
                    list
                }
                .padding(.horizontal, 16)
                .padding(.top, 8)
                .padding(.bottom, 24)
            }
            .scrollIndicators(.hidden)
            .scrollDismissesKeyboard(.interactively)
        }
        .toolbar(.hidden, for: .navigationBar)
        .onAppear { draft = selection }
        .sheet(isPresented: $creating) {
            NewTagSheet(initialName: search.trimmingCharacters(in: .whitespaces)) { tag in
                draft.append(tag.id)
                search = ""
            }
        }
    }

    private var selectedTags: [Tag] { draft.compactMap { data.tag($0) } }

    /// Selecionadas primeiro, depois as usadas mais recentemente.
    private var tags: [Tag] {
        let q = search.trimmingCharacters(in: .whitespaces).lowercased()
        let last = data.tagLastUse
        let initial = Set(selection)
        return data.tags
            .filter { q.isEmpty || $0.name.lowercased().contains(q) }
            .sorted { a, b in
                let sa = initial.contains(a.id), sb = initial.contains(b.id)
                if sa != sb { return sa }
                let la = last[a.id], lb = last[b.id]
                if la != lb { return (la ?? LocalDate(year: 1, month: 1, day: 1)) > (lb ?? LocalDate(year: 1, month: 1, day: 1)) }
                return a.name < b.name
            }
    }

    private var searchField: some View {
        HStack(spacing: 8) {
            Image(systemName: "magnifyingglass")
                .font(.system(size: 11, weight: .regular))
                .foregroundStyle(Theme.textoApagado)
            TextField("", text: $search, prompt: Text("Buscar tag").foregroundColor(Theme.textoApagado))
                .font(.inter(16))
                .foregroundStyle(Theme.texto)
                .autocorrectionDisabled()
                .textInputAutocapitalization(.never)
                .accessibilityIdentifier("tags.busca")
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 9)
        .background(Theme.superficieSutil, in: RoundedRectangle(cornerRadius: 10, style: .continuous))
    }

    private var list: some View {
        let counts = data.tagCounts
        return VStack(spacing: 0) {
            ForEach(Array(tags.enumerated()), id: \.element.id) { i, t in
                let on = draft.contains(t.id)
                Button {
                    if let idx = draft.firstIndex(of: t.id) { draft.remove(at: idx) } else { draft.append(t.id) }
                } label: {
                    HStack(spacing: 10) {
                        TagPill(name: t.name, color: t.color)
                        Spacer(minLength: 0)
                        let n = counts[t.id] ?? 0
                        Text(n == 1 ? "1 lançamento" : "\(n) lançamentos")
                            .font(.inter(12))
                            .foregroundStyle(Theme.textoApagado)
                        check(on)
                    }
                    .padding(.leading, 16)
                    .padding(.trailing, 14)
                    .padding(.vertical, 10)
                    .topDivider(i > 0)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("tag." + t.name)
                .accessibilityAddTraits(on ? .isSelected : [])
            }
            Button { creating = true } label: {
                HStack(spacing: 10) {
                    Text("+")
                        .font(.inter(14, .bold))
                        .foregroundStyle(.white)
                        .frame(width: 22, height: 22)
                        .background(Theme.marca, in: Circle())
                    Text("Criar nova tag").font(.inter(16, .semibold)).foregroundStyle(Theme.marca)
                    Spacer(minLength: 0)
                    Text("nome e cor").font(.inter(12)).foregroundStyle(Theme.textoSuave)
                }
                .padding(.leading, 16)
                .padding(.trailing, 14)
                .padding(.vertical, 13)
                .topDivider(!tags.isEmpty)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("tags.criar")
        }
        .cardBox(radius: 14)
    }

    private func check(_ on: Bool) -> some View {
        ZStack {
            if on {
                Circle().fill(Theme.marca)
                Text("✓").font(.inter(12, .bold)).foregroundStyle(.white)
            } else {
                Circle().strokeBorder(Theme.textoApagado, lineWidth: 1.5)
            }
        }
        .frame(width: 22, height: 22)
    }
}

/// Nova tag: nome e uma das cores da paleta do design.
struct NewTagSheet: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    let initialName: String
    let onCreated: (Tag) -> Void

    @State private var name = ""
    @State private var color = TagPalette.colors[0].hex
    @State private var saving = false
    @State private var error: String?

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            ModalTitle(title: "Nova tag")
            VStack(spacing: 0) {
                HStack(spacing: 10) {
                    Text("Nome").font(.inter(16)).foregroundStyle(Theme.texto)
                    TextField("", text: $name, prompt: Text("ex.: mercado").foregroundColor(Theme.textoApagado))
                        .font(.inter(16))
                        .multilineTextAlignment(.trailing)
                        .textInputAutocapitalization(.never)
                        .accessibilityIdentifier("novaTag.nome")
                }
                .padding(.leading, 16)
                .padding(.trailing, 14)
                .padding(.vertical, 12)
                HStack(spacing: 12) {
                    Text("Cor").font(.inter(16)).foregroundStyle(Theme.texto)
                    Spacer()
                    ForEach(TagPalette.colors, id: \.hex) { p in
                        Button { color = p.hex } label: {
                            Circle()
                                .fill(Color(hex: p.hex))
                                .frame(width: 26, height: 26)
                                .overlay {
                                    if color == p.hex { Circle().strokeBorder(.white, lineWidth: 2).padding(2) }
                                }
                        }
                        .accessibilityLabel(p.name)
                    }
                }
                .padding(.leading, 16)
                .padding(.trailing, 14)
                .padding(.vertical, 10)
                .topDivider()
            }
            .cardBox(radius: 14)
            HStack(spacing: 8) {
                Text("Prévia:").font(.inter(13)).foregroundStyle(Theme.textoSuave)
                TagPill(name: name.isEmpty ? "tag" : name.lowercased(), color: color)
            }
            .padding(.leading, 4)
            Spacer()
        }
        .padding(16)
        .safeAreaInset(edge: .bottom, spacing: 0) {
            ModalActions(confirmTitle: "Criar",
                         confirmEnabled: !name.trimmingCharacters(in: .whitespaces).isEmpty && !saving,
                         onCancel: { dismiss() }, onConfirm: { Task { await save() } })
        }
        .background(Theme.fundo.ignoresSafeArea())
        .presentationDetents([.height(380)])
        .onAppear { name = initialName }
        .errorAlert($error)
    }

    private func save() async {
        saving = true
        defer { saving = false }
        await perform($error) {
            let tag = try await model.api.saveTag(name: name.trimmingCharacters(in: .whitespaces).lowercased(), color: color)
            try await model.reload()
            onCreated(tag)
            dismiss()
        }
    }
}
