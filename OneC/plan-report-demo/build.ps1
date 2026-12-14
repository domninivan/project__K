param(
    [string]$Platform = 'C:\Program Files (x86)\1cv8t\8.5.1.1150\bin\1cv8t.exe',
    [Parameter(Mandatory = $true)][string]$Infobase,
    [string]$Output = (Join-Path $PSScriptRoot 'ПроизводственныеОтчеты.epf'),
    [int]$TimeoutSeconds = 600,
    [switch]$ShowWindow
)
$ErrorActionPreference = 'Stop'
$work = Join-Path $PSScriptRoot ('build\' + [Guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Force -Path $work | Out-Null
Copy-Item -Path (Join-Path $PSScriptRoot 'src\*') -Destination $work -Recurse
$modulePath = Join-Path $work 'Plan\Forms\Форма\Ext\Form'
New-Item -ItemType Directory -Force -Path $modulePath | Out-Null
Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'Module.bsl') -Destination (Join-Path $modulePath 'Module.bsl')
$log = Join-Path $work 'build.log'
$arguments = 'DESIGNER /F "' + [IO.Path]::GetFullPath($Infobase) + '" /LoadExternalDataProcessorOrReportFromFiles "' +
    (Join-Path $work 'Plan.xml') + '" "' + [IO.Path]::GetFullPath($Output) + '" /Out "' + $log + '" /DisableStartupMessages'
$windowStyle = 'Normal'
if (-not $ShowWindow) {
    $arguments += ' /DisableStartupDialogs'
    $windowStyle = 'Hidden'
}
Write-Output "Идёт сборка, ожидание до $TimeoutSeconds секунд..."
$process = Start-Process -FilePath $Platform -ArgumentList $arguments -WindowStyle $windowStyle -PassThru
if (-not $process.WaitForExit($TimeoutSeconds * 1000)) {
    $process.Kill()
    if (Test-Path $log) { Get-Content $log }
    throw "Сборка не завершилась за $TimeoutSeconds секунд, процесс 1С остановлен; журнал: $log"
}
if (Test-Path $log) { Get-Content $log }
if ($process.ExitCode -ne 0 -or -not (Test-Path $Output)) { throw "Не удалось собрать обработку; журнал: $log" }
Write-Output "Собрана обработка: $Output"
