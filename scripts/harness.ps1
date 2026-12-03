param(
    [switch]$SkipBuild
)

$ErrorActionPreference = "Stop"

$RootDir = Split-Path -Parent $PSScriptRoot
$BackendDir = Join-Path $RootDir "financas"
$FrontendDir = Join-Path $RootDir "frontend"

Write-Host "==========================================================" -ForegroundColor Cyan
Write-Host " Agent Harness - bd-gestao-financas-pessoais (SDD + QA) " -ForegroundColor Cyan
Write-Host "==========================================================" -ForegroundColor Cyan

# Gate 1: SDD Specs & Guardrails
Write-Host "`n[Gate 1/4] Verificando especificações SDD e AGENTS.md..." -ForegroundColor Yellow
$RequiredFiles = @(
    "AGENTS.md",
    "specs\README.md",
    "specs\00-invariantes-arquitetura.md",
    "specs\SPEC-001-agendamento-transferencia-futura.md",
    "specs\SPEC-002-bloqueio-agendamento-retroativo.md",
    "specs\SPEC-003-recuperacao-credenciais-login.md",
    "specs\SPEC-004-prevencao-enumeracao-usuarios.md",
    "specs\SPEC-005-selecao-data-futura-e-agendamento-lancamentos.md",
    "specs\SPEC-006-recuperacao-senha-codigo-email-e-deploy.md",
    "specs\SPEC-007-otimizacao-latencia-e-resiliencia-requisicoes.md",
    "specs\qa-report.md"
)

foreach ($rel in $RequiredFiles) {
    $full = Join-Path $RootDir $rel
    if (-not (Test-Path $full)) {
        throw "Arquivo SDD obrigatório ausente: $rel"
    }
    $content = Get-Content -Path $full -Raw -Encoding UTF8
    if ([string]::IsNullOrWhiteSpace($content)) {
        throw "Arquivo SDD vazio: $rel"
    }
}
Write-Host "[Gate 1/4] OK - Todas as specs SDD e guardrails estão presentes." -ForegroundColor Green

# Gate 2: Backend (Java 21 + Spring Boot + MariaDB)
Write-Host "`n[Gate 2/4] Executando suíte integrada do backend (mvnw test)..." -ForegroundColor Yellow
if (-not $env:JAVA_HOME -or -not (Test-Path (Join-Path $env:JAVA_HOME "bin\java.exe"))) {
    $DefaultJdk21 = Join-Path $HOME "jdk21\jdk-21.0.2"
    if (Test-Path (Join-Path $DefaultJdk21 "bin\java.exe")) {
        $env:JAVA_HOME = $DefaultJdk21
    }
}
if ($env:JAVA_HOME) {
    $env:PATH = "$($env:JAVA_HOME)\bin;$env:PATH"
}

Push-Location $BackendDir
try {
    & .\mvnw.cmd test
    if ($LASTEXITCODE -ne 0) {
        throw "Falha nos testes do backend (exit code $LASTEXITCODE)."
    }
} finally {
    Pop-Location
}
Write-Host "[Gate 2/4] OK - Suíte do backend aprovada." -ForegroundColor Green

# Gate 3: Frontend Typecheck + Lint + Unit Tests
Write-Host "`n[Gate 3/4] Executando typegen, typecheck, lint e testes do frontend..." -ForegroundColor Yellow
Push-Location $FrontendDir
try {
    & npx next typegen
    if ($LASTEXITCODE -ne 0) {
        throw "Falha no next typegen (exit code $LASTEXITCODE)."
    }
    & npx tsc --noEmit
    if ($LASTEXITCODE -ne 0) {
        throw "Falha no typecheck TypeScript (exit code $LASTEXITCODE)."
    }
    & npm run lint
    if ($LASTEXITCODE -ne 0) {
        throw "Falha no ESLint do frontend (exit code $LASTEXITCODE)."
    }
    & npm test
    if ($LASTEXITCODE -ne 0) {
        throw "Falha nos testes unitários do frontend (exit code $LASTEXITCODE)."
    }

    if (-not $SkipBuild) {
        Write-Host "`n[Gate 4/4] Executando build de produção do Next.js..." -ForegroundColor Yellow
        & npm run build
        if ($LASTEXITCODE -ne 0) {
            throw "Falha no build do frontend (exit code $LASTEXITCODE)."
        }
        Write-Host "[Gate 4/4] OK - Build do Next.js concluído sem erros." -ForegroundColor Green
    } else {
        Write-Host "`n[Gate 4/4] Pulado via -SkipBuild." -ForegroundColor DarkYellow
    }
} finally {
    Pop-Location
}
Write-Host "[Gate 3/4] OK - Typecheck, lint e testes do frontend aprovados." -ForegroundColor Green

Write-Host "`n==========================================================" -ForegroundColor Green
Write-Host " HARNESS CONCLUÍDO COM SUCESSO (TODOS OS GATES OK) " -ForegroundColor Green
Write-Host "==========================================================" -ForegroundColor Green
