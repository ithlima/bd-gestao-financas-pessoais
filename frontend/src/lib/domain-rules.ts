export type EntidadeLancamento = "transferência" | "movimentação";

export interface ValidacaoTransferenciaInput {
  data: string;
  agendado: boolean;
  confirmarRetroativa?: boolean;
  hoje: string;
  entidade?: EntidadeLancamento;
}

export interface ResultadoValidacaoTransferencia {
  ok: boolean;
  campo?: "data" | "confirmarRetroativa";
  mensagem?: string;
}

export function validarLancamentoData({
  data,
  agendado,
  confirmarRetroativa = false,
  hoje,
  entidade = "transferência",
}: ValidacaoTransferenciaInput): ResultadoValidacaoTransferencia {
  if (!data) {
    return {
      ok: false,
      campo: "data",
      mensagem: `A data da ${entidade} é obrigatória`,
    };
  }

  if (agendado) {
    if (data <= hoje) {
      return {
        ok: false,
        campo: "data",
        mensagem:
          data < hoje
            ? `Não é possível agendar uma ${entidade} para uma data anterior à data atual.`
            : `Para agendar uma ${entidade}, selecione uma data futura (posterior a hoje).`,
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

export function validarTransferenciaData(
  input: ValidacaoTransferenciaInput,
): ResultadoValidacaoTransferencia {
  return validarLancamentoData({ ...input, entidade: "transferência" });
}

export interface MudancaDataLancamentoInput {
  novaData?: string;
  agendadoAtual: boolean;
  hoje: string;
}

export interface MudancaDataLancamentoResultado {
  data: string;
  agendado: boolean;
  confirmarRetroativa: boolean;
}

export function resolverMudancaDataLancamento({
  novaData,
  agendadoAtual,
  hoje,
}: MudancaDataLancamentoInput): MudancaDataLancamentoResultado {
  if (!novaData) {
    return { data: "", agendado: agendadoAtual, confirmarRetroativa: false };
  }
  if (novaData > hoje) {
    return { data: novaData, agendado: true, confirmarRetroativa: false };
  }
  return { data: novaData, agendado: agendadoAtual, confirmarRetroativa: false };
}

export function calcularLimitesCalendario(
  referencia: Date = new Date(),
  minDate?: Date,
  maxDate?: Date,
): { startMonth: Date; endMonth: Date } {
  let startMonth = new Date(referencia.getFullYear() - 20, 0, 1);
  let endMonth = new Date(referencia.getFullYear() + 10, 11, 1);

  if (minDate) {
    const minMonth = new Date(minDate.getFullYear(), minDate.getMonth(), 1);
    if (minMonth < startMonth) startMonth = minMonth;
  }
  if (maxDate) {
    const maxMonth = new Date(maxDate.getFullYear(), maxDate.getMonth(), 1);
    if (maxMonth > endMonth) endMonth = maxMonth;
  }

  return { startMonth, endMonth };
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

export function normalizarCodigoRecuperacao(valor: string): string {
  return valor.replace(/\D/g, "").slice(0, 6);
}

export function validarCodigoRecuperacao(codigo: string): boolean {
  return /^\d{6}$/.test(codigo.trim());
}
