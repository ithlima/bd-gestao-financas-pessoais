package com.example.financas.service;

import com.example.financas.config.TokenService;
import com.example.financas.dto.request.UsuarioRequest;
import com.example.financas.dto.response.UsuarioResponse;
import com.example.financas.entity.Usuario;
import com.example.financas.exception.CadastroNaoConcluidoException;
import com.example.financas.exception.RecursoEmUsoException;
import com.example.financas.exception.RecursoNaoEncontradoException;
import com.example.financas.exception.RegraNegocioException;
import com.example.financas.mapper.UsuarioMapper;
import com.example.financas.repository.CategoriaRepository;
import com.example.financas.repository.ContaRepository;
import com.example.financas.repository.MovimentacaoRepository;
import com.example.financas.repository.TituloRepository;
import com.example.financas.repository.UsuarioRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;

@Service
public class UsuarioService {

  private final UsuarioRepository usuarioRepository;
  private final TituloRepository tituloRepository;
  private final MovimentacaoRepository movimentacaoRepository;
  private final ContaRepository contaRepository;
  private final CategoriaRepository categoriaRepository;
  private final org.springframework.security.crypto.password.PasswordEncoder passwordEncoder;
  private final TokenService tokenService;

  public UsuarioService(
      UsuarioRepository usuarioRepository,
      TituloRepository tituloRepository,
      MovimentacaoRepository movimentacaoRepository,
      ContaRepository contaRepository,
      CategoriaRepository categoriaRepository,
      org.springframework.security.crypto.password.PasswordEncoder passwordEncoder,
      TokenService tokenService) {
    this.usuarioRepository = usuarioRepository;
    this.tituloRepository = tituloRepository;
    this.movimentacaoRepository = movimentacaoRepository;
    this.contaRepository = contaRepository;
    this.categoriaRepository = categoriaRepository;
    this.passwordEncoder = passwordEncoder;
    this.tokenService = tokenService;
  }

  @Transactional(readOnly = true)
  public List<UsuarioResponse> listar() {
    return usuarioRepository.findAll().stream().map(UsuarioMapper::toResponse).toList();
  }

  @Transactional(readOnly = true)
  public UsuarioResponse buscarPorId(Long id) {
    return UsuarioMapper.toResponse(buscarEntidade(id));
  }

  @Transactional
  public UsuarioResponse criar(UsuarioRequest request) {
    String emailNormalizado = request.email().trim().toLowerCase(java.util.Locale.ROOT);
    // Executa o hash antes da verificação de existência para mitigar enumeração por tempo de resposta.
    String senhaCriptografada = passwordEncoder.encode(request.senha());
    if (usuarioRepository.existsByEmail(emailNormalizado)) {
      throw new CadastroNaoConcluidoException(
          "Não foi possível concluir o cadastro com os dados informados. Verifique as informações ou, caso já possua conta, faça login ou recupere sua senha");
    }

    Usuario usuario = new Usuario();
    usuario.setNome(request.nome().trim());
    usuario.setEmail(emailNormalizado);
    usuario.setSenha(senhaCriptografada);
    usuario.setAtivo(request.ativoOuPadrao());

    return UsuarioMapper.toResponse(usuarioRepository.save(usuario));
  }

  @Transactional
  public UsuarioResponse atualizar(Long id, UsuarioRequest request) {
    Usuario usuario = buscarEntidade(id);
    String emailNormalizado = request.email().trim().toLowerCase(java.util.Locale.ROOT);

    if (!usuario.getEmail().equalsIgnoreCase(emailNormalizado)
        && usuarioRepository.existsByEmail(emailNormalizado)) {
      throw new CadastroNaoConcluidoException(
          "Não foi possível atualizar os dados da conta com as informações fornecidas");
    }

    usuario.setNome(request.nome().trim());
    usuario.setEmail(emailNormalizado);
    if (request.senha() != null && !request.senha().isBlank()) {
      usuario.setSenha(passwordEncoder.encode(request.senha()));
    }
    usuario.setAtivo(request.ativoOuPadrao());

    return UsuarioMapper.toResponse(usuarioRepository.save(usuario));
  }

  @Transactional
  public void redefinirSenhaPorToken(String token, String novaSenha) {
    TokenService.DadosTokenRecuperacao dados;
    try {
      dados = tokenService.validarTokenRecuperacao(token);
    } catch (Exception e) {
      throw new RegraNegocioException("Token de recuperação inválido ou expirado");
    }

    Usuario usuario =
        usuarioRepository
            .findById(dados.usuarioId())
            .orElseThrow(() -> new RegraNegocioException("Token de recuperação inválido ou expirado"));

    if (Boolean.FALSE.equals(usuario.getAtivo())) {
      throw new RegraNegocioException("Token de recuperação inválido ou expirado");
    }

    String fingerprintAtual = tokenService.calcularFingerprintSenha(usuario.getSenha());
    if (!MessageDigest.isEqual(
        dados.pwdFingerprint().getBytes(StandardCharsets.UTF_8),
        fingerprintAtual.getBytes(StandardCharsets.UTF_8))) {
      throw new RegraNegocioException("Este token de recuperação já foi utilizado ou está expirado");
    }

    usuario.setSenha(passwordEncoder.encode(novaSenha));
    usuarioRepository.save(usuario);
  }

  @Transactional
  public void remover(Long id) {
    Usuario usuario = buscarEntidade(id);

    long titulos = tituloRepository.countByUsuarioIdUsuario(id);
    if (titulos > 0) {
      throw RecursoEmUsoException.porDependencia("usuário", "usuários", titulos, "título", "títulos", false);
    }

    long movimentacoes = movimentacaoRepository.countByUsuarioIdUsuario(id);
    if (movimentacoes > 0) {
      throw RecursoEmUsoException.porDependencia("usuário", "usuários", movimentacoes, "movimentação", "movimentações", true);
    }

    long contas = contaRepository.findByUsuarioIdUsuario(id).size();
    if (contas > 0) {
      throw RecursoEmUsoException.porDependencia("usuário", "usuários", contas, "conta", "contas", true);
    }

    long categorias = categoriaRepository.findByUsuarioIdUsuario(id).size();
    if (categorias > 0) {
      throw RecursoEmUsoException.porDependencia("usuário", "usuários", categorias, "categoria", "categorias", true);
    }

    usuarioRepository.delete(usuario);
  }

  public Usuario buscarEntidade(Long id) {
    return usuarioRepository
        .findById(id)
        .orElseThrow(() -> RecursoNaoEncontradoException.porId("Usuário", id, false));
  }
}
