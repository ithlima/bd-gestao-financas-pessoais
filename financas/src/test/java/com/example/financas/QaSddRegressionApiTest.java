package com.example.financas;

import com.example.financas.config.TokenService;
import com.example.financas.entity.Usuario;
import com.example.financas.repository.UsuarioRepository;
import com.example.financas.service.EmailService;
import com.example.financas.service.RecuperacaoSenhaCodigoService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.util.Locale;

import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Sql(scripts = "/testdata/10-dados-base.sql")
class QaSddRegressionApiTest {

  @Autowired private MockMvc mockMvc;
  @Autowired private TokenService tokenService;
  @Autowired private UsuarioRepository usuarioRepository;
  @Autowired private PasswordEncoder passwordEncoder;
  @Autowired private RecuperacaoSenhaCodigoService recuperacaoSenhaCodigoService;
  @MockitoSpyBean private EmailService emailService;

  private String tokenAna;

  @BeforeEach
  void setup() {
    recuperacaoSenhaCodigoService.limparTodos();
    Mockito.reset(emailService);
    Usuario ana = usuarioRepository.findById(1L).orElseThrow();
    ana.setSenha(passwordEncoder.encode("segredo123"));
    usuarioRepository.save(ana);
    tokenAna = "Bearer " + tokenService.gerarToken(ana);
  }

  private Long criarPoupancaAna() throws Exception {
    String novaConta =
        """
        {"nome": "Poupança QA", "tipo": "POUPANCA", "saldoInicial": 200.0, "usuarioId": 1}
        """;
    String resp =
        mockMvc
            .perform(
                post("/api/v1/contas")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(novaConta)
                    .header("Authorization", tokenAna))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();
    return Long.valueOf(resp.replaceAll(".*\"idConta\"\\s*:\\s*(\\d+).*", "$1"));
  }

  @Test
  @DisplayName("SPEC-001 (Erro 01): Transferência agendada futura não altera saldo na hora e pode ser estornada")
  void transferenciaAgendadaFuturaNaoAlteraSaldoNaHora() throws Exception {
    Long contaDestinoId = criarPoupancaAna();
    LocalDate futuro = LocalDate.now().plusDays(10);

    String payload =
        String.format(
            Locale.ROOT,
            """
            {
              "contaOrigemId": 1,
              "contaDestinoId": %d,
              "valor": 300.00,
              "data": "%s",
              "descricao": "Reserva futura",
              "agendado": true
            }
            """,
            contaDestinoId,
            futuro);

    mockMvc
        .perform(
            post("/api/v1/movimentacoes/transferir")
                .contentType(MediaType.APPLICATION_JSON)
                .content(payload)
                .header("Authorization", tokenAna))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.agendada").value(true))
        .andExpect(jsonPath("$.data").value(futuro.toString()));

    mockMvc
        .perform(get("/api/v1/contas/1").header("Authorization", tokenAna))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.saldoAtual").value(1000.0));

    mockMvc
        .perform(get("/api/v1/contas/" + contaDestinoId).header("Authorization", tokenAna))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.saldoAtual").value(200.0));

    mockMvc
        .perform(
            get("/api/v1/movimentacoes")
                .param("usuarioId", "1")
                .header("Authorization", tokenAna))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$", hasSize(2)))
        .andExpect(jsonPath("$[0].agendada").value(true))
        .andExpect(jsonPath("$[1].agendada").value(true));

    mockMvc
        .perform(get("/api/v1/contas/1/extrato").header("Authorization", tokenAna))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$", hasSize(1)))
        .andExpect(jsonPath("$[0].agendada").value(true));

    // Cancela/estorna o agendamento e garante que o histórico fique limpo e saldos intactos
    mockMvc
        .perform(post("/api/v1/movimentacoes/1/estornar").header("Authorization", tokenAna))
        .andExpect(status().isNoContent());

    mockMvc
        .perform(
            get("/api/v1/movimentacoes")
                .param("usuarioId", "1")
                .header("Authorization", tokenAna))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$", hasSize(0)));
  }

