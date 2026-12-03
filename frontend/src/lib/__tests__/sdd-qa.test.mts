import test from "node:test";
import assert from "node:assert/strict";
import {
  calcularLimitesCalendario,
  calcularSaldosExtrato,
  deveTentarNovamenteRequisicao,
  extrairTitulosVencidosDoResumo,
  normalizarCodigoRecuperacao,
  obterChavesInvalidacao,
  resolverMudancaDataLancamento,
  resumirMovimentacoesRealizadas,
  validarCodigoRecuperacao,
  validarLancamentoData,
  validarTransferenciaData,
} from "../domain-rules.ts";

const HOJE = "2026-11-29";
const ONTEM = "2026-11-28";
const AMANHA = "2026-11-30";

test("SPEC-001 (Erro 01): Agendamento aceita somente data futura estrita", () => {
  const res = validarTransferenciaData({
    data: AMANHA,
    agendado: true,
    hoje: HOJE,
  });
  assert.equal(res.ok, true);
});

test("SPEC-002 (Erro 02): Agendamento bloqueia data passada e data atual", () => {
  const passada = validarTransferenciaData({
    data: ONTEM,
    agendado: true,
    hoje: HOJE,
  });
  assert.equal(passada.ok, false);
  assert.equal(passada.campo, "data");
  assert.match(passada.mensagem ?? "", /anterior/i);

  const hoje = validarTransferenciaData({
    data: HOJE,
    agendado: true,
    hoje: HOJE,
  });
  assert.equal(hoje.ok, false);
  assert.equal(hoje.campo, "data");
  assert.match(hoje.mensagem ?? "", /futura/i);
});

test("SPEC-002: Transferência imediata bloqueia data futura e exige confirmação em data retroativa", () => {
  const futuraSemAgendar = validarTransferenciaData({
    data: AMANHA,
    agendado: false,
    hoje: HOJE,
  });
  assert.equal(futuraSemAgendar.ok, false);
  assert.equal(futuraSemAgendar.campo, "data");

  const retroativaSemConfirmacao = validarTransferenciaData({
    data: ONTEM,
    agendado: false,
    confirmarRetroativa: false,
    hoje: HOJE,
  });
  assert.equal(retroativaSemConfirmacao.ok, false);
  assert.equal(retroativaSemConfirmacao.campo, "confirmarRetroativa");

  const retroativaConfirmada = validarTransferenciaData({
    data: ONTEM,
    agendado: false,
    confirmarRetroativa: true,
    hoje: HOJE,
  });
  assert.equal(retroativaConfirmada.ok, true);
});

test("SPEC-001: Extrato e resumo ignoram movimentações agendadas futuras nos saldos realizados", () => {
  const movs = [
    { tipo: "RECEITA" as const, valor: 200, agendada: false },
    { tipo: "DESPESA" as const, valor: 300, agendada: true },
    { tipo: "DESPESA" as const, valor: 50, agendada: false },
  ];

  const saldos = calcularSaldosExtrato(1000, movs);
  assert.deepEqual(saldos, [1200, null, 1150]);

  const resumo = resumirMovimentacoesRealizadas(movs);
  assert.equal(resumo.quantidadeRealizadas, 2);
  assert.equal(resumo.quantidadeAgendadas, 1);
  assert.equal(resumo.totalEntradasRealizadas, 200);
  assert.equal(resumo.totalSaidasRealizadas, 50);
});

test("SPEC-005 (Erro 05): Selecionar data futura no calendário ativa agendamento automaticamente", () => {
  const futuroMesSeguinte = resolverMudancaDataLancamento({
    novaData: "2026-12-15",
    agendadoAtual: false,
    hoje: "2026-12-01",
  });
  assert.deepEqual(futuroMesSeguinte, {
    data: "2026-12-15",
    agendado: true,
    confirmarRetroativa: false,
  });

  const futuroAnoSeguinte = resolverMudancaDataLancamento({
    novaData: "2027-01-15",
    agendadoAtual: false,
    hoje: "2026-12-01",
  });
  assert.deepEqual(futuroAnoSeguinte, {
    data: "2027-01-15",
    agendado: true,
    confirmarRetroativa: false,
  });

  const voltaParaHoje = resolverMudancaDataLancamento({
    novaData: "2026-12-01",
    agendadoAtual: true,
    hoje: "2026-12-01",
  });
  assert.equal(voltaParaHoje.data, "2026-12-01");
  assert.equal(voltaParaHoje.agendado, true);
});

