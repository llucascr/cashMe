# Especificação: Conexão com bancos por Open Finance (Pluggy)

**ID:** 002-open-finance-pluggy
**Status:** Em revisão
**Autor:** Lucas (pedido) · Claude (redação)
**Criada em:** 2026-12-16
**Última atualização:** 2026-12-16

> **Regra de ouro:** esta spec descreve **O QUÊ** e **POR QUÊ**, nunca **COMO**.
> O agregador de Open Finance escolhido pelo dono do projeto (Pluggy) é citado por ser uma dependência externa de negócio; a técnica fica no `plan.md`.

---

## 1. Contexto e problema

Hoje tudo o que o CashMe sabe sobre o dinheiro do usuário foi digitado à mão ou veio de uma planilha importada. Isso dá trabalho, atrasa (o saldo de hoje só fica certo depois que o usuário lança o que gastou) e abre espaço para erro e esquecimento.

O Open Finance Brasil permite que o usuário autorize o compartilhamento das suas contas, cartões e transações com o app. A Pluggy é um agregador que já fala com as instituições: o usuário escolhe o banco, se autentica e aprova o consentimento numa janela da própria Pluggy, e o CashMe passa a receber os dados.

Sem isso, o CashMe continua dependendo de digitação para cada lançamento realizado, e o saldo projetado fica tão bom quanto a disciplina do usuário.

## 2. Objetivo

O usuário conecta seus bancos e cartões pelo Open Finance, o CashMe recebe automaticamente as contas e as transações desses bancos, e o usuário transforma as transações em lançamentos realizados com uma revisão rápida, sem digitar.

### Métricas de sucesso

- [ ] O usuário conecta um banco (no ambiente de testes da Pluggy) e vê as contas e as transações dele no CashMe sem digitar nada.
- [ ] Toda notificação da Pluggy é respondida em até 5 segundos, inclusive quando o processamento dela demora mais.
- [ ] A mesma notificação recebida duas vezes, ou a mesma transação recebida em duas sincronizações, não cria nada em dobro.
- [ ] Uma transação confirmada na revisão vira exatamente um lançamento realizado, com o mesmo valor (até o centavo) e a mesma data da transação no banco.
- [ ] As credenciais do CashMe na Pluggy nunca aparecem no web, no iOS, no repositório nem nos logs.

## 3. Usuários / atores

| Ator | Descrição | O que precisa |
|------|-----------|---------------|
| Usuário do app | pessoa que controla as próprias finanças no web | conectar o banco com segurança e parar de digitar o que já aconteceu |
| Pluggy | agregador de Open Finance | entregar contas e transações e avisar o CashMe quando algo muda |
| Rotina de processamento | processo automático da API | tratar os avisos da Pluggy sem atrasar a resposta a ela |
| Dono do projeto | quem mantém e implanta o CashMe | configurar as credenciais da Pluggy só no servidor |

## 4. Histórias de usuário

### US-01 — Conectar um banco (Prioridade: P1)

**Como** usuário, **quero** conectar meu banco pelo Open Finance de dentro do CashMe, **para** que o app passe a receber meus dados sem eu digitar.

**Critérios de aceite:**

1. **Dado** um usuário logado, **quando** ele pede para conectar um banco, **então** o CashMe abre a janela da Pluggy, autorizada só para aquele usuário e válida por no máximo 30 minutos.
2. **Dado** que o usuário escolheu o banco, se autenticou e aprovou o consentimento, **quando** a janela da Pluggy termina com sucesso, **então** a conexão aparece na lista "Bancos conectados" do usuário com o nome do banco e o status "Sincronizando".
3. **Dado** que a janela da Pluggy termina com erro ou é fechada, **quando** o usuário volta ao CashMe, **então** nenhuma conexão é criada e ele vê a mensagem "Não foi possível conectar o banco. Tente de novo."
4. **Dado** uma conexão criada pelo usuário A, **quando** o usuário B tenta registrá-la ou vê-la como sua, **então** ela não existe para B.
5. **Dado** que o servidor do CashMe está sem as credenciais da Pluggy, **quando** o usuário pede para conectar, **então** ele vê "Open Finance indisponível no momento." e nada é aberto.

### US-02 — Receber contas e transações automaticamente (Prioridade: P1)

**Como** usuário, **quero** que as contas, os cartões e as transações do banco conectado cheguem sozinhos ao CashMe, **para** ver os dados do banco sem pedir.

**Critérios de aceite:**

