# Especificação: [NOME DA FEATURE]

**ID:** [###-nome-da-feature]
**Status:** Rascunho | Em revisão | Aprovada | Implementada
**Autor:** [nome]
**Criada em:** [AAAA-MM-DD]
**Última atualização:** [AAAA-MM-DD]

> **Regra de ouro:** esta spec descreve **O QUÊ** e **POR QUÊ**, nunca **COMO**.
> Não cite linguagens, frameworks, bancos de dados, bibliotecas, rotas ou estrutura de código.
> Se algo estiver indefinido, marque com `[PRECISA ESCLARECER: pergunta]` em vez de supor.

---

## 1. Contexto e problema
<!-- Qual dor existe hoje? Quem sofre com ela? O que acontece se nada for feito? -->
[Descreva o problema em 2–5 frases.]

## 2. Objetivo
<!-- O resultado esperado, do ponto de vista do usuário ou do negócio. -->
[Uma ou duas frases.]

### Métricas de sucesso
<!-- Como saberemos que deu certo? Prefira números verificáveis. -->
- [ ] [Ex.: o saldo projetado do dia bate com a conta feita à mão nos casos da seção 4]
- [ ] [Ex.: a tela Hoje responde em menos de 300 ms com 2 anos de lançamentos]

## 3. Usuários / atores

| Ator | Descrição | O que precisa |
|------|-----------|---------------|
| [Ex.: Usuário do app] | [pessoa que controla as próprias finanças no web ou no iOS] | [necessidade principal] |
| [Ex.: Rotina diária] | [processo automático da API] | [necessidade principal] |

## 4. Histórias de usuário
<!-- Ordene por prioridade. Cada história deve ser testável de forma independente. -->
<!-- Em regras de dinheiro e datas, os critérios de aceite trazem valores e datas concretos. -->
### US-01 — [Título curto] (Prioridade: P1)
**Como** [ator], **quero** [ação], **para** [benefício].

**Critérios de aceite:**
1. **Dado** [estado inicial], **quando** [ação], **então** [resultado esperado].
2. **Dado** [estado inicial], **quando** [ação], **então** [resultado esperado].

### US-02 — [Título curto] (Prioridade: P2)
**Como** [ator], **quero** [ação], **para** [benefício].

**Critérios de aceite:**
1. **Dado** [...], **quando** [...], **então** [...].

## 5. Requisitos funcionais
<!-- O que o sistema DEVE fazer. Use "DEVE" / "NÃO DEVE" para não deixar dúvida. -->
<!-- Quando um requisito vem de uma regra de `.specify/memory/business-rules.md`, cite-a: "(atende RN-05)". -->
<!-- Regra exclusiva desta feature fica aqui; se passar a valer para várias features, sobe para business-rules.md. -->
- **RF-01:** O sistema DEVE [comportamento].
- **RF-02:** O sistema DEVE [comportamento].
- **RF-03:** O sistema NÃO DEVE [comportamento proibido].

## 6. Requisitos não funcionais
<!-- Qualidades mensuráveis, ainda sem citar tecnologia. Apague o que não se aplica. -->
<!-- Quando um RNF já existe no projeto todo em `.specify/memory/architecture/quality-attributes.md`, cite-o: "(atende AQ-02)". -->
- **RNF-01 (Desempenho):** [Ex.: a projeção de 12 meses responde em até 1 s]
- **RNF-02 (Segurança):** [Ex.: um usuário nunca vê nem altera dados de outro]
- **RNF-03 (Compatibilidade):** [Ex.: as versões atuais do web e do iOS continuam funcionando]
- **RNF-04 (Privacidade/LGPD):** [Ex.: o usuário pode excluir a própria conta e os dados]

## 7. Entidades principais
<!-- Os conceitos do domínio e como se relacionam. Sem tipos de dados ou tabelas. Use os termos do glossário de business-rules.md. -->
- **[Entidade]:** [o que representa, atributos importantes em linguagem de negócio]
- **[Entidade]:** [...]

## 8. Casos de borda e erros
- [Ex.: O que acontece no dia de fechamento do cartão? E num mês com menos dias que o dia de fechamento?]
- [Ex.: O que acontece com centavos que sobram numa divisão?]
- [Ex.: Qual a mensagem quando a regra é violada?]

## 9. Fora do escopo
<!-- Tão importante quanto o escopo: evita que a feature cresça sem controle. -->
- [Ex.: As telas do web e do iOS ficam para outra entrega]
- [Ex.: Importação de OFX não faz parte desta entrega]

## 10. Premissas e dependências
- **Premissa:** [algo que estamos considerando verdadeiro]
- **Dependência:** [outra feature, o web, o iOS ou um serviço externo]

## 11. Pontos em aberto
- [ ] [PRECISA ESCLARECER: ...]
- [ ] [PRECISA ESCLARECER: ...]
