param(
    [switch]$Json
)

$ErrorActionPreference = "Stop"
$RepoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
$ScriptPath = Join-Path $PSScriptRoot "check_env.py"

$PyArgs = @($ScriptPath, "--root", $RepoRoot)
if ($Json) { $PyArgs += "--json" }

& python @PyArgs
exit $LASTEXITCODE
