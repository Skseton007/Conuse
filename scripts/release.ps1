# Conuse release routine (Windows). Same options as scripts/release.py, e.g.:
#   .\scripts\release.ps1                 build + prepare releases\vX.Y.Z (no upload)
#   .\scripts\release.ps1 --publish       ...and create the GitHub Release
$root = Split-Path -Parent $PSScriptRoot
python (Join-Path $root "scripts\release.py") @args
exit $LASTEXITCODE
