import test from "node:test";
import assert from "node:assert/strict";
import {
  calcularSaldosExtrato,
  resumirMovimentacoesRealizadas,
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
