# Gera as evidências automatizadas da AV2 (GAT108) a partir da raiz do repositório.
#
#   1. roda a suíte inteira de testes de unidade (inclui EvidenciasAv2Test, que lê
#      docs\evidencias\dados\av2 e grava as tabelas e figuras em docs\evidencias\resultados\av2);
#   2. guarda o resumo por classe em docs\evidencias\resultados\av2\testes_unidade.md;
#   3. mostra o índice do que já foi gerado e do que ainda falta coletar.
#
# Uso (PowerShell, na raiz do projeto):
#   powershell -ExecutionPolicy Bypass -File scripts\av2_evidencias.ps1
#
# Nada é enviado para fora do computador. Os arquivos gerados citam o commit e o comando.

$ErrorActionPreference = "Continue"
$raiz = Split-Path -Parent $PSScriptRoot
Set-Location $raiz
$saida = Join-Path $raiz "docs\evidencias\resultados\av2"
New-Item -ItemType Directory -Force -Path $saida | Out-Null
$commit = (git rev-parse --short HEAD) 2>$null
if (-not $commit) { $commit = "desconhecido" }
$alteracoes = (git status --porcelain) 2>$null
$estado = if ($alteracoes) { "com alterações não comitadas" } else { "árvore limpa" }
$maquina = "$env:COMPUTERNAME / $([System.Environment]::OSVersion.VersionString)"
$autor = (git config user.email) 2>$null

Write-Host "== 1/2 Suíte de testes de unidade (com EvidenciasAv2Test)"
$inicio = Get-Date
$log = & .\gradlew.bat :app:testDebugUnitTest --rerun-tasks --console=plain 2>&1 | Out-String
$codigo = $LASTEXITCODE
$fim = Get-Date
$resumo = @()
$total = 0; $falhas = 0
Get-ChildItem "app\build\test-results\testDebugUnitTest\TEST-*.xml" -ErrorAction SilentlyContinue | ForEach-Object {
    $s = ([xml](Get-Content $_.FullName -Raw)).testsuite
    $resumo += "| $($s.name) | $($s.tests) | $($s.failures) | $($s.errors) | $($s.skipped) | $($s.time) |"
    $total += [int]$s.tests; $falhas += [int]$s.failures + [int]$s.errors
}
$md = "# Saída do comando de teste (AV2)`n`n"
$md += "- Comando: ``.\gradlew.bat :app:testDebugUnitTest --rerun-tasks```n"
$md += "- Commit: ``$commit`` ($estado) · executado por $autor em $maquina`n"
$md += "- Início: $($inicio.ToString('dd/MM/yyyy HH:mm:ss')) · fim: $($fim.ToString('HH:mm:ss')) · código de saída: $codigo`n`n"
$md += "| Classe | Testes | Falhas | Erros | Ignorados | Tempo (s) |`n|---|---|---|---|---|---|`n"
$md += ($resumo -join "`n") + "`n`n"
$md += "``````text`n" + $log + "`n```````n"
[System.IO.File]::WriteAllText((Join-Path $saida "testes_unidade.md"), $md, (New-Object System.Text.UTF8Encoding($false)))
Write-Host "   $total testes, $falhas falhas, código de saída $codigo"

Write-Host "== 2/2 O que já foi gerado a partir dos registros"
$indice = Join-Path $saida "indice.md"
if (Test-Path $indice) { Get-Content $indice -Encoding UTF8 | ForEach-Object { Write-Host "   $_" } }
else { Write-Host "   indice.md não foi gerado: veja a saída do Gradle em testes_unidade.md" }
Write-Host ""
Write-Host "Pronto. Resultados em $saida"