1. **Dado** uma conexão nova com uma conta corrente "Conta Corrente ...1234" de saldo R$ 4.210,55 e um cartão "Visa ...9876", **quando** a Pluggy avisa que terminou de coletar, **então** as duas aparecem na conexão com nome, tipo e saldo (R$ 4.210,55 na conta).
2. **Dado** uma transação de débito de R$ 152,37 feita no banco em 10/12/2026 às 12:00 (horário de Brasília), **quando** ela chega, **então** aparece como saída de R$ 152,37 em 10/12/2026.
3. **Dado** uma transação registrada pelo banco em 10/12/2026 às 02:30 UTC (23:30 de 09/12 em Brasília) para um usuário com fuso America/Sao_Paulo, **quando** ela chega, **então** a data dela no CashMe é 09/12/2026 (atende RN-01).
4. **Dado** que a Pluggy avisa duas vezes a mesma coisa, ou envia de novo uma transação que já chegou, **quando** o aviso é tratado, **então** a transação existe uma vez só, com os dados mais recentes.
5. **Dado** que o banco removeu uma transação que ainda não foi confirmada como lançamento, **quando** a Pluggy avisa, **então** ela some da revisão.
6. **Dado** qualquer aviso da Pluggy, **quando** ele chega, **então** o CashMe responde em até 5 segundos, e o trabalho pesado acontece depois.
7. **Dado** um aviso que não traz o segredo combinado com a Pluggy, **quando** ele chega, **então** é recusado e nada muda.

### US-03 — Acompanhar e desconectar (Prioridade: P2)

**Como** usuário, **quero** ver o estado de cada banco conectado e poder desconectar, **para** saber se os dados estão em dia e controlar o que compartilho.

**Critérios de aceite:**

1. **Dado** uma conexão em dia, **quando** o usuário abre "Bancos conectados", **então** vê o status "Em dia" e a data e hora da última atualização.
2. **Dado** que o consentimento expirou ou o banco pediu nova autenticação, **quando** a Pluggy avisa, **então** a conexão mostra "Precisa reconectar" e o usuário consegue reconectar pela mesma janela da Pluggy, sem criar uma conexão nova.
3. **Dado** uma conexão com 3 transações já confirmadas como lançamentos, **quando** o usuário desconecta, **então** a conexão, as contas e as transações vindas dela somem do CashMe e da Pluggy, e os 3 lançamentos continuam (atende RNF-04).

### US-04 — Revisar e transformar transações em lançamentos (Prioridade: P2)

**Como** usuário, **quero** ligar cada conta do banco a uma conta ou a um cartão do CashMe e confirmar as transações que chegaram, **para** que elas entrem no saldo como lançamentos realizados sem eu digitar.

**Critérios de aceite:**

1. **Dado** a conta do banco "Conta Corrente ...1234" ligada à conta "Nubank" do CashMe, com saldo inicial de R$ 1.000,00 em 01/12/2026, e as transações de crédito de R$ 2.500,00 em 05/12/2026 e de débito de R$ 152,37 em 10/12/2026, **quando** o usuário confirma as duas, **então** são criados uma entrada realizada de R$ 2.500,00 em 05/12 e uma saída realizada de R$ 152,37 em 10/12 na conta "Nubank", e o saldo de 10/12/2026 passa a ser R$ 3.347,63 (atende RN-02).
2. **Dado** o cartão do banco "Visa ...9876" ligado ao cartão "Visa" do CashMe, com fechamento no dia 3, **quando** o usuário confirma uma compra de R$ 300,00 feita em 03/12/2026, **então** ela entra como compra no cartão na fatura de 2027-01; uma de R$ 80,00 feita em 02/12/2026 entra na fatura de 2026-12 (atende RN-03).
3. **Dado** uma compra parcelada no cartão do banco, informada pelo banco como parcela 2 de 5 de R$ 120,00, **quando** o usuário a confirma, **então** vira uma compra de R$ 120,00 na data informada pelo banco, sem gerar as outras parcelas (o banco manda cada parcela como uma transação).
4. **Dado** uma transação já confirmada, **quando** o usuário tenta confirmá-la de novo, **então** nada é criado e ela continua com um lançamento só.
5. **Dado** uma transação que o usuário marca como "ignorar", **quando** ele volta à revisão, **então** ela não aparece mais como pendente e não vira lançamento.
6. **Dado** a conta do CashMe com saldo inicial em 01/12/2026, **quando** chega uma transação de 30/11/2026, **então** ela não entra na revisão, porque lançamentos antes do saldo inicial não contam (atende RN-02).
7. **Dado** uma transação "pendente" no banco (ainda não lançada em definitivo), **quando** ela chega, **então** aparece na lista, mas só pode ser confirmada depois que o banco a lançar em definitivo.
8. **Dado** um pagamento de fatura ou um estorno no cartão (valor negativo no cartão do banco), **quando** ele chega, **então** aparece na lista como "não importável", porque o pagamento de fatura já é tratado pelo CashMe (atende RN-04).
9. **Dado** uma conta do banco que não está ligada a nenhuma conta ou cartão do CashMe, **quando** chegam transações dela, **então** elas aparecem na lista, mas não podem ser confirmadas até a ligação existir.

