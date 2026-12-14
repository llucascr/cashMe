# Especificação: Dinheiro em BigDecimal no backend

**ID:** 001-dinheiro-bigdecimal
**Status:** Implementada
**Autor:** Lucas (pedido) · Claude (redação)
**Criada em:** 2026-12-13
**Última atualização:** 2026-12-14

> **Regra de ouro:** esta spec descreve **O QUÊ** e **POR QUÊ**, nunca **COMO**.
> Por ser uma refatoração pedida pela constitution (princípio I), ela cita o tipo de dado e o contrato da API, mas deixa a técnica para o `plan.md`.

---

## 1. Contexto e problema

Hoje todo valor em dinheiro do backend é um número inteiro de centavos: nas entidades, nos DTOs, nas respostas da API (campos `...Cents`) e no banco (`bigint`). São cerca de 26 arquivos no backend, 7 colunas no banco e mais de 400 referências no web e no iOS.

O dono do projeto não quer centavos inteiros como representação de dinheiro: o valor deve ser um decimal em reais, que é como o domínio fala e como a constitution passou a exigir (princípio I). Enquanto isso não muda, cada regra nova (como a "meta por tag") nasce em centavos e aumenta o trabalho de trocar depois.

## 2. Objetivo

Todo valor em dinheiro dentro do backend (regras, entidades e banco) passa a ser um decimal em reais, com duas casas, **sem mudar nenhum resultado de cálculo** e **sem mudar o contrato da API**: os mesmos lançamentos produzem os mesmos saldos, faturas, parcelas e diário disponível de antes, e o web e o iOS continuam recebendo e enviando centavos inteiros nos campos `...Cents`.

### Métricas de sucesso

- [x] Nenhuma entidade, regra ou coluna de dinheiro guarda centavos inteiros. Centavos só existem nos DTOs da API e na conversão de entrada e saída.
- [x] O contrato OpenAPI (`/v3/api-docs`) fica idêntico ao de antes.
- [x] Todos os testes que já existem passam, com os valores esperados reescritos em reais e iguais aos de antes.
- [ ] Os dados de produção (Railway) continuam com os mesmos valores depois da migração: a soma de cada coluna em reais é igual à soma antiga ÷ 100. (Conferido num banco local com dados em 2026-12-14; em produção, conferir depois do deploy.)

## 3. Usuários / atores

| Ator | Descrição | O que precisa |
|------|-----------|---------------|
| Usuário do app | quem usa o web ou o iOS | ver os mesmos valores de antes, sem perder dados |
| Dono do projeto | quem mantém o backend | dinheiro representado como decimal em reais em todo o código |
| Web e iOS | clientes da API | continuar funcionando sem nenhuma mudança |

## 4. Histórias de usuário

### US-01: Regras de cálculo em decimal (P1)

**Como** dono do projeto, **quero** que as regras de cálculo usem decimal em reais, **para** que o código fale a língua do domínio.

**Critérios de aceite:**

1. **Dado** uma compra de R$ 100,00 em 3 parcelas, **quando** ela é criada, **então** as parcelas são R$ 33,34, R$ 33,33 e R$ 33,33 (a primeira leva os centavos que sobram, como hoje).
2. **Dado** o cenário do `ApiFlowTest` (relógio em 06/12/2026), **quando** a tela Hoje é consultada, **então** saldo de hoje, fim do mês, diário disponível e quanto ainda dá para gastar hoje têm os mesmos valores de antes, em reais.
3. **Dado** um diário disponível que não divide exato, **quando** ele é calculado, **então** o arredondamento é para baixo no centavo, como o `floorDiv` de hoje (ex.: R$ 100,00 em 3 dias = R$ 33,33).

### US-02: Banco em decimal sem perder dados (P1)

**Como** usuário, **quero** que meus lançamentos, contas, cartões e metas continuem com os mesmos valores depois da troca, **para** não perder nada.

**Critérios de aceite:**

1. **Dado** um lançamento de 1290 centavos no banco, **quando** a migração roda, **então** ele passa a valer R$ 12,90.
2. **Dado** as regras do banco de hoje (valor maior que zero, limite e metas maiores ou iguais a zero), **quando** a migração termina, **então** elas continuam valendo.

### US-03: Contrato da API sem mudança (P1)

**Como** cliente da API (web e iOS), **quero** continuar enviando e recebendo centavos inteiros nos mesmos campos, **para** não precisar mudar nada.

**Critérios de aceite:**

1. **Dado** um lançamento de R$ 12,90, **quando** a API o devolve, **então** o JSON traz `"amountCents": 1290`, como hoje.
2. **Dado** uma requisição com `"amountCents": 1290`, **quando** ela é salva, **então** o valor guardado é R$ 12,90.
3. **Dado** o contrato OpenAPI de antes, **quando** a mudança termina, **então** o contrato novo é idêntico.

