package com.example.financas.mapper;

import com.example.financas.dto.response.MovimentacaoResponse;
import com.example.financas.entity.Movimentacao;

import java.time.LocalDate;

public final class MovimentacaoMapper {

  private MovimentacaoMapper() {

  }

  public static MovimentacaoResponse toResponse(Movimentacao movimentacao) {
    boolean agendada =
        movimentacao.getData() != null && movimentacao.getData().isAfter(LocalDate.now());
    return new MovimentacaoResponse(
        movimentacao.getIdMovimentacao(),
        movimentacao.getDescricao(),
        movimentacao.getValor(),
        movimentacao.getTipo(),
        movimentacao.getData(),
        movimentacao.getConta().getIdConta(),
        movimentacao.getConta().getNome(),
        movimentacao.getCategoria() != null ? movimentacao.getCategoria().getIdCategoria() : null,
        movimentacao.getCategoria() != null ? movimentacao.getCategoria().getNome() : "Transferência",
        movimentacao.getTitulo() != null ? movimentacao.getTitulo().getIdTitulo() : null,
        movimentacao.getUsuario().getIdUsuario(),
        agendada);
  }
}