## 5. Requisitos funcionais

- **RF-01:** O sistema DEVE abrir a janela de conexão da Pluggy com uma autorização temporária (até 30 minutos) gerada no servidor e vinculada ao usuário logado.
- **RF-02:** O sistema NÃO DEVE entregar ao web, ao iOS ou aos logs as credenciais do CashMe na Pluggy nem guardar a autorização temporária.
- **RF-03:** O sistema DEVE registrar a conexão do usuário quando a janela da Pluggy termina com sucesso, e DEVE conferir com a Pluggy que a conexão pertence àquele usuário antes de registrá-la.
- **RF-04:** O sistema DEVE registrar a conexão também quando o aviso da Pluggy chega antes do retorno da janela, usando o usuário que a Pluggy informa para aquela conexão.
- **RF-05:** O sistema DEVE receber os avisos da Pluggy sobre conexões e transações, responder em até 5 segundos e processá-los depois da resposta.
- **RF-06:** O sistema DEVE recusar um aviso que não traga o segredo combinado com a Pluggy ou que venha de outra aplicação da Pluggy.
- **RF-07:** O sistema DEVE tratar cada aviso uma vez só, mesmo que a Pluggy o reenvie.
- **RF-08:** O sistema DEVE guardar as contas e os cartões de cada conexão (nome, tipo, número final, saldo) e atualizá-los a cada aviso de atualização.
- **RF-09:** O sistema DEVE guardar as transações de cada conta da conexão sem duplicar, identificadas pelo código que a Pluggy dá a cada transação.
- **RF-10:** O sistema DEVE converter a data de cada transação para o dia no fuso do usuário (atende RN-01) e o valor para reais com duas casas, com a direção (entrada ou saída) vinda do tipo da transação.
- **RF-11:** O sistema DEVE mostrar o status de cada conexão: Sincronizando, Em dia, Precisa reconectar ou Erro, com a data da última atualização.
- **RF-12:** O sistema DEVE permitir reconectar uma conexão que precisa de nova autenticação, sem criar outra.
- **RF-13:** O sistema DEVE permitir desconectar: a conexão é removida da Pluggy e do CashMe junto com as contas e as transações vindas dela; os lançamentos já criados ficam.
- **RF-14:** O sistema DEVE permitir ligar cada conta do banco a uma conta do CashMe (que não seja reserva) e cada cartão do banco a um cartão do CashMe.
- **RF-15:** O sistema DEVE permitir confirmar uma ou várias transações de uma vez, criando um lançamento realizado para cada uma: entrada ou saída na conta ligada, ou compra no cartão ligado, que segue a regra de fatura (atende RN-02, RN-03).
- **RF-16:** O sistema NÃO DEVE criar mais de um lançamento para a mesma transação.
- **RF-17:** O sistema NÃO DEVE permitir confirmar transação pendente no banco, transação anterior ao saldo inicial da conta ligada, transação de conta sem ligação, nem pagamento ou estorno de cartão.
- **RF-18:** O sistema DEVE permitir ignorar transações, tirando-as da revisão.
- **RF-19:** O sistema NÃO DEVE mudar o saldo projetado só por receber transações: só lançamentos confirmados entram no saldo (atende RN-02).

## 6. Requisitos não funcionais

- **RNF-01 (Desempenho):** todo aviso da Pluggy é respondido em até 5 segundos (a Pluggy considera falha a partir de 10 s), com meta de 1 s no p95.
- **RNF-02 (Segurança):** um usuário nunca vê, liga, confirma nem desconecta dados de outro; um código de outro usuário responde como inexistente (atende AQ-02).
- **RNF-03 (Segurança):** as credenciais da Pluggy e o segredo dos avisos ficam só nas variáveis de ambiente do servidor; o repositório não tem nenhum valor real.
- **RNF-04 (Privacidade/LGPD):** desconectar apaga do CashMe e da Pluggy os dados bancários vindos da conexão.
- **RNF-05 (Compatibilidade):** as versões atuais do web e do iOS continuam funcionando sem atualizar; a feature só acrescenta (atende AQ-03).
- **RNF-06 (Confiabilidade):** um aviso que falhar no processamento é tentado de novo depois, sem depender de a Pluggy reenviar.

## 7. Entidades principais