### US-04: Importação de planilha em decimal (P2)

**Como** usuário, **quero** que a importação de planilha leia os valores em reais, **para** que a prévia e o que é criado batam com a planilha como hoje.

**Critérios de aceite:**

1. **Dado** as planilhas do `SpreadsheetParserTest` e do `ImportFlowTest`, **quando** a importação roda, **então** a prévia e os lançamentos criados têm os mesmos valores de antes, em reais.

## 5. Requisitos funcionais

- **RF-01:** Todo valor em dinheiro DEVE ser um decimal em reais com duas casas em entidades, regras e banco.
- **RF-02:** Os resultados de todos os cálculos (saldo projetado, faturas, parcelas, recorrências, diário disponível, resumo do mês, importação) NÃO DEVEM mudar.
- **RF-03:** Toda divisão DEVE declarar o arredondamento e manter para onde vão os centavos que sobram (parcelas: a primeira; diário: para baixo).
- **RF-04:** A migração do banco DEVE converter os dados existentes sem perda e manter as restrições de hoje.
- **RF-05:** O contrato da API NÃO DEVE mudar: os campos `...Cents` continuam em centavos inteiros, e a conversão entre centavos e reais acontece só na entrada e na saída da API.
- **RF-06:** Centavos inteiros só PODEM aparecer nos DTOs da API e dentro de um cálculo que precise deles, sem chegar a entidade, regra de negócio ou banco.

## 6. Requisitos não funcionais

- **RNF-01 (Compatibilidade):** o web e o iOS que estão publicados hoje continuam funcionando, sem atualizar.
- **RNF-02 (Desempenho):** a projeção de 12 meses e a tela Hoje não ficam perceptivelmente mais lentas.
- **RNF-03 (Dados):** a migração em produção é reversível por uma nova migração, sem perda.
- Segurança, acessibilidade e privacidade: não se aplica.

## 7. Entidades principais

- **Lançamento:** valor.
- **Compra parcelada:** valor total.
- **Recorrência:** valor.
- **Conta:** saldo inicial e meta (caixinha).
- **Cartão:** limite.
- **Plano do mês:** meta de sobra.
- **Projeção, tela Hoje, resumo do mês e prévia da importação:** valores calculados, só nas respostas.

## 8. Casos de borda e erros

- Divisão de parcelas que não fecha (R$ 100,00 / 3): a primeira parcela leva o centavo que sobra.
- Diário disponível negativo (fim do mês abaixo da meta): continua arredondando para baixo, como hoje.
- Centavos negativos na entrada, onde hoje são aceitos (saldo inicial, valores da importação de economias): continuam aceitos e viram reais negativos.
- Planilha com valor de três casas: arredonda para o centavo como hoje (meia para cima).

## 9. Fora do escopo

- Outras moedas além do real (o campo `currency` do usuário continua só informativo).
- Mudar o contrato da API, o web ou o iOS (fica para uma spec futura, se for desejado).
- Mudar qualquer regra de cálculo ou layout de tela.
- Testcontainers ou outras mudanças na infraestrutura de testes.

## 10. Premissas e dependências

- **Premissa:** os valores atuais estão certos e são a referência (testes atuais e dados de produção).
- **Dependência:** constitution com o princípio I novo (PR #41).
- **Premissa:** como o contrato não muda, o web e o iOS não fazem parte desta entrega.

## 11. Pontos em aberto

Resolvidos com o usuário em 2026-12-13:

- [x] **Contrato da API.** Não muda: os campos continuam `...Cents`, em centavos inteiros. O `BigDecimal` fica no Java e no banco, e a conversão acontece nos DTOs. O web e o iOS não mudam.
- [x] **Banco.** As colunas de dinheiro passam a guardar decimal em reais. Nome e tipo exatos ficam para o plano.
- [x] **Constitution.** O princípio I ganha a exceção do contrato: `long` em centavos é permitido nos DTOs da API.

---

## Checklist de revisão

- [x] Não há detalhe de implementação além do que a refatoração exige (tipo de dado e contrato)
- [x] Todo requisito é testável e não ambíguo
- [x] Toda história tem critérios de aceite, com valores concretos
- [x] As métricas de sucesso são mensuráveis
- [x] O que está fora do escopo foi declarado
- [x] Não restou nenhum `[PRECISA ESCLARECER]` (ou todos foram aceitos como risco)
- [x] Foi revisada por alguém de negócio/produto (aprovada pelo usuário em 2026-12-13)
