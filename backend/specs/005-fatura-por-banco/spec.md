# Especificação: Fatura por banco

**ID:** 005-fatura-por-banco
**Status:** Implementada (web e celular)
**Autor:** Claude, a pedido do Lucas
**Criada em:** 2026-12-27
**Última atualização:** 2026-12-27

---

## 1. Contexto e problema

Hoje cada cartão tem a própria fatura. Quem tem dois cartões do Nubank (o físico e o virtual) vê duas faturas, mas o banco cobra uma só. A tela Cartões também mostra assinaturas e parcelas, e não a lista completa do que será pago.

## 2. Objetivo

Trocar a tela Cartões pela tela Faturas: uma fatura por banco, com o nome e o valor de cada conta, e o total a pagar no mês.

### Métricas de sucesso
- [ ] Dois cartões do mesmo banco geram uma fatura só, com o total igual à soma das compras dos dois.
- [ ] A soma das contas listadas é igual ao total da fatura em todos os casos da seção 4.
- [ ] O saldo projetado continua batendo com a conta feita à mão antes e depois de juntar dois cartões.

## 3. Usuários / atores

| Ator | Descrição | O que precisa |
|------|-----------|---------------|
| Usuário do app | controla as finanças no web, no celular ou no iOS | conferir o que está em cada fatura e quanto vai pagar |
| Lançamento automático do banco | lança as compras que chegam do Open Finance | continuar achando a fatura certa |

## 4. Histórias de usuário

### US-01 — Uma fatura por banco (P1)
**Como** usuário, **quero** que todos os cartões do mesmo banco caiam na mesma fatura, **para** ver o que o banco vai cobrar.

1. **Dado** a fatura do Nubank (fecha dia 8, vence dia 15) com os cartões 3108 e 0592, **quando** lanço R$ 186,40 no 3108 em 10/12/2026 e R$ 64,30 no 0592 em 17/12/2026, **então** a fatura que vence em 15/01/2027 tem 2 contas e total de R$ 250,70.
2. **Dado** que já existe uma fatura do Nubank, **quando** tento criar outra com o banco "nubank", **então** o app recusa e diz que o cartão deve entrar na fatura que já existe.
3. **Dado** a fatura do Nubank, **quando** crio uma do Itaú, **então** as duas existem separadas.
4. **Dado** uma fatura, **quando** adiciono o cartão de final 0592, **então** ele pode ser escolhido ao lançar uma compra, e a compra mostra esse final.

### US-02 — Ver as faturas a pagar no mês (P1)
**Como** usuário, **quero** ver as faturas que vencem no mês com todas as contas, **para** conferir nome e valor.

1. **Dado** faturas que vencem em janeiro de R$ 510,35 (C6), R$ 677,10 (Itaú) e R$ 1.191,70 (Nubank), **quando** abro janeiro, **então** vejo as três em ordem de vencimento e "A pagar" de R$ 2.379,15.
2. **Dado** o caso 1, **quando** pago a do C6, **então** "A pagar" passa a R$ 1.868,80 e a do C6 continua listada como paga.
3. **Dado** a fatura do caso 1 da US-01, **quando** filtro pelo cartão 0592, **então** vejo 1 conta e total de R$ 64,30.
4. **Dado** que não escolhi o mês, **quando** abro a tela, **então** ela abre no mês da primeira fatura com valor que ainda não foi paga; sem nenhuma, no mês atual.
5. **Dado** uma fatura que fecha em 28/12 e vence em 05/01, **quando** abro janeiro, **então** ela aparece em janeiro, porque a tela usa o mês do vencimento.

### US-03 — Juntar cartões que já existem (P1)
**Como** usuário com dois cartões do mesmo banco já cadastrados, **quero** juntá-los, **para** não relançar nada.

1. **Dado** o "Nubank" (fecha 8, vence 15) e o "Nubank virtual" (fecha 12, vence 20) com uma compra de R$ 64,30 em 10/12/2026 ainda não paga, **quando** junto o virtual ao Nubank, **então** a compra sai da fatura que vencia em 20/12/2026 e entra na do Nubank que vence em 15/01/2027.
2. **Dado** o caso 1, **quando** olho os lançamentos, **então** nome, valor, data e etiquetas da compra não mudaram e ela mostra o final do cartão virtual.
3. **Dado** que o virtual tinha faturas pagas, **quando** junto, **então** elas e os pagamentos ficam como estavam, no histórico.
4. **Dado** que o virtual tem assinaturas e uma ligação com o banco, **quando** junto, **então** as duas passam para a fatura do Nubank.
5. **Dado** que uma compra iria para uma fatura do Nubank já paga, **quando** junto, **então** o app recusa, explica qual fatura impede e nada muda.

