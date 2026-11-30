# SPEC-004 — Prevenção de Enumeração de Usuários no Cadastro e Atualização (Erro QA 04)

## 1. Contexto e Causa Raiz
Ao tentar cadastrar um usuário com um e-mail já existente em `POST /api/v1/usuarios`:
1. `UsuarioService.criar` lançava `RecursoDuplicadoException("Já existe um usuário com o e-mail " + emailNormalizado)` mapeado para `409 Registro duplicado`.
2. Essa resposta confirmava explicitamente para um atacante não autenticado que o e-mail estava cadastrado na base (**User Enumeration**), violando boas práticas de segurança e os requisitos de proteção do sistema.
3. O mesmo vazamento ocorria ao tentar alterar o e-mail em `PUT /api/v1/usuarios/{id}` para um e-mail pertencente a outro usuário.

## 2. Solução Especificada
### Backend (`financas/`)
1. Criar `CadastroNaoConcluidoException` mapeada em `GlobalExceptionHandler` para HTTP `400 Bad Request` (`erro = "Não foi possível concluir o cadastro"`, `detalhes = []`), sem ecoar o endereço de e-mail nem confirmar existência prévia de conta.
2. Em `UsuarioService.criar`:
   - Executar `passwordEncoder.encode(request.senha())` **antes** da checagem de duplicidade para manter custo temporal semelhante e evitar side-channel óbvio de tempo.
   - Caso `usuarioRepository.existsByEmail(emailNormalizado)` seja `true`, lançar `CadastroNaoConcluidoException` com a mensagem neutra:
     `"Não foi possível concluir o cadastro com os dados informados. Verifique as informações ou, caso já possua conta, faça login ou recupere sua senha"`.
   - Caso o usuário seja novo, persistir normalmente e retornar `201 Created`.
3. Em `UsuarioService.atualizar`:
   - Caso o novo e-mail pertença a outro usuário, lançar `CadastroNaoConcluidoException` com mensagem neutra:
     `"Não foi possível atualizar os dados da conta com as informações fornecidas"`.
4. Em `GlobalExceptionHandler.tratarIntegridade`:
   - Se uma `DataIntegrityViolationException` ocorrer em `/api/v1/usuarios` por condição de corrida de unicidade, responder com `400` neutro e `detalhes = []` (sem expor constraint ou `Duplicate entry`).
5. Atualizar `UsuarioController` (`@Operation`) e `TratamentoDeErrosApiTest` para o novo contrato neutro.

### Frontend (`frontend/`)
- Em `frontend/src/app/(auth)/cadastro/page.tsx`, além do toast padrão vindo da resposta neutra da API, exibir um bloco informativo neutro quando o cadastro não puder ser concluído, oferecendo atalhos para `/entrar` e `/recuperar-acesso` sem afirmar que o e-mail já está em uso.

## 3. Critérios de Aceite
- **Given** um e-mail já cadastrado (ex.: `ana@teste.com`);
  **When** um cliente envia `POST /api/v1/usuarios` com `ana@teste.com` ou `ANA@TESTE.COM`;
  **Then** a API responde `400` no formato `ErroResponse`, sem nenhuma ocorrência de `"já existe"`, `"já está em uso"`, `"duplicado"` ou do e-mail `"ana@teste.com"` no corpo da resposta, e a senha original da conta existente permanece intacta.
