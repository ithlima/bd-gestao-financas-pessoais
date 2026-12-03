# Guia de Hospedagem Gratuita na Internet e Envio Real de E-mails

Este guia descreve como publicar o sistema **Gerenciador de Finanças Pessoais** na internet com **custo zero** (planos gratuitos sem cartão de crédito obrigatório) e envio real de códigos de 6 dígitos para recuperação de senha.

---

## Arquitetura Recomendada (100% Gratuita)

| Camada | Provedor Gratuito | Limite do Plano Free | Por que usar |
|---|---|---|---|
| **Frontend (Next.js 16)** | **Vercel** | 100 GB banda/mês, HTTPS automático | Suporte nativo ao Next.js e proxy `/api/v1/*` via `API_URL` |
| **Backend (Java 21 / Spring Boot)** | **Render** (`render.yaml`) | 750 horas/mês, 512 MB RAM | Build direto via `financas/Dockerfile` e healthcheck em `/api/v1/health` |
| **Banco de Dados (MySQL / MariaDB)** | **TiDB Cloud Starter** | 5 GB armazenamento, 50M RUs/mês | Gratuito sem cartão de crédito, compatível com `mariadb-java-client` e preserva as 5 tabelas |
| **E-mail Transacional** | **Brevo API HTTP** (ou **Resend** / **Gmail SMTP**) | Brevo: 300 e-mails/dia | Funciona via HTTPS (porta 443), evitando bloqueios de porta SMTP em nuvens gratuitas, e aceita remetente Gmail/Outlook verificado sem exigir domínio próprio |

> **Nota sobre o plano gratuito do Render:** após ~15 minutos sem acessos, o serviço entra em repouso (*sleep*) e a primeira requisição leva cerca de 30 a 50 segundos para acordar (*cold start*). Como os códigos de recuperação ficam em memória (preservando as 5 tabelas do banco), um reinício do container invalida códigos pendentes — basta solicitar um novo código.

---

## Passo 1 — Configurar o Envio de E-mail Real (Brevo — Recomendado)

1. Crie uma conta gratuita em **brevo.com** (não exige domínio próprio).
2. No painel da Brevo, acesse **Senders, Domains & IPs → Senders** e verifique o seu endereço de e-mail pessoal (ex.: `seuemail@gmail.com`) que aparecerá como remetente (`MAIL_FROM`).
3. Acesse **SMTP & API → API Keys → Generate a new API key** e copie a chave (`xkeysib-...`).
4. Guarde:
   - `MAIL_PROVIDER=brevo`
   - `MAIL_FROM=seuemail@gmail.com`
   - `MAIL_FROM_NAME=Finanças Pessoais`
   - `BREVO_API_KEY=<sua-chave-api>`

### Alternativa para testes locais: Gmail SMTP (Senha de App)
Se quiser testar envio real de e-mail direto da sua máquina antes de subir para a nuvem:
1. Ative a **Verificação em duas etapas** na sua Conta Google.
2. Em **Segurança → Senhas de app**, gere uma senha de 16 caracteres para "Outro / Finanças".
3. Defina as variáveis de ambiente ao rodar o backend localmente:
   - `MAIL_PROVIDER=smtp`
   - `MAIL_HOST=smtp.gmail.com`
   - `MAIL_PORT=587`
   - `MAIL_USERNAME=seuemail@gmail.com`
   - `MAIL_PASSWORD=<senha-de-app-de-16-caracteres>`
   - `MAIL_FROM=seuemail@gmail.com`

---

## Passo 2 — Criar o Banco de Dados Gratuito na Nuvem (TiDB Cloud Starter)

1. Crie uma conta gratuita em **tidbcloud.com** (sem cartão de crédito) e crie um cluster no plano **Starter** (`$0/month`).
2. Clique em **Connect**, gere uma senha (**Generate Password**) e anote `Host`, `Port` (`4000`), `User` e `Password`.
3. Monte a URL JDBC usando SSL e criação automática do schema:
   ```text
   jdbc:mariadb://<HOST>:4000/financas?createDatabaseIfNotExist=true&sslMode=trust
   ```

---

## Passo 3 — Publicar o Backend no Render (Grátis)

