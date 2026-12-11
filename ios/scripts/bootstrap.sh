#!/bin/bash
# Gera o CashMe.xcodeproj (XcodeGen) e abre no Xcode. Rode de novo ao adicionar/remover arquivos .swift.
set -euo pipefail
cd "$(dirname "$0")/../CashMe"
if ! command -v xcodegen >/dev/null; then
  echo "Instalando XcodeGen com Homebrew..."
  brew install xcodegen
fi
# Endereço da API: o app usa o backend do Railway. Para uma API local, crie Config/Local.xcconfig
# (veja Config/Local.xcconfig.example).
if [ -f Config/Local.xcconfig ]; then
  echo "Atenção: Config/Local.xcconfig existe, então o app NÃO usa o Railway. Apague-o para voltar ao Railway."
fi
xcodegen generate
open CashMe.xcodeproj
