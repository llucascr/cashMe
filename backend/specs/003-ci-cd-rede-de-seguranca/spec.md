# Especificação: CI/CD do backend e rede de segurança de testes

**ID:** 003-ci-cd-rede-de-seguranca
**Status:** Aprovada
**Autor:** Lucas (pedido) · Claude (redação)
**Criada em:** 2026-12-18
**Última atualização:** 2026-12-22 (plano: US-04.3 alinhada ao ADR-0001; US-04.6 testa as próprias regras)

> **Regra de ouro:** esta spec descreve **O QUÊ** e **POR QUÊ**, nunca **COMO**.
> O GitHub (onde o código e os pull requests vivem) e o Railway (onde a API roda) são citados por serem dependências externas que já existem; a técnica fica no `plan.md`.

---

## 1. Contexto e problema

Boa parte do backend é escrita por IA, e as próximas mudanças também serão. Hoje nada verifica uma mudança antes de ela chegar à produção: os testes só rodam quando alguém lembra de rodá-los na própria máquina, e o Railway publica a API a cada mudança na `main` sem esperar teste nenhum.

Os erros que mais preocupam são de dois tipos: a IA mexe numa conta e um valor muda sem ninguém perceber (o diário disponível, o saldo de um dia, um horizonte de recorrência), ou a IA ignora uma regra da casa (dinheiro em ponto flutuante, "hoje" sem o relógio da aplicação, camadas misturadas) num ponto onde o resultado ainda parece certo. Os testes atuais cobrem só parte das regras de cálculo, e as regras de código (CS-03 a CS-06) não são verificadas por nada.

Se nada for feito, um erro desses só aparece quando o usuário vê um número errado na tela.

## 2. Objetivo

Toda mudança no backend é testada sozinha antes de entrar na `main` e antes de chegar à produção, e os testes passam a proteger as regras de cálculo que ainda não têm cobertura e as principais regras de código da casa.

### Métricas de sucesso

- [ ] Um pull request que muda o backend mostra, sem ação de ninguém, se os testes passaram, em até 10 minutos.
- [ ] Uma versão com algum teste falhando não é publicada no Railway (conferido com um commit de teste que quebra um teste de propósito).
- [ ] Os quatro cenários de cálculo da US-03 têm testes que passam com o código atual.
- [ ] Cada regra de código da US-04 falha quando é violada de propósito, apontando a regra e o lugar (conferido por um teste com exemplos que quebram cada regra, US-04.6).

## 3. Usuários / atores

| Ator | Descrição | O que precisa |
|------|-----------|---------------|
| Dono do projeto | quem revisa e aprova as mudanças, muitas escritas por IA | saber, antes de aprovar, se a mudança quebrou alguma regra |
| IA que escreve código | Claude e outras ferramentas que abrem mudanças no backend | um sinal claro e rápido de que algo saiu errado, com a regra e o lugar |
| Usuário do app | pessoa que usa o CashMe no web ou no iOS | nunca receber uma versão da API com conta errada |
| Railway | onde a API roda | só publicar versões verificadas |

## 4. Histórias de usuário

Nos exemplos de cálculo: usuário com fuso America/Sao_Paulo; hoje é 06/12/2026 (são 26 dias até o fim do mês contando hoje); a conta "Corrente" é do tipo corrente; o cartão "Visa" fecha no dia 3, vence no dia 10 e é pago pela "Corrente".

### US-01 — Testar toda mudança do backend (Prioridade: P1)

**Como** dono do projeto, **quero** que os testes do backend rodem sozinhos a cada pull request e a cada mudança na `main`, **para** saber se a mudança quebrou algo antes de aprovar.

**Critérios de aceite:**

1. **Dado** um pull request que muda algo no backend, **quando** ele é aberto ou recebe um commit novo, **então** todos os testes do backend rodam e o resultado (passou ou falhou) aparece no pull request.
2. **Dado** um pull request que muda só o web ou o iOS, **quando** ele é aberto, **então** os testes do backend não rodam.
3. **Dado** um teste que falhou, **quando** o dono abre o resultado, **então** ele vê qual teste falhou e por quê, sem precisar rodar nada na própria máquina.
4. **Dado** dois commits seguidos no mesmo pull request, **quando** o segundo chega, **então** a verificação do primeiro é cancelada e só a do segundo vale.
5. **Dado** um pull request com a verificação do backend falhando, **quando** alguém tenta juntá-lo à `main`, **então** o GitHub não deixa.

### US-02 — Só publicar o que passou nos testes (Prioridade: P1)

**Como** dono do projeto, **quero** que o Railway só publique a API depois que os testes daquela versão passarem, **para** que nenhum usuário receba uma versão quebrada.

**Critérios de aceite:**

