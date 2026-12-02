# SPEC-001 — Agendamento de Transferência para Data Futura (Erro QA 01)

## 1. Contexto e Causa Raiz
No comportamento anterior:
1. O formulário de transferência (`frontend/src/components/forms/transferencia-dialog.tsx`) enviava `POST /api/v1/movimentacoes/transferir` apenas com `data`, sem distinção explícita de agendamento.
2. `MovimentacaoRepository.calcularSaldoPorConta` somava **todas** as movimentações da tabela `movimentacao` sem filtrar por `m.data <= :dataReferencia`. Assim, qualquer transferência registrada com data futura impactava imediatamente `saldoAtual` das contas de origem e destino.
3. Os resumos de movimentações e o extrato acumulado somavam movimentações futuras como se já estivessem realizadas.

## 2. Decisão Arquitetural
- Preservar o modelo de 5 tabelas (3FN): uma transferência agendada persiste o par de registros na tabela `movimentacao` com `data > hoje`, e o estado `agendada` é **derivado em leitura** (`movimentacao.getData().isAfter(LocalDate.now())`), seguindo o mesmo padrão arquitetural da situação `VENCIDO` em `Titulo`.
- `calcularSaldoPorConta(usuarioId, dataReferencia)` passa a considerar apenas `m.data <= :dataReferencia` (`LocalDate.now()` no `ContaService`), e `somarRealizadoPorCategoria(usuarioId, inicio, fim, dataReferencia)` na DRE Realizada (`DreService`) segue a mesma regra para que movimentações futuras não entrem como realizadas antes da data programada. Dessa forma, no dia agendado, a movimentação passa automaticamente a compor saldo e DRE sem depender de jobs externos.

## 3. Contratos e Regras
### Backend (`financas/`)
- `TransferenciaRequest`: adiciona campo opcional `Boolean agendado`.
- `TransferenciaResponse`: adiciona `Boolean agendada` (`true` quando `data > LocalDate.now()`).
- `MovimentacaoResponse` + `MovimentacaoMapper`: adiciona `Boolean agendada` (`data != null && data.isAfter(LocalDate.now())`).
- `MovimentacaoRepository.calcularSaldoPorConta(@Param("usuarioId") Long usuarioId, @Param("dataReferencia") LocalDate dataReferencia)`: restringe o `LEFT JOIN movimentacao m` com `AND m.data <= :dataReferencia`.
- Estorno/cancelamento (`POST /api/v1/movimentacoes/{id}/estornar`) continua removendo ambas as pernas da transferência agendada atomicamente.

### Frontend (`frontend/`)
- `TransferenciaDialog`: adiciona controle `"Agendar para data futura"` (`agendado`). Quando ativado, informa que o saldo não será alterado até a data programada e exibe botão `"Agendar transferência"`.
- `MovimentacoesTable` e `MovimentacaoSheet`: identificam movimentações com `agendada === true` com badge `"Agendada"`, não aplicam o valor no saldo corrido do extrato (`calcularSaldosExtrato`) e exibem ação `"Cancelar agendamento"`.
- `MovimentacoesPage`, `ExtratoPage` e `PainelPage`: totais de Entradas/Saídas e Últimas movimentações consideram apenas lançamentos já realizados (`!m.agendada`), informando a quantidade de agendamentos futuros quando existirem.

## 4. Critérios de Aceite
- **Given** duas contas do mesmo usuário com saldos iniciais R\$ 1.000,00 e R\$ 200,00;
  **When** uma transferência de R\$ 300,00 é enviada com `agendado = true` e `data = hoje + 10 dias`;
  **Then** `POST /api/v1/movimentacoes/transferir` retorna `200 OK` com `agendada = true`, `GET /api/v1/contas` mantém os saldos em R\$ 1.000,00 e R\$ 200,00, e a movimentação aparece na listagem/extrato marcada como `agendada = true`.
- **Given** uma transferência agendada futura;
  **When** o usuário cancela/estorna uma das pernas em `POST /api/v1/movimentacoes/{id}/estornar`;
  **Then** ambas as pernas são removidas atomicamente e os saldos permanecem inalterados.
