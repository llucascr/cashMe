# Especificação: Conexão com bancos por Open Finance (Pluggy)

**ID:** 002-open-finance-pluggy
**Status:** Aprovada
**Autor:** Lucas (pedido) · Claude (redação)
**Criada em:** 2026-12-16
**Última atualização:** 2026-12-16 (ajustes da implementação: RF-11 e casos de borda da economia)

> **Regra de ouro:** esta spec descreve **O QUÊ** e **POR QUÊ**, nunca **COMO**.
> O agregador de Open Finance escolhido pelo dono do projeto (Pluggy) é citado por ser uma dependência externa de negócio; a técnica fica no `plan.md`.

---

## 1. Contexto e problema

Hoje tudo o que o CashMe sabe sobre o dinheiro do usuário foi digitado à mão ou veio de uma planilha importada. Isso dá trabalho, atrasa (o saldo de hoje só fica certo depois que o usuário lança o que gastou) e abre espaço para erro e esquecimento.

O Open Finance Brasil permite que o usuário autorize o compartilhamento das suas contas, cartões e transações com o app. A Pluggy é um agregador que já fala com as instituições: o usuário escolhe o banco, se autentica e aprova o consentimento numa janela da própria Pluggy, e o CashMe passa a receber os dados.

Sem isso, o CashMe continua dependendo de digitação para cada lançamento realizado, e o saldo projetado fica tão bom quanto a disciplina do usuário.

## 2. Objetivo

O usuário conecta seus bancos e cartões pelo Open Finance e, **daquele dia em diante**, toda entrada, saída, compra no cartão, pagamento de fatura e economia que acontece no banco vira lançamento realizado no CashMe sozinha, sem digitar. **O que já está lançado no CashMe é a verdade:** a conexão nunca altera nem apaga um lançamento que existe; quando o banco informa algo que já está lançado, o CashMe só reconhece que é o mesmo e não cria outro.

### Métricas de sucesso

- [ ] Depois de conectar um banco (no ambiente de testes da Pluggy), uma compra feita no banco aparece como lançamento realizado no CashMe sem nenhuma ação do usuário.
- [ ] Nenhum lançamento que existia antes de uma sincronização tem valor, data, descrição, status ou conta alterados por ela (conferido nos testes com os casos da seção 4).
- [ ] Uma transação do banco que já estava lançada no CashMe não gera lançamento em dobro nos casos de teste da seção 4.
- [ ] Toda notificação da Pluggy é respondida em até 5 segundos, inclusive quando o processamento dela demora mais.
- [ ] As credenciais do CashMe na Pluggy nunca aparecem no web, no iOS, no repositório nem nos logs.

## 3. Usuários / atores

| Ator | Descrição | O que precisa |
|------|-----------|---------------|
| Usuário do app | pessoa que controla as próprias finanças no web | conectar o banco com segurança e parar de digitar o que já aconteceu |
| Pluggy | agregador de Open Finance | entregar contas e transações e avisar o CashMe quando algo muda |
| Rotina de processamento | processo automático da API | tratar os avisos da Pluggy e lançar as transações sem atrasar a resposta a ela |
| Dono do projeto | quem mantém e implanta o CashMe | configurar as credenciais da Pluggy só no servidor |

## 4. Histórias de usuário

Nos exemplos: usuário com fuso America/Sao_Paulo; hoje é 16/12/2026; o banco foi **conectado em 12/12/2026** (a data de corte); a conta "Nubank" do CashMe tem saldo inicial de R$ 1.000,00 em 01/12/2026; o cartão "Visa" do CashMe fecha no dia 3, vence no dia 15 e é pago pela conta "Nubank".

### US-01 — Conectar um banco (Prioridade: P1)

**Como** usuário, **quero** conectar meu banco pelo Open Finance de dentro do CashMe, **para** que o app passe a receber meus dados sem eu digitar.

**Critérios de aceite:**

