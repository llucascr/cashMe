# Atributos de qualidade (requisitos não funcionais)

> Os requisitos não funcionais que valem para o sistema inteiro. Escolha poucos (de 3 a 7), em ordem de prioridade e com uma meta que dê para medir.
> Todas as outras decisões existem para atender a eles: cada ADR cita o atributo que atende (`Atende: AQ-xx`).
> Requisito não funcional de uma feature só fica no `spec.md` dela (RNF-xx); se passar a valer para o sistema todo, sobe para cá.

| ID    | Atributo de qualidade         | Prioridade | Meta mensurável                                                                                  | Como verificar (fitness function)                                         |
|-------|-------------------------------|------------|--------------------------------------------------------------------------------------------------|---------------------------------------------------------------------------|
| AQ-01 | [Ex.: Exatidão dos cálculos]  | 1          | [Ex.: todo caso de dinheiro e data com valor calculado à mão bate até o centavo]                 | [Ex.: `mvn test` (unitários e `ApiFlowTest`) com os valores da seção 8.1 do plano] |
| AQ-02 | [Ex.: Isolamento dos dados]   | 2          | [Ex.: nenhuma rota devolve ou altera recurso de outro usuário; `id` alheio dá 404]               | [Ex.: teste de integração no estilo `usuarioNaoVeDadosDeOutro` para cada rota nova] |
| AQ-03 | [Ex.: Compatibilidade do contrato] | 3     | [Ex.: nenhuma quebra do `/v3/api-docs` sem estar declarada na spec e no plano]                    | [Ex.: comparar o `/v3/api-docs` antes e depois no PR]                     |
| AQ-04 | [Ex.: Testabilidade]          | 4          | [Ex.: toda regra de cálculo roda com o relógio parado e contra o banco de teste]                 | [Ex.: nenhum `now()` sem `Clock` no diff do PR]                           |
| AQ-05 | [Ex.: Desempenho]             | 5          | [Ex.: tela Hoje e projeção de 12 meses em p95 < 500 ms com 2 anos de lançamentos]                | [Ex.: medição na validação manual do plano]                               |

**Explicitamente NÃO priorizados:** [Ex.: escalabilidade horizontal e alta disponibilidade (uma instância no Railway, volume pequeno por usuário)].
