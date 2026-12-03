# SPEC-007 — Otimização de Latência, Eliminação de Queries N+1 e Resiliência a Cold Start

## 1. Problema e Causa Raiz
Em ambiente de produção gratuito (**Vercel** como proxy `/api/v1/*` → **Render Free** Docker 512 MB RAM → **TiDB Cloud Starter**), observavam-se dois sintomas de lentidão e travamento:

1. **Travamento silencioso durante *cold start* e instabilidades transitórias:**
   - Após ~15 minutos de inatividade, o serviço no Render entra em hibernação (*sleep*). A primeira requisição aguarda 30–60s para o container Java 21 + Spring Boot 4 + Hibernate iniciar e conectar ao banco remoto (agravado por `JPA_DDL_AUTO=update`).
   - O `fetch` no frontend (`frontend/src/lib/api.ts`) não tinha timeout (`AbortController`), deixando o usuário preso indefinidamente em spinners quando a conexão ou o proxy da Vercel pendurava.
   - O React Query repetia falhas `5xx` cegamente e bloqueava a tela inicial aguardando `/usuarios/me`, apagando o token mesmo em erros transitórios que não eram `401`/`403`.
   - O pool HikariCP não configurava `max-lifetime`, `idle-timeout` nem `keepalive-time` para reciclar conexões fechadas pelo TiDB Cloud Serverless.

2. **Lentidão multiplicada por N+1 e requisições redundantes (mesmo com servidor acordado):**
   - `ResumoFinanceiroService`, `TituloService`, `MovimentacaoService` e `DreService` executavam consultas SQL N+1 (buscas individuais de `SUM(valor)`, `findByTituloIdTitulo(...).size()` e carregamentos `LAZY` de `categoria`, `conta` e `titulo`).
   - `UsuarioController.me()` e `listar()` consultavam novamente o banco após `SecurityFilter` já ter carregado `Usuario`.
   - `PainelPage` disparava `/titulos/vencidos` mesmo quando `/resumo-financeiro` já retornava os vencidos; `TitulosPage` disparava ambas as abas simultaneamente; `TituloSheet` baixava `/movimentacoes` mesmo com a gaveta fechada; e todas as mutações executavam `await queryClient.invalidateQueries()` globalmente.

---

## 2. Decisão Arquitetural e Preservação de Invariantes
- **Schema intacto (5 tabelas em 3FN):** nenhuma tabela adicional nem coluna derivada armazenada é criada (`usuario`, `conta`, `categoria`, `titulo`, `movimentacao`).
- **`spring.jpa.open-in-view=false` mantido:** todas as associações necessárias (`categoria`, `conta`, `titulo`) são carregadas dentro da transação via `JOIN FETCH` / `LEFT JOIN FETCH` ou projeções agregadas em lote.
- **Contrato OpenAPI preservado:** todos os endpoints, payloads e `ErroResponse` permanecem 100% compatíveis com `DocumentacaoOpenApiTest`.

---

## 3. Especificação Técnica

### 3.1 Backend (`financas/`)
1. **Pool HikariCP e compressão HTTP (`application.properties`):**
   - Configurar `maximum-pool-size` (padrão `5`), `minimum-idle` (`1`), `max-lifetime` (`240000` ms), `idle-timeout` (`120000` ms), `keepalive-time` (`60000` ms) e `connection-timeout` (`15000` ms), parametrizáveis por variáveis de ambiente `HIKARI_*`.
   - Ativar `server.compression.enabled=true` para JSON (`min-response-size=1024`).
2. **Consultas agregadas em lote e `JOIN FETCH`:**
   - Criar `TituloRealizacaoProjection` (`tituloId`, `totalRealizado`, `quantidadeMovimentacoes`).
   - `MovimentacaoRepository.resumirRealizacaoPorTitulos(Collection<Long>)`: agrega `SUM(valor)` e `COUNT(m)` agrupados por `titulo_id` em uma única query (sempre protegida no service contra coleções vazias para evitar `IN ()`).
   - `MovimentacaoRepository`: `countByTituloIdTitulo`, `existsByTituloIdTitulo` e queries `findComDetalhes*` com `JOIN FETCH m.conta`, `LEFT JOIN FETCH m.categoria` e `LEFT JOIN FETCH m.titulo`.
   - `TituloRepository`: queries `findComCategoria*` com `JOIN FETCH t.categoria` e filtros aplicados em SQL.
   - `TituloService` e `ResumoFinanceiroService`: uso de carregamento em lote (`toResponsesEmLote`, `montarPosicaoComDados`) e validação única de usuário em `ResumoFinanceiroService.resumo`.
   - `UsuarioController.me` e `listar`: reutilizam diretamente o `@AuthenticationPrincipal Usuario` carregado no `SecurityFilter`.
   - `TokenService`: armazena a `SecretKey` em campo inicializado no `@PostConstruct`.