1. **Dado** um usuário logado, **quando** ele pede para conectar um banco, **então** o CashMe abre a janela da Pluggy, autorizada só para aquele usuário e válida por no máximo 30 minutos.
2. **Dado** que o usuário escolheu o banco, se autenticou e aprovou o consentimento, **quando** a janela da Pluggy termina com sucesso, **então** a conexão aparece em "Bancos conectados" com o nome do banco, o status "Sincronizando" e a data de corte igual ao dia da conexão.
3. **Dado** que a janela da Pluggy termina com erro ou é fechada, **quando** o usuário volta ao CashMe, **então** nenhuma conexão é criada e ele vê "Não foi possível conectar o banco. Tente de novo."
4. **Dado** uma conexão criada pelo usuário A, **quando** o usuário B tenta registrá-la ou vê-la como sua, **então** ela não existe para B.
5. **Dado** que o servidor do CashMe está sem as credenciais da Pluggy, **quando** o usuário pede para conectar, **então** ele vê "Open Finance indisponível no momento." e nada é aberto.

### US-02 — Receber contas e transações automaticamente (Prioridade: P1)

**Como** usuário, **quero** que as contas, os cartões e as transações do banco conectado cheguem sozinhos ao CashMe, **para** ver os dados do banco sem pedir.

**Critérios de aceite:**

1. **Dado** uma conexão nova com a conta corrente "Conta Corrente ...1234" de saldo R$ 4.210,55 e o cartão "Visa ...9876", **quando** a Pluggy avisa que terminou de coletar, **então** os dois aparecem na conexão com nome, tipo e saldo (R$ 4.210,55 na conta).
2. **Dado** uma transação de débito de R$ 152,37 feita no banco em 13/12/2026 às 12:00 (horário de Brasília), **quando** ela chega, **então** é registrada como saída de R$ 152,37 em 13/12/2026.
3. **Dado** uma transação registrada pelo banco em 14/12/2026 às 02:30 UTC (23:30 de 13/12 em Brasília), **quando** ela chega, **então** a data dela no CashMe é 13/12/2026 (atende RN-01).
4. **Dado** que a Pluggy avisa duas vezes a mesma coisa, ou envia de novo uma transação que já chegou, **quando** o aviso é tratado, **então** a transação existe uma vez só.
5. **Dado** qualquer aviso da Pluggy, **quando** ele chega, **então** o CashMe responde em até 5 segundos, e o trabalho pesado acontece depois.
6. **Dado** um aviso que não traz o segredo combinado com a Pluggy, **quando** ele chega, **então** é recusado e nada muda.

### US-03 — Ligar as contas do banco às do CashMe (Prioridade: P1)

**Como** usuário, **quero** dizer uma vez a qual conta, cartão ou caixinha do CashMe corresponde cada conta do banco, **para** que os lançamentos automáticos caiam no lugar certo.

**Critérios de aceite:**

1. **Dado** a conta do banco "Conta Corrente ...1234", **quando** o usuário a liga à conta "Nubank" do CashMe, **então** as transações dela a partir da data de corte passam a ser lançadas na "Nubank".
2. **Dado** o cartão do banco "Visa ...9876", **quando** o usuário o liga ao cartão "Visa" do CashMe, **então** as compras dele a partir da data de corte passam a ser lançadas no "Visa".
3. **Dado** a poupança do banco "Poupança ...1234", **quando** o usuário a liga à reserva "Caixinha" do CashMe, **então** o dinheiro guardado nela passa a ser lançado como economia (atende RN-07).
4. **Dado** uma conta do banco ainda sem ligação, **quando** chegam transações dela, **então** elas esperam, sem virar lançamento; assim que a ligação é feita, as que são da data de corte em diante são lançadas.
5. **Dado** um cartão do banco, **quando** o usuário tenta ligá-lo a uma conta (ou uma conta do banco a um cartão), **então** vê "Ligue cartões a cartões e contas a contas." e nada muda.

### US-04 — Lançar automaticamente sem sobrescrever o que já existe (Prioridade: P1)

**Como** usuário, **quero** que toda movimentação do banco depois da conexão vire lançamento realizado sozinha, **para** não digitar mais nada, sem que o app mexa no que eu já lancei.

**Critérios de aceite** (saldo projetado da "Nubank" antes das transações abaixo: R$ 1.000,00 + entrada manual realizada de R$ 1.200,00 em 14/12 − saída manual realizada de R$ 45,00 em 14/12 − previsto "Netflix" de R$ 55,90 em 15/12 = R$ 2.099,10 em 16/12):

