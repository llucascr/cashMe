# Plano: Compras e Pix no saldo em até poucas horas (ou na hora)

> **Para quem implementa:** siga as tarefas de `tasks.md` em ordem, com teste antes do código (RP-10).

**ID:** 007-compras-na-hora · **Spec:** [./spec.md](./spec.md) · **Status:** Em revisão

**Objetivo:** a compra pendente vira lançamento na hora, o CashMe pede 6 atualizações por dia à Pluggy, e uma chave do atalho do iPhone lança compras do Apple Pay em segundos.

**Arquitetura:** tudo fica no domínio `openfinance`, mais uma pasta nova `shortcut/` para o atalho. A regra pura de elegibilidade (`BankTransactionRules`) deixa a pendente com data até hoje passar. O `SyncService` passa a desfazer o lançamento criado por uma transação que some. Um `RefreshService` com `@Scheduled` por cron no fuso de Brasília chama `PATCH /items/{id}`. O atalho usa uma chave própria (hash SHA-256 no banco) num endpoint público que só cria saídas.

**Stack:** Spring Boot 4, Java 21, Flyway, JPA, `RestClient`, PostgreSQL 16 (sem dependência nova).

## Restrições globais

- 6 pedidos de atualização por dia por conexão, às 8h, 11h, 14h, 17h, 20h e 23h de `America/Sao_Paulo` (RNF-01: até 186 por mês).
- A Pluggy recusa uma atualização com menos de 1 h da última com HTTP 409 (`CLIENT_IS_UPDATING_BEFORE_ALLOWED_FREQUENCY`). Isso não é erro: o CashMe espera o próximo horário.
- Dinheiro em `BigDecimal` com duas casas; o atalho manda o valor como texto ("R$ 14,90", "14,90" ou "14.90").
- A chave do atalho é guardada só como hash. Ela autentica só `POST /api/shortcut/purchases`.
- O que já estava lançado não muda (RF-10 da spec 002): só é apagado o lançamento que a transação **criou** (`outcome = POSTED`).

## Decisões

- **D-01 Pendente com data até hoje passa.** `eligibility` ganha o parâmetro `today`: pendente com `occurredOn > today` continua `WAITING_BANK`; com data até hoje segue as regras de sempre. No cartão nada muda (vale a fatura do banco, spec 006).
- **D-02 Transação que some.** `removeTransactions` (aviso `transactions/deleted`), na conta: se `outcome = POSTED`, apaga o lançamento por `MovementService.delete` e a transação; se `MATCHED`, só a transação; senão, só a transação. Na sincronização, uma transação **pendente** da conta que não vem mais na lista da Pluggy (lista não vazia) recebe o mesmo tratamento. Assim, se o banco trocar a pendente por uma definitiva com outro id, o lançamento antigo some e a definitiva é lançada ou reconhecida.
- **D-03 Atualizações.** `PluggyClient.updateItem(String itemId)` devolve `boolean`: `true` se a Pluggy aceitou, `false` no 409. `RefreshService.refreshAll()` roda com `@Scheduled(cron = "${cashme.pluggy.refresh-cron:0 0 8,11,14,17,20,23 * * *}", zone = "America/Sao_Paulo")` e pula conexões em `NEEDS_RECONNECT`. O resultado da atualização chega pelo webhook de sempre. No perfil `test`, o cron é `-`.
- **D-04 Chave do atalho.** Tabela `shortcut_key` (V8): `id`, `user_id`, `name`, `key_hash` (único), `account_id` ou `card_id` (exatamente um), `created_at`, `last_used_at`, `revoked_at`. A chave tem 32 bytes aleatórios em base64url com o prefixo `cm_`, mostrada uma vez. Rotas com JWT: `POST /api/shortcut-keys` (nome e destino; devolve a chave), `GET /api/shortcut-keys` e `DELETE /api/shortcut-keys/{id}` (revoga).
- **D-05 Compra do atalho.** `POST /api/shortcut/purchases`, público no `SecurityConfig` e autenticado pelo header `X-CashMe-Key`. O corpo é `{"amount":"R$ 14,90","merchant":"Padaria","card":"Nubank"}`. Cria uma saída realizada hoje (fuso do usuário) com a descrição = loja, na conta da chave, ou uma compra à vista no cartão da chave. Ela é reconhecida depois pela Pluggy, como qualquer lançamento manual. Duplicata: tabela `shortcut_purchase` com único `(key_id, amount, merchant, minute)`; a repetição responde 200 sem lançar. Valor zero, negativo ou ilegível responde 422.
- **D-06 Sem tela agora.** A tela de chaves no perfil passa antes pelo Paper. Até lá, a chave pode ser gerada pelo Swagger.

## 8.1 Valores esperados (à mão)

| Caso | Entrada | Esperado |
|---|---|---|
| C1 | Conta Nubank R$ 1.000,00 em 01/12; pendente −9,00 em 29/12 (hoje) | Saída realizada R$ 9,00 em 29/12; saldo de 29/12 = R$ 991,00 |
| C2 | C1, depois a mesma transação vem `POSTED` | Ainda 1 lançamento; saldo R$ 991,00 |
| C3 | C1, depois `transactions/deleted` dela | 0 lançamentos dela; saldo R$ 1.000,00 |
| C4 | Pendente −50,00 com data 31/12 (hoje 29/12) | `WAITING_BANK`; saldo de 29/12 = R$ 1.000,00 |
| C5 | Saída manual R$ 9,00 em 29/12 (saldo R$ 991,00); pendente −9,00 reconhecida; depois cancelada | A manual fica; saldo R$ 991,00 |
| C6 | C1, depois a pendente some e chega `POSTED` −9,00 com outro id | 1 lançamento; saldo R$ 991,00 |
| C7 | Conta Nubank R$ 1.000,00; atalho "R$ 14,90", Padaria, às 10:20 de 29/12 | Saída R$ 14,90 em 29/12 "Padaria"; saldo R$ 985,10 |
| C8 | C7, depois a Pluggy traz −14,90 em 29/12 | `MATCHED` com a saída do atalho; saldo R$ 985,10 |
| C9 | C7 enviado duas vezes no mesmo minuto | 1 lançamento |
| C10 | Valores do atalho: "R$ 14,90", "14,90", "14.90", "1.234,56" | 14.90, 14.90, 14.90, 1234.56 |

## Foco da revisão

1. **Pendente que vira definitiva com outro id:** sem lançamento duplicado no fim (C6).
2. **Pendente reconhecida e depois cancelada:** o lançamento que já existia não é apagado (C5).
3. **Pix agendado** (pendente com data futura): não vira lançamento antes da data (C4).
4. **Chave revogada ou de outro usuário:** 401 e nada lançado.
5. **409 da Pluggy:** a rotina segue para as outras conexões sem marcar a conexão como erro.

## Validação manual

Depois do deploy: (1) fazer uma compra no débito e conferir na tela Bancos que ela fica `POSTED` na próxima atualização; (2) ver no log "Atualização pedida" às 8h, 11h etc.; (3) gerar a chave pelo Swagger, configurar o atalho e pagar algo pelo Apple Pay.
