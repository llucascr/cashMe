import SwiftUI

/// Ícones das abas (issue #14): traço arredondado de 1,8 numa grade de 24×24.
/// Normal desenha só o traço; selecionado preenche o ícone e recorta os detalhes.
/// A cor vem do `foregroundStyle` de quem usa.
struct TabIcon: View {
    let tab: AppTab
    let filled: Bool
    var size: CGFloat = 24

    var body: some View {
        Canvas { context, canvasSize in
            context.scaleBy(x: canvasSize.width / 24, y: canvasSize.height / 24)
            Self.draw(tab, filled: filled, in: context)
        }
        .frame(width: size, height: size)
        .compositingGroup()
        .accessibilityHidden(true)
    }

    private static let line = StrokeStyle(lineWidth: 1.8, lineCap: .round, lineJoin: .round)

    private static func draw(_ tab: AppTab, filled: Bool, in context: GraphicsContext) {
        func stroke(_ path: Path) { context.stroke(path, with: .foreground, style: line) }
        func fill(_ path: Path) { context.fill(path, with: .foreground) }
        /// Apaga o traço do que já foi desenhado: os detalhes brancos do ícone preenchido.
        func cut(_ path: Path, fill: Bool = false) {
            var eraser = context
            eraser.blendMode = .destinationOut
            if fill {
                eraser.fill(path, with: .color(.black))
            } else {
                eraser.stroke(path, with: .color(.black), style: line)
            }
        }

        switch tab {
        case .saldos:
            stroke(Path { p in
                p.move(to: CGPoint(x: 3.5, y: 20.5))
                p.addLine(to: CGPoint(x: 20.5, y: 20.5))
            })
            for bar in [CGRect(x: 5, y: 12.5, width: 3.5, height: 5),
                        CGRect(x: 10.25, y: 8.5, width: 3.5, height: 9),
                        CGRect(x: 15.5, y: 4.5, width: 3.5, height: 13)] {
                let path = Path(roundedRect: bar, cornerRadius: 1)
                if filled { fill(path) }
                stroke(path)
            }

        case .lancamentos:
            if filled {
                fill(Path(roundedRect: CGRect(x: 2.5, y: 2.5, width: 19, height: 19), cornerRadius: 5.5, style: .continuous))
                cut(arrows(up: (8.6, 7, 17), down: (15.4, 7, 17), head: 2.5))
            } else {
                stroke(arrows(up: (8, 4.5, 19.5), down: (16, 4.5, 19.5), head: 3.5))
            }

        case .cartoes:
            let card = Path(roundedRect: CGRect(x: 2.75, y: 5.25, width: 18.5, height: 13.5), cornerRadius: 2.75)
            if filled { fill(card) }
            stroke(card)
            let details = Path { p in
                p.move(to: CGPoint(x: 2.75, y: 9.75))
                p.addLine(to: CGPoint(x: 21.25, y: 9.75))
                p.move(to: CGPoint(x: 6.5, y: 15))
                p.addLine(to: CGPoint(x: 10.5, y: 15))
            }
            if filled { cut(details) } else { stroke(details) }

        case .economias:
            let body = piggy
            if filled { fill(body) }
            stroke(body)
            stroke(Path { p in // rabinho
                p.move(to: CGPoint(x: 5, y: 12))
                p.addCurve(to: CGPoint(x: 3, y: 10.3), control1: CGPoint(x: 3.8, y: 12), control2: CGPoint(x: 3, y: 11.3))
            })
            let slot = Path { p in
                p.move(to: CGPoint(x: 10.5, y: 9.3))
                p.addLine(to: CGPoint(x: 13.5, y: 9.3))
            }
            if filled {
                cut(slot)
                cut(Path(ellipseIn: CGRect(x: 15.1, y: 9.9, width: 1.8, height: 1.8)), fill: true)
            } else {
                stroke(slot)
                fill(Path(ellipseIn: CGRect(x: 15.4, y: 10.2, width: 1.2, height: 1.2)))
            }
        }
    }

    /// Seta para cima e seta para baixo: (x, topo, base) de cada uma.
    private static func arrows(up: (CGFloat, CGFloat, CGFloat), down: (CGFloat, CGFloat, CGFloat), head: CGFloat) -> Path {
        Path { p in
            p.move(to: CGPoint(x: up.0, y: up.2))
            p.addLine(to: CGPoint(x: up.0, y: up.1))
            p.move(to: CGPoint(x: up.0 - head, y: up.1 + head))
            p.addLine(to: CGPoint(x: up.0, y: up.1))
            p.addLine(to: CGPoint(x: up.0 + head, y: up.1 + head))
            p.move(to: CGPoint(x: down.0, y: down.1))
            p.addLine(to: CGPoint(x: down.0, y: down.2))
            p.move(to: CGPoint(x: down.0 - head, y: down.2 - head))
            p.addLine(to: CGPoint(x: down.0, y: down.2))
            p.addLine(to: CGPoint(x: down.0 + head, y: down.2 - head))
        }
    }

    /// Corpo do cofrinho: orelha, focinho à direita e duas patas.
    private static let piggy = Path { p in
        p.move(to: CGPoint(x: 18.5, y: 8.2))
        p.addLine(to: CGPoint(x: 18.5, y: 5.5))
        p.addLine(to: CGPoint(x: 15.9, y: 7.1))
        p.addQuadCurve(to: CGPoint(x: 12.5, y: 6.4), control: CGPoint(x: 14.3, y: 6.4))
        p.addCurve(to: CGPoint(x: 5, y: 12.6), control1: CGPoint(x: 8.4, y: 6.4), control2: CGPoint(x: 5, y: 9))
        p.addCurve(to: CGPoint(x: 7, y: 16.9), control1: CGPoint(x: 5, y: 14.3), control2: CGPoint(x: 5.8, y: 15.8))
        p.addLine(to: CGPoint(x: 7, y: 19.5))
        p.addLine(to: CGPoint(x: 9.6, y: 19.5))
        p.addLine(to: CGPoint(x: 9.6, y: 18.2))
        p.addCurve(to: CGPoint(x: 12.5, y: 18.6), control1: CGPoint(x: 10.5, y: 18.5), control2: CGPoint(x: 11.5, y: 18.6))
        p.addCurve(to: CGPoint(x: 15.4, y: 18.2), control1: CGPoint(x: 13.5, y: 18.6), control2: CGPoint(x: 14.5, y: 18.5))
        p.addLine(to: CGPoint(x: 15.4, y: 19.5))
        p.addLine(to: CGPoint(x: 18, y: 19.5))
        p.addLine(to: CGPoint(x: 18, y: 16.9))
        p.addCurve(to: CGPoint(x: 20, y: 14.3), control1: CGPoint(x: 18.9, y: 16.2), control2: CGPoint(x: 19.6, y: 15.3))
        p.addLine(to: CGPoint(x: 21.5, y: 14.3))
        p.addLine(to: CGPoint(x: 21.5, y: 11))
        p.addLine(to: CGPoint(x: 19.9, y: 11))
        p.addCurve(to: CGPoint(x: 18.5, y: 8.2), control1: CGPoint(x: 19.6, y: 10), control2: CGPoint(x: 19.1, y: 9))
        p.closeSubpath()
    }
}
