# SPEC-006 — Recuperação de Senha por Código de 6 Dígitos via E-mail Real e Preparação para Hospedagem Gratuita

## 1. Contexto e Evolução sobre a SPEC-003
Na `SPEC-003`, a recuperação de senha utilizava um token JWT exibido no log/terminal local da API (`[RECUPERACAO-SENHA] ...?token=...`). Em ambiente real de produção e acesso pela internet:
- Tokens longos copiados de logs do servidor são inviáveis para usuários finais e representam risco de exposição em logs de nuvem.
- O envio real exige integração com provedores de e-mail reais (HTTP API ou SMTP) e configuração externalizada por variáveis de ambiente para hospedagem gratuita.

Esta especificação substitui o token no terminal por um **código numérico de 6 dígitos** (`\d{6}`) enviado por **e-mail real**, além de preparar o backend e o frontend para **hospedagem gratuita na internet**.

---

## 2. Decisão Arquitetural (5 Tabelas + Efêmero em Memória + Anti-Enumeração)
Para preservar o invariante de **5 tabelas em 3FN** (`usuario`, `conta`, `categoria`, `titulo`, `movimentacao`) sem criar tabelas extras nem expor segredos no log:

1. **Geração e armazenamento seguro do código (`RecuperacaoSenhaCodigoService`)**:
   - Código numérico aleatório de 6 dígitos gerado via `SecureRandom` (`000000`–`999999`).
   - Armazenamento efêmero em memória (`ConcurrentHashMap<String, CodigoRegistro>` indexado por e-mail normalizado) — zero tabelas extras no MariaDB.
   - O código nunca é armazenado em texto puro nem impresso no terminal/log: guarda-se apenas `saltHex` aleatório (16 bytes) + `SHA-256(saltHex + ":" + codigo)` + `pwdFingerprint` (`SHA-256(usuario.getSenha())`).
   - Validade padrão de **15 minutos** (`app.auth.reset-code-expiration-minutes=15`) e limite de **5 tentativas falhas** (`app.auth.reset-code-max-attempts=5`), com invalidação imediata ao estourar tentativas, ao expirar, ao ser usado com sucesso ou quando a senha do usuário muda.
   - Comparações criptográficas feitas em tempo constante com `MessageDigest.isEqual`.

2. **Contratos HTTP em `AuthController`**:
   - `POST /api/v1/auth/esqueci-senha` (`{"email"}`):
     - Retorna sempre `200 OK` com mensagem neutra anti-enumeração:
       `"Se houver uma conta ativa associada ao e-mail informado, um código de verificação de 6 dígitos foi enviado para o seu e-mail."`
     - Para contas ativas, gera o código de 6 dígitos e dispara e-mail real via `EmailService`. Falhas de transporte de e-mail são registradas no log **sem** vazar o código ou o endereço de e-mail e sem alterar a resposta HTTP neutra.
     - Para e-mails inexistentes ou inativos, executa trabalho equivalente (`calcularFingerprintSenha`) para mitigar enumeração por tempo de resposta.
   - `POST /api/v1/auth/redefinir-senha` (`{"email", "codigo", "novaSenha"}`):
     - Valida `@Email` em `email`, `@Pattern(regexp = "\\d{6}")` em `codigo` e `@Size(min = 6, max = 255)` em `novaSenha`.
     - Valida e consome o código atomicamente; códigos inválidos, expirados, esgotados ou já utilizados retornam `422 Regra de negócio violada`.
     - Atualiza a senha com BCrypt, garantindo uso único.

3. **Envio de E-mail Real (`EmailService`)**:
   - Suporta seleção automática (`app.mail.provider=auto`) ou explícita via variável de ambiente `MAIL_PROVIDER`:
     - **`brevo`**: API HTTP `https://api.brevo.com/v3/smtp/email` via porta 443 (`BREVO_API_KEY`) — recomendado em nuvem gratuita onde portas SMTP (25/465/587) podem ser bloqueadas.
     - **`resend`**: API HTTP `https://api.resend.com/emails` via porta 443 (`RESEND_API_KEY`).
     - **`smtp`**: `JavaMailSender` (`MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_PASSWORD`) para servidores SMTP tradicionais ou Gmail com Senha de App.
     - **`noop`**: desabilitado para suíte automatizada de testes (`src/test/resources/application.properties`).
   - Em hipótese alguma o código de recuperação ou chaves de API são impressos no terminal/logs.

4. **Preparação para Hospedagem Gratuita na Internet**:
   - `application.properties` parametrizado por variáveis de ambiente (`SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD`, `PORT`, `JWT_SECRET`, `CORS_ALLOWED_ORIGINS`, `MAIL_*`).
   - `CorsConfig` usando `allowedOriginPatterns` configurável via `CORS_ALLOWED_ORIGINS`.
   - Novo endpoint público `GET /api/v1/health` retornando `200 OK` (`{"status":"UP"}`), liberado no `SecurityConfig` e registrado no `DocumentacaoOpenApiTest`.
   - Artefatos de deploy: `financas/Dockerfile`, `financas/.dockerignore`, `render.yaml`, `.env.example` e guia `docs/DEPLOY_GRATUITO.md`.

---

## 3. Fluxo no Frontend (`frontend/`)
- `/recuperar-acesso`:
  - **Etapa 1**: usuário informa o e-mail cadastrado e clica em **"Enviar código por e-mail"** (`POST /auth/esqueci-senha`).
  - Exibe retorno neutro instruindo verificar caixa de entrada e spam (validade de 15 minutos) e preenche o e-mail na Etapa 2.
  - **Etapa 2**: usuário informa **E-mail cadastrado**, **Código de verificação (6 dígitos)** (normalizado para até 6 dígitos numéricos), **Nova senha** e **Confirmar nova senha** (`POST /auth/redefinir-senha`), redirecionando para `/entrar` após sucesso.
  - Nenhuma menção a token ou log de terminal permanece na interface.

---

## 4. Critérios de Aceite
- **Given** chamadas a `POST /api/v1/auth/esqueci-senha` com e-mail cadastrado ativo e e-mail inexistente;
  **Then** ambas retornam `200 OK` com corpo idêntico, `EmailService` é acionado apenas para a conta ativa com um código de 6 dígitos (`\d{6}`), e nenhum código é impresso em log.
- **Given** um código válido enviado para `ana@teste.com`;
  **When** enviado com código incorreto em `POST /api/v1/auth/redefinir-senha`;
  **Then** retorna `422` sem alterar a senha.
- **Given** um código válido enviado para `ana@teste.com`;
  **When** enviado em `POST /api/v1/auth/redefinir-senha` com `email`, `codigo` e `novaSenha` válida;
  **Then** retorna `200 OK`, o login passa a funcionar com a nova senha, e uma segunda tentativa com o mesmo código falha com `422` (uso único).
- **Given** 5 tentativas consecutivas com código inválido para um código ativo;
  **When** ocorre a 6ª tentativa mesmo com o código originalmente correto;
  **Then** o código já foi invalidado e retorna `422`.
- **Given** uma requisição pública `GET /api/v1/health` sem token;
  **Then** retorna `200 OK` com `{"status":"UP"}`.
