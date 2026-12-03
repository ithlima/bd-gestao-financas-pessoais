package com.example.financas.config;

import com.example.financas.entity.Usuario;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Date;
import java.util.HexFormat;

@Service
public class TokenService {

  private static final Logger log = LoggerFactory.getLogger(TokenService.class);
  private static final String DEFAULT_DEV_SECRET = "minha-chave-secreta-muito-segura-e-longa-para-jwt";
  private static final String PURPOSE_ACCESS = "ACCESS";

  @Value("${jwt.secret:" + DEFAULT_DEV_SECRET + "}")
  private String secret;

  @Value("${jwt.expiration:86400000}")
  private Long expiration;

  private SecretKey signingKey;

  @PostConstruct
  void validarConfiguracao() {
    if (DEFAULT_DEV_SECRET.equals(secret)) {
      log.warn("JWT usando chave padrão de desenvolvimento. Configure a propriedade/variável 'jwt.secret' em produção.");
    }
    if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < 32) {
      throw new IllegalStateException("jwt.secret deve ter pelo menos 32 bytes para assinatura HS256/HS384");
    }
    this.signingKey = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
  }

  private SecretKey getSigningKey() {
    if (signingKey == null) {
      signingKey = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
    }
    return signingKey;
  }

  public String gerarToken(Usuario usuario) {
    return Jwts.builder()
        .subject(usuario.getIdUsuario().toString())
        .claim("email", usuario.getEmail())
        .claim("purpose", PURPOSE_ACCESS)
        .issuedAt(new Date())
        .expiration(new Date(System.currentTimeMillis() + expiration))
        .signWith(getSigningKey())
        .compact();
  }

  public String getSubject(String token) {
    Claims payload = Jwts.parser()
        .verifyWith(getSigningKey())
        .build()
        .parseSignedClaims(token)
        .getPayload();
    String purpose = payload.get("purpose", String.class);
    if (purpose != null && !PURPOSE_ACCESS.equals(purpose)) {
      throw new IllegalArgumentException("Token não permitido para autenticação de sessão");
    }
    String subject = payload.getSubject();
    if (subject == null || subject.isBlank()) {
      throw new IllegalArgumentException("Token JWT sem subject válido");
    }
    return subject;
  }

  public String calcularFingerprintSenha(String senhaHash) {
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      byte[] hash = digest.digest((senhaHash != null ? senhaHash : "").getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(hash);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("Algoritmo SHA-256 indisponível", e);
    }
  }
}
