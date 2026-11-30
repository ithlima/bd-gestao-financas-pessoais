# 00 — Invariantes de Arquitetura e Domínio

## 1. Modelo Relacional (5 Tabelas em 3FN)
O schema oficial em MariaDB 12.3 é composto exclusivamente por:
1. `usuario` (`id_usuario`, `nome`, `email`, `senha`, `data_cadastro`, `ativo`)
2. `conta` (`id_conta`, `nome`, `tipo`, `saldo_inicial`, `usuario_id`)
3. `categoria` (`id_categoria`, `nome`, `tipo`, `usuario_id`)
4. `titulo` (`id_titulo`, `descricao`, `valor_previsto`, `data_vencimento`, `data_pagamento`, `tipo`, `situacao`, `observacao`, `categoria_id`, `usuario_id`)
5. `movimentacao` (`id_movimentacao`, `descricao`, `valor`, `tipo`, `data`, `is_transferencia`, `transferencia_par_id`, `conta_id`, `categoria_id`, `titulo_id`, `usuario_id`)

**Regra:** Nenhuma alteração de bug ou feature deve introduzir tabelas extras ou redundância de saldos armazenados quando o estado puder ser derivado de forma determinística ou tratado de forma stateless.

## 2. Separação entre Caixa Realizado e Compromisso/Agendamento Futuro
- O saldo atual de uma conta é sempre `saldo_inicial + receitas_realizadas - despesas_realizadas`.
- Movimentações com `data > dataReferencia (hoje)` são classificadas como futuras/agendadas e **não** compõem o saldo atual realizado até atingirem a data programada.
- Transferências entre contas mantêm `is_transferencia = true`, `categoria_id = NULL` e vínculo pareado por `transferencia_par_id`, permanecendo neutras na DRE.

## 3. Segurança, Isolamento Multiusuário e Privacidade
- Autenticação via JWT Bearer stateless (`TokenService` + `SecurityFilter`).
- Tokens emitidos para finalidades específicas (ex.: `purpose = "PASSWORD_RESET"`) jamais podem autenticar sessões da API.
- Operações públicas de autenticação e cadastro (`POST /api/v1/usuarios`, `POST /api/v1/auth/esqueci-senha`) não podem confirmar ou vazar se um e-mail existe na base de dados (**OWASP User Enumeration Prevention**).
- `GlobalExceptionHandler` e `SecurityConfig` nunca devem expor SQL, nomes de constraints internas ou stacktraces.

## 4. Contrato OpenAPI e Suite de Regressão
- Toda nova rota deve estar documentada via `@Operation` com acentuação UTF-8 válida e listada em `DocumentacaoOpenApiTest.CAMINHOS_ESPERADOS`.
- A compatibilidade com chamadas legadas de `POST /api/v1/movimentacoes/transferir` sem o campo opcional `agendado` deve ser preservada nos testes existentes.
