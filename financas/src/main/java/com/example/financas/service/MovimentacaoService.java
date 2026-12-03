package com.example.financas.service;

import com.example.financas.dto.request.MovimentacaoRequest;
import com.example.financas.dto.response.MovimentacaoResponse;
import com.example.financas.entity.Categoria;
import com.example.financas.entity.Conta;
import com.example.financas.entity.Movimentacao;
import com.example.financas.entity.SituacaoTitulo;
import com.example.financas.dto.request.TransferenciaRequest;
import com.example.financas.dto.response.TransferenciaResponse;
import com.example.financas.entity.TipoMovimentacao;
import com.example.financas.entity.Titulo;
import com.example.financas.entity.Usuario;
import com.example.financas.exception.RecursoNaoEncontradoException;
import com.example.financas.exception.RegraNegocioException;
import com.example.financas.mapper.MovimentacaoMapper;
import com.example.financas.repository.MovimentacaoRepository;
import com.example.financas.repository.TituloRepository;
import com.example.financas.repository.projection.TituloRealizacaoProjection;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class MovimentacaoService {

  public record ResumoRealizacaoTitulo(BigDecimal totalRealizado, int quantidadeMovimentacoes) {
    public static final ResumoRealizacaoTitulo ZERO =
        new ResumoRealizacaoTitulo(BigDecimal.ZERO, 0);
  }

  private final MovimentacaoRepository movimentacaoRepository;
  private final TituloRepository tituloRepository;
  private final UsuarioService usuarioService;
  private final ContaService contaService;
  private final CategoriaService categoriaService;

  public MovimentacaoService(
      MovimentacaoRepository movimentacaoRepository,
      TituloRepository tituloRepository,
      UsuarioService usuarioService,
      ContaService contaService,
      CategoriaService categoriaService) {
    this.movimentacaoRepository = movimentacaoRepository;
    this.tituloRepository = tituloRepository;
    this.usuarioService = usuarioService;
    this.contaService = contaService;
    this.categoriaService = categoriaService;
  }

  @Transactional(readOnly = true)
  public List<MovimentacaoResponse> listar(
      Long usuarioId, LocalDate inicio, LocalDate fim, TipoMovimentacao tipo) {

    if ((inicio != null && fim == null) || (inicio == null && fim != null)) {
      throw new RegraNegocioException(
          "Para filtrar por período, informe tanto a data de início quanto a data de fim");
    }
    if (inicio != null && inicio.isAfter(fim)) {
      throw new RegraNegocioException("A data de início não pode ser posterior à data de fim");
    }

    List<Movimentacao> movimentacoes;

    if (inicio != null) {
      movimentacoes =
          movimentacaoRepository.findComDetalhesPorPeriodoFiltrado(
              usuarioId, inicio, fim, tipo);
    } else {
      movimentacoes = movimentacaoRepository.findComDetalhesFiltrado(usuarioId, tipo);
    }

    return movimentacoes.stream().map(MovimentacaoMapper::toResponse).toList();
  }

  @Transactional(readOnly = true)
  public MovimentacaoResponse buscarPorId(Long id) {
    return buscarPorId(id, null);
  }

  @Transactional(readOnly = true)
  public MovimentacaoResponse buscarPorId(Long id, Long usuarioId) {
    Movimentacao movimentacao = buscarEntidade(id);
    if (usuarioId != null && !movimentacao.getUsuario().getIdUsuario().equals(usuarioId)) {
      throw new RegraNegocioException("Acesso negado: esta movimentação pertence a outro usuário");
    }
    return MovimentacaoMapper.toResponse(movimentacao);
  }

  @Transactional(readOnly = true)
  public List<MovimentacaoResponse> extratoDaConta(Long contaId) {
    contaService.buscarEntidade(contaId);
    return movimentacaoRepository
        .findComDetalhesByContaIdOrderByDataAscIdMovimentacaoAsc(contaId)
        .stream()
        .map(MovimentacaoMapper::toResponse)
        .toList();
  }

  @Transactional
  public MovimentacaoResponse registrarAvulsa(MovimentacaoRequest request) {
    validarModoAgendamento(request.agendado(), request.data(), "uma movimentação", "Movimentação");

    Usuario usuario = usuarioService.buscarEntidade(request.usuarioId());
    Conta conta = contaService.validarContaDoUsuario(request.contaId(), request.usuarioId());
    Categoria categoria =
        categoriaService.validarCategoriaDoLancamento(
            request.categoriaId(), request.usuarioId(), request.tipo(), "movimentação");

    Movimentacao movimentacao = new Movimentacao();
    movimentacao.setDescricao(request.descricao());
    movimentacao.setValor(request.valor());
    movimentacao.setTipo(request.tipo());
    movimentacao.setData(request.data());
    movimentacao.setUsuario(usuario);
    movimentacao.setCategoria(categoria);
    movimentacao.setConta(conta);

    movimentacao.setTitulo(null);

    return MovimentacaoMapper.toResponse(movimentacaoRepository.save(movimentacao));
  }

  @Transactional
  public Movimentacao registrarQuitacaoDeTitulo(NovaMovimentacao dados) {
    Titulo titulo = dados.titulo();

    validarQuitacao(titulo, dados.valor());

    Conta conta =
        contaService.validarContaDoUsuario(
            dados.conta().getIdConta(), titulo.getUsuario().getIdUsuario());

    Movimentacao movimentacao = new Movimentacao();
    movimentacao.setDescricao(titulo.getDescricao());

    movimentacao.setTipo(titulo.getTipo());
    movimentacao.setCategoria(titulo.getCategoria());
    movimentacao.setValor(dados.valor());
    movimentacao.setData(dados.data());
    movimentacao.setUsuario(titulo.getUsuario());
    movimentacao.setConta(conta);
    movimentacao.setTitulo(titulo);

    Movimentacao salva = movimentacaoRepository.save(movimentacao);

    quitarTituloSeTotalmenteRealizado(titulo);

    return salva;
  }

  public void validarQuitacao(Titulo titulo, BigDecimal valor) {
    if (titulo.getSituacao() == SituacaoTitulo.CANCELADO) {
      throw new RegraNegocioException("Um título cancelado não pode ser pago ou recebido");
    }
    if (titulo.getSituacao() == SituacaoTitulo.PAGO) {
      throw new RegraNegocioException("Este título já está quitado");
    }

    BigDecimal emAberto =
        titulo.getValorPrevisto().subtract(totalRealizadoDoTitulo(titulo.getIdTitulo()));
    if (valor.compareTo(emAberto) > 0) {
      throw new RegraNegocioException(
          "O valor informado (" + valor + ") é maior que o valor em aberto (" + emAberto + ")");
    }
  }

  private void quitarTituloSeTotalmenteRealizado(Titulo titulo) {
    BigDecimal realizado = totalRealizadoDoTitulo(titulo.getIdTitulo());

    if (realizado.compareTo(titulo.getValorPrevisto()) >= 0) {
      LocalDate dataDaQuitacao =
          movimentacaoRepository.findByTituloIdTitulo(titulo.getIdTitulo()).stream()
              .map(Movimentacao::getData)
              .max(LocalDate::compareTo)
              .orElse(LocalDate.now());

      tituloRepository.marcarComoPago(titulo.getIdTitulo(), dataDaQuitacao);

      titulo.quitar(dataDaQuitacao);
    }
  }

  private Movimentacao buscarEntidade(Long id) {
    return movimentacaoRepository
        .findById(id)
        .orElseThrow(() -> RecursoNaoEncontradoException.porId("Movimentação", id, true));
  }

  @Transactional(readOnly = true)
  public BigDecimal totalRealizadoDoTitulo(Long tituloId) {
    BigDecimal total = movimentacaoRepository.somarRealizadoDoTitulo(tituloId);
    return total != null ? total : BigDecimal.ZERO;
  }

  @Transactional(readOnly = true)
  public Map<Long, ResumoRealizacaoTitulo> resumirRealizacaoPorTitulos(Collection<Long> tituloIds) {
    if (tituloIds == null || tituloIds.isEmpty()) {
      return Map.of();
    }
    Map<Long, ResumoRealizacaoTitulo> resumo = new HashMap<>();
    for (TituloRealizacaoProjection proj :
        movimentacaoRepository.resumirRealizacaoPorTitulos(tituloIds)) {
      BigDecimal total =
          proj.getTotalRealizado() != null ? proj.getTotalRealizado() : BigDecimal.ZERO;
      int quantidade =
          proj.getQuantidadeMovimentacoes() != null
              ? proj.getQuantidadeMovimentacoes().intValue()
              : 0;
      resumo.put(proj.getTituloId(), new ResumoRealizacaoTitulo(total, quantidade));
    }
    return resumo;
  }

  @Transactional(readOnly = true)
  public int contarMovimentacoesDoTitulo(Long tituloId) {
    return (int) movimentacaoRepository.countByTituloIdTitulo(tituloId);
  }

  @Transactional(readOnly = true)
  public boolean temMovimentacaoVinculada(Long tituloId) {
    return movimentacaoRepository.existsByTituloIdTitulo(tituloId);
  }

  @Transactional(readOnly = true)
  public LocalDate dataDoUltimoPagamento(Long tituloId) {
    return movimentacaoRepository.findByTituloIdTitulo(tituloId).stream()
        .map(Movimentacao::getData)
        .max(LocalDate::compareTo)
        .orElse(LocalDate.now());
  }

  @Transactional(readOnly = true)
  public List<Movimentacao> listarPorTitulo(Long tituloId) {
    return movimentacaoRepository.findByTituloIdTitulo(tituloId);
  }

  @Transactional
  public void estornar(Long id, Long usuarioId) {
    Movimentacao movimentacao = buscarEntidade(id);
    if (usuarioId != null && !movimentacao.getUsuario().getIdUsuario().equals(usuarioId)) {
      throw new RegraNegocioException("Acesso negado: esta movimentação pertence a outro usuário");
    }

    if (Boolean.TRUE.equals(movimentacao.getIsTransferencia())) {
      if (movimentacao.getTransferenciaParId() == null) {
        throw new RegraNegocioException(
            "Transferência sem vínculo de contrapartida não pode ser estornada isoladamente");
      }
      Movimentacao par = buscarEntidade(movimentacao.getTransferenciaParId());
      if (usuarioId != null && !par.getUsuario().getIdUsuario().equals(usuarioId)) {
        throw new RegraNegocioException("Acesso negado: esta transferência pertence a outro usuário");
      }
      movimentacaoRepository.delete(movimentacao);
      movimentacaoRepository.delete(par);
      movimentacaoRepository.flush();
      return;
    }

    Titulo titulo = movimentacao.getTitulo() != null
        ? tituloRepository.findByIdWithLock(movimentacao.getTitulo().getIdTitulo()).orElse(null)
        : null;

    movimentacaoRepository.delete(movimentacao);
    movimentacaoRepository.flush();

    if (titulo != null) {
      BigDecimal realizadoRestante = totalRealizadoDoTitulo(titulo.getIdTitulo());
      if (realizadoRestante.compareTo(titulo.getValorPrevisto()) < 0) {
        titulo.setSituacao(SituacaoTitulo.PENDENTE);
        titulo.setDataPagamento(null);
        tituloRepository.save(titulo);
      } else {
        titulo.setDataPagamento(dataDoUltimoPagamento(titulo.getIdTitulo()));
        tituloRepository.save(titulo);
      }
    }
  }

  @Transactional
  public TransferenciaResponse transferir(TransferenciaRequest request, Long usuarioId) {
    if (request.contaOrigemId().equals(request.contaDestinoId())) {
      throw new RegraNegocioException("A conta de origem não pode ser a mesma de destino");
    }

    LocalDate hoje = validarModoAgendamento(
        request.agendado(), request.data(), "uma transferência", "Transferência");

    Conta contaOrigem = contaService.validarContaDoUsuario(request.contaOrigemId(), usuarioId);
    Conta contaDestino = contaService.validarContaDoUsuario(request.contaDestinoId(), usuarioId);

    if (!contaOrigem.getUsuario().getIdUsuario().equals(contaDestino.getUsuario().getIdUsuario())) {
      throw new RegraNegocioException("As contas de origem e destino devem pertencer ao mesmo usuário");
    }

    Usuario usuario = contaOrigem.getUsuario();

    String descricao = request.descricao() != null && !request.descricao().trim().isEmpty()
        ? request.descricao().trim()
        : "Transferência";

    Movimentacao saida = new Movimentacao();
    saida.setConta(contaOrigem);
    saida.setUsuario(usuario);
    saida.setTipo(TipoMovimentacao.DESPESA);
    saida.setValor(request.valor());
    saida.setData(request.data());
    saida.setDescricao(descricao + " para " + contaDestino.getNome());
    saida.setIsTransferencia(true);
    saida = movimentacaoRepository.save(saida);

    Movimentacao entrada = new Movimentacao();
    entrada.setConta(contaDestino);
    entrada.setUsuario(usuario);
    entrada.setTipo(TipoMovimentacao.RECEITA);
    entrada.setValor(request.valor());
    entrada.setData(request.data());
    entrada.setDescricao(descricao + " de " + contaOrigem.getNome());
    entrada.setIsTransferencia(true);
    entrada.setTransferenciaParId(saida.getIdMovimentacao());
    entrada = movimentacaoRepository.save(entrada);

    saida.setTransferenciaParId(entrada.getIdMovimentacao());
    movimentacaoRepository.save(saida);

    boolean agendada = request.data().isAfter(hoje);

    return new TransferenciaResponse(
        saida.getIdMovimentacao(),
        entrada.getIdMovimentacao(),
        contaOrigem.getIdConta(),
        contaDestino.getIdConta(),
        request.valor(),
        request.data(),
        descricao,
        agendada
    );
  }

  private LocalDate validarModoAgendamento(
      Boolean agendado, LocalDate data, String rotuloArtigo, String rotuloInicial) {
    LocalDate hoje = LocalDate.now();
    if (Boolean.TRUE.equals(agendado)) {
      if (data.isBefore(hoje)) {
        throw new RegraNegocioException(
            "Não é possível agendar " + rotuloArtigo + " para uma data anterior à data atual");
      }
      if (data.isEqual(hoje)) {
        throw new RegraNegocioException(
            "Para agendar " + rotuloArtigo + ", informe uma data futura (posterior à data atual)");
      }
    } else if (Boolean.FALSE.equals(agendado) && data.isAfter(hoje)) {
      throw new RegraNegocioException(
          rotuloInicial + " imediata não pode ter data futura. Utilize a opção de agendamento");
    }
    return hoje;
  }
}