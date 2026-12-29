# Especificação: Compras e Pix no saldo em até poucas horas (ou na hora)

**ID:** 007-compras-na-hora
**Status:** Em revisão
**Autor:** Lucas (pedido) · Claude (redação)
**Criada em:** 2026-12-29
**Última atualização:** 2026-12-29

## 1. Contexto e problema

As compras no débito do Nubank (Apple Pay) e os Pix só aparecem na tabela Saldos cerca de 24 h depois. Hoje o Lucas atualiza o Nubank à mão na Pluggy para o saldo do banco andar, e mesmo assim a tabela não muda, então os dois saldos divergem durante o dia. Há duas causas:

1. **Compra pendente espera.** O banco entrega a compra no débito como *pendente* até liquidar. O CashMe espera ela virar definitiva para lançar (WAITING_BANK, spec 002), mas o saldo do banco já a desconta.
2. **A Pluggy atualiza o banco poucas vezes.** A atualização automática é a cada 24, 12 ou 8 h, conforme o plano da Pluggy. Sem atualização, nenhuma compra nova é lida.

O Open Finance limita as leituras de cada conta a 240 de transações recentes e 420 de saldo por mês (por CPF, banco e produto). Todas contam: a automática da Pluggy, as pedidas pelo CashMe e as feitas à mão. Isso dá cerca de 7 atualizações por dia. Atualizar de hora em hora (cerca de 720 por mês) estoura o limite, e aí o banco para de atualizar até o mês seguinte.

## 2. Objetivo

O saldo da tabela Saldos fica quase sempre igual ao do banco. As compras por Apple Pay entram em segundos, e Pix, transferências e outras saídas entram em até 3 h durante o dia, sem atualizar nada à mão.

## 3. Métricas de sucesso

- Uma compra por Apple Pay aparece na tabela Saldos em menos de 1 minuto.
- Uma saída por Pix feita entre 8h e 23h aparece em até 3 h.
- Nenhum mês estoura o limite do Open Finance.
- Nenhuma compra aparece duas vezes (uma pelo atalho e outra pela Pluggy).

## 4. Histórias de usuário

### US-01 — Compra pendente entra na hora em que chega (P1)
**Como** usuário, **quero** que a compra pendente vire lançamento assim que o banco a mostra, **para** o saldo da tabela andar junto com o do banco.

1. **Dado** o Nubank ligado à conta Nubank do CashMe com saldo de R$ 1.000,00 em 29/12, **quando** chega uma compra pendente de R$ 9,00 com data 29/12, **então** ela vira uma saída realizada de R$ 9,00 em 29/12, e o saldo de 29/12 passa a R$ 991,00.
2. **Dado** essa compra, **quando** o banco a liquida (mesma transação, agora definitiva), **então** nada muda no CashMe: sem segundo lançamento e com o saldo ainda em R$ 991,00.
3. **Dado** essa compra, **quando** o banco a cancela (a transação some), **então** o lançamento criado por ela é apagado, e o saldo volta a R$ 1.000,00.
4. **Dado** um Pix agendado, que vem pendente com data futura (31/12), **quando** ele chega em 29/12, **então** ele não vira lançamento antes de 31/12.
5. **Dado** uma compra pendente que foi reconhecida como um lançamento que já existia, **quando** o banco a cancela, **então** o lançamento que já existia fica como está (RF-10 da spec 002).

### US-02 — O CashMe pede ao banco atualizações durante o dia (P1)
**Como** usuário, **quero** que o Nubank seja atualizado algumas vezes por dia sem eu pedir, **para** que Pix e transferências entrem em poucas horas.

1. **Dado** uma conexão ativa, **quando** chega cada um dos horários 8h, 11h, 14h, 17h, 20h e 23h de Brasília, **então** o CashMe pede à Pluggy que atualize o item (6 por dia, cerca de 186 por mês, mais a automática diária da Pluggy, cerca de 217 de 240).
2. **Dado** que a Pluggy recusa o pedido porque o item foi atualizado há menos de 1 h, **quando** isso acontece, **então** o CashMe não tenta de novo até o próximo horário.
3. **Dado** que a conexão precisa de reconexão (erro de login ou consentimento vencido), **quando** chega o horário, **então** o CashMe não pede a atualização.

