# Relatório de QA e Rastreabilidade SDD (`bd-gestao-financas-pessoais`)

> Legenda: `❌` = pendente / não corrigido | `✅` = corrigido, coberto por spec SDD e validado pelos gates do Harness (`scripts/harness.ps1`).

---

## Resumo de Status

| ID | Título Resumido | Spec SDD | Status |
|---|---|---|---|
| Erro Encontrado 01 | Transferência/movimentação agendada para data futura executava imediatamente e alterava saldo/DRE | [SPEC-001](SPEC-001-agendamento-transferencia-futura.md) / [SPEC-005](SPEC-005-selecao-data-futura-e-agendamento-lancamentos.md) | ✅ |
| Erro Encontrado 02 | Agendamento de transferência com data anterior à atual sem bloqueio/tratamento esperado | [SPEC-002](SPEC-002-bloqueio-agendamento-retroativo.md) | ✅ |
| Erro Encontrado 03 | Ausência de fluxo de recuperação de senha / e-mail na tela de login | [SPEC-003](SPEC-003-recuperacao-credenciais-login.md) | ✅ |
| Erro Encontrado 04 | Mensagem explícita em cadastro duplicado permitindo User Enumeration | [SPEC-004](SPEC-004-prevencao-enumeracao-usuarios.md) | ✅ |
| Erro Encontrado 05 | Calendário bloqueava seleção de datas futuras no agendamento e navegação para anos seguintes | [SPEC-005](SPEC-005-selecao-data-futura-e-agendamento-lancamentos.md) | ✅ |
| Erro Encontrado 06 | Aguardando registro de QA | — | ❌ |
| Erro Encontrado 07 | Aguardando registro de QA | — | ❌ |
| Erro Encontrado 08 | Aguardando registro de QA | — | ❌ |
| Erro Encontrado 09 | Aguardando registro de QA | — | ❌ |
| Erro Encontrado 10 | Aguardando registro de QA | — | ❌ |

---

## Detalhamento dos Erros

### Erro Encontrado 01 ✅
- **Descrição:** Em movimentações, ao realizar uma transferência de uma conta pessoal para outra conta pessoal utilizando a função de agendar para uma data futura, a transferência era executada imediatamente em vez de aguardar a data marcada, alterando o saldo das contas na hora.
- **Spec vinculada:** `specs/SPEC-001-agendamento-transferencia-futura.md` e `specs/SPEC-005-selecao-data-futura-e-agendamento-lancamentos.md`
- **Correção aplicada:** `MovimentacaoRepository.calcularSaldoPorConta` e `MovimentacaoRepository.somarRealizadoPorCategoria` passaram a filtrar `m.data <= :dataReferencia` (`LocalDate.now()`), impedindo que movimentações ou transferências futuras alterem saldos atuais ou a DRE realizada antes da data programada. `TransferenciaRequest`, `MovimentacaoRequest`, `TransferenciaResponse` e `MovimentacaoResponse` sinalizam `agendado`/`agendada` (`data > hoje`), e `MovimentacaoService` valida o modo tanto em `transferir` quanto em `registrarAvulsa`. No frontend, `TransferenciaDialog`, `MovimentacaoDialog`, `MovimentacoesTable`, `MovimentacaoSheet`, `MovimentacoesPage`, `ExtratoPage` e `PainelPage` isolam lançamentos agendados dos saldos/totais realizados.
- **Evidência de verificação:** `QaSddRegressionApiTest.transferenciaAgendadaFuturaNaoAlteraSaldoNaHora`, `QaSddRegressionApiTest.movimentacaoAvulsaAgendadaFuturaNaoAlteraSaldoNemDreRealizada` + `frontend/src/lib/__tests__/sdd-qa.test.mts`.

