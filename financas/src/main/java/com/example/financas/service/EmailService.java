package com.example.financas.service;

import jakarta.annotation.PostConstruct;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
public class EmailService {

  private static final Logger log = LoggerFactory.getLogger(EmailService.class);
  private static final URI BREVO_API_URI = URI.create("https://api.brevo.com/v3/smtp/email");
  private static final URI RESEND_API_URI = URI.create("https://api.resend.com/emails");
  private static final Duration HTTP_TIMEOUT = Duration.ofSeconds(10);

  private final ObjectProvider<JavaMailSender> javaMailSenderProvider;
  private final ObjectMapper objectMapper;
  private final HttpClient httpClient;

  @Value("${app.mail.provider:auto}")
  private String provider;

  @Value("${app.mail.from:}")
  private String fromAddress;

  @Value("${app.mail.from-name:Finanças Pessoais}")
  private String fromName;

  @Value("${app.mail.brevo-api-key:}")
  private String brevoApiKey;

  @Value("${app.mail.resend-api-key:}")
  private String resendApiKey;

  @Value("${spring.mail.host:}")
  private String smtpHost;

  @Value("${spring.mail.username:}")
  private String smtpUsername;

  public EmailService(
      ObjectProvider<JavaMailSender> javaMailSenderProvider, ObjectMapper objectMapper) {
    this.javaMailSenderProvider = javaMailSenderProvider;
    this.objectMapper = objectMapper;
    this.httpClient = HttpClient.newBuilder().connectTimeout(HTTP_TIMEOUT).build();
  }

  @PostConstruct
  void logarProvedorConfigurado() {
    String ativo = resolverProvedorEfetivo();
    if ("UNCONFIGURED".equals(ativo)) {
      log.warn(
          "Nenhum provedor de e-mail configurado (BREVO_API_KEY, RESEND_API_KEY ou MAIL_HOST). "
              + "O envio de códigos de recuperação falhará até a configuração.");
    } else {
      log.info("Serviço de e-mail inicializado no modo: {}", ativo);
    }
  }

  public void enviarCodigoRecuperacaoSenha(
      String destinatario, String nomeUsuario, String codigo, int validadeMinutos) {
    String provedor = resolverProvedorEfetivo();
    if ("NOOP".equals(provedor)) {
      return;
    }

    String assunto = "Seu código de recuperação de senha — Finanças Pessoais";
    String nomeExibicao =
        (nomeUsuario != null && !nomeUsuario.isBlank()) ? nomeUsuario.trim() : "usuário";
    String textoPlano = montarTextoPlano(nomeExibicao, codigo, validadeMinutos);
    String html = montarHtml(nomeExibicao, codigo, validadeMinutos);

    switch (provedor) {
      case "BREVO" -> enviarViaBrevo(destinatario, nomeExibicao, assunto, textoPlano, html);
      case "RESEND" -> enviarViaResend(destinatario, assunto, textoPlano, html);
      case "SMTP" -> enviarViaSmtp(destinatario, assunto, textoPlano, html);
      default ->
          throw new IllegalStateException(
              "Nenhum provedor de e-mail configurado. Defina BREVO_API_KEY, RESEND_API_KEY ou MAIL_HOST.");
    }
  }

  private String resolverProvedorEfetivo() {
    String modo = provider == null ? "auto" : provider.trim().toLowerCase(Locale.ROOT);
    return switch (modo) {
      case "noop" -> "NOOP";
      case "brevo" -> "BREVO";
      case "resend" -> "RESEND";
      case "smtp" -> "SMTP";
      default -> {
        if (hasText(brevoApiKey)) {
          yield "BREVO";
        }
        if (hasText(resendApiKey)) {
          yield "RESEND";
        }
        if (hasText(smtpHost)) {
          yield "SMTP";
        }
        yield "UNCONFIGURED";
      }
    };
  }

  private void enviarViaBrevo(
      String destinatario, String nomeDestinatario, String assunto, String texto, String html) {
    if (!hasText(brevoApiKey)) {
      throw new IllegalStateException("BREVO_API_KEY não configurada");
    }
    String remetente = resolverRemetente();
    Map<String, Object> payload =
        Map.of(
            "sender", Map.of("name", fromName, "email", remetente),
            "to", List.of(Map.of("email", destinatario, "name", nomeDestinatario)),
            "subject", assunto,
            "htmlContent", html,
            "textContent", texto);

    enviarHttpJson(
        BREVO_API_URI,
        Map.of("api-key", brevoApiKey.trim(), "accept", "application/json"),
        payload,
        "Brevo");
  }

  private void enviarViaResend(
      String destinatario, String assunto, String texto, String html) {
    if (!hasText(resendApiKey)) {
      throw new IllegalStateException("RESEND_API_KEY não configurada");
    }
    String remetente = resolverRemetente();
    String fromFormatado = hasText(fromName) ? fromName.trim() + " <" + remetente + ">" : remetente;
    Map<String, Object> payload =
        Map.of(
            "from", fromFormatado,
            "to", List.of(destinatario),
            "subject", assunto,
            "html", html,
            "text", texto);

    enviarHttpJson(
        RESEND_API_URI,
        Map.of("Authorization", "Bearer " + resendApiKey.trim()),
        payload,
        "Resend");
  }

