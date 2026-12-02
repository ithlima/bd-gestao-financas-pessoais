# SPEC-005 — Seleção de Data Futura no Calendário e Agendamento de Lançamentos (Erros QA 01 e 05)

## 1. Contexto e Causas Raiz
Durante os testes de QA após as correções iniciais, foram identificadas três lacunas que explicavam o bloqueio de datas futuras no calendário (Erro 05) e o impacto imediato de transações agendadas (Erro 01):
1. **Bloqueio de dias futuros no calendário (`TransferenciaDialog`):** `frontend/src/components/forms/transferencia-dialog.tsx` passava `maxDate={!agendado ? hojeDate : undefined}` para o `DatePicker`. Como `agendado` iniciava desativado (`false`), qualquer dia posterior a hoje aparecia cinza/desabilitado se o usuário tentasse selecionar a data diretamente antes de ligar o switch.
2. **Trava de ano no `DatePicker` (`react-day-picker` v10):** `DatePicker` (`frontend/src/components/date-picker.tsx`) usava `captionLayout="dropdown"` sem `endMonth` explícito, fazendo o `react-day-picker` limitar a navegação até `31/12` do ano corrente (impossibilitando escolher datas em 2027+).
3. **Agendamento em lançamentos avulsos e DRE Realizada:**
   - `MovimentacaoRepository.somarRealizadoPorCategoria` somava movimentações sem filtrar `m.data <= :dataReferencia`, fazendo movimentações futuras entrarem na **DRE Realizada**.
   - `MovimentacaoDialog`, `MovimentacaoRequest` e `MovimentacaoService.registrarAvulsa` não tinham suporte explícito para `agendado` nem validação de data futura/retroativa alinhada ao fluxo de transferência.
   - `OrigemPill` e `MovimentacaoSheet` exibiam `"Transferência"` fixo para qualquer movimentação com `agendada === true`, mesmo quando a origem era avulsa.

## 2. Decisão Arquitetural
- Preservar integralmente o modelo relacional de **5 tabelas em 3FN** (`specs/00-invariantes-arquitetura.md`), derivando `agendada = (data > hoje)` em leitura.
- Na DRE Realizada (`somarRealizadoPorCategoria`), considerar exclusivamente movimentações efetivadas até a data de referência (`m.data <= :dataReferencia`).
- No frontend, permitir escolher qualquer data futura diretamente no calendário (com `startMonth` de `-20` anos e `endMonth` até `+10` anos) e **ativar `agendado = true` automaticamente** quando o usuário escolher `data > hoje`.

## 3. Contratos e Regras
### Backend (`financas/`)
- `MovimentacaoRequest`: adiciona componente opcional `Boolean agendado` com construtor legado de 7 parâmetros preservado.
- `MovimentacaoController.registrarAvulsa`: propaga `request.agendado()` para o serviço.
- `MovimentacaoService.registrarAvulsa`:
  - Se `agendado == true` e `data <= hoje`: rejeita com `422 Regra de negócio violada`.
  - Se `agendado == false` e `data > hoje`: rejeita com `422 Regra de negócio violada`.
- `MovimentacaoRepository.somarRealizadoPorCategoria(usuarioId, inicio, fim, dataReferencia)` + `DreService.gerar`: restringe a soma realizada com `AND m.data <= :dataReferencia` (`LocalDate.now()`).

### Frontend (`frontend/`)
- `domain-rules.ts`: adiciona `validarLancamentoData`, `resolverMudancaDataLancamento` e `calcularLimitesCalendario`.
- `DatePicker`: aplica `startMonth` e `endMonth` calculados por `calcularLimitesCalendario`.
- `TransferenciaDialog` e `MovimentacaoDialog`: removem `maxDate` no modo padrão e usam `resolverMudancaDataLancamento` no `onChange` da data para ativar `agendado = true` automaticamente ao selecionar `data > hoje`. Quando `agendado === true`, mantêm `minDate = amanhã`.
- `LiquidarDialog`: define `maxDate = hoje` para baixa de títulos realizados.
- `MovimentacoesTable` e `MovimentacaoSheet`: exibem badge `Agendada` combinada com a origem real (`Transferência`, `Avulsa` ou `Título #id`).

## 4. Critérios de Aceite
- **Given** o formulário de transferência ou lançamento avulso aberto com `agendado = false`;
  **When** o usuário abre o calendário em qualquer mês/ano futuro (incluindo dezembro do ano corrente e anos seguintes);
  **Then** todos os dias futuros estão habilitados para clique e, ao selecionar `data > hoje`, `agendado` é ativado automaticamente.
- **Given** um lançamento avulso enviado com `agendado = true` e `data = hoje + 7 dias`;
  **When** `POST /api/v1/movimentacoes` retorna `201 Created`;
  **Then** `agendada` é `true`, o `saldoAtual` da conta em `GET /api/v1/contas/{id}` e `totalDespesasRealizadas` em `GET /api/v1/dre` permanecem inalterados até a data programada.
- **Given** uma tentativa de agendar lançamento avulso (`agendado = true`) com `data <= hoje` ou lançar imediato (`agendado = false`) com `data > hoje`;
  **When** enviado para `POST /api/v1/movimentacoes`;
  **Then** a API responde `422 Regra de negócio violada` sem persistir dados.
