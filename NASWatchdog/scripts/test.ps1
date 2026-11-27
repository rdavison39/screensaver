param([string]$Python = 'python')
$ErrorActionPreference = 'Stop'
$originalPythonPath = $env:PYTHONPATH
Push-Location (Split-Path $PSScriptRoot -Parent)
try {
    $env:PYTHONPATH = Join-Path (Get-Location) 'src'
    & $Python -m unittest discover -s tests -t . -v
    exit $LASTEXITCODE
} finally {
    $env:PYTHONPATH = $originalPythonPath
    Pop-Location
}
