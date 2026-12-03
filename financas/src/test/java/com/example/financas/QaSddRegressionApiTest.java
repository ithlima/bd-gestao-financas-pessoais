package com.example.financas;

import com.example.financas.config.TokenService;
import com.example.financas.entity.Usuario;
import com.example.financas.repository.UsuarioRepository;
import com.example.financas.service.EmailService;
import com.example.financas.service.RecuperacaoSenhaCodigoService;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.PersistenceUnit;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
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
  @PersistenceUnit private EntityManagerFactory entityManagerFactory;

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

  @Test
  @DisplayName("SPEC-007: Listagens e resumo executam número constante de queries SQL (sem N+1)")
  void listagensEResumoExecutamNumeroConstanteDeQueriesSql() throws Exception {
    Long poupancaId = criarPoupancaAna();
    LocalDate hoje = LocalDate.now();
    LocalDate ontem = hoje.minusDays(2);
    LocalDate amanha = hoje.plusDays(3);

    // 6 títulos (3 despesas em categorias distintas + 3 receitas, misturando vencidos e a vencer)
    Long t1 = criarTituloApi("Aluguel", "1200.00", ontem, "DESPESA", 1L);
    Long t2 = criarTituloApi("Cinema", "120.00", amanha, "DESPESA", 3L);
    criarTituloApi("Internet", "100.00", ontem, "DESPESA", 1L);
    Long t4 = criarTituloApi("Salário", "5000.00", hoje, "RECEITA", 2L);
    Long t5 = criarTituloApi("Bônus", "800.00", amanha, "RECEITA", 2L);
    criarTituloApi("Reembolso", "250.00", ontem, "RECEITA", 2L);

    // Liquidações parciais e totais (4 movimentações vinculadas)
    pagarOuReceberApi(t1, "pagar", "600.00", hoje, 1L);
    pagarOuReceberApi(t2, "pagar", "50.00", hoje, 1L);
    pagarOuReceberApi(t4, "receber", "5000.00", hoje, 1L);
    pagarOuReceberApi(t5, "receber", "300.00", hoje, 1L);

    // 2 movimentações avulsas + 1 transferência pareada (4 movimentações extras => 8 no total)
    criarMovimentacaoAvulsaApi("Café", "20.00", "DESPESA", hoje, 3L, 1L);
    criarMovimentacaoAvulsaApi("Cashback", "15.00", "RECEITA", hoje, 2L, 1L);
    mockMvc
        .perform(
            post("/api/v1/movimentacoes/transferir")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    String.format(
                        Locale.ROOT,
                        """
                        {"contaOrigemId": 1, "contaDestinoId": %d, "valor": 100.0, "data": "%s", "agendado": false}
                        """,
                        poupancaId,
                        hoje))
                .header("Authorization", tokenAna))
        .andExpect(status().isOk());

    Statistics stats = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
    boolean anteriormenteAtivo = stats.isStatisticsEnabled();
    stats.setStatisticsEnabled(true);
    try {
      stats.clear();
      mockMvc
          .perform(get("/api/v1/usuarios/me").header("Authorization", tokenAna))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.email").value("ana@teste.com"));
      long queriesMe = stats.getPrepareStatementCount();
      assertTrue(queriesMe <= 1, "Esperava <= 1 query em /usuarios/me, executou: " + queriesMe);

      stats.clear();
      mockMvc
          .perform(get("/api/v1/titulos").param("usuarioId", "1").header("Authorization", tokenAna))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$", hasSize(6)));
      long queriesTitulos = stats.getPrepareStatementCount();
      assertTrue(
          queriesTitulos <= 3,
          "Esperava <= 3 queries em /titulos (sem N+1), executou: " + queriesTitulos);

      stats.clear();
      mockMvc
          .perform(
              get("/api/v1/resumo-financeiro")
                  .param("usuarioId", "1")
                  .header("Authorization", tokenAna))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.totalAPagar").value(770.0))
          .andExpect(jsonPath("$.totalAReceber").value(750.0));
      long queriesResumo = stats.getPrepareStatementCount();
      assertTrue(
          queriesResumo <= 4,
          "Esperava <= 4 queries em /resumo-financeiro (sem N+1), executou: " + queriesResumo);

      stats.clear();
      mockMvc
          .perform(
              get("/api/v1/movimentacoes")
                  .param("usuarioId", "1")
                  .header("Authorization", tokenAna))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$", hasSize(8)));
      long queriesMovs = stats.getPrepareStatementCount();
      assertTrue(
          queriesMovs <= 2,
          "Esperava <= 2 queries em /movimentacoes (sem N+1), executou: " + queriesMovs);

      stats.clear();
      mockMvc
          .perform(
              get("/api/v1/dre")
                  .param("usuarioId", "1")
                  .param("inicio", ontem.minusDays(5).toString())
                  .param("fim", amanha.plusDays(5).toString())
                  .param("modo", "comparativo")
                  .header("Authorization", tokenAna))
          .andExpect(status().isOk());
      long queriesDre = stats.getPrepareStatementCount();
      assertTrue(
          queriesDre <= 5,
          "Esperava <= 5 queries em /dre (sem N+1), executou: " + queriesDre);
    } finally {
      stats.setStatisticsEnabled(anteriormenteAtivo);
    }
  }

  private Long criarTituloApi(
      String descricao, String valor, LocalDate vencimento, String tipo, Long categoriaId)
      throws Exception {
    String payload =
        String.format(
            Locale.ROOT,
            """
            {"descricao":"%s","valorPrevisto":%s,"dataVencimento":"%s","tipo":"%s","categoriaId":%d,"usuarioId":1}
            """,
            descricao,
            valor,
            vencimento,
            tipo,
            categoriaId);
    String resp =
        mockMvc
            .perform(
                post("/api/v1/titulos")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(payload)
                    .header("Authorization", tokenAna))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();
    return Long.valueOf(resp.replaceAll(".*\"idTitulo\"\\s*:\\s*(\\d+).*", "$1"));
  }

  private void pagarOuReceberApi(
      Long tituloId, String acao, String valor, LocalDate data, Long contaId) throws Exception {
    String payload =
        String.format(
            Locale.ROOT,
            """
            {"valor":%s,"data":"%s","contaId":%d,"usuarioId":1}
            """,
            valor,
            data,
            contaId);
    mockMvc
        .perform(
            post("/api/v1/titulos/" + tituloId + "/" + acao)
                .contentType(MediaType.APPLICATION_JSON)
                .content(payload)
                .header("Authorization", tokenAna))
        .andExpect(status().isOk());
  }

  private void criarMovimentacaoAvulsaApi(
      String descricao,
      String valor,
      String tipo,
      LocalDate data,
      Long categoriaId,
      Long contaId)
      throws Exception {
    String payload =
        String.format(
            Locale.ROOT,
            """
            {"descricao":"%s","valor":%s,"tipo":"%s","data":"%s","categoriaId":%d,"contaId":%d,"usuarioId":1,"agendado":false}
            """,
            descricao,
            valor,
            tipo,
            data,
            categoriaId,
            contaId);
    mockMvc
        .perform(
            post("/api/v1/movimentacoes")
                .contentType(MediaType.APPLICATION_JSON)
                .content(payload)
                .header("Authorization", tokenAna))
        .andExpect(status().isCreated());
  }
}
