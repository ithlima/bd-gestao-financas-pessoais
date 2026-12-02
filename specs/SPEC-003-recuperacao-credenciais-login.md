# SPEC-003 — Fluxo Público de Recuperação de Credenciais na Tela de Login (Erro QA 03)

> **Atualização (`SPEC-006`):** O mecanismo de token JWT impresso no terminal descrito nesta spec original foi evoluído na [`SPEC-006`](SPEC-006-recuperacao-senha-codigo-email-e-deploy.md) para **código numérico de 6 dígitos enviado por e-mail real** (`{"email", "codigo", "novaSenha"}`), mantendo a arquitetura de 5 tabelas e a proteção anti-enumeração.

## 1. Contexto e Causa Raiz
A tela de login (`frontend/src/app/(auth)/entrar/page.tsx`) exibia apenas os campos `E-mail`, `Senha`, o botão `Entrar` e o link `Criar cadastro`, sem fluxo ou links para recuperação de senha ou recuperação de e-mail cadastrado. O backend tampouco possuía endpoints públicos de recuperação em `/api/v1/auth`.

## 2. Decisão Arquitetural (Stateless + 5 Tabelas + Anti-Enumeração)
Para preservar o modelo relacional de **5 tabelas** e evitar enumeração de contas:
1. O backend passa a expor dois endpoints públicos em `AuthController` (liberados no `SecurityConfig`):
   - `POST /api/v1/auth/esqueci-senha` (`{"email"}`):
     - Retorna sempre `200 OK` com a mesma mensagem neutra (`"Se houver uma conta ativa associada ao e-mail informado, as instruções para redefinição de senha foram enviadas."`), independentemente de o e-mail existir ou estar ativo.
     - Para contas ativas existentes, gera um JWT assinado por `TokenService` com:
       - `purpose = "PASSWORD_RESET"`
       - expiração curta (15 minutos)
       - `pwd = SHA-256(usuario.getSenha())` (fingerprint do hash BCrypt atual)
     - O link local de redefinição (`http://localhost:5173/recuperar-acesso?token=...`) é registrado no log do servidor para inspeção local em desenvolvimento/auditoria.
   - `POST /api/v1/auth/redefinir-senha` (`{"token", "novaSenha"}`):
     - Valida assinatura, expiração, `purpose == "PASSWORD_RESET"`, usuário ativo e igualdade em tempo constante do fingerprint `pwd` contra a senha atual.
     - Atualiza a senha com BCrypt, invalidando automaticamente qualquer reutilização futura do mesmo token (**uso único stateless**).
     - Tokens inválidos, expirados, de sessão (`ACCESS`) ou já utilizados retornam `422 Regra de negócio violada`.
2. `SecurityFilter` / `TokenService.getSubject` recusam qualquer token cujo `purpose` seja diferente de `"ACCESS"`, impedindo que um token de recuperação acesse endpoints autenticados da API.

## 3. Fluxo no Frontend (`frontend/`)
- Em `/entrar`:
  - Link visível **"Esqueci minha senha"** ao lado do campo de senha (`/recuperar-acesso`).
  - Link no rodapé **"Esqueceu seu e-mail cadastrado?"** (`/recuperar-acesso?aba=email`).
- Nova rota `/recuperar-acesso` (com `<Suspense>` para `useSearchParams()`):
  - **Aba "Recuperar senha"**:
    - Etapa 1: formulário de solicitação por e-mail (`POST /auth/esqueci-senha`) com retorno neutro.
    - Etapa 2: formulário de redefinição com campo `Token de recuperação` (preenchido automaticamente quando houver `?token=` na URL), `Nova senha` e `Confirmar nova senha` (`POST /auth/redefinir-senha`), redirecionando para `/entrar` após sucesso.
  - **Aba "Esqueci meu e-mail"**:
    - Orientações seguras para localização de e-mail cadastrado sem exposição pública de dados pessoais (LGPD/anti-enumeração), com ação rápida para testar endereços na recuperação de senha ou retornar ao login/cadastro.

## 4. Critérios de Aceite
- **Given** a tela `/entrar`;
  **When** o usuário inspeciona as opções disponíveis;
  **Then** estão visíveis e navegáveis as opções para recuperação de senha e recuperação de e-mail (`/recuperar-acesso`).
- **Given** chamadas a `POST /api/v1/auth/esqueci-senha` com e-mail cadastrado, e-mail inexistente e e-mail de conta inativa;
  **Then** todas retornam `200 OK` com corpo idêntico, sem revelar se a conta existe.
- **Given** um token válido de recuperação;
  **When** usado em `POST /api/v1/auth/redefinir-senha` com nova senha válida;
  **Then** a senha é atualizada (`200 OK`), o login passa a funcionar com a nova senha, uma segunda tentativa com o mesmo token falha com `422`, e o uso do token em `Authorization: Bearer` contra `/api/v1/contas` falha com `401`.