1. **Dado** um crédito de R$ 2.500,00 em 05/12/2026 na conta ligada, **quando** chega, **então** não vira lançamento, porque é anterior à data de corte (12/12/2026).
2. **Dado** um débito de R$ 152,37 em 13/12/2026 sem nada parecido lançado, **quando** chega, **então** é criada uma saída realizada de R$ 152,37 em 13/12/2026 na "Nubank", com a descrição do banco.
3. **Dado** um crédito de R$ 1.200,00 em 14/12/2026 e a entrada manual de R$ 1.200,00 em 14/12 que já existe, **quando** chega, **então** é reconhecido como o mesmo lançamento: nada é criado e a entrada manual fica exatamente como estava.
4. **Dado** um débito de R$ 55,90 em 16/12/2026 e o previsto "Netflix" de R$ 55,90 em 15/12, **quando** chega, **então** é reconhecido como o mesmo lançamento (diferença de até 3 dias): nada é criado e o previsto fica como estava, inclusive com a data e o status de previsto.
5. **Dado** um débito de R$ 40,00 em 14/12/2026 e a saída manual de R$ 45,00 em 14/12, **quando** chega, **então** é criada uma saída realizada de R$ 40,00 (valores diferentes são lançamentos diferentes) e a de R$ 45,00 fica como estava.
6. **Dado** os casos 1 a 5, **quando** o saldo projetado é consultado, **então** o saldo da "Nubank" em 16/12/2026 é R$ 2.099,10 − 152,37 − 40,00 = **R$ 1.906,73** (atende RN-02).
7. **Dado** duas compras diferentes de R$ 8,00 no mesmo dia no banco e uma só saída manual de R$ 8,00 naquele dia, **quando** chegam, **então** uma é reconhecida como a manual e a outra vira uma saída nova (um lançamento existente só é reconhecido uma vez).
8. **Dado** uma compra de R$ 300,00 em 13/12/2026 no cartão ligado, **quando** chega, **então** é criada uma compra realizada no "Visa" que cai na fatura de 2027-01, porque 13/12 é depois do fechamento do dia 3 (atende RN-03).
9. **Dado** uma parcela informada pelo banco (3 de 10, R$ 99,90) no cartão ligado e a parcela 3/10 de R$ 99,90 de um parcelamento que já está no CashMe na mesma fatura, **quando** chega, **então** é reconhecida como a mesma, e nada é criado.
10. **Dado** uma compra no cartão em 13/12/2026 parcelada pelo banco em 4 × R$ 50,00 sem nada lançado, **quando** a parcela 1 chega, **então** é criada uma compra de R$ 50,00 só para aquela parcela; as próximas parcelas serão lançadas quando o banco as informar.
11. **Dado** a fatura de 2026-12 do "Visa" aberta, com total de R$ 800,00 e vencimento em 15/12/2026, **quando** chega um débito de R$ 800,00 em 15/12/2026 na "Nubank", **então** ele é lançado como pagamento daquela fatura: a fatura fica paga e sai da projeção, sem saída em dobro (atende RN-04).
12. **Dado** que a fatura do caso 11 já tinha sido paga no CashMe, **quando** chega o mesmo débito, **então** é reconhecido como o pagamento existente, e nada é criado.
13. **Dado** um débito de R$ 500,00 em 14/12/2026 na conta corrente ligada à "Nubank" e um crédito de R$ 500,00 em 14/12/2026 na poupança ligada à "Caixinha", **quando** os dois chegam, **então** é criada uma só transferência realizada de R$ 500,00 da "Nubank" para a "Caixinha", e o saldo projetado cai R$ 500,00 (atende RN-07).
14. **Dado** um pagamento ou um estorno no cartão do banco (valor negativo no cartão), **quando** chega, **então** não vira lançamento no cartão: o pagamento já é lançado pelo lado da conta (caso 11), e o estorno aparece em "Precisa de atenção" para o usuário decidir.
15. **Dado** uma transação "pendente" no banco (ainda não lançada em definitivo), **quando** chega, **então** espera; ela só vira lançamento quando o banco a lançar em definitivo.
16. **Dado** um lançamento criado pela conexão que o usuário editou ou excluiu, **quando** o banco envia de novo a mesma transação, **então** o lançamento editado fica como o usuário deixou, e o excluído não é recriado.
17. **Dado** uma transação já lançada pela conexão que o banco depois altera ou remove, **quando** a Pluggy avisa, **então** o lançamento no CashMe fica como está.

