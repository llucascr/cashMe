#!/bin/bash
# Gera o CashMe.xcodeproj (XcodeGen) e abre no Xcode. Rode de novo ao adicionar/remover arquivos .swift.
set -euo pipefail
cd "$(dirname "$0")/../CashMe"
if ! command -v xcodegen >/dev/null; then
  echo "Instalando XcodeGen com Homebrew..."
  brew install xcodegen
fi
# Endereço da API para o iPhone de verdade: cria Config/Local.xcconfig com o IP atual do Mac (só na primeira vez).
if [ ! -f Config/Local.xcconfig ]; then
  IP="$(ipconfig getifaddr en0 2>/dev/null || ipconfig getifaddr en1 2>/dev/null || true)"
  if [ -n "$IP" ]; then
    printf '// IP do Mac na rede (gerado por bootstrap.sh). Troque quando mudar de rede.\nCASHME_API_URL = http:/$()/%s:8080\n' "$IP" > Config/Local.xcconfig
    echo "API do app: http://$IP:8080 (Config/Local.xcconfig)"
  fi
fi
xcodegen generate
open CashMe.xcodeproj