### US-04 — Tela Faturas no web e no celular (P1)
**Como** usuário, **quero** a tela aprovada em 27/12/2026, **para** conferir as contas com facilidade.

1. **Dado** o computador, **quando** abro Faturas, **então** vejo os bancos à esquerda e a fatura escolhida em tabela (data, conta, cartão, valor), como na opção A.
2. **Dado** o celular, **quando** abro Faturas, **então** cada banco é uma faixa na cor dele; ao tocar, a fatura abre ali mesmo.
3. **Dado** qualquer uma, **quando** toco em "Pagar fatura", **então** a fatura é paga; dá para desfazer.
4. Continua possível criar e editar fatura, cartão e assinatura, e excluir uma conta da fatura, como hoje.

### US-05 — Tela Faturas no iOS (P2) — fora desta entrega
Em 27/12/2026 o Lucas pediu para não atualizar o app iOS agora: ele continua com a tela Cartões (RNF-02).

**Como** usuário do iPhone, **quero** o mesmo desenho do celular no app.

1. **Dado** o app iOS, **quando** abro a aba Faturas, **então** ela segue o desenho do celular da US-04.

## 5. Requisitos funcionais
- **RF-01:** O sistema DEVE ter no máximo uma fatura ativa por banco para cada usuário, sem diferenciar maiúsculas, acentos e espaços nas pontas.
- **RF-02:** Fechamento, vencimento, limite e conta de pagamento DEVEM ser da fatura do banco, e não de cada cartão (atende RN-03 e RN-04).
- **RF-03:** Uma fatura DEVE aceitar vários cartões, cada um com final de 4 dígitos e a marca de virtual.
- **RF-04:** Uma compra PODE indicar o cartão usado; sem ele, entra na fatura do mesmo jeito e, se a fatura só tem um cartão, fica nele.
- **RF-05:** O sistema DEVE devolver, para um mês, as faturas que vencem nele, as contas de cada uma, o subtotal por cartão e o total a pagar.
- **RF-06:** O sistema DEVE juntar dois cadastros do mesmo banco numa operação só: ou tudo muda, ou nada muda.
- **RF-07:** Juntar NÃO DEVE alterar faturas pagas nem seus pagamentos.
- **RF-08:** Uma assinatura PODE indicar o cartão, e os lançamentos previstos dela DEVEM mostrar o mesmo final.
- **RF-09:** Ao subir, a API DEVE descobrir pelo nome do cartão o banco dos cadastros sem banco e juntar numa fatura só os do mesmo banco e mesmo vencimento, ficando com as datas e a conta do cartão físico e com o maior limite. O que não der para reconhecer ou juntar continua funcionando sem banco, e a tela DEVE pedir o banco. (Mudou em 27/12/2026: o Lucas pediu para não depender de um passo manual.)

## 6. Requisitos não funcionais
- **RNF-01 (Segurança):** um usuário nunca vê, altera ou junta faturas de outro.
- **RNF-02 (Compatibilidade):** a versão atual do iOS continua funcionando sem atualizar.

## 7. Entidades principais
- **Fatura do banco:** banco, limite, dia de fechamento, dia de vencimento e conta de pagamento. É o cadastro que hoje se chama cartão.
- **Cartão:** final e marca de virtual; pertence a uma fatura do banco.
- **Fatura do mês:** as contas de uma competência; continua igual.

## 8. Casos de borda e erros
- Juntar uma fatura a ela mesma, a uma arquivada ou a uma de banco diferente: recusado com mensagem.
- Excluir um cartão que tem compras: as compras ficam na fatura, sem o final.
- Compra parcelada: cada parcela vai para a fatura da data dela (RN-05).
- Compra no débito marcada com um cartão que foi juntado: passa a apontar para a fatura que ficou.

## 9. Fora do escopo
- Identificar sozinho qual final fez cada compra vinda do Open Finance.
- Marcar contas como conferidas (era a opção C).
- Logotipos dos bancos.

## 10. Premissas e dependências
- **Premissa:** cartões do mesmo banco têm o mesmo fechamento, vencimento e limite.
- **Regras gerais:** o glossário de `business-rules.md` (Cartão e Fatura) muda junto; RN-03 e RN-04 continuam valendo, por fatura do banco.

## 11. Pontos em aberto
Nenhum.