### US-05 — Acompanhar e desconectar (Prioridade: P2)

**Como** usuário, **quero** ver o estado de cada banco conectado, o que foi lançado e o que precisa de atenção, e poder desconectar, **para** confiar nos números e controlar o que compartilho.

**Critérios de aceite:**

1. **Dado** uma conexão em dia, **quando** o usuário abre "Bancos conectados", **então** vê o status "Em dia", a data e hora da última atualização e a data de corte.
2. **Dado** os casos da US-04, **quando** o usuário abre o histórico da conta do banco, **então** vê cada transação com o resultado: "Lançada", "Já estava lançada", "Antes da conexão", "Aguardando o banco", "Aguardando ligação" ou "Precisa de atenção".
3. **Dado** que o consentimento expirou ou o banco pediu nova autenticação, **quando** a Pluggy avisa, **então** a conexão mostra "Precisa reconectar" e o usuário reconecta pela mesma janela da Pluggy, sem criar uma conexão nova e sem mudar a data de corte.
4. **Dado** uma conexão que gerou 3 lançamentos, **quando** o usuário desconecta, **então** a conexão, as contas e as transações vindas dela somem do CashMe e da Pluggy, e os 3 lançamentos continuam (atende RNF-04).

## 5. Requisitos funcionais

> Nos cartões, a spec `006-fatura-igual-ao-banco` vale mais que RF-09 a RF-12, RF-15, RF-16 e RF-19: a fatura segue o banco.

- **RF-01:** O sistema DEVE abrir a janela de conexão da Pluggy com uma autorização temporária (até 30 minutos) gerada no servidor e vinculada ao usuário logado.
- **RF-02:** O sistema NÃO DEVE entregar ao web, ao iOS ou aos logs as credenciais do CashMe na Pluggy nem guardar a autorização temporária.
- **RF-03:** O sistema DEVE registrar a conexão quando a janela da Pluggy termina com sucesso, conferindo com a Pluggy que ela pertence àquele usuário, e DEVE registrá-la também quando o aviso da Pluggy chega antes, usando o usuário que a Pluggy informa.
- **RF-04:** O sistema DEVE guardar a data de corte de cada conexão: o dia em que ela foi registrada, no fuso do usuário. Reconectar não muda a data de corte.
- **RF-05:** O sistema DEVE receber os avisos da Pluggy, responder em até 5 segundos, processá-los depois da resposta e tratar cada aviso uma vez só, mesmo que a Pluggy o reenvie.
- **RF-06:** O sistema DEVE recusar um aviso que não traga o segredo combinado com a Pluggy ou que venha de outra aplicação da Pluggy.
- **RF-07:** O sistema DEVE guardar as contas, os cartões e as transações de cada conexão sem duplicar, convertendo a data para o dia no fuso do usuário (atende RN-01), o valor para reais com duas casas e a direção (entrada ou saída) a partir do tipo da transação.
- **RF-08:** O sistema DEVE permitir ligar cada conta do banco a uma conta ou reserva do CashMe e cada cartão do banco a um cartão do CashMe.
- **RF-09:** O sistema DEVE transformar em lançamento realizado, sem ação do usuário, cada transação lançada em definitivo pelo banco, com data igual ou posterior à data de corte, de uma conta do banco ligada (atende RN-02).
- **RF-10:** O sistema NÃO DEVE alterar nem apagar nenhum lançamento que já existe no CashMe por causa da conexão.
- **RF-11:** Antes de criar um lançamento, o sistema DEVE procurar um lançamento existente que seja o mesmo: na mesma conta ligada, mesmo tipo (entrada, saída ou transferência; uma transferência que sai da conta vale como saída e uma que chega vale como entrada), mesmo valor e data a até 3 dias de distância, previsto ou realizado; no cartão ligado, mesmo valor e mesma fatura. Encontrando, DEVE só registrar que são o mesmo, sem criar nada. Um lançamento existente só pode ser reconhecido para uma transação.
- **RF-12:** Uma compra no cartão ligado DEVE virar compra realizada no cartão, que segue a regra de fatura (atende RN-03); uma parcela informada pelo banco vira uma compra do valor da parcela.
- **RF-13:** Um débito na conta de pagamento de um cartão ligado, com o valor igual ao total de uma fatura não paga daquele cartão e a até 5 dias do vencimento dela, DEVE virar o pagamento daquela fatura (atende RN-04).
- **RF-14:** Um débito numa conta ligada e um crédito de mesmo valor no mesmo dia numa reserva ligada, do mesmo usuário, DEVEM virar uma só transferência realizada (atende RN-07).
- **RF-15:** O sistema NÃO DEVE lançar transações anteriores à data de corte, transações pendentes no banco, transações de contas do banco sem ligação, nem pagamentos e estornos do lado do cartão. Estornos ficam em "Precisa de atenção".
- **RF-16:** O sistema NÃO DEVE criar de novo um lançamento que a conexão já criou, mesmo que o usuário o tenha editado ou excluído.
- **RF-17:** O sistema DEVE mostrar o status de cada conexão (Sincronizando, Em dia, Precisa reconectar, Erro), a data da última atualização, a data de corte e o resultado de cada transação.
- **RF-18:** O sistema DEVE permitir reconectar uma conexão que precisa de nova autenticação, sem criar outra.
- **RF-19:** O sistema DEVE permitir desconectar: a conexão é removida da Pluggy e do CashMe junto com as contas e as transações vindas dela; os lançamentos já criados ficam.