1. **Dado** uma mudança na `main` com todos os testes passando, **quando** a verificação termina, **então** o Railway publica a nova versão como hoje.
2. **Dado** uma mudança na `main` com algum teste falhando, **quando** a verificação termina, **então** o Railway não publica, e a versão que estava no ar continua no ar.
3. **Dado** uma mudança na `main` que não toca o backend, **quando** ela chega, **então** nada muda na API (como hoje).

### US-03 — Proteger as regras de cálculo sem cobertura (Prioridade: P1)

**Como** dono do projeto, **quero** testes com valores calculados à mão para as regras de cálculo que ainda não estão cobertas, **para** que uma conta alterada sem querer quebre o teste.

**Critérios de aceite:**

1. **Diário arredondado para baixo e gasto de hoje no cartão (RN-08).** **Dado** a "Corrente" com saldo inicial de R$ 1.300,00 em 06/12/2026, uma saída de R$ 30,00 nela hoje, uma compra de R$ 20,00 no "Visa" hoje e meta de sobra de R$ 200,00 em dezembro, **quando** o usuário abre a tela Hoje, **então** o saldo de hoje é R$ 1.270,00, o saldo previsto no fim do mês é R$ 1.270,00 (a compra no cartão vai para a fatura de janeiro, RN-03), o diário disponível é R$ 42,30 ((1.270,00 + 30,00 − 200,00) ÷ 26 = 42,3076…, cortado para baixo e não arredondado para R$ 42,31), o gasto de hoje é R$ 50,00 e o que ainda dá para gastar hoje é −R$ 7,70.
2. **Saldo inicial vale a partir da data informada (RN-02).** **Dado** a "Corrente" com saldo inicial de R$ 500,00 em 01/12/2026, uma saída realizada de R$ 100,00 em 30/11/2026 e uma saída realizada de R$ 50,00 em 01/12/2026, **quando** o usuário vê o saldo de hoje, **então** ele é R$ 450,00 (a saída de 30/11 não conta).
3. **"Hoje" no fuso do usuário (RN-01).** **Dado** que o relógio marca 07/12/2026 01:30 UTC (06/12/2026 22:30 em Brasília), **quando** um usuário com fuso America/Sao_Paulo abre a tela Hoje, **então** hoje é 06/12/2026 e faltam 26 dias; **e quando** ele troca o fuso para UTC, **então** hoje é 07/12/2026 e faltam 25 dias.
4. **Horizonte da recorrência estendido todo dia (RN-06).** **Dado** uma saída mensal de R$ 100,00 que começa em 10/12/2026, criada hoje, com previstos até 31/12/2027 (13 ocorrências: 10/12/2026 a 10/12/2027), **quando** o relógio chega a 01/01/2027 e a rotina diária roda, **então** os previstos vão até 31/01/2028 e existem 14 ocorrências, a última em 10/01/2028.
5. **Dado** qualquer um dos cenários acima, **quando** ele roda com o código atual, **então** passa; se não passar, é um defeito encontrado no código atual, e a decisão de corrigir fica com o dono do projeto (seção 8).

### US-04 — Verificar as regras de código da casa (Prioridade: P2)

**Como** dono do projeto, **quero** que a verificação falhe quando o código quebra uma regra de código da casa, **para** pegar a IA saindo do padrão mesmo onde o resultado ainda parece certo.

**Critérios de aceite:**

1. **Dinheiro sem ponto flutuante (CS-05).** **Dado** um código novo do backend que guarda ou calcula dinheiro em ponto flutuante, **quando** a verificação roda, **então** ela falha e diz a regra e o lugar.
2. **"Hoje" só pelo relógio da aplicação (CS-06).** **Dado** um código novo que pega a data ou a hora atual sem o relógio da aplicação, **quando** a verificação roda, **então** ela falha e diz a regra e o lugar.
3. **As camadas não andam para trás (ADR-0001, CS-03).** **Dado** um service ou um repositório que depende de um controller, ou um repositório que depende de um service, **quando** a verificação roda, **então** ela falha e diz a regra e o lugar. (Controller falando direto com o repositório continua permitido num CRUD sem regra, como diz o ADR-0001.)
4. **Entidade não sai na resposta (CS-04).** **Dado** um controller que devolve uma entidade do banco em vez de um DTO, **quando** a verificação roda, **então** ela falha e diz a regra e o lugar.
5. **Dado** o código atual, **quando** a verificação roda, **então** passa. Se uma regra precisar de exceção, ela fica listada na própria verificação com o motivo; qualquer exceção nova precisa ser acrescentada ali, de forma visível na revisão.
6. **Dado** um exemplo de código que quebra cada regra acima, guardado só para isso fora do código da API, **quando** os testes rodam, **então** cada regra acusa o seu exemplo; assim uma regra que parou de pegar o que devia também quebra o teste.

## 5. Requisitos funcionais

