# Maven Wrapper PowerShell script
$ErrorActionPreference = "Stop"

$ProjectDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$WrapperJar = Join-Path $ProjectDir ".mvn\wrapper\maven-wrapper.jar"

if (-not (Test-Path $env:JAVA_HOME)) {
    Write-Error "JAVA_HOME is not set or invalid: $env:JAVA_HOME"
    exit 1
}

$JavaExe = Join-Path $env:JAVA_HOME "bin\java.exe"
if (-not (Test-Path $JavaExe)) {
    Write-Error "java.exe not found at: $JavaExe"
    exit 1
}

$MAVEN_OPTS = @()
if ($env:MAVEN_OPTS) {
    $MAVEN_OPTS = $env:MAVEN_OPTS -split ' '
}

& $JavaExe `
    -classpath $WrapperJar `
    "-Dmaven.multiModuleProjectDirectory=$ProjectDir" `
    $MAVEN_OPTS `
    org.apache.maven.wrapper.MavenWrapperMain `
    $args
