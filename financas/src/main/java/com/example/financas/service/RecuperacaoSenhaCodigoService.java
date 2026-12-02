package com.example.financas.service;

import com.example.financas.config.TokenService;
import com.example.financas.entity.Usuario;
import com.example.financas.exception.RegraNegocioException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

@Service
public class RecuperacaoSenhaCodigoService {

  private static final String MENSAGEM_CODIGO_INVALIDO =
      "Código de verificação inválido ou expirado";

  private final SecureRandom secureRandom = new SecureRandom();
  private final Map<String, CodigoRegistro> codigosPorEmail = new ConcurrentHashMap<>();
  private final TokenService tokenService;

  @Value("${app.auth.reset-code-expiration-minutes:15}")
  private int validadeMinutos;

  @Value("${app.auth.reset-code-max-attempts:5}")
  private int maxTentativas;

  public RecuperacaoSenhaCodigoService(TokenService tokenService) {
    this.tokenService = tokenService;
  }

  private record CodigoRegistro(
      Long usuarioId,
      String saltHex,
      String codigoHashHex,
      String pwdFingerprint,
      Instant expiraEm,
      int tentativasFalhas) {}

  public int getValidadeMinutos() {
    return validadeMinutos;
  }

  public String gerarCodigo(Usuario usuario) {
    limparExpirados();
    String emailNormalizado = normalizarEmail(usuario.getEmail());
    String codigo = String.format(Locale.ROOT, "%06d", secureRandom.nextInt(1_000_000));
    byte[] salt = new byte[16];
    secureRandom.nextBytes(salt);
    String saltHex = HexFormat.of().formatHex(salt);
    String codigoHashHex = hashCodigo(saltHex, codigo);
    String pwdFingerprint = tokenService.calcularFingerprintSenha(usuario.getSenha());
    Instant expiraEm = Instant.now().plus(validadeMinutos, ChronoUnit.MINUTES);

    codigosPorEmail.put(
        emailNormalizado,
        new CodigoRegistro(
            usuario.getIdUsuario(),
            saltHex,
            codigoHashHex,
            pwdFingerprint,
            expiraEm,
            0));
    return codigo;
  }

  public void validarEConsumirCodigo(
      String email, String codigoInformado, Usuario usuarioAtual) {
    if (usuarioAtual == null || Boolean.FALSE.equals(usuarioAtual.getAtivo())) {
      throw new RegraNegocioException(MENSAGEM_CODIGO_INVALIDO);
    }

    String emailNormalizado = normalizarEmail(email);
    String codigoLimpo = codigoInformado != null ? codigoInformado.trim() : "";
    String fingerprintAtual = tokenService.calcularFingerprintSenha(usuarioAtual.getSenha());
    AtomicBoolean valido = new AtomicBoolean(false);

    codigosPorEmail.compute(
        emailNormalizado,
        (chave, registro) -> {
          if (registro == null) {
            return null;
          }

          if (Instant.now().isAfter(registro.expiraEm())
              || !registro.usuarioId().equals(usuarioAtual.getIdUsuario())
              || !constanteIgual(registro.pwdFingerprint(), fingerprintAtual)) {
            return null;
          }

          String hashInformado = hashCodigo(registro.saltHex(), codigoLimpo);
          if (!constanteIgual(registro.codigoHashHex(), hashInformado)) {
            int novasTentativas = registro.tentativasFalhas() + 1;
            if (novasTentativas >= maxTentativas) {
              return null;
            }
            return new CodigoRegistro(
                registro.usuarioId(),
                registro.saltHex(),
                registro.codigoHashHex(),
                registro.pwdFingerprint(),
                registro.expiraEm(),
                novasTentativas);
          }

          valido.set(true);
          return null;
        });

    if (!valido.get()) {
      throw new RegraNegocioException(MENSAGEM_CODIGO_INVALIDO);
    }
  }

  public void limparTodos() {
    codigosPorEmail.clear();
  }

  private String normalizarEmail(String email) {
    return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
  }

  private String hashCodigo(String saltHex, String codigo) {
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      byte[] hash =
          digest.digest((saltHex + ":" + codigo).getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(hash);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("Algoritmo SHA-256 indisponível", e);
    }
  }

  private boolean constanteIgual(String a, String b) {
    if (a == null || b == null) {
      return false;
    }
    return MessageDigest.isEqual(
        a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
  }

  private void limparExpirados() {
    Instant agora = Instant.now();
    codigosPorEmail.entrySet().removeIf(entry -> agora.isAfter(entry.getValue().expiraEm()));
  }
}