## 6. Requisitos não funcionais

- **RNF-01 (Desempenho):** todo aviso da Pluggy é respondido em até 5 segundos (a Pluggy considera falha a partir de 10 s), com meta de 1 s no p95.
- **RNF-02 (Segurança):** um usuário nunca vê, liga nem desconecta dados de outro, e um lançamento automático nunca cai em conta, cartão ou fatura de outro usuário; um código de outro usuário responde como inexistente (atende AQ-02).
- **RNF-03 (Segurança):** as credenciais da Pluggy e o segredo dos avisos ficam só nas variáveis de ambiente do servidor; o repositório não tem nenhum valor real.
- **RNF-04 (Privacidade/LGPD):** desconectar apaga do CashMe e da Pluggy os dados bancários vindos da conexão.
- **RNF-05 (Compatibilidade):** as versões atuais do web e do iOS continuam funcionando sem atualizar (atende AQ-03).
- **RNF-06 (Confiabilidade):** um aviso que falhar no processamento é tentado de novo depois, sem depender de a Pluggy reenviar, e o reprocessamento não cria lançamento em dobro.

## 7. Entidades principais

- **Conexão bancária:** a autorização de um usuário para um banco pelo Open Finance. Tem o banco, o status, a data de corte, a data da última atualização e a mensagem de erro, se houver.
- **Conta do banco:** conta corrente, poupança ou cartão de crédito vindo de uma conexão. Tem nome, tipo, número final e saldo informado pelo banco. Pode estar ligada a uma **conta**, **reserva** ou **cartão** do CashMe.
- **Transação do banco:** um movimento informado pelo banco. Tem data, descrição, valor, direção, situação no banco (pendente ou lançada) e resultado no CashMe (lançada, já estava lançada, antes da conexão, aguardando o banco, aguardando ligação, precisa de atenção). Quando lançada ou reconhecida, aponta para o **lançamento** correspondente.
- **Aviso da Pluggy:** uma notificação recebida, com o tipo, a conexão a que se refere e a situação do processamento.

## 8. Casos de borda e erros