- **Conexão bancária:** a autorização de um usuário para um banco pelo Open Finance. Tem o banco, o status, a data da última atualização e a mensagem de erro, se houver. Pertence a um usuário.
- **Conta do banco:** uma conta corrente, poupança ou cartão de crédito que veio de uma conexão. Tem nome, tipo, número final e saldo informado pelo banco. Pode estar ligada a uma **conta** ou a um **cartão** do CashMe.
- **Transação do banco:** um movimento informado pelo banco numa conta do banco. Tem data, descrição, valor, direção (entrada ou saída), situação no banco (pendente ou lançada) e situação na revisão (pendente de revisão, confirmada, ignorada, não importável). Quando confirmada, aponta para o **lançamento** realizado que gerou.
- **Aviso da Pluggy:** uma notificação recebida, com o tipo, a conexão a que se refere e a situação do processamento (a processar, processado, falhou).

## 8. Casos de borda e erros

- O aviso da Pluggy chega antes de a janela devolver o controle ao CashMe (RF-04): a conexão é criada pelo aviso e o registro feito pela janela depois não duplica.
- A janela devolve uma conexão que a Pluggy diz ser de outro usuário: responde como inexistente e nada é criado.
- Uma transação de débito chega com valor negativo e outra com valor positivo: em contas correntes e poupança, a direção vem do tipo (débito = saída, crédito = entrada) e o valor é sempre positivo no CashMe.
- No cartão do banco, valor positivo é compra; valor negativo é pagamento de fatura ou estorno e fica "não importável".
- A conta ligada é trocada depois de algumas confirmações: os lançamentos já criados ficam onde estão; as próximas confirmações vão para a nova ligação.
- Uma transação confirmada é removida ou alterada pelo banco depois: o lançamento fica como está (o usuário pode editar ou excluir o lançamento pelo CashMe).
- Uma conta do CashMe ligada é arquivada: as transações dela continuam na lista, mas não podem ser confirmadas até uma nova ligação.
- A Pluggy fica fora do ar: conectar mostra "Open Finance indisponível no momento.", e os avisos com falha são tentados de novo depois (RNF-06).
- Mensagens para o usuário: "Esta transação já foi confirmada.", "Ligue esta conta a uma conta ou cartão do CashMe antes de confirmar.", "Transação anterior ao saldo inicial da conta.", "Aguarde o banco lançar esta transação em definitivo.", "Pagamentos de fatura e estornos não são importados."

## 9. Fora do escopo

- Telas no iOS (só o web nesta entrega; o iOS ganha a feature numa spec própria).
- Casar automaticamente uma transação do banco com um lançamento previsto (por exemplo, de uma recorrência). Nesta entrega o usuário confirma o previsto pelo caminho de hoje ou ignora a transação.
- Confirmação automática, sem revisão.
- Pedir uma atualização manual ao banco ("atualizar agora"); a Pluggy atualiza as conexões sozinha.
- Pagamentos, PIX e qualquer outro produto da Pluggy além de contas e transações.
- Categorias da Pluggy (exigem plano pago) e criação de tags a partir delas.
- Investimentos, empréstimos e identidade do titular.
- Atualizar o saldo inicial da conta do CashMe a partir do saldo do banco.

## 10. Premissas e dependências

- **Premissa:** o CashMe tem uma aplicação na Pluggy, e o dono do projeto coloca as credenciais dela nas variáveis de ambiente do servidor no Railway. Ninguém mais manipula as credenciais.
- **Premissa:** o identificador do usuário do CashMe é o que a Pluggy guarda em cada conexão; nenhum dado pessoal (nome, e-mail, CPF) é enviado à Pluggy pelo CashMe.
- **Premissa:** a Pluggy entrega até 12 meses de transações numa conexão nova.
- **Dependência:** Pluggy (API, janela de conexão e avisos). Conectar bancos reais em produção depende do contrato da aplicação na Pluggy; até lá, só os bancos de teste da Pluggy.
- **Dependência:** o aviso da Pluggy precisa ser cadastrado no painel da Pluggy apontando para a API em produção, com o segredo combinado (passo manual do dono do projeto).
- **Dependência:** o web ganha a tela "Bancos conectados" e a revisão das transações.

## 11. Pontos em aberto

As respostas propostas abaixo já foram usadas no plano e nas tarefas. Se alguma mudar, a spec muda primeiro.

- [ ] [PRECISA ESCLARECER: o que fazer com as transações que chegam? **Proposta:** revisão antes de virar lançamento (US-04). Alternativas: só mostrar, sem virar lançamento; ou virar lançamento realizado automaticamente, com risco de duplicar o que o usuário já lançou ou que uma recorrência já prevê.]
- [ ] [PRECISA ESCLARECER: os bancos de teste da Pluggy aparecem em produção? **Proposta:** sim enquanto a aplicação na Pluggy não tiver contrato de produção, controlado por uma configuração do servidor, sem novo deploy do web.]
- [ ] [PRECISA ESCLARECER: as transações anteriores à ligação entram na revisão? **Proposta:** entram todas a partir do saldo inicial da conta ligada (AC 6 da US-04), para que o usuário possa reconstruir o mês corrente.]
