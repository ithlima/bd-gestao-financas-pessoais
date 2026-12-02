# Guia de Hospedagem Gratuita na Internet e Envio Real de E-mails

Este guia descreve como publicar o sistema **Gerenciador de Finanças Pessoais** na internet com **custo zero** (planos gratuitos sem cartão de crédito obrigatório) e envio real de códigos de 6 dígitos para recuperação de senha.

---

## Arquitetura Recomendada (100% Gratuita)

| Camada | Provedor Gratuito | Limite do Plano Free | Por que usar |
|---|---|---|---|
| **Frontend (Next.js 16)** | **Vercel** | 100 GB banda/mês, HTTPS automático | Suporte nativo ao Next.js e proxy `/api/v1/*` via `API_URL` |
| **Backend (Java 21 / Spring Boot)** | **Render** (`render.yaml`) | 750 horas/mês, 512 MB RAM | Build direto via `financas/Dockerfile` e healthcheck em `/api/v1/health` |
| **Banco de Dados (MySQL / MariaDB)** | **Aiven Free MySQL** (ou **TiDB Cloud Serverless**) | Aiven: 1 GB / TiDB: 5 GB | Compatível com `mariadb-java-client` e preserva o schema de 5 tabelas |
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

## Passo 2 — Criar o Banco de Dados Gratuito na Nuvem

### Opção A: Aiven Free MySQL (1 GB gratuito)
1. Crie uma conta em **aiven.io** e crie um serviço **MySQL** no plano **Free**.
2. Copie os dados de conexão (`Host`, `Port`, `Database`, `User`, `Password`).
3. Monte a URL JDBC para o driver MariaDB usando SSL:
   ```text
   jdbc:mariadb://<HOST>:<PORTA>/<DATABASE>?sslMode=trust
   ```
   *(Substitua `<DATABASE>` pelo nome do banco criado no painel, normalmente `defaultdb`, ou crie o banco `financas`.)*

### Opção B: TiDB Cloud Serverless (5 GB gratuitos)
1. Crie um cluster **Serverless** gratuito em **tidbcloud.com** e defina a senha do usuário.
2. Crie o banco `financas` no SQL Editor (`CREATE DATABASE IF NOT EXISTS financas CHARACTER SET utf8mb4;`).
3. Monte a URL JDBC:
   ```text
   jdbc:mariadb://<HOST>:4000/financas?sslMode=trust
   ```

---

## Passo 3 — Publicar o Backend no Render (Grátis)

O repositório já inclui [`financas/Dockerfile`](../financas/Dockerfile) e [`render.yaml`](../render.yaml).

1. Envie o repositório atualizado para o GitHub.
2. Acesse **dashboard.render.com → New + → Blueprint** (ou **Web Service** apontando para `financas` com runtime `Docker`) e selecione seu repositório.
3. Preencha as variáveis de ambiente solicitadas:
   - `SPRING_DATASOURCE_URL`: URL JDBC do Passo 2
   - `SPRING_DATASOURCE_USERNAME`: usuário do banco
   - `SPRING_DATASOURCE_PASSWORD`: senha do banco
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
