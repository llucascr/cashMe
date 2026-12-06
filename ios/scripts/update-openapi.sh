#!/bin/bash
# Atualiza o contrato usado para gerar o cliente Swift. Precisa da API rodando.
# Uso: ios/scripts/update-openapi.sh [http://localhost:8080]
set -euo pipefail
API="${1:-http://localhost:8080}"
OUT="$(dirname "$0")/../CashMeKit/Sources/CashMeAPI/openapi.json"
curl -fsS "$API/v3/api-docs" | python3 -m json.tool > "$OUT"
echo "Contrato salvo em $OUT. O cliente é regerado no próximo build."