O repositório já inclui [`financas/Dockerfile`](../financas/Dockerfile) e [`render.yaml`](../render.yaml).

1. Envie o repositório atualizado para o GitHub.
2. Acesse **dashboard.render.com → New + → Web Service** (ou **Blueprint**), selecione seu repositório, defina **Root Directory** = `financas` e **Runtime** = `Docker` (`Free`).
3. Preencha as variáveis de ambiente solicitadas:
   - `SPRING_DATASOURCE_URL`: URL JDBC do Passo 2
   - `SPRING_DATASOURCE_USERNAME`: usuário do banco
   - `SPRING_DATASOURCE_PASSWORD`: senha do banco
   - `SPRING_JPA_PROPERTIES_HIBERNATE_DIALECT`: `org.hibernate.dialect.MySQLDialect` *(necessário no TiDB Cloud para evitar `alter table if exists`)*
   - `JWT_SECRET`: se não for gerada automaticamente, informe uma string aleatória com pelo menos 32 caracteres
   - `JPA_DDL_AUTO`: `update`
   - `JPA_SHOW_SQL`: `false`
   - `CORS_ALLOWED_ORIGINS`: inicialmente `http://localhost:5173` (atualize no Passo 4 com a URL final da Vercel)
   - `MAIL_PROVIDER`: `brevo`
   - `MAIL_FROM`: e-mail verificado na Brevo
   - `MAIL_FROM_NAME`: `Finanças Pessoais`
   - `BREVO_API_KEY`: sua chave da Brevo
4. Aguarde o deploy concluir e valide o healthcheck acessando:
   ```text
   https://<seu-servico>.onrender.com/api/v1/health
   ```
   A resposta esperada é `{"status":"UP"}`.

---

## Passo 4 — Publicar o Frontend na Vercel (Grátis)

1. Acesse **vercel.com → Add New… → Project** e importe o mesmo repositório do GitHub.
2. Em **Root Directory**, clique em **Edit** e selecione `frontend`.
3. Em **Environment Variables**, adicione:
   - `API_URL` = `https://<seu-servico>.onrender.com` *(sem barra `/` no final)*
4. Clique em **Deploy**.
5. Assim que a Vercel gerar a URL pública (ex.: `https://financas-pessoais.vercel.app`), volte no painel do **Render → Environment** e atualize:
   - `CORS_ALLOWED_ORIGINS` = `https://financas-pessoais.vercel.app,https://*.vercel.app`
6. Salve no Render para aplicar o CORS.

---

## Checklist de Validação na Internet

1. Acesse `https://<seu-app>.vercel.app/cadastro` e crie uma conta com um e-mail real seu.
2. Faça login em `/entrar` e verifique a criação de contas, categorias, títulos e movimentações.
3. Saia da conta e acesse `/entrar → Esqueci minha senha`.
4. Informe o e-mail cadastrado e clique em **Enviar código por e-mail**.
5. Confira o recebimento do e-mail com o **código de 6 dígitos**, informe-o na tela e defina a nova senha.
6. Confirme que o login funciona com a nova senha e que reutilizar o mesmo código falha.

---

## Dicas de Desempenho em Produção (Render Free + TiDB)

- **Reduzir tempo de *cold start*:** após o primeiro deploy criar as 5 tabelas no TiDB Cloud, altere a variável `JPA_DDL_AUTO` de `update` para `none` no painel do Render. Isso evita que o Hibernate consulte metadados do schema remoto a cada inicialização.
- **Evitar hibernação nos horários de uso:** configure um monitor gratuito (ex.: **UptimeRobot** ou **Cron-job.org**) para fazer um `GET https://<seu-servico>.onrender.com/api/v1/health` a cada 10–14 minutos durante os períodos em que o sistema precisar responder instantaneamente.
- **Pool de conexões HikariCP em nuvem:** o backend já vem configurado com padrões seguros para bancos serverless (`max-lifetime=240000` ms, `idle-timeout=120000` ms, `keepalive-time=60000` ms, `maximum-pool-size=5`), ajustáveis via variáveis `HIKARI_MAX_POOL_SIZE`, `HIKARI_MAX_LIFETIME_MS` e `HIKARI_KEEPALIVE_TIME_MS`.
