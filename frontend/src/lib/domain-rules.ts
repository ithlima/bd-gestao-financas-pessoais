export interface ValidacaoTransferenciaInput {
  data: string;
  agendado: boolean;
  confirmarRetroativa?: boolean;
  hoje: string;
}

export interface ResultadoValidacaoTransferencia {
  ok: boolean;
  campo?: "data" | "confirmarRetroativa";
  mensagem?: string;
}

export function validarTransferenciaData({
  data,
  agendado,
  confirmarRetroativa = false,
  hoje,
}: ValidacaoTransferenciaInput): ResultadoValidacaoTransferencia {
  if (!data) {
    return {
      ok: false,
      campo: "data",
      mensagem: "A data da transferência é obrigatória",
    };
  }

  if (agendado) {
    if (data <= hoje) {
      return {
        ok: false,
        campo: "data",
        mensagem:
          data < hoje
            ? "Não é possível agendar uma transferência para uma data anterior à data atual."
            : "Para agendar uma transferência, selecione uma data futura (posterior a hoje).",
      };
    }
    return { ok: true };
  }

  if (data > hoje) {
    return {
      ok: false,
      campo: "data",
      mensagem: "Para datas futuras, ative a opção 'Agendar para data futura'.",
    };
  }

  if (data < hoje && !confirmarRetroativa) {
    return {
      ok: false,
      campo: "confirmarRetroativa",
      mensagem: "Confirme o lançamento imediato com data retroativa para continuar.",
    };
  }

  return { ok: true };
}

export interface MovimentacaoCalculavel {
  tipo: "RECEITA" | "DESPESA";
  valor: number;
  agendada?: boolean;
}

/**
 * Calcula a coluna de saldo acumulado do extrato sem incorporar movimentações agendadas futuras.
 */
export function calcularSaldosExtrato(
  saldoInicial: number,
  movimentacoes: ReadonlyArray<MovimentacaoCalculavel>,
): Array<number | null> {
  let acumulado = saldoInicial;
  return movimentacoes.map((mov) => {
    if (mov.agendada) {
      return null;
    }
    acumulado += mov.tipo === "RECEITA" ? mov.valor : -mov.valor;
    return acumulado;
  });
}

export interface ResumoMovimentacoesRealizadas<T extends MovimentacaoCalculavel> {
  entradasRealizadas: T[];
  saidasRealizadas: T[];
  totalEntradasRealizadas: number;
  totalSaidasRealizadas: number;
  quantidadeRealizadas: number;
  quantidadeAgendadas: number;
}

export function resumirMovimentacoesRealizadas<T extends MovimentacaoCalculavel>(
  movimentacoes: ReadonlyArray<T>,
): ResumoMovimentacoesRealizadas<T> {
  const realizadas = movimentacoes.filter((m) => !m.agendada);
  const entradasRealizadas = realizadas.filter((m) => m.tipo === "RECEITA");
  const saidasRealizadas = realizadas.filter((m) => m.tipo === "DESPESA");

  return {
    entradasRealizadas,
    saidasRealizadas,
    totalEntradasRealizadas: entradasRealizadas.reduce((t, m) => t + m.valor, 0),
    totalSaidasRealizadas: saidasRealizadas.reduce((t, m) => t + m.valor, 0),
    quantidadeRealizadas: realizadas.length,
    quantidadeAgendadas: movimentacoes.length - realizadas.length,
  };
}
