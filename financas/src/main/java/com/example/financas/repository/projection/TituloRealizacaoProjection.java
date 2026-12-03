package com.example.financas.repository.projection;

import java.math.BigDecimal;

public interface TituloRealizacaoProjection {

  Long getTituloId();

  BigDecimal getTotalRealizado();

  Long getQuantidadeMovimentacoes();
}
