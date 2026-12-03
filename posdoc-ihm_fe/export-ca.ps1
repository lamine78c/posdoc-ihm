# export-ca.ps1
# Exporte les certificats d'autorité (AC intermédiaires + racine) des serveurs internes
# dans un fichier PEM, pour le credential Jenkins URSSAF_CA_BUNDLE.
# Usage :  powershell -ExecutionPolicy Bypass -File .\export-ca.ps1
param(
  [string[]]$Hosts = @("gitlab.altair.recouv", "api.iafactory.urssaf.recouv"),
  [string]$Out = "ca-interne.pem"
)

$seen = @{}
$blocks = @()

foreach ($server in $Hosts) {
  Write-Host "Connexion a $server ..."
  $tcp = New-Object System.Net.Sockets.TcpClient($server, 443)
  try {
    $accept = [System.Net.Security.RemoteCertificateValidationCallback] { $true }
    $ssl = New-Object System.Net.Security.SslStream($tcp.GetStream(), $false, $accept)
    $ssl.AuthenticateAsClient($server)
    $leaf = New-Object System.Security.Cryptography.X509Certificates.X509Certificate2($ssl.RemoteCertificate)

    $chain = New-Object System.Security.Cryptography.X509Certificates.X509Chain
    $chain.ChainPolicy.RevocationMode = [System.Security.Cryptography.X509Certificates.X509RevocationMode]::NoCheck
    [void]$chain.Build($leaf)

    foreach ($element in $chain.ChainElements) {
      $cert = $element.Certificate
      if ($cert.Thumbprint -eq $leaf.Thumbprint) { continue }   # certificat du serveur : inutile
      if ($seen.ContainsKey($cert.Thumbprint)) { continue }     # déjà exporté
      $seen[$cert.Thumbprint] = $true
      Write-Host "  AC trouvee : $($cert.Subject)"
      $b64 = [Convert]::ToBase64String($cert.RawData, [Base64FormattingOptions]::InsertLineBreaks)
      $blocks += "# $($cert.Subject)`n-----BEGIN CERTIFICATE-----`n$b64`n-----END CERTIFICATE-----"
    }
  }
  finally {
    $tcp.Close()
  }
}

if ($blocks.Count -eq 0) {
  Write-Error "Aucun certificat d'AC trouve."
  exit 1
}

$path = Join-Path (Get-Location) $Out
[System.IO.File]::WriteAllText($path, ($blocks -join "`n") + "`n")
Write-Host "Fichier ecrit : $path ($($blocks.Count) certificat(s))"