  @Test
  @DisplayName("SPEC-001: Transferência imediata na data atual altera o saldo na hora")
  void transferenciaImediataNaDataAtualAlteraSaldoNaHora() throws Exception {
    Long contaDestinoId = criarPoupancaAna();
    LocalDate hoje = LocalDate.now();

    String payload =
        String.format(
            Locale.ROOT,
            """
            {
              "contaOrigemId": 1,
              "contaDestinoId": %d,
              "valor": 250.00,
              "data": "%s",
              "descricao": "Agora",
              "agendado": false
            }
            """,
            contaDestinoId,
            hoje);

    mockMvc
        .perform(
            post("/api/v1/movimentacoes/transferir")
                .contentType(MediaType.APPLICATION_JSON)
                .content(payload)
                .header("Authorization", tokenAna))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.agendada").value(false));

    mockMvc
        .perform(get("/api/v1/contas/1").header("Authorization", tokenAna))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.saldoAtual").value(750.0));

    mockMvc
        .perform(get("/api/v1/contas/" + contaDestinoId).header("Authorization", tokenAna))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.saldoAtual").value(450.0));
  }

  @Test
  @DisplayName("SPEC-002 (Erro 02): Bloqueia agendamento com data passada, data atual e imediata com data futura")
  void bloqueiaAgendamentoRetroativoOuInconsistente() throws Exception {
    Long contaDestinoId = criarPoupancaAna();
    LocalDate ontem = LocalDate.now().minusDays(1);
    LocalDate hoje = LocalDate.now();
    LocalDate amanha = LocalDate.now().plusDays(1);

    String agendamentoPassado =
        String.format(
            Locale.ROOT,
            """
            {"contaOrigemId": 1, "contaDestinoId": %d, "valor": 100.0, "data": "%s", "agendado": true}
            """,
            contaDestinoId,
            ontem);

    mockMvc
        .perform(
            post("/api/v1/movimentacoes/transferir")
                .contentType(MediaType.APPLICATION_JSON)
                .content(agendamentoPassado)
                .header("Authorization", tokenAna))
        .andExpect(status().isUnprocessableEntity())
        .andExpect(jsonPath("$.erro").value("Regra de negócio violada"))
        .andExpect(jsonPath("$.mensagem").value(
            "Não é possível agendar uma transferência para uma data anterior à data atual"));

    String agendamentoHoje =
        String.format(
            Locale.ROOT,
            """
            {"contaOrigemId": 1, "contaDestinoId": %d, "valor": 100.0, "data": "%s", "agendado": true}
            """,
            contaDestinoId,
            hoje);

    mockMvc
        .perform(
            post("/api/v1/movimentacoes/transferir")
                .contentType(MediaType.APPLICATION_JSON)
                .content(agendamentoHoje)
                .header("Authorization", tokenAna))
        .andExpect(status().isUnprocessableEntity())
        .andExpect(jsonPath("$.mensagem").value(
            "Para agendar uma transferência, informe uma data futura (posterior à data atual)"));

    String imediataFutura =
        String.format(
            Locale.ROOT,
            """
            {"contaOrigemId": 1, "contaDestinoId": %d, "valor": 100.0, "data": "%s", "agendado": false}
            """,
            contaDestinoId,
            amanha);

    mockMvc
        .perform(
            post("/api/v1/movimentacoes/transferir")
                .contentType(MediaType.APPLICATION_JSON)
                .content(imediataFutura)
                .header("Authorization", tokenAna))
        .andExpect(status().isUnprocessableEntity())
        .andExpect(jsonPath("$.mensagem").value(
            "Transferência imediata não pode ter data futura. Utilize a opção de agendamento"));

    // Nenhuma movimentação pode ter sido gravada e os saldos permanecem intactos
    mockMvc
        .perform(
            get("/api/v1/movimentacoes")
                .param("usuarioId", "1")
                .header("Authorization", tokenAna))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$", hasSize(0)));

    mockMvc
        .perform(get("/api/v1/contas/1").header("Authorization", tokenAna))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.saldoAtual").value(1000.0));
  }

