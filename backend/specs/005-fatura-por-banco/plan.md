# Plano de implementação: Fatura por banco

**ID:** 005-fatura-por-banco
**Spec:** [./spec.md](./spec.md)
**Status:** Aprovado

---

## 1. Resumo
O cadastro atual (`credit_card`) passa a ser a fatura do banco e ganha o campo `bank`. Os finais vão para uma tabela nova, `card_number`, e a compra e a assinatura guardam qual final foi usado. Como as faturas do mês continuam presas a `credit_card`, a projeção, a importação e o Open Finance não mudam de regra. Uma rota devolve a tela do mês pronta e outra junta dois cadastros.

## 2. Contexto técnico

| Item | Escolha |
|------|---------|
| Linguagem / versão | Java 21 |
| Framework principal | Spring Boot 4 |
| Armazenamento | PostgreSQL 16, esquema por Flyway |
| Testes | JUnit 5 + AssertJ; integração com MockMvc no `cashme_test` |
| Plataforma de execução | Docker no Railway |
| Dependências novas | nenhuma (PD-03) |
| Restrições | o iOS atual continua funcionando sem atualizar (RNF-02) |

## 3. Checagem da constitution

### 3.1 Inegociáveis
| Inegociável | Atende? | Observação |
|-------------|---------|------------|
| Spec e plan aprovados antes do código (RP-01) | ✅ | o código só começa com a aprovação do Lucas |
| Testes antes, com conta à mão (RP-10) | ✅ | seção 8.1 |
| Nenhum ADR quebrado sem variância | ✅ | |

### 3.2 Atributos de qualidade afetados
| Atributo | Impacto | Como é verificado |
|----------------|--------------------|----------------------------------|
| AQ-01 | juntar muda compras de fatura | valores da 8.1, inclusive o saldo projetado |
| AQ-02 | rotas novas com `id` | teste com outro usuário dá 404 |
| AQ-03 | campos novos no contrato | só acréscimos; `lastDigits` e `virtual` continuam |

### 3.3 ADRs que se aplicam
| ADR | Atende? | Observação |
|-----|---------|------------|
| ADR-0001 | ✅ | tudo no domínio `card` |
| ADR-0002 | ✅ | somas em `BigDecimal`, centavos só nos DTOs |
| ADR-0003 | ✅ | "hoje" por `UserService.today` |
| ADR-0004 | ✅ | totais, subtotais e "a pagar" vêm da API |
| ADR-0005 | ✅ | toda busca filtra pelo usuário |
| ADR-0006 | ✅ | migração `V6` |
| ADR-0007 | ✅ | sem quebra (6.3) |

### 3.4 Variâncias
Nenhuma.

### 3.5 Princípios de design
| Princípio | Seguido? | Motivo, se não |
|-----------|----------|----------------|
| PD-01, PD-02, PD-03 | ✅ | |

### 3.6 Regras de negócio
| Regra | Onde é garantida |
|-------|------------------|
| RN-03 | `InvoiceService.invoiceFor`, também ao juntar |
| RN-04 | `InvoiceService.pay`, sem mudança |
| RN-05 | parcelas mantêm valor e data ao juntar |
| RN-06 | assinaturas mudam de fatura sem gerar de novo os previstos |

## 4. Arquitetura

| Componente | Responsabilidade | Requisitos |
|------------|------------------|----------------------|
| `CreditCard` + `CardNumber` | fatura do banco e seus cartões | RF-01 a RF-03 |
| `InvoiceMonthService` | a tela do mês | RF-05 |
| `CardMergeService` | juntar dois cadastros numa transação | RF-06, RF-07 |
| `MovementService`, `RecurrenceService` | guardar o final usado | RF-04, RF-08 |

## 5. Estrutura de código
```
backend/src/main/java/com/cashme/card/
├── controller/CardController.java            (alterado)
├── service/CardService.java, BankName.java   (novos)
├── service/CardMergeService.java             (novo)
├── service/InvoiceMonthService.java          (novo)
├── repository/CardNumberRepository.java      (novo)
├── domain/entity/CardNumber.java             (novo)
├── domain/entity/CreditCard.java             (alterado)
└── dtos/CardDtos.java                        (alterado)
backend/src/main/java/com/cashme/movement/    entidade, DTOs e service (alterados)
backend/src/main/java/com/cashme/recurrence/  entidade, DTOs e service (alterados)
backend/src/main/resources/db/migration/V6__fatura_por_banco.sql
backend/src/test/java/com/cashme/InvoiceByBankFlowTest.java   (novo)
web/src/app/pages/faturas.page.ts             (novo, no lugar de cartoes.page.ts)
ios/CashMe/CashMe/Screens/FaturasView.swift   (novo, no lugar de CartoesView.swift)
```

## 6. Contratos / interfaces

### 6.1 DTOs
- **CardRequest:** + `bank` (até 40, opcional), + `numbers` (lista de `{id?, lastDigits, virtual}`, opcional). Sem `numbers`, vale o `lastDigits` de hoje.
- **CardResponse:** + `bank`, + `numbers` (`{id, lastDigits, virtual}`). `lastDigits` e `virtual` são os do primeiro cartão.
- **MovementRequest, MovementUpdateRequest, RecurrenceRequest:** + `cardNumberId` (opcional). Numa edição sem ele, o final atual é mantido.
- **MovementResponse, RecurrenceResponse:** + `cardNumberId`.
- **InvoiceMonthResponse:** `month`, `toPayCents`, `invoices`.
- **InvoiceDetail:** `invoice` (InvoiceResponse), `numbers` (`{cardNumberId, lastDigits, totalCents, count}`), `movements` (MovementResponse).
- **MergeRequest:** `targetCardId`.

