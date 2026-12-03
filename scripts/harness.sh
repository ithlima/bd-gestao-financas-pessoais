#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
BACKEND_DIR="$ROOT_DIR/financas"
FRONTEND_DIR="$ROOT_DIR/frontend"

echo "=========================================================="
echo " Agent Harness - bd-gestao-financas-pessoais (SDD + QA)"
echo "=========================================================="

echo ""
echo "[Gate 1/4] Verificando especificações SDD e AGENTS.md..."
REQUIRED_FILES=(
  "AGENTS.md"
  "specs/README.md"
  "specs/00-invariantes-arquitetura.md"
  "specs/SPEC-001-agendamento-transferencia-futura.md"
  "specs/SPEC-002-bloqueio-agendamento-retroativo.md"
  "specs/SPEC-003-recuperacao-credenciais-login.md"
  "specs/SPEC-004-prevencao-enumeracao-usuarios.md"
  "specs/SPEC-005-selecao-data-futura-e-agendamento-lancamentos.md"
  "specs/SPEC-006-recuperacao-senha-codigo-email-e-deploy.md"
  "specs/SPEC-007-otimizacao-latencia-e-resiliencia-requisicoes.md"
  "specs/qa-report.md"
)
for rel in "${REQUIRED_FILES[@]}"; do
  if [ ! -s "$ROOT_DIR/$rel" ]; then
    echo "ERRO: Arquivo SDD obrigatório ausente ou vazio: $rel" >&2
    exit 1
  fi
done
echo "[Gate 1/4] OK"

echo ""
echo "[Gate 2/4] Executando suíte integrada do backend (mvnw test)..."
(cd "$BACKEND_DIR" && ./mvnw test)
echo "[Gate 2/4] OK"

echo ""
echo "[Gate 3/4] Executando typegen, typecheck, lint e testes do frontend..."
(cd "$FRONTEND_DIR" && npx next typegen && npx tsc --noEmit && npm run lint && npm test)
echo "[Gate 3/4] OK"

echo ""
echo "[Gate 4/4] Executando build de produção do Next.js..."
(cd "$FRONTEND_DIR" && npm run build)
echo "[Gate 4/4] OK"

echo ""
echo "HARNESS CONCLUÍDO COM SUCESSO"
