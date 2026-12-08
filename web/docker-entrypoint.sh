#!/bin/sh
# Confere API_URL antes de subir o Caddy. Sem um host válido o proxy de /api apontaria para o próprio Caddy,
# entraria em loop e o navegador receberia "Erro 431" (cabeçalhos grandes demais).
set -e
host=$(printf '%s' "$API_URL" | sed -E 's#^[a-z]+://##; s#[/:].*$##')
if [ -z "$API_URL" ] || [ -z "$host" ] || [ "$host" = "localhost" ] || [ "$host" = "127.0.0.1" ]; then
  echo "ERRO: API_URL inválida: '${API_URL}'." >&2
  echo "Use o endereço privado da API, ex.: API_URL=http://\${{api.RAILWAY_PRIVATE_DOMAIN}}:8080" >&2
  echo "(o nome antes do ponto tem que ser o nome do serviço da API no Railway)." >&2
  exit 1
fi
# No Railway, RAILWAY_PRIVATE_DOMAIN e RAILWAY_PUBLIC_DOMAIN são os endereços deste próprio serviço (a web).
for self in "$RAILWAY_PRIVATE_DOMAIN" "$RAILWAY_PUBLIC_DOMAIN"; do
  if [ -n "$self" ] && [ "$host" = "$self" ]; then
    echo "ERRO: API_URL ('${API_URL}') aponta para este próprio serviço web (${self}), não para a API." >&2
    echo "Use a referência do serviço da API: http://\${{<nome-do-servico-da-api>.RAILWAY_PRIVATE_DOMAIN}}:8080" >&2
    exit 1
  fi
done
echo "Repassando /api para ${API_URL}"
exec caddy run --config /etc/caddy/Caddyfile --adapter caddyfile
