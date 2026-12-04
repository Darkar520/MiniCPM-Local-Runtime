param(
    [switch]$Sync,
    [switch]$Check,
    [switch]$IncludeOpenCode,
    [switch]$Json
)

$ErrorActionPreference = "Stop"
$RepoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
$ScriptPath = Join-Path $PSScriptRoot "sync_agent_infra.py"

$PyArgs = @($ScriptPath, "--root", $RepoRoot)
if ($Sync) {
    $PyArgs += "--sync"
    if ($IncludeOpenCode) { $PyArgs += "--include-opencode" }
} else {
    $PyArgs += "--check"
    if ($Json) { $PyArgs += "--json" }
}

& python @PyArgs
exit $LASTEXITCODE