- **RF-01:** O sistema DEVE rodar todos os testes do backend a cada pull request e a cada mudança na `main` que tocam o backend ou a própria verificação (US-01).
- **RF-02:** O sistema NÃO DEVE rodar a verificação do backend para mudanças que tocam só o web ou o iOS (US-01.2).
- **RF-03:** O sistema DEVE mostrar no pull request se a verificação passou e, quando falhar, deixar disponível o relatório dos testes que falharam (US-01.3).
- **RF-04:** O sistema DEVE cancelar a verificação anterior de um pull request quando chega um commit novo; na `main`, cada mudança é verificada até o fim (US-01.4).
- **RF-05:** A `main` DEVE exigir a verificação do backend passando, feita sobre a versão atual da `main`, para aceitar um pull request que toca o backend (US-01.5).
- **RF-06:** O Railway DEVE publicar a API só depois que a verificação daquela versão passar, e NÃO DEVE publicar quando ela falhar (US-02).
- **RF-07:** Os testes DEVEM cobrir os quatro cenários da US-03 com os valores dela (atende RN-01, RN-02, RN-03, RN-06, RN-08).
- **RF-08:** A verificação DEVE falhar quando o código quebra CS-03, CS-04, CS-05 ou CS-06, nos termos da US-04, e DEVE dizer a regra e o lugar.
- **RF-09:** As exceções às regras da US-04 DEVEM ficar listadas, cada uma com o motivo, na própria verificação.
- **RF-10:** A documentação DEVE dizer que a verificação existe e como o Railway depende dela: a seção de deploy do `README.md` da raiz, o `CLAUDE.md` do backend e a CS-01, que hoje diz que não há CI.

## 6. Requisitos não funcionais

- **RNF-01 (Desempenho):** uma verificação completa do backend termina em até 10 minutos.
- **RNF-02 (Segurança):** a verificação não precisa de nenhum segredo de produção (banco, JWT, Pluggy, Railway); usa só um banco descartável e valores de teste.
- **RNF-03 (Compatibilidade):** nada muda na API, no contrato OpenAPI, no web nem no iOS; o workflow do iOS continua igual.
- **RNF-04 (Confiabilidade):** os testes novos dão o mesmo resultado em qualquer dia e máquina (relógio parado, nada depende da data real).

## 7. Entidades principais

Não se aplica: a feature não cria nem muda conceito do domínio. Os cenários usam os termos do glossário (conta, cartão, fatura, recorrência, meta de sobra, diário disponível, hoje).

## 8. Casos de borda e erros

- **Um cenário da US-03 falha com o código atual:** é um defeito no código atual, não no teste (os valores foram conferidos à mão). O trabalho para, o defeito é mostrado ao dono do projeto, e a correção vira uma correção com teste (RP-01) ou uma feature própria, conforme ele decidir. O teste não é ajustado para bater com o código.
- **A verificação de código acha violações no código atual além das conhecidas:** cada uma é mostrada ao dono do projeto, que decide entre corrigir nesta feature ou listar como exceção com motivo.
- **O banco de testes não sobe:** a verificação falha (não passa por engano) e o motivo aparece no resultado.
- **Mudança só na documentação do backend:** roda a verificação mesmo assim; é barato e evita exceções no filtro.
- **O Railway perde a configuração de esperar a verificação:** a API volta a ser publicada sem esperar; por isso a configuração fica documentada no README (RF-10).

## 9. Fora do escopo

- Testes e verificação para o web (Angular); o iOS já tem o próprio workflow.
- Deploy feito pelo GitHub, ambiente de homologação ou aprovação manual antes de publicar.
- Meta de cobertura mínima de testes.
- Verificar CS-07 (isolamento por usuário) por regra de código; ele continua coberto pelo teste `usuarioNaoVeDadosDeOutro` e por revisão.
- Formatter, linter ou análise estática além das regras da US-04.
- Corrigir defeitos que os cenários da US-03 encontrarem (ver seção 8).

## 10. Premissas e dependências

- **Premissa:** os testes da US-03 descrevem comportamento que já existe, então passam desde o primeiro commit. O "falhar antes" da RP-10 é conferido de outro jeito: cada teste novo é conferido alterando o valor esperado (ou a regra) de propósito e vendo-o falhar.
- **Premissa:** o dono do projeto tem acesso de administrador ao repositório no GitHub e ao serviço `api` no Railway para as duas configurações fora do código (RF-05 e RF-06).
- **Dependência:** GitHub Actions (onde a verificação roda) e a opção do Railway de esperar a verificação do GitHub antes de publicar.
- **Dependência:** a CS-01 de `code-standards.md` muda (hoje diz "nem CI"); por ser documento da constitution, a mudança precisa da aprovação do dono e tem commit próprio.

## 11. Pontos em aberto

Nenhum.