  private void enviarHttpJson(
      URI uri, Map<String, String> headers, Map<String, Object> payload, String nomeProvedor) {
    try {
      String json = objectMapper.writeValueAsString(payload);
      HttpRequest.Builder builder =
          HttpRequest.newBuilder(uri)
              .timeout(HTTP_TIMEOUT)
              .header("Content-Type", "application/json")
              .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8));
      headers.forEach(builder::header);

      HttpResponse<String> response =
          httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
      if (response.statusCode() < 200 || response.statusCode() >= 300) {
        throw new IllegalStateException(
            "Provedor " + nomeProvedor + " respondeu com status HTTP " + response.statusCode());
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Envio via " + nomeProvedor + " interrompido", e);
    } catch (IOException e) {
      throw new IllegalStateException(
          "Erro de comunicação com o provedor " + nomeProvedor + ": " + e.getMessage(), e);
    }
  }

  private void enviarViaSmtp(
      String destinatario, String assunto, String texto, String html) {
    JavaMailSender mailSender = javaMailSenderProvider.getIfAvailable();
    if (mailSender == null) {
      throw new IllegalStateException("JavaMailSender indisponível. Verifique MAIL_HOST.");
    }
    String remetente = resolverRemetente();
    try {
      MimeMessage mimeMessage = mailSender.createMimeMessage();
      MimeMessageHelper helper = new MimeMessageHelper(mimeMessage, true, "UTF-8");
      if (hasText(fromName)) {
        helper.setFrom(remetente, fromName.trim());
      } else {
        helper.setFrom(remetente);
      }
      helper.setTo(destinatario);
      helper.setSubject(assunto);
      helper.setText(texto, html);
      mailSender.send(mimeMessage);
    } catch (MessagingException | UnsupportedEncodingException e) {
      throw new IllegalStateException("Falha ao enviar e-mail via SMTP: " + e.getMessage(), e);
    }
  }

  private String resolverRemetente() {
    if (hasText(fromAddress)) {
      return fromAddress.trim();
    }
    if (hasText(smtpUsername)) {
      return smtpUsername.trim();
    }
    throw new IllegalStateException(
        "Remetente de e-mail não configurado. Defina MAIL_FROM (ou MAIL_USERNAME em SMTP).");
  }

  private String montarTextoPlano(String nome, String codigo, int validadeMinutos) {
    return """
        Olá, %s!

        Recebemos uma solicitação para redefinir a senha da sua conta no Finanças Pessoais.

        Seu código de verificação é: %s

        Este código expira em %d minutos e pode ser utilizado apenas uma vez.
        Se você não solicitou esta alteração, ignore este e-mail com segurança.
        """
        .formatted(nome, codigo, validadeMinutos);
  }

  private String montarHtml(String nome, String codigo, int validadeMinutos) {
    String nomeSeguro = escaparHtml(nome);
    String codigoSeguro = escaparHtml(codigo);
    return """
        <!DOCTYPE html>
        <html lang="pt-BR">
        <body style="margin:0;padding:24px;background-color:#f4f4f5;font-family:Arial,Helvetica,sans-serif;color:#18181b;">
          <table role="presentation" width="100%%" cellspacing="0" cellpadding="0" style="max-width:520px;margin:0 auto;background:#ffffff;border-radius:12px;border:1px solid #e4e4e7;overflow:hidden;">
            <tr>
              <td style="padding:28px 28px 16px;">
                <h1 style="margin:0 0 12px;font-size:20px;line-height:1.3;color:#09090b;">Recuperação de senha</h1>
                <p style="margin:0 0 16px;font-size:14px;line-height:1.6;color:#3f3f46;">
                  Olá, <strong>%s</strong>! Use o código de verificação abaixo para redefinir sua senha no <strong>Finanças Pessoais</strong>:
                </p>
                <div style="margin:24px 0;padding:18px;text-align:center;background-color:#f4f4f5;border-radius:10px;border:1px dashed #a1a1aa;">
                  <span style="font-size:32px;font-weight:700;letter-spacing:8px;color:#09090b;font-family:'Courier New',monospace;">%s</span>
                </div>
                <p style="margin:0 0 12px;font-size:13px;line-height:1.5;color:#52525b;">
                  Este código é válido por <strong>%d minutos</strong> e aceita apenas um único uso.
                </p>
                <p style="margin:0;font-size:12px;line-height:1.5;color:#71717a;">
                  Se você não solicitou a redefinição de senha, basta ignorar este e-mail.
                </p>
              </td>
            </tr>
          </table>
        </body>
        </html>
        """
        .formatted(nomeSeguro, codigoSeguro, validadeMinutos);
  }

  private String escaparHtml(String valor) {
    if (valor == null) {
      return "";
    }
    return valor
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&#39;");
  }

  private boolean hasText(String value) {
    return value != null && !value.isBlank();
  }
}
