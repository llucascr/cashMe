#!/usr/bin/env python3
"""Compara os screenshots do XCUITest com os frames iPhone do Figma.

Uso: python3 ios/scripts/compare-screens.py <pasta-dos-screenshots> [<pasta-de-saída>]

Para cada tela em ios/design/figma-iphone/ (01-saldos.png, ...), procura o PNG de mesmo nome na pasta dos
screenshots, reduz para 393x852 (o tamanho do frame do Figma) e gera <saída>/<nome>-comparacao.png com
Figma | App | diferença lado a lado. Imprime a diferença média por tela (0 = idêntico, 255 = oposto).
Precisa do Pillow (pip install pillow).
"""
import sys
from pathlib import Path

from PIL import Image, ImageChops, ImageDraw

ROOT = Path(__file__).resolve().parent.parent
FIGMA = ROOT / "design" / "figma-iphone"
SIZE = (393, 852)


def flatten(img: Image.Image) -> Image.Image:
    """Frames do Figma têm cantos transparentes: põe sobre o fundo do app."""
    img = img.convert("RGBA")
    bg = Image.new("RGBA", img.size, (246, 245, 241, 255))
    return Image.alpha_composite(bg, img).convert("RGB")


def main() -> int:
    if len(sys.argv) < 2:
        print(__doc__)
        return 2
    shots = Path(sys.argv[1])
    out = Path(sys.argv[2]) if len(sys.argv) > 2 else shots / "comparacao"
    out.mkdir(parents=True, exist_ok=True)
    print(f"{'tela':24} diferença média")
    for ref in sorted(FIGMA.glob("*.png")):
        shot = shots / ref.name
        if not shot.exists():
            print(f"{ref.stem:24} (sem screenshot)")
            continue
        figma = flatten(Image.open(ref)).resize(SIZE)
        app = flatten(Image.open(shot)).resize(SIZE, Image.LANCZOS)
        diff = ImageChops.difference(figma, app)
        score = sum(sum(p) for p in diff.getdata()) / (SIZE[0] * SIZE[1] * 3)
        sheet = Image.new("RGB", (SIZE[0] * 3 + 40, SIZE[1] + 40), "white")
        draw = ImageDraw.Draw(sheet)
        for i, (label, img) in enumerate([("Figma", figma), ("App (XCUITest)", app), ("Diferença", diff)]):
            x = 10 + i * (SIZE[0] + 10)
            draw.text((x, 10), label, fill="black")
            sheet.paste(img, (x, 30))
        sheet.save(out / f"{ref.stem}-comparacao.png")
        print(f"{ref.stem:24} {score:6.1f}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