### 6.2 Services
- `InvoiceMonthService.month(userId, YearMonth ou nulo)`: faturas do mês de vencimento, em ordem de vencimento, sem as vazias.
- `CardMergeService.merge(userId, sourceId, targetId)`: trava os dois cadastros; muda cartões, compras não pagas, assinaturas, compras no débito e ligação com o banco; apaga as faturas não pagas que ficaram vazias; arquiva a origem.

### 6.3 Controllers
- `GET /api/invoices/month?month=AAAA-MM` → `InvoiceMonthResponse` (RF-05)
- `POST /api/cards/{id}/merge` → `CardResponse` do destino (RF-06); recusa dá 422, `id` alheio dá 404
- `POST` e `PUT /api/cards`: banco repetido dá 422 (RF-01)

**Quebra de contrato (ADR-0007):** nenhuma; só rotas e campos novos.

### 6.4 Modelo de dados e migração

| Tabela | Mudança |
|---|---|
| `credit_card` | + `bank varchar(40)` nulo, + `bank_key` (banco normalizado); índice único em (`user_id`, `bank_key`) para os não arquivados |
| `card_number` | nova: id, user_id, card_id, position (ordem na tela), last_digits, virtual, created_at |
| `movement`, `recurrence` | + `card_number_id`, vira nulo se o cartão for excluído |

**Migração:** `V6__fatura_por_banco.sql` cria um `card_number` para cada cadastro com final e o liga às compras e assinaturas dele. Nenhum cadastro é juntado na migração, porque o banco ainda não é conhecido. Nenhum valor ou data muda.

## 7. Decisões técnicas

### D-01 — `credit_card` vira a fatura do banco
- **Motivo:** faturas, projeção, importação e Open Finance já apontam para ela, e o iOS atual continua funcionando.
- **Alternativa:** tabela nova de fatura acima do cartão. Descartada: mudaria todas as consultas de saldo sem ganho para o usuário.

### D-02 — Juntar é uma ação do usuário
- **Motivo:** hoje o app não sabe o banco de cada cartão, e adivinhar pelo nome pode juntar errado.
- **Alternativa:** juntar na migração pelo nome. Descartada por esse risco.

### D-03 — Faturas pagas ficam no cadastro antigo, arquivado
- **Motivo:** duas faturas pagas do mesmo mês têm dois pagamentos; uni-las mudaria o histórico.
- **Alternativa:** somar as pagas. Descartada.

### D-04 — O mês da tela é o do vencimento
- **Motivo:** responde "quanto vou pagar em janeiro". A competência (RN-03) não muda.

## 8. Estratégia de testes

### 8.1 Valores esperados (conta à mão)

| Caso | Entrada | Esperado | História |
|------|---------|----------|----------|
| dois finais, uma fatura | 186,40 em 10/12 no 3108; 64,30 em 17/12 no 0592; fecha 8, vence 15 | competência 2027-01, vence 15/01/2027, total 250,70 | US-01 |
| subtotal por final | o mesmo | 3108: 186,40; 0592: 64,30 | US-02 |
| a pagar no mês | 510,35 + 677,10 + 1.191,70 | 2.379,15 | US-02 |
| depois de pagar o C6 | 2.379,15 − 510,35 | 1.868,80 | US-02 |
| fecha 28, vence 5 | compra em 20/12 | competência 2026-12, vence 05/01/2027, aparece em janeiro | US-02 |
| juntar | 64,30 em 10/12; origem fecha 12, vence 20; destino fecha 8, vence 15 | de 20/12/2026 para 15/01/2027 | US-03 |
| saldo ao juntar | saldo inicial 1.000,00, só essa compra | em 20/12: antes 935,70, depois 1.000,00; em 15/01: 935,70 nos dois | US-03 |

### 8.2 Testes

| Nível | O que cobre |
|-------|-------------|
| Integração | US-01 a US-03 em `InvoiceByBankFlowTest`, com acesso de outro usuário (404) e recusas (422) |
| Regressão | `ApiFlowTest`, `CalculationRulesFlowTest`, `ImportFlowTest` e `OpenFinanceFlowTest` sem mudança |
| Telas | web no computador e no celular com capturas; iOS pelo CI, porque o app não compila neste ambiente |

## 9. Riscos e mitigação

| Risco | Probabilidade | Impacto | Mitigação |
|-------|---------------|---------|-----------|
| juntar muda o vencimento de compras não pagas | Alta | Médio | a tela avisa antes de confirmar |
| juntar não tem desfazer | Média | Médio | confirmação na tela; faturas pagas não mudam |
| erro de compilação no iOS só aparece no CI | Média | Baixo | iOS é a última etapa e usa o CI do PR |

## 10. Implantação e rollback
- **Como sobe:** merge do PR; o Flyway aplica `V6` ao subir a API.
- **Como desfaz:** reverter o deploy; as colunas e a tabela novas podem ficar, porque a versão antiga as ignora. O que já foi juntado continua junto.
- **Observabilidade:** um log por junção, só com contagens.

## 11. Validação manual (quickstart)
1. Criar a fatura do Nubank com dois finais e lançar uma compra em cada um.
2. Abrir Faturas e conferir o total e o filtro por cartão.
3. Juntar um segundo cadastro do Nubank.
4. **Esperado:** uma fatura só, com as compras dos dois.
