param(
    [string]$OutputDirectory = (Join-Path $PSScriptRoot '..\secrets'),
    [switch]$Force
)

$ErrorActionPreference = 'Stop'

$opensslCommand = Get-Command openssl -ErrorAction SilentlyContinue
$opensslPath = if ($null -ne $opensslCommand) {
    $opensslCommand.Source
} else {
    @(
        'C:\Program Files\Git\usr\bin\openssl.exe',
        'C:\Program Files\OpenSSL-Win64\bin\openssl.exe',
        'C:\Program Files\OpenSSL\bin\openssl.exe'
    ) | Where-Object { Test-Path -LiteralPath $_ } | Select-Object -First 1
}

if ([string]::IsNullOrWhiteSpace($opensslPath)) {
    throw 'OpenSSL was not found. Install OpenSSL or add openssl to PATH.'
}

$directory = New-Item -ItemType Directory -Path $OutputDirectory -Force
$privateKeyPath = Join-Path $directory.FullName 'jwt-private.pem'
$publicKeyPath = Join-Path $directory.FullName 'jwt-public.pem'

if (-not $Force -and ((Test-Path -LiteralPath $privateKeyPath) -or
        (Test-Path -LiteralPath $publicKeyPath))) {
    throw "JWT key files already exist in $($directory.FullName). Use -Force to rotate them."
}

& $opensslPath genpkey `
    -algorithm EC `
    -pkeyopt ec_paramgen_curve:P-256 `
    -out $privateKeyPath
if ($LASTEXITCODE -ne 0) {
    throw 'Failed to generate the ES256 PKCS#8 private key.'
}

& $opensslPath pkey `
    -in $privateKeyPath `
    -pubout `
    -out $publicKeyPath
if ($LASTEXITCODE -ne 0) {
    Remove-Item -LiteralPath $privateKeyPath -Force -ErrorAction SilentlyContinue
    throw 'Failed to derive the ES256 public key.'
}

Write-Host 'ES256 keys generated:'
Write-Host "  private: $privateKeyPath"
Write-Host "  public : $publicKeyPath"
Write-Host 'The secrets directory is ignored by Git. Never commit the private key.'
