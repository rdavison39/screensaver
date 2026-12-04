Clear-Host
$ErrorActionPreference = 'Stop'
$install = $args -contains '-InstallDependencies'
$download = $args -contains '-AllowModelDownload'
$downloads = Join-Path $env:USERPROFILE 'Downloads'
$source = Join-Path $downloads 'ScreenSaver\Sprint_006\Investigation_002'
$output = Join-Path $downloads 'ScreenSaver\Sprint_006\BUILD_002-calibration'
$report = Join-Path $downloads 'SPRINT_006_BUILD_002_CALIBRATION_REPORT.txt'
$lines = New-Object 'System.Collections.Generic.List[string]'
$passed = $false
function Log([string]$Message) {
    $lines.Add($Message)
    Write-Host $Message
}
function Invoke-Checked([string]$Exe, [string[]]$Arguments) {
    $ErrorActionPreference = 'Continue'
    & $Exe @Arguments 2>&1 | ForEach-Object { Log ([string]$_) }
    $code = $LASTEXITCODE
    if ($code -ne 0) { throw "Command stopped (exit $code). See preceding diagnostic output." }
}
try {
    Log '===== SPRINT_006_BUILD_002 - CALIBRATION GATE ====='
    Log "Date: $(Get-Date)"
    Log 'Observation only. No Android, Git, TV, Immich or Pi changes.'
    Log 'Only the 69 labelled calibration photographs may be decoded.'
    if (-not (Test-Path -LiteralPath $source -PathType Container)) { throw "Missing investigation workspace: $source" }
    $script = Join-Path $PSScriptRoot 'quality_probe.py'
    if (-not (Test-Path -LiteralPath $script -PathType Leaf)) { throw 'Missing quality_probe.py.' }
    $venv = Join-Path $output '.venv'
    $python = Join-Path $venv 'Scripts\python.exe'
    # Find a compatible installed Python without changing global PATH.
    $base = $null
    if (Test-Path -LiteralPath $python) { $base = $python }
    if (-not $base) {
        $py = Get-Command py.exe -ErrorAction SilentlyContinue
        if ($py) {
            foreach ($v in @('-3.12','-3.11','-3.10','-3.13')) {
                $oldEap = $ErrorActionPreference
                try {
                    $ErrorActionPreference = 'Continue'
                    $candidate = @(& $py.Source $v -c 'import sys; print(sys.executable)' 2>$null)
                    $code = $LASTEXITCODE
                    if ($code -eq 0 -and $candidate.Count -eq 1 -and (Test-Path -LiteralPath $candidate[0])) { $base = [string]$candidate[0]; break }
                } finally { $ErrorActionPreference = $oldEap }
            }
        }
    }
    if (-not $base) {
        $cmd = Get-Command python.exe -ErrorAction SilentlyContinue
        if ($cmd) { $base = $cmd.Source }
    }
    if (-not $base) { throw 'No compatible Python located. Python 3.10-3.13 x64 is required.' }
    Log '===== PYTHON COMPATIBILITY CHECK ====='
    Invoke-Checked $base @('-c','import sys; assert (3,10)<=sys.version_info[:2]<=(3,13) and sys.maxsize>2**32; print(sys.version)')
    $probeArgs = @('-u',$script,'--source',$source,'--output',$output)
    $mapping = Join-Path $output 'calibration_mapping.csv'
    if (Test-Path -LiteralPath $mapping) { $probeArgs += @('--mapping',$mapping) }
    Log '===== CALIBRATION PATH PREFLIGHT ====='
    Invoke-Checked $base ($probeArgs + @('--preflight'))
    New-Item -ItemType Directory -Path $output -Force | Out-Null
    if (-not (Test-Path -LiteralPath $python)) {
        if (-not $install) { throw 'Dedicated environment missing. Rerun with -InstallDependencies.' }
        Log '===== CREATE ISOLATED PYTHON ENVIRONMENT ====='
        Invoke-Checked $base @('-m','venv',$venv)
    }
    if ($install) {
        Log '===== INSTALL LOCAL CPU DEPENDENCIES IF NEEDED ====='
        Invoke-Checked $python @('-m','pip','install','--disable-pip-version-check','torch==2.10.0','torchvision==0.25.0','--index-url','https://download.pytorch.org/whl/cpu')
        Invoke-Checked $python @('-m','pip','install','--disable-pip-version-check','numpy>=1.26,<3','Pillow>=10,<13','opencv-python-headless>=4.8,<5')
    }
    Log '===== DEPENDENCY VERSIONS: torch torchvision opencv numpy Pillow ====='
    Invoke-Checked $python @('-c','import torch,torchvision,cv2,numpy,PIL; print(torch.__version__,torchvision.__version__,cv2.__version__,numpy.__version__,PIL.__version__)')
    Log '===== SYNTHETIC SELF-TESTS ====='
    Push-Location -LiteralPath $PSScriptRoot
    try { Invoke-Checked $python @('-m','unittest','-v','test_quality_probe') } finally { Pop-Location }
    Log '===== RUN LABELLED CALIBRATION ====='
    if ($download) { $probeArgs += @('--allow-download') }
    Invoke-Checked $python $probeArgs
    Log "Output folder: $output"
    Log 'Completed diagnostic calibration; not production acceptance. Exclusions disabled.'
    $passed = $true
} catch {
    Log "BLOCKER: $($_.Exception.Message)"
    Log 'No production changes authorized. Review the report before continuing.'
} finally {
    Log "Report saved to: $report"
    $lines | Set-Content -LiteralPath $report -Encoding UTF8
    try {
        ($lines -join "`r`n") | Set-Clipboard
        Write-Host 'Complete diagnostic report copied to clipboard.' -ForegroundColor Green
    } catch { Write-Host 'Clipboard unavailable; attach the saved report.' -ForegroundColor Yellow }
    if ($passed) { Write-Host 'CALIBRATION RUN COMPLETE (exclusions disabled)' -ForegroundColor Green }
    else { Write-Host 'REVIEW REQUIRED' -ForegroundColor Red }
}
if (-not $passed) { exit 1 }
