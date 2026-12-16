# 仅停止当前目录 start-local.ps1 启动的服务，支持 -WhatIf。保留 MySQL 和其他项目。
[CmdletBinding(SupportsShouldProcess)]
param()
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot\deploy\local-process.ps1"
$owned = @(Get-MlLocalProcess $PSScriptRoot)
if (!$owned.Count) { Write-Host '未发现本项目的本地启动进程。' }
foreach ($entry in $owned) {
    $process = Get-Process -Id $entry.ProcessId -ErrorAction SilentlyContinue
    if (!$process -or [Math]::Abs(($process.StartTime - $entry.CreationDate).TotalSeconds) -gt 0.01) { continue }
    if ($PSCmdlet.ShouldProcess("$($entry.Name) PID $($entry.ProcessId)", '停止本项目进程')) {
        Stop-Process -InputObject $process -Force
        Write-Host "已停止 $($entry.Name) PID $($entry.ProcessId)"
    }
}