  @Test
  @DisplayName("SPEC-003 / SPEC-006: Recuperação envia código de 6 dígitos por e-mail, é neutra, uso único e limita tentativas")
  void recuperacaoDeSenhaPorCodigoEmailNeutraEUsoUnico() throws Exception {
    String respExistente =
        mockMvc
            .perform(
                post("/api/v1/auth/esqueci-senha")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"email\":\"ana@teste.com\"}"))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();

    String respInexistente =
        mockMvc
            .perform(
                post("/api/v1/auth/esqueci-senha")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"email\":\"naoexiste@teste.com\"}"))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();

    assertEquals(respExistente, respInexistente);

    ArgumentCaptor<String> emailCaptor = ArgumentCaptor.forClass(String.class);
    ArgumentCaptor<String> codigoCaptor = ArgumentCaptor.forClass(String.class);
    Mockito.verify(emailService, Mockito.times(1))
        .enviarCodigoRecuperacaoSenha(
            emailCaptor.capture(), Mockito.any(), codigoCaptor.capture(), Mockito.anyInt());
    assertEquals("ana@teste.com", emailCaptor.getValue());
    String codigoReal = codigoCaptor.getValue();
    assertTrue(codigoReal.matches("\\d{6}"), "Código gerado deve conter exatamente 6 dígitos");

    // Código incorreto falha com 422 sem alterar a senha
    String codigoErrado = "000000".equals(codigoReal) ? "111111" : "000000";
    mockMvc
        .perform(
            post("/api/v1/auth/redefinir-senha")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    String.format(
                        Locale.ROOT,
                        "{\"email\":\"ana@teste.com\",\"codigo\":\"%s\",\"novaSenha\":\"novaSenhaSegura456\"}",
                        codigoErrado)))
        .andExpect(status().isUnprocessableEntity());

    // Redefine a senha com sucesso usando o código recebido por e-mail
    String redefinicao =
        String.format(
            Locale.ROOT,
            "{\"email\":\"ana@teste.com\",\"codigo\":\"%s\",\"novaSenha\":\"novaSenhaSegura456\"}",
            codigoReal);

    mockMvc
        .perform(
            post("/api/v1/auth/redefinir-senha")
                .contentType(MediaType.APPLICATION_JSON)
                .content(redefinicao))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.mensagem").exists());

    // Login com nova senha funciona
    mockMvc
        .perform(
            post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"ana@teste.com\",\"senha\":\"novaSenhaSegura456\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.token").isNotEmpty());

    // Reutilização do mesmo código deve ser bloqueada (uso único)
    mockMvc
        .perform(
            post("/api/v1/auth/redefinir-senha")
                .contentType(MediaType.APPLICATION_JSON)
                .content(redefinicao))
        .andExpect(status().isUnprocessableEntity());

    // Solicita novo código e valida bloqueio após 5 tentativas inválidas
    Mockito.reset(emailService);
    mockMvc
        .perform(
            post("/api/v1/auth/esqueci-senha")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"ana@teste.com\"}"))
        .andExpect(status().isOk());

    ArgumentCaptor<String> segundoCodigoCaptor = ArgumentCaptor.forClass(String.class);
    Mockito.verify(emailService, Mockito.times(1))
        .enviarCodigoRecuperacaoSenha(
            Mockito.eq("ana@teste.com"),
            Mockito.any(),
            segundoCodigoCaptor.capture(),
            Mockito.anyInt());
    String segundoCodigo = segundoCodigoCaptor.getValue();
    String outroErrado = "999999".equals(segundoCodigo) ? "888888" : "999999";

    for (int i = 0; i < 5; i++) {
      mockMvc
          .perform(
              post("/api/v1/auth/redefinir-senha")
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(
                      String.format(
                          Locale.ROOT,
                          "{\"email\":\"ana@teste.com\",\"codigo\":\"%s\",\"novaSenha\":\"outraSenha789\"}",
                          outroErrado)))
          .andExpect(status().isUnprocessableEntity());
    }

    // Após 5 tentativas falhas, até o código correto foi invalidado
    mockMvc
        .perform(
            post("/api/v1/auth/redefinir-senha")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    String.format(
                        Locale.ROOT,
                        "{\"email\":\"ana@teste.com\",\"codigo\":\"%s\",\"novaSenha\":\"outraSenha789\"}",
                        segundoCodigo)))
        .andExpect(status().isUnprocessableEntity());
  }

  @Test
  @DisplayName("SPEC-006: Healthcheck público responde 200 UP sem autenticação")
  void healthcheckPublicoRespondeUp() throws Exception {
    mockMvc
        .perform(get("/api/v1/health"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("UP"));
  }

  @Test
  @DisplayName("SPEC-004 (Erro 04): Cadastro e atualização não permitem enumeração de e-mails")
  void cadastroEAtualizacaoNaoEnumeramUsuarios() throws Exception {
    String duplicado =
        """
        {"nome":"Atacante","email":"ANA@TESTE.COM","senha":"outraSenha123"}
        """;

    String body =
        mockMvc
            .perform(
                post("/api/v1/usuarios")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(duplicado))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.erro").value("Não foi possível concluir o cadastro"))
            .andReturn()
            .getResponse()
            .getContentAsString();

    String lower = body.toLowerCase(Locale.ROOT);
    assertFalse(lower.contains("já existe"));
    assertFalse(lower.contains("já está em uso"));
    assertFalse(lower.contains("duplicado"));
    assertFalse(lower.contains("ana@teste.com"));

    // Senha original da Ana não pode ter sido alterada
    Usuario ana = usuarioRepository.findByEmail("ana@teste.com").orElseThrow();
    assertTrue(passwordEncoder.matches("segredo123", ana.getSenha()));

    // Atualização tentando usar e-mail de Bruno também retorna erro neutro sem vazar e-mail
    String atualizarParaBruno =
        """
        {"nome":"Ana","email":"bruno@teste.com","senha":"segredo123","ativo":true}
        """;
    String bodyUpdate =
        mockMvc
            .perform(
                put("/api/v1/usuarios/1")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(atualizarParaBruno)
                    .header("Authorization", tokenAna))
            .andExpect(status().isBadRequest())
            .andReturn()
            .getResponse()
            .getContentAsString();

    assertFalse(bodyUpdate.toLowerCase(Locale.ROOT).contains("bruno@teste.com"));
    assertFalse(bodyUpdate.toLowerCase(Locale.ROOT).contains("já existe"));
  }

  @Test
  @DisplayName("SPEC-005 (Erros 01 e 05): Movimentação avulsa agendada futura não altera saldo nem DRE realizada")
  void movimentacaoAvulsaAgendadaFuturaNaoAlteraSaldoNemDreRealizada() throws Exception {
    LocalDate futuro = LocalDate.now().plusDays(7);
    LocalDate inicioDre = LocalDate.now();
    LocalDate fimDre = futuro.plusDays(1);

    String payload =
        String.format(
            Locale.ROOT,
            """
            {
              "descricao": "Seguro anual agendado",
              "valor": 400.00,
              "tipo": "DESPESA",
              "data": "%s",
              "categoriaId": 1,
              "contaId": 1,
              "usuarioId": 1,
              "agendado": true
            }
            """,
            futuro);

    String resp =
        mockMvc
            .perform(
                post("/api/v1/movimentacoes")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(payload)
                    .header("Authorization", tokenAna))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.agendada").value(true))
            .andExpect(jsonPath("$.data").value(futuro.toString()))
            .andReturn()
            .getResponse()
            .getContentAsString();

    Long movId = Long.valueOf(resp.replaceAll(".*\"idMovimentacao\"\\s*:\\s*(\\d+).*", "$1"));

    // Saldo da conta 1 deve permanecer intacto (R$ 1.000,00)
    mockMvc
        .perform(get("/api/v1/contas/1").header("Authorization", tokenAna))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.saldoAtual").value(1000.0));

    // DRE realizada do período até o futuro não pode somar o agendamento futuro
    mockMvc
        .perform(
            get("/api/v1/dre")
                .param("usuarioId", "1")
                .param("inicio", inicioDre.toString())
                .param("fim", fimDre.toString())
                .param("modo", "comparativo")
                .header("Authorization", tokenAna))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalDespesasRealizadas").value(0));

    // Cancelar/estornar remove o lançamento futuro sem impacto
    mockMvc
        .perform(post("/api/v1/movimentacoes/" + movId + "/estornar").header("Authorization", tokenAna))
        .andExpect(status().isNoContent());

    mockMvc
        .perform(
            get("/api/v1/movimentacoes")
                .param("usuarioId", "1")
                .header("Authorization", tokenAna))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$", hasSize(0)));
  }

  @Test
  @DisplayName("SPEC-005: Bloqueia movimentação avulsa agendada com data <= hoje e imediata com data futura")
  void bloqueiaMovimentacaoAvulsaComModoInconsistente() throws Exception {
    LocalDate ontem = LocalDate.now().minusDays(1);
    LocalDate hoje = LocalDate.now();
    LocalDate amanha = LocalDate.now().plusDays(1);

    String agendamentoPassado =
        String.format(
            Locale.ROOT,
            """
            {
              "descricao": "Passada",
              "valor": 50.0,
              "tipo": "DESPESA",
              "data": "%s",
              "categoriaId": 1,
              "contaId": 1,
              "usuarioId": 1,
              "agendado": true
            }
            """,
            ontem);

    mockMvc
        .perform(
            post("/api/v1/movimentacoes")
                .contentType(MediaType.APPLICATION_JSON)
                .content(agendamentoPassado)
                .header("Authorization", tokenAna))
        .andExpect(status().isUnprocessableEntity())
        .andExpect(jsonPath("$.mensagem").value(
            "Não é possível agendar uma movimentação para uma data anterior à data atual"));

    String agendamentoHoje =
        String.format(
            Locale.ROOT,
            """
            {
              "descricao": "Hoje",
              "valor": 50.0,
              "tipo": "DESPESA",
              "data": "%s",
              "categoriaId": 1,
              "contaId": 1,
              "usuarioId": 1,
              "agendado": true
            }
            """,
            hoje);

    mockMvc
        .perform(
            post("/api/v1/movimentacoes")
                .contentType(MediaType.APPLICATION_JSON)
                .content(agendamentoHoje)
                .header("Authorization", tokenAna))
        .andExpect(status().isUnprocessableEntity())
        .andExpect(jsonPath("$.mensagem").value(
            "Para agendar uma movimentação, informe uma data futura (posterior à data atual)"));

    String imediataFutura =
        String.format(
            Locale.ROOT,
            """
            {
              "descricao": "Futura imediata",
              "valor": 50.0,
              "tipo": "DESPESA",
              "data": "%s",
              "categoriaId": 1,
              "contaId": 1,
              "usuarioId": 1,
              "agendado": false
            }
            """,
            amanha);

    mockMvc
        .perform(
            post("/api/v1/movimentacoes")
                .contentType(MediaType.APPLICATION_JSON)
                .content(imediataFutura)
                .header("Authorization", tokenAna))
        .andExpect(status().isUnprocessableEntity())
        .andExpect(jsonPath("$.mensagem").value(
            "Movimentação imediata não pode ter data futura. Utilize a opção de agendamento"));
  }
}
