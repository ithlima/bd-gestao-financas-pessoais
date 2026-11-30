# AGENTS.md — Guia de Engenharia, SDD e Harness

Este documento define a arquitetura, os invariantes inegociáveis, a configuração de ambiente e o fluxo obrigatório de **Spec-Driven Development (SDD) + Agent Harness** para o repositório `bd-gestao-financas-pessoais`.

> Nota: `frontend/AGENTS.md` contém regras específicas do Next.js 16 geradas pelo framework e **deve ser preservado intacto**.

---

## 1. Mapa do Monorepo

```text
bd-gestao-financas-pessoais/
├── AGENTS.md                       # Guardrails globais, invariantes e fluxo SDD + Harness
├── README.md                       # Documentação geral de arquitetura e execução
├── Documentacao_Tecnica_Projeto_Final.pdf
├── financas/                       # Backend Java 21 + Spring Boot 4.1.1 + MariaDB 12.3
│   ├── src/main/java/com/example/financas/
│   │   ├── config/                 # SecurityConfig, SecurityFilter, TokenService, SecurityUtils, CorsConfig, OpenApiConfig
│   │   ├── controller/             # Endpoints REST (/api/v1/*)
│   │   ├── dto/                    # Contratos request/response (records)
│   │   ├── entity/                 # Entidades JPA (5 tabelas)
│   │   ├── exception/              # Exceções de domínio e GlobalExceptionHandler
│   │   ├── mapper/                 # Mapeamento estático Entidade <-> DTO
│   │   ├── repository/             # Spring Data JPA e projeções nativas
│   │   └── service/                # Regras de negócio, locks pessimistas e @Transactional
│   └── src/test/java/com/example/financas/
├── frontend/                       # Aplicação Web Next.js 16 + React 19 + TypeScript + Tailwind 4 + shadcn/ui
│   ├── AGENTS.md                   # Regras internas do Next.js 16
│   ├── src/app/                    # Rotas App Router ((auth) e (app))
│   ├── src/components/             # UI, tabelas e dialogs/formulários
│   └── src/lib/                    # api.ts, auth.tsx, domain-rules.ts, format.ts, queries.ts, types.ts
├── specs/                          # Fonte da verdade SDD (invariantes, specs de bugs/features e relatório de QA)
│   ├── README.md
│   ├── 00-invariantes-arquitetura.md
│   ├── SPEC-001-agendamento-transferencia-futura.md
│   ├── SPEC-002-bloqueio-agendamento-retroativo.md
│   ├── SPEC-003-recuperacao-credenciais-login.md
│   ├── SPEC-004-prevencao-enumeracao-usuarios.md
│   └── qa-report.md
└── scripts/                        # Agent Harness (gates determinísticos de verificação)
    ├── harness.ps1                 # Executor completo para Windows PowerShell
    └── harness.sh                  # Executor completo para Linux/macOS/Git Bash
```

---

## 2. Invariantes Arquiteturais e de Banco de Dados

1. **Modelo relacional de 5 tabelas em 3FN** (`usuario`, `conta`, `categoria`, `titulo`, `movimentacao`):
   - **Não** criar tabelas extras para estados derivados ou tokens efêmeros quando puderem ser derivados/validados de forma determinística ou stateless (ex.: situação `VENCIDO` de título, estado `agendada` de transferência futura `data > hoje`, e token JWT assinado de recuperação de senha vinculado ao fingerprint da senha atual).
2. **Separação Previsão (`titulo`) × Realização (`movimentacao`)**:
   - Transferências entre contas geram duas pontas pareadas (`transferencia_par_id`, `is_transferencia = true`, `categoria_id = NULL`), neutras na DRE.
   - Movimentações com `data > hoje` representam lançamentos/transferências agendados futuros e **não** devem compor o saldo atual realizado das contas até que a data agendada chegue (`m.data <= dataReferencia`).
3. **`spring.jpa.open-in-view=false`**:
   - Toda conversão `Entidade -> DTO` deve ocorrer dentro da transação no `service`.
4. **Contrato HTTP e `ErroResponse` padronizado**:
   - Nunca vazar SQL, nomes de constraints ou stacktraces internos nas respostas HTTP.
   - Endpoints públicos autenticados/sensíveis (cadastro e recuperação de senha) devem adotar proteção contra **User Enumeration** (mensagens neutras, sem confirmar existência de e-mail).
5. **Contrato OpenAPI sincronizado (`DocumentacaoOpenApiTest`)**:
   - Todo novo endpoint deve possuir `@Operation(summary = ..., description = ...)` com acentuação UTF-8 íntegra, tag declarada e resposta de sucesso documentada, e deve ser registrado em `CAMINHOS_ESPERADOS` no `DocumentacaoOpenApiTest.java`.

---

## 3. Ambiente Local Validado

- **Java**: **JDK 21 obrigatório** (configure `JAVA_HOME` para seu JDK 21, ex.: `$HOME\jdk21\jdk-21.0.2`). Se o Java padrão no `PATH` for 1.8, defina `JAVA_HOME` antes do Maven.
- **Banco de dados**: MariaDB 12.3 em `localhost:3306` (`financas` para execução local e `financas_test` para testes integrados).
- **Portas**: Backend API em `http://localhost:8080`, Frontend Next.js em `http://localhost:5173` (com rewrite de `/api/v1/*` para `API_URL`).

---

## 4. Fluxo Obrigatório SDD + Harness

Para qualquer correção de QA ou nova funcionalidade:
1. **Spec primeiro**: criar ou atualizar `specs/SPEC-XXX-<slug>.md` descrevendo causa raiz, contrato, regras de negócio e critérios de aceite (`Given/When/Then`).
2. **Testes antes/junto do código**: adicionar ou atualizar testes de regressão no backend (`financas/src/test/`) e no frontend (`frontend/src/lib/__tests__/`).
3. **Implementação alinhada à spec**: aplicar mudanças mínimas, coesas e sem quebrar invariantes.
4. **Execução do Harness**: rodar `powershell -ExecutionPolicy Bypass -File .\scripts\harness.ps1` (ou `./scripts/harness.sh`) e exigir 100% de aprovação nos 4 gates (SDD Specs, Backend Maven Test, Frontend Typecheck/Lint/Tests, Frontend Build).
5. **Rastreabilidade no QA**: atualizar `specs/qa-report.md` alterando o marcador do erro de `❌` para `✅` somente após a aprovação integral do Harness.
