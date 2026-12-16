# Match the exact executable arguments used by start-local.ps1 for this checkout.
function Test-MlProcessCommand {
    param([string]$Root, [string]$Name, [string]$CommandLine)
    if (!$CommandLine) { return $false }
    $command = $CommandLine.Replace('/', '\')
    $path = [regex]::Escape([IO.Path]::GetFullPath($Root).TrimEnd('\'))
    if ($Name -eq 'java.exe') {
        return ($command -match ('\s-jar\s+"?' + $path + '\\backend\\ml-(gateway|user|store|trade|inventory|agent)\\target\\ml-\1\.jar"?(?:\s|$)') -and
            $command -match '(?:^|\s)--spring\.profiles\.active=local(?:\s|$)')
    }
    if ($Name -ne 'node.exe') { return $false }
    if ($command -match ('\s"?' + $path + '\\portal\\server\.js"?(?:\s|$)')) { return $true }
    return ($command -match ('\s"?' + $path + '\\frontend-v2\\node_modules\\vite\\bin\\vite\.js"?(?:\s|$)') -and
        $command -match ('\s--config\s+"?' + $path + '\\frontend-v2\\apps\\(customer|console|admin)\\vite\.config\.js"?(?:\s|$)'))
}

function Get-MlLocalProcess {
    param([string]$Root)
    Get-CimInstance -ClassName Win32_Process -Filter "Name='java.exe' OR Name='node.exe'" |
        Where-Object { Test-MlProcessCommand $Root $_.Name $_.CommandLine } |
        Select-Object ProcessId, Name, CreationDate
}
