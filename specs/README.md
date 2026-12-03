# Especificações SDD (Spec-Driven Development)

Este diretório concentra a **fonte da verdade funcional e técnica** da etapa final do projeto `bd-gestao-financas-pessoais`.

## Como funciona o fluxo SDD + Harness neste repositório

1. **Invariantes (`00-invariantes-arquitetura.md`)**: documenta as restrições permanentes do sistema (modelo de 5 tabelas em 3FN, segurança JWT/anti-enumeração, OpenAPI e compatibilidade).
2. **Especificações (`SPEC-001` a `SPEC-007`)**: cada erro levantado pelo QA ou novo requisito possui uma spec própria contendo:
   - Problema / Causa raiz identificada;
   - Decisão arquitetural e preservação de invariantes;
   - Contratos de API e regras de UI/domínio;
   - Critérios de aceite (`Given / When / Then`) mapeados diretamente para testes automatizados.
3. **Relatório de QA (`qa-report.md`)**: mantém a lista oficial de erros com status `❌` (pendente) ou `✅` (corrigido e validado pelo Harness).
4. **Harness (`scripts/harness.ps1` / `scripts/harness.sh`)**: executa os 4 gates obrigatórios de verificação antes de considerar qualquer spec concluída.

## Índice de Especificações

| ID | Título | Erro QA | Status |
|---|---|---|---|
| `00` | Invariantes de Arquitetura | — | Ativo |
| `SPEC-001` | Agendamento de Transferência para Data Futura | Erro 01 | Corrigido ✅ |
| `SPEC-002` | Bloqueio de Agendamento em Data Retroativa e Tratamento de Data Passada | Erro 02 | Corrigido ✅ |
| `SPEC-003` | Fluxo Público de Recuperação de Credenciais na Tela de Login | Erro 03 | Corrigido ✅ |
| `SPEC-004` | Prevenção de Enumeração de Usuários no Cadastro e Atualização | Erro 04 | Corrigido ✅ |
| `SPEC-005` | Seleção de Data Futura no Calendário e Agendamento de Lançamentos | Erros 01 e 05 | Corrigido ✅ |
| `SPEC-006` | Recuperação de Senha por Código de 6 Dígitos via E-mail Real e Deploy Gratuito | Evolução | Ativo ✅ |
| `SPEC-007` | Otimização de Latência, Eliminação de Queries N+1 e Resiliência a Cold Start | Evolução | Ativo ✅ |