### US-03 — Compra por Apple Pay entra em segundos pelo atalho do iPhone (P2)
**Como** usuário, **quero** que cada pagamento por Apple Pay vire lançamento na hora, **para** ver o saldo certo logo depois de pagar.

1. **Dado** o atalho configurado no app Atalhos com a automação "Transação" da Carteira, **quando** pago R$ 14,90 na Padaria às 10:20 de 29/12, **então** o CashMe cria uma saída realizada de R$ 14,90 em 29/12, com a descrição "Padaria", na conta ligada ao cartão do atalho.
2. **Dado** esse lançamento, **quando** a mesma compra chega depois pela Pluggy (R$ 14,90, até 3 dias de diferença), **então** ela é reconhecida como esse lançamento e não cria outro.
3. **Dado** um atalho com uma chave inválida ou revogada, **quando** ele envia uma compra, **então** nada é lançado.
4. **Dado** a tela de perfil, **quando** gero a chave do atalho, **então** vejo a chave uma vez só e posso revogá-la depois.

## 5. Requisitos funcionais

- **RF-01:** Uma transação pendente da conta (não do cartão de crédito) com data até hoje DEVE seguir as mesmas regras de uma definitiva: data de corte, ligação e reconhecimento (spec 002).
- **RF-02:** Uma transação pendente com data futura NÃO DEVE virar lançamento antes da data.
- **RF-03:** Quando uma transação some ou é cancelada no banco, o lançamento que ela *criou* DEVE ser apagado. Um lançamento que ela só *reconheceu* NÃO DEVE ser alterado.
- **RF-04:** O CashMe DEVE pedir a atualização de cada conexão ativa nos horários de US-02, sem passar de 7 atualizações por dia, contando a automática da Pluggy.
- **RF-05:** O CashMe DEVE aceitar compras enviadas pelo atalho do iPhone, autenticadas por uma chave pessoal de longa duração, que o usuário gera, vê uma vez e pode revogar.
- **RF-06:** A compra do atalho DEVE virar saída realizada no dia da compra (fuso do usuário), na conta ou no cartão escolhido para o atalho, e DEVE poder ser reconhecida depois pela transação que vem da Pluggy.
- **RF-07:** A chave do atalho NÃO DEVE dar acesso a nada além de lançar compras.

## 6. Requisitos não funcionais

- **RNF-01 (Limite):** em nenhum mês as atualizações pedidas pelo CashMe passam de 186 por conexão.
- **RNF-02 (Segurança):** a chave do atalho é guardada só como hash e pode ser revogada. O endpoint do atalho só cria saídas do próprio usuário.
- **RNF-03 (Tempo):** o endpoint do atalho responde em menos de 2 s.

## 7. Casos de borda e erros

- A mesma compra enviada duas vezes pelo atalho (automação repetida): a segunda é ignorada se tiver o mesmo valor, loja e minuto.
- Compra pelo atalho num cartão de crédito: vira compra no cartão (fatura), não saída da conta.
- Estorno pelo Apple Pay: o atalho não lança (só valores de saída).
- A Pluggy fora do ar no horário: falha registrada no log, nova tentativa só no próximo horário.

## 8. Esclarecimentos

- [PRECISA ESCLARECER: o seu cartão do Nubank na Carteira faz débito e crédito? O atalho recebe o nome do cartão, a loja e o valor, mas não se foi débito ou crédito. Proposta: cada nome de cartão do atalho fica ligado a uma conta ou a um cartão do CashMe na tela de perfil, e para o Nubank você escolhe a conta, porque usa no débito.]

## 9. Fora do escopo

- O botão "Atualizar agora" na tela Bancos (o desenho passa antes pelo Paper).
- Pix e transferências instantâneos: o iPhone não tem automação para eles.