- O aviso da Pluggy chega antes de a janela devolver o controle ao CashMe: a conexão é criada pelo aviso, com a data de corte do dia, e o registro feito pela janela depois não duplica.
- Transações de antes da data de corte chegam (a Pluggy manda até 12 meses de histórico): ficam como "Antes da conexão" e nunca viram lançamento, mesmo que o usuário mude a ligação depois.
- A ligação é feita dias depois da conexão: as transações desde a data de corte que estavam esperando são lançadas naquele momento, com as mesmas regras de reconhecimento.
- A ligação é trocada para outra conta: o que já foi lançado fica onde está; só as transações que ainda esperavam vão para a nova ligação.
- Em conta corrente e poupança, a direção vem do tipo da transação (débito = saída, crédito = entrada) e o valor é sempre positivo no CashMe; no cartão, valor positivo é compra e negativo é pagamento ou estorno.
- Parcela de uma compra feita antes da data de corte: a compra original é anterior à conexão, então a parcela não é lançada; considera-se que o parcelamento já está no CashMe, se o usuário o lançou.
- Um pagamento de fatura com valor diferente do total da fatura (pagamento parcial ou de outro valor) não é reconhecido como pagamento e vira uma saída comum; o usuário corrige pelo caminho de hoje.
- Só um lado de uma economia aparece (por exemplo, a poupança não está conectada): vira saída comum na conta ligada.
- Os dois lados de uma economia aparecem, mas uma das duas contas do banco ainda não está ligada: o lado da conta ligada espera ("Aguardando ligação") até a outra ser ligada, para virar uma transferência só. Sem isso, ligar as contas uma de cada vez lançaria uma saída e uma entrada soltas.
- O usuário já tinha lançado a economia como transferência e só a conta corrente está conectada: o débito é reconhecido como aquela transferência, e nada é criado.
- A conta do CashMe ligada é arquivada: as transações seguintes ficam "Aguardando ligação".
- A Pluggy fica fora do ar: conectar mostra "Open Finance indisponível no momento."; os avisos com falha são tentados de novo depois.
- Mensagens para o usuário: "Ligue cartões a cartões e contas a contas.", "Esta conta do CashMe não pode receber lançamentos do banco." (conta arquivada), "Não foi possível conectar o banco. Tente de novo.", "Open Finance indisponível no momento."

## 9. Fora do escopo

- Telas no iOS (só o web nesta entrega; o iOS ganha a feature numa spec própria).
- Lançar transações anteriores à data de corte, em qualquer situação.
- Confirmar ou mudar um previsto a partir do banco (o previsto reconhecido fica como está; o usuário o confirma pelo caminho de hoje).
- Desfazer em lote o que a conexão lançou.
- Pedir uma atualização manual ao banco ("atualizar agora"); a Pluggy atualiza as conexões sozinha.
- Pagamentos, PIX e outros produtos da Pluggy além de contas e transações; categorias da Pluggy; investimentos.
- Atualizar o saldo inicial da conta do CashMe a partir do saldo do banco.

## 10. Premissas e dependências

- **Premissa:** o CashMe tem uma aplicação na Pluggy, e o dono do projeto coloca as credenciais dela nas variáveis de ambiente do servidor no Railway.
- **Premissa:** o identificador do usuário do CashMe é o que a Pluggy guarda em cada conexão; nenhum dado pessoal (nome, e-mail, CPF) é enviado à Pluggy pelo CashMe.
- **Dependência:** Pluggy (API, janela de conexão e avisos). Bancos reais dependem do plano da aplicação na Pluggy (trial, contrato ou o conector Meu Pluggy); os bancos de teste ("Pluggy Bank") funcionam em qualquer plano.
- **Dependência:** o aviso da Pluggy precisa ser cadastrado no painel da Pluggy apontando para a API em produção, com o segredo combinado (passo manual do dono do projeto).
- **Dependência:** o web ganha a tela "Bancos conectados", a ligação das contas e o histórico.

## 11. Pontos em aberto

- [x] O que fazer com as transações que chegam? **Resposta do Lucas (2026-12-16):** viram lançamento realizado automaticamente, toda entrada, saída, cartão e economia, daqui para frente; nada que já está lançado é sobrescrito, porque o que está lançado é a verdade (US-04, RF-09 a RF-16).
- [x] As transações anteriores entram? **Resposta do Lucas (2026-12-16):** só as de depois. Regra: data igual ou posterior ao dia da conexão (data de corte, RF-04).
- [x] Os bancos de teste da Pluggy aparecem em produção? **Resposta do Lucas (2026-12-16):** não; uma configuração do servidor liga os bancos de teste só no ambiente local, e em produção ela fica desligada.
- [x] As tolerâncias do reconhecimento estão boas? **Resposta do Lucas (2026-12-16):** sim: até 3 dias de diferença entre a data do banco e a do lançamento existente (RF-11) e até 5 dias do vencimento para o pagamento de fatura (RF-13).
