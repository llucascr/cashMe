#!/bin/bash
# Gera o CashMe.xcodeproj (XcodeGen) e abre no Xcode. Rode de novo ao adicionar/remover arquivos .swift.
set -euo pipefail
cd "$(dirname "$0")/../CashMe"
if ! command -v xcodegen >/dev/null; then
  echo "Instalando XcodeGen com Homebrew..."
  brew install xcodegen
fi
xcodegen generate
open CashMe.xcodeproj