### 3.2 Frontend (`frontend/`)
1. **Timeout, feedback visual de lentidão e warm-up (`api.ts`, `slow-request-banner.tsx`, `providers.tsx`, `(auth)/layout.tsx`, `auth.tsx`):**
   - `REQUEST_TIMEOUT_MS = 55_000` via `AbortController` (lança `ApiError` com status `408` e mensagem orientativa ao expirar).
   - `SLOW_REQUEST_THRESHOLD_MS = 4_000`: rastreador reativo via `useSyncExternalStore` que exibe `<SlowRequestBanner />` enquanto houver requisição demorando mais de 4s.
   - Respostas `502`/`503`/`504` sem JSON retornam `"Servidor iniciando"`.
   - `deveTentarNovamenteRequisicao`: retenta no máximo 1 vez apenas para `502`, `503` e `504` (com `retryDelay: 2_000`); nunca retenta `4xx`, `408`, `500` ou `0`.
   - `aquecerServidor()`: dispara `GET /api/v1/health` silenciosamente (com throttle de 60s) ao entrar no layout de autenticação `(auth)`.
   - `AuthProvider`: retenta 1 vez em erro transitório (`502`/`503`/`504`) e só remove o token do `localStorage` quando o erro for `401` ou `403`.
2. **Eliminação de requisições redundantes e invalidação escopada (`domain-rules.ts`, `queries.ts`, `painel/page.tsx`, `titulos/page.tsx`, `titulo-sheet.tsx`):**
   - `PainelPage`: remove a chamada extra a `/titulos/vencidos` e deriva os vencidos do `/resumo-financeiro` via `extrairTitulosVencidosDoResumo`.
   - `TitulosPage`: ativa `useTitulos` ou `useTitulosVencidos` conforme a aba selecionada.
   - `TituloSheet`: busca `/movimentacoes` apenas quando `!!id`.
   - `queries.ts`: substitui `await queryClient.invalidateQueries()` global por `invalidarEscopo` usando `obterChavesInvalidacao(escopo)`.

### 3.3 Documentação de Deploy (`docs/DEPLOY_GRATUITO.md`)
- Documentar o ajuste de `JPA_DDL_AUTO=none` após o primeiro deploy, uso de monitor externo em `/api/v1/health` e variáveis opcionais `HIKARI_*`.

---

## 4. Critérios de Aceite
- **Given** múltiplos títulos pendentes e quitados com movimentações e transferências cadastrados no banco;
  **When** chamadas autenticadas são feitas a `/usuarios/me`, `/titulos`, `/resumo-financeiro`, `/movimentacoes` e `/dre`;
  **Then** todas executam número constante e reduzido de instruções SQL (sem N+1), preservando exatamente os mesmos valores e contratos JSON.
- **Given** um erro HTTP na camada de transporte ou proxy;
  **When** avaliado por `deveTentarNovamenteRequisicao`;
  **Then** apenas `502`, `503` e `504` na primeira tentativa retornam `true`; `401`, `408`, `422`, `500`, `0` e tentativas subsequentes retornam `false`.
- **Given** resposta de `/resumo-financeiro` com títulos vencidos a pagar e a receber;
  **When** processada por `extrairTitulosVencidosDoResumo`;
  **Then** retorna lista unificada ordenada por `dataVencimento` crescente (e `idTitulo` como desempate).
- **Given** mutações por escopo (`conta`, `categoria`, `titulo`, `liquidacao`, `movimentacao`, `estorno`, `usuario`);
  **When** consultado `obterChavesInvalidacao`;
  **Then** apenas as `queryKey` afetadas pela entidade modificada são invalidadas.