### Erro Encontrado 02 ✅
- **Descrição:** Em movimentações, ao realizar uma transferência entre contas utilizando agendamento com data anterior à data atual, o comportamento ocorria de forma divergente do esperado para agendamento/data retroativa.
- **Spec vinculada:** `specs/SPEC-002-bloqueio-agendamento-retroativo.md`
- **Correção aplicada:** `MovimentacaoService.transferir` passou a bloquear com `422 Regra de negócio violada` agendamentos (`agendado = true`) com `data <= hoje`, além de bloquear transferências imediatas (`agendado = false`) com `data > hoje`. No frontend, `TransferenciaDialog` e `DatePicker` restringem datas conforme o modo selecionado e exigem confirmação explícita para lançamento imediato retroativo.
- **Evidência de verificação:** `QaSddRegressionApiTest.bloqueiaAgendamentoRetroativoOuInconsistente` + `frontend/src/lib/__tests__/sdd-qa.test.mts`.

### Erro Encontrado 03 ✅
- **Descrição:** Na tela de login da aplicação, não havia opção ou fluxo disponível para recuperação de credenciais ("Esqueci minha senha" / "Esqueci meu e-mail").
- **Spec vinculada:** `specs/SPEC-003-recuperacao-credenciais-login.md`
- **Correção aplicada:** Criados os endpoints públicos `POST /api/v1/auth/esqueci-senha` e `POST /api/v1/auth/redefinir-senha` com token JWT stateless de uso único (`purpose = PASSWORD_RESET`, validade de 15 min, vinculado ao fingerprint da senha atual e bloqueado pelo `SecurityFilter` para acesso à API). No frontend, adicionados links em `/entrar` e a página `/recuperar-acesso` com abas para recuperação de senha e orientações seguras de localização de e-mail.
- **Evidência de verificação:** `QaSddRegressionApiTest.recuperacaoDeSenhaStatelessUsoUnicoENeutra` + `DocumentacaoOpenApiTest` + build da rota `/recuperar-acesso` no Next.js.

### Erro Encontrado 04 ✅
- **Descrição:** Ao tentar cadastrar novo usuário com e-mail já registrado, a aplicação exibia mensagem explícita confirmando a existência da conta (User Enumeration).
- **Spec vinculada:** `specs/SPEC-004-prevencao-enumeracao-usuarios.md`
- **Correção aplicada:** `UsuarioService.criar` e `UsuarioService.atualizar` agora lançam `CadastroNaoConcluidoException` mapeada para `400` neutro no `GlobalExceptionHandler`, executando o hash BCrypt antes da checagem de existência e sem ecoar o e-mail ou confirmar cadastro prévio. A tela `/cadastro` exibe orientação neutra com atalhos para `/entrar` e `/recuperar-acesso`.
- **Evidência de verificação:** `QaSddRegressionApiTest.cadastroEAtualizacaoNaoEnumeramUsuarios` + `TratamentoDeErrosApiTest.emailDuplicadoRetornaRespostaNeutraSemEnumerarConta`.

### Erro Encontrado 05 ✅
- **Descrição:** Ao realizar uma transferência entre contas (ou lançamento avulso) e tentar selecionar uma data futura no seletor de calendário, todos os dias posteriores à data atual encontravam-se desabilitados na interface (além da limitação do `react-day-picker` v10 para anos posteriores).
- **Spec vinculada:** `specs/SPEC-005-selecao-data-futura-e-agendamento-lancamentos.md`
- **Correção aplicada:** Removido o bloqueio `maxDate={!agendado ? hojeDate : undefined}` em `TransferenciaDialog`, adicionado suporte de auto-ativação de agendamento via `resolverMudancaDataLancamento` em `TransferenciaDialog` e `MovimentacaoDialog` ao escolher `data > hoje`, e configurados `startMonth` (`-20` anos) e `endMonth` (`+10` anos) via `calcularLimitesCalendario` no `DatePicker`.
- **Evidência de verificação:** Testes unitários `SPEC-005` em `frontend/src/lib/__tests__/sdd-qa.test.mts` + `QaSddRegressionApiTest` + build completo em `scripts/harness.ps1`.
