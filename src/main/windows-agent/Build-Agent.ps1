[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [string] $OutputDirectory
)

$ErrorActionPreference = 'Stop'
$jdk = $env:JAVA_HOME
if (-not $jdk) { throw 'JAVA_HOME deve apontar para um JDK 25.' }
$javac = Join-Path $jdk 'bin\javac.exe'
$jar = Join-Path $jdk 'bin\jar.exe'
$jpackage = Join-Path $jdk 'bin\jpackage.exe'
$maven = Get-Command 'mvn.cmd' -ErrorAction Stop
$csc = Join-Path $env:WINDIR 'Microsoft.NET\Framework64\v4.0.30319\csc.exe'
foreach ($tool in @($javac, $jar, $jpackage, $csc)) {
    if (-not (Test-Path -LiteralPath $tool -PathType Leaf)) {
        throw "Ferramenta necessária não encontrada: $tool"
    }
}
$version = (& $javac -version 2>&1 | Out-String).Trim()
if ($LASTEXITCODE -ne 0 -or $version -notmatch '^javac 25(\.|$)') {
    throw "É necessário o JDK 25; encontrado: $version"
}

$output = [IO.Path]::GetFullPath($OutputDirectory)
[IO.Directory]::CreateDirectory($output) | Out-Null
$zip = Join-Path $output 'LumenetAgent.zip'
if (Test-Path -LiteralPath $zip) { throw "O pacote já existe: $zip" }
$work = Join-Path $output ('.build-' + [Guid]::NewGuid().ToString('N'))
[IO.Directory]::CreateDirectory($work) | Out-Null
try {
    $classes = Join-Path $work 'classes'
    $inputDir = Join-Path $work 'input'
    $imageDir = Join-Path $work 'image'
    New-Item -ItemType Directory -Path $classes, $inputDir, $imageDir | Out-Null
    $source = Join-Path $PSScriptRoot '..\java\br\com\lumenet\agent\windows'
    $pom = Join-Path $PSScriptRoot '..\..\..\pom.xml'
    & $maven.Source -B -f $pom 'org.apache.maven.plugins:maven-dependency-plugin:3.8.1:copy-dependencies' `
        '-DincludeGroupIds=com.fasterxml.jackson.core,com.fasterxml.jackson.datatype' `
        '-DincludeArtifactIds=jackson-annotations,jackson-core,jackson-databind,jackson-datatype-jsr310' `
        '-DincludeScope=runtime' "-DoutputDirectory=$inputDir"
    if ($LASTEXITCODE -ne 0) { throw 'Falha ao resolver bibliotecas existentes do agente.' }
    $libraries = @(Get-ChildItem -LiteralPath $inputDir -Filter 'jackson-*.jar' | Sort-Object Name)
    if ($libraries.Count -ne 4) { throw 'Bibliotecas Jackson do agente incompletas.' }
    $scanSources = @(Get-ChildItem -LiteralPath (Join-Path $source 'scan') -Filter '*.java' |
        ForEach-Object { $_.FullName })
    & $javac -encoding UTF-8 -cp (Join-Path $inputDir '*') -d $classes `
        (Join-Path $source 'WindowsNetworkInterfaces.java') `
        (Join-Path $source 'WindowsAgentStatus.java') `
        (Join-Path $source 'WindowsAgentApplication.java') `
        (Join-Path $source 'AgentSecureTransport.java') `
        (Join-Path $source 'AgentCommunicationConfiguration.java') `
        (Join-Path $source 'AgentLocalControl.java') `
        (Join-Path $source 'AgentChannelClient.java') `
        (Join-Path $source 'WindowsAgentScanService.java') `
        (Join-Path $source 'credential\WindowsCredentialStore.java') `
        $scanSources
    if ($LASTEXITCODE -ne 0) { throw 'Falha ao compilar o agente.' }
    $resources = Join-Path $PSScriptRoot '..\resources'
    & $jar --create --file (Join-Path $inputDir 'agent.jar') `
        -C $classes . -C $resources 'agent\credential\store.ps1'
    if ($LASTEXITCODE -ne 0) { throw 'Falha ao empacotar as classes do agente.' }
    & $jpackage --type app-image --name LumenetAgent --input $inputDir `
        --dest $imageDir --main-jar agent.jar `
        --main-class br.com.lumenet.agent.windows.WindowsAgentApplication `
        --java-options '--enable-native-access=ALL-UNNAMED' `
        --add-modules java.base,java.net.http,java.logging,java.sql,java.desktop,jdk.crypto.ec --win-console
    if ($LASTEXITCODE -ne 0) { throw 'Falha ao criar a imagem do agente.' }
    & $csc /nologo /target:exe /codepage:65001 `
        "/out:$(Join-Path $imageDir 'AgentService.exe')" `
        /reference:System.ServiceProcess.dll (Join-Path $PSScriptRoot 'AgentService.cs') `
        (Join-Path $PSScriptRoot 'AgentPrivateDirectory.cs') `
        (Join-Path $PSScriptRoot 'AgentControlBridge.cs') `
        (Join-Path $PSScriptRoot 'AgentControlPipe.cs')
    if ($LASTEXITCODE -ne 0) { throw 'Falha ao compilar o serviço Windows.' }
    & $csc /nologo /target:exe /codepage:65001 `
        "/out:$(Join-Path $imageDir 'AgentControl.exe')" `
        (Join-Path $PSScriptRoot 'AgentControlClient.cs')
    if ($LASTEXITCODE -ne 0) { throw 'Falha ao compilar o controle local do agente.' }
    Compress-Archive -Path (Join-Path $imageDir '*') -DestinationPath $zip
    Write-Output "Pacote não assinado criado: $zip"
} finally {
    if (Test-Path -LiteralPath $work) {
        Remove-Item -LiteralPath $work -Recurse -Force
    }
}
