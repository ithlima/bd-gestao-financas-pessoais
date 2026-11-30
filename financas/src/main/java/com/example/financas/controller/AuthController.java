package com.example.financas.controller;

import com.example.financas.config.TokenService;
import com.example.financas.dto.response.ErroResponse;
import com.example.financas.entity.Usuario;
import com.example.financas.repository.UsuarioRepository;
import com.example.financas.service.UsuarioService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Tag(name = "Autenticação")
@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

  private static final Logger log = LoggerFactory.getLogger(AuthController.class);
  private static final String MENSAGEM_ESQUECI_SENHA =
      "Se houver uma conta ativa associada ao e-mail informado, as instruções para redefinição de senha foram enviadas.";

  private final UsuarioRepository usuarioRepository;
  private final PasswordEncoder passwordEncoder;
  private final TokenService tokenService;
  private final UsuarioService usuarioService;

  public AuthController(
      UsuarioRepository usuarioRepository,
      PasswordEncoder passwordEncoder,
      TokenService tokenService,
      UsuarioService usuarioService) {
    this.usuarioRepository = usuarioRepository;
    this.passwordEncoder = passwordEncoder;
    this.tokenService = tokenService;
    this.usuarioService = usuarioService;
  }

  public record LoginRequest(
      @NotBlank(message = "O e-mail é obrigatório")
          @Email(message = "O e-mail deve ser válido")
          String email,
      @NotBlank(message = "A senha é obrigatória") String senha) {}

  public record LoginResponse(String token) {}

  public record EsqueciSenhaRequest(
      @NotBlank(message = "O e-mail é obrigatório")
          @Email(message = "O e-mail deve ser válido")
          String email) {}

  public record RedefinirSenhaRequest(
      @NotBlank(message = "O token de recuperação é obrigatório") String token,
      @NotBlank(message = "A nova senha é obrigatória")
          @Size(min = 6, max = 255, message = "A nova senha deve ter entre 6 e 255 caracteres")
          String novaSenha) {}

  public record MensagemAuthResponse(String mensagem) {}

  @Operation(
      summary = "Realiza login do usuário",
      description = "Autentica usuário por email e senha e retorna o token JWT.")
  @PostMapping("/login")
  public ResponseEntity<?> login(
      @Valid @RequestBody LoginRequest request, HttpServletRequest httpRequest) {
    String emailNormalizado = request.email().trim().toLowerCase(java.util.Locale.ROOT);
    Usuario usuario = usuarioRepository.findByEmail(emailNormalizado).orElse(null);

    if (usuario == null || !passwordEncoder.matches(request.senha(), usuario.getSenha())) {
      return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
          .body(
              ErroResponse.of(
                  401,
                  "Não autorizado",
                  "E-mail ou senha inválidos",
                  httpRequest.getRequestURI(),
                  List.of()));
    }

    if (Boolean.FALSE.equals(usuario.getAtivo())) {
      return ResponseEntity.status(HttpStatus.FORBIDDEN)
          .body(
              ErroResponse.of(
                  403,
                  "Conta inativa",
                  "Esta conta de usuário está desativada",
                  httpRequest.getRequestURI(),
                  List.of()));
    }

    String token = tokenService.gerarToken(usuario);
    return ResponseEntity.ok(new LoginResponse(token));
  }

  @Operation(
      summary = "Solicita recuperação de senha",
      description =
          "Registra a solicitação de redefinição de senha de forma neutra contra enumeração de usuários.")
  @PostMapping("/esqueci-senha")
  public ResponseEntity<MensagemAuthResponse> esqueciSenha(
      @Valid @RequestBody EsqueciSenhaRequest request) {
    String emailNormalizado = request.email().trim().toLowerCase(java.util.Locale.ROOT);
    Usuario usuario = usuarioRepository.findByEmail(emailNormalizado).orElse(null);

    if (usuario != null && Boolean.TRUE.equals(usuario.getAtivo())) {
      String token = tokenService.gerarTokenRecuperacao(usuario);
      log.info(
          "[RECUPERACAO-SENHA] Solicitação processada. Link local: http://localhost:5173/recuperar-acesso?token={}",
          token);
    } else {
      tokenService.calcularFingerprintSenha(emailNormalizado);
    }

    return ResponseEntity.ok(new MensagemAuthResponse(MENSAGEM_ESQUECI_SENHA));
  }

  @Operation(
      summary = "Redefine a senha com token de recuperação",
      description =
          "Valida o token temporário de uso único e atualiza a senha do usuário.")
  @PostMapping("/redefinir-senha")
  public ResponseEntity<MensagemAuthResponse> redefinirSenha(
      @Valid @RequestBody RedefinirSenhaRequest request) {
    usuarioService.redefinirSenhaPorToken(request.token().trim(), request.novaSenha());
    return ResponseEntity.ok(
        new MensagemAuthResponse(
            "Senha redefinida com sucesso. Você já pode entrar com a nova senha."));
  }
}