test("SPEC-005 (Erro 05): DatePicker libera navegação para anos futuros além de dezembro", () => {
  const dez = new Date(2026, 11, 1);
  const { startMonth, endMonth } = calcularLimitesCalendario(dez);
  assert.equal(startMonth.getFullYear(), 2006);
  assert.ok(endMonth.getFullYear() >= 2036);
  assert.equal(endMonth.getMonth(), 11);
});

test("SPEC-005 (Erro 01): Validação de lançamento avulso segue as mesmas regras de agendamento e retroativo", () => {
  const futuroAgendado = validarLancamentoData({
    data: AMANHA,
    agendado: true,
    hoje: HOJE,
    entidade: "movimentação",
  });
  assert.equal(futuroAgendado.ok, true);

  const passadoAgendado = validarLancamentoData({
    data: ONTEM,
    agendado: true,
    hoje: HOJE,
    entidade: "movimentação",
  });
  assert.equal(passadoAgendado.ok, false);
  assert.match(passadoAgendado.mensagem ?? "", /movimentação/i);
});

test("SPEC-006: Normalização e validação do código de recuperação de 6 dígitos", () => {
  assert.equal(normalizarCodigoRecuperacao("12a3-45b678"), "123456");
  assert.equal(normalizarCodigoRecuperacao("  09 87 65 "), "098765");
  assert.equal(validarCodigoRecuperacao("123456"), true);
  assert.equal(validarCodigoRecuperacao(" 000421 "), true);
  assert.equal(validarCodigoRecuperacao("12345"), false);
  assert.equal(validarCodigoRecuperacao("12345a"), false);
});

test("SPEC-007: Retry automático ocorre apenas 1 vez para falhas transitórias 502/503/504", () => {
  assert.equal(deveTentarNovamenteRequisicao(0, 502), true);
  assert.equal(deveTentarNovamenteRequisicao(0, 503), true);
  assert.equal(deveTentarNovamenteRequisicao(0, 504), true);

  assert.equal(deveTentarNovamenteRequisicao(1, 504), false);
  assert.equal(deveTentarNovamenteRequisicao(0, 408), false);
  assert.equal(deveTentarNovamenteRequisicao(0, 401), false);
  assert.equal(deveTentarNovamenteRequisicao(0, 422), false);
  assert.equal(deveTentarNovamenteRequisicao(0, 500), false);
  assert.equal(deveTentarNovamenteRequisicao(0, 0), false);
  assert.equal(deveTentarNovamenteRequisicao(0, undefined), false);
});

test("SPEC-007: Extração de vencidos do resumo unifica pagar e receber em ordem cronológica", () => {
  assert.deepEqual(extrairTitulosVencidosDoResumo(null), []);
  assert.deepEqual(extrairTitulosVencidosDoResumo(undefined), []);

  const vencidos = extrairTitulosVencidosDoResumo({
    contasAPagar: {
      vencidos: [
        { idTitulo: 5, dataVencimento: "2026-11-20" },
        { idTitulo: 2, dataVencimento: "2026-11-10" },
      ],
    },
    contasAReceber: {
      vencidos: [
        { idTitulo: 3, dataVencimento: "2026-11-10" },
        { idTitulo: 1, dataVencimento: "2026-11-05" },
      ],
    },
  });

  assert.deepEqual(
    vencidos.map((t) => t.idTitulo),
    [1, 2, 3, 5],
  );
});

test("SPEC-007: Invalidação escopada restringe chaves afetadas por entidade", () => {
  const conta = obterChavesInvalidacao("conta");
  assert.ok(conta.includes("contas"));
  assert.equal(conta.includes("titulos"), false);
  assert.equal(conta.includes("dre"), false);

  const movimentacao = obterChavesInvalidacao("movimentacao");
  assert.ok(movimentacao.includes("movimentacoes"));
  assert.ok(movimentacao.includes("contas"));
  assert.equal(movimentacao.includes("categorias"), false);
  assert.equal(movimentacao.includes("titulos"), false);

  assert.deepEqual(obterChavesInvalidacao("usuario"), []);

  for (const escopo of ["liquidacao", "estorno"] as const) {
    const chaves = obterChavesInvalidacao(escopo);
    for (const esperada of ["contas", "titulos", "movimentacoes", "resumo", "dre"]) {
      assert.ok(chaves.includes(esperada), `Escopo ${escopo} deve invalidar ${esperada}`);
    }
  }
});
