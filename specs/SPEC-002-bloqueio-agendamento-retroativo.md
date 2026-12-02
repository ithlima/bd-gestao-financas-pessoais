# SPEC-002 — Bloqueio de Agendamento em Data Retroativa e Tratamento de Data Passada (Erro QA 02)

## 1. Contexto e Causa Raiz
No comportamento anterior, ao realizar uma transferência informando uma data anterior à data atual (inclusive tentando agendar com data passada):
1. Não havia flag ou validação separando a intenção de **agendamento** (que só faz sentido para data futura) de um **lançamento imediato/retroativo**.
2. Tanto o backend quanto o frontend aceitavam qualquer data sem bloquear agendamento em data passada ou atual e sem alertar/confirmar lançamentos retroativos.

## 2. Regras de Negócio e Validação
### No Backend (`MovimentacaoService.transferir`)
1. Quando `Boolean.TRUE.equals(request.agendado())`:
   - Se `request.data().isBefore(LocalDate.now())`: lançar `RegraNegocioException` (`422`) com mensagem: `"Não é possível agendar uma transferência para uma data anterior à data atual"`.
   - Se `request.data().isEqual(LocalDate.now())`: lançar `RegraNegocioException` (`422`) com mensagem: `"Para agendar uma transferência, informe uma data futura (posterior à data atual)"`.
2. Quando `Boolean.FALSE.equals(request.agendado())`:
   - Se `request.data().isAfter(LocalDate.now())`: lançar `RegraNegocioException` (`422`) com mensagem: `"Transferência imediata não pode ter data futura. Utilize a opção de agendamento"`.
   - Se `request.data() <= LocalDate.now()`: execução imediata com impacto no saldo (preservando também chamadas legadas sem o campo `agendado`).

### No Frontend (`TransferenciaDialog` e `domain-rules.ts`)
1. Quando **"Agendar para data futura"** (`agendado === true`) está ativo:
   - O `DatePicker` define `minDate` para amanhã (`hoje + 1 dia`).
   - A validação Zod (`validarTransferenciaData`) bloqueia envio para `data <= hoje` com erro claro no campo `data`.
2. Quando **"Agendar para data futura"** está desativado (`agendado === false`):
   - O `DatePicker` mantém todas as datas futuras navegáveis e habilitadas; ao selecionar uma data futura (`data > hoje`), o formulário ativa `agendado = true` automaticamente (ver também `SPEC-005`).
   - Se `data < hoje`, exibe alerta visual explícito informando que se trata de **transferência retroativa realizada** (com impacto imediato no saldo) e exige confirmação explícita (`confirmarRetroativa = true`) antes de habilitar/concluir o envio.

## 3. Critérios de Aceite
- **Given** uma tentativa de agendamento (`agendado = true`) com `data < hoje` ou `data == hoje`;
  **When** enviada para `POST /api/v1/movimentacoes/transferir` ou submetida no formulário;
  **Then** a operação é bloqueada com `422 Regra de negócio violada` no backend (e erro de validação no frontend), sem alterar saldos nem criar movimentações.
- **Given** uma transferência imediata (`agendado = false`) com `data > hoje`;
  **When** enviada para a API;
  **Then** a operação é bloqueada com `422` instruindo o uso de agendamento.
- **Given** uma transferência imediata no frontend com `data < hoje`;
  **When** o usuário tenta enviar sem marcar a confirmação de data retroativa;
  **Then** o envio é impedido com solicitação de confirmação explícita.
