param([string]$Python = "", [string]$OutputDir = "",
    [double]$BaseRiskLoading = 0.20, [double]$BaseExpenseRatio = 0.15,
    [double]$AdjustedRiskLoading = 0.15, [double]$AdjustedExpenseRatio = 0.10)
$ErrorActionPreference = "Stop"
$candidates = @()
if ($Python) { $candidates += $Python }
else {
    $candidates += (Join-Path $PSScriptRoot "../../.venv-step04/Scripts/python.exe")
    $candidates += (Get-Command python -ErrorAction SilentlyContinue | Select-Object -ExpandProperty Source)
    $candidates += (Get-ChildItem 'C:/Program Files/WindowsApps' -Directory -Filter 'OpenAI.CodexPrimaryRuntime.*' -ErrorAction SilentlyContinue | Sort-Object Name -Descending | ForEach-Object { Join-Path $_.FullName 'dependencies/python/python.exe' })
}
$selectedPython = $null
foreach ($candidate in $candidates) {
    if (-not (Test-Path -LiteralPath $candidate)) { continue }
    try { & $candidate -c "import reportlab" 2>$null } catch { continue }
    if ($LASTEXITCODE -eq 0) { $selectedPython = $candidate; break }
}
if (-not $selectedPython) { throw "필요한 패키지가 없습니다. python -m pip install -r $PSScriptRoot/requirements.txt 실행 후 다시 실행하세요." }
$scriptArgs = @((Join-Path $PSScriptRoot 'build_if_payout.py'))
if ($OutputDir) { $scriptArgs += @('--output-dir', $OutputDir) }
$culture = [System.Globalization.CultureInfo]::InvariantCulture
$scriptArgs += @('--base-risk-loading', $BaseRiskLoading.ToString($culture),
    '--base-expense-ratio', $BaseExpenseRatio.ToString($culture),
    '--adjusted-risk-loading', $AdjustedRiskLoading.ToString($culture),
    '--adjusted-expense-ratio', $AdjustedExpenseRatio.ToString($culture))
& $selectedPython @scriptArgs
if ($LASTEXITCODE -ne 0) { throw "IF 지급표 생성 실패 (exit $LASTEXITCODE)" }
