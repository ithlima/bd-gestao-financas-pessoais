package com.example.financas.controller;

import com.example.financas.config.RespostasDeErro;
import com.example.financas.config.SecurityUtils;
import com.example.financas.dto.request.UsuarioRequest;
import com.example.financas.dto.response.UsuarioResponse;
import com.example.financas.entity.Usuario;
import com.example.financas.exception.RegraNegocioException;
import com.example.financas.mapper.UsuarioMapper;
import com.example.financas.service.UsuarioService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Tag(name = "Usuários", description = "Cadastro dos donos dos dados financeiros.")
@RestController
@RequestMapping("/api/v1/usuarios")
public class UsuarioController {

  private final UsuarioService usuarioService;

  public UsuarioController(UsuarioService usuarioService) {
    this.usuarioService = usuarioService;
  }

  @Operation(
      summary = "Lista os usuários",
      description = "Devolve apenas os dados do usuário autenticado.")
  @GetMapping
  public List<UsuarioResponse> listar(@AuthenticationPrincipal Usuario usuario) {
    SecurityUtils.exigirAutenticado(usuario);
    return List.of(UsuarioMapper.toResponse(usuario));
  }

  @Operation(
      summary = "Obtém dados do usuário autenticado",
      description = "Retorna os dados do usuário atualmente logado.")
  @GetMapping("/me")
  public UsuarioResponse me(@AuthenticationPrincipal Usuario usuario) {
    SecurityUtils.exigirAutenticado(usuario);
    return UsuarioMapper.toResponse(usuario);
  }

  @Operation(summary = "Busca um usuário por id", description = "Responde 404 se o id não existir.")
  @GetMapping("/{id}")
  public UsuarioResponse buscarPorId(
      @PathVariable Long id,
      @AuthenticationPrincipal Usuario usuario) {
    SecurityUtils.validarUsuario(id, usuario);
    return usuarioService.buscarPorId(id);
  }

  @Operation(
      summary = "Cadastra um usuário",
      description =
          """
          Cria um novo usuário no sistema.

          **Erros:** 400 se um campo for inválido (inclusive e-mail com formato inválido ou
          senha com menos de 6 caracteres) ou se o cadastro não puder ser concluído com os
          dados informados (sem expor se o e-mail já possui conta ativa).
          """)
  @PostMapping
  public ResponseEntity<UsuarioResponse> criar(@Valid @RequestBody UsuarioRequest request) {
    UsuarioResponse criado = usuarioService.criar(request);
    return ResponseEntity.status(HttpStatus.CREATED).body(criado);
  }

  @Operation(
      summary = "Atualiza um usuário",
      description =
          """
          Altera os dados do usuário autenticado.

          **Erros:** 400 para campo inválido ou dados não aceitos na atualização; 404 se o id
          não existir.
          """)
  @PutMapping("/{id}")
  public UsuarioResponse atualizar(
      @PathVariable Long id,
      @Valid @RequestBody UsuarioRequest request,
      @AuthenticationPrincipal Usuario usuario) {
    SecurityUtils.validarUsuario(id, usuario);
    return usuarioService.atualizar(id, request);
  }

  @Operation(
      summary = "Remove um usuário",
      description =
          """
          Exclui o usuário **somente se não houver nada vinculado a ele** — títulos,
          movimentações, contas ou categorias.

          **Erros:** 404 se o id não existir; 409 se existirem registros dependentes, com a
          mensagem informando quantos e de que tipo.
          """)
  @RespostasDeErro.Conflito
  @RespostasDeErro.NaoEncontrado
  @DeleteMapping("/{id}")
  public ResponseEntity<Void> remover(
      @PathVariable Long id,
      @AuthenticationPrincipal Usuario usuario) {
    SecurityUtils.validarUsuario(id, usuario);
    usuarioService.remover(id);
    return ResponseEntity.noContent().build();
  }
}
