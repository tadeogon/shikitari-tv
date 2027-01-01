# Publica una versión nueva en GitHub para que Ziota y el instalador del celular se actualicen solos.
# Correr en la PC que tiene la clave con que se firman las apps (con otra clave, Android no deja actualizar).
# Antes: subir versionCode y versionName de lo que cambió.
#   -Novedades "texto"   lo que se muestra en el cartel de la actualización
#   -SoloPreparar        arma todo en publicar/salida y no sube nada
#   -SinCompilar         usa los APK que ya están compilados
param([string]$Novedades = "", [switch]$SoloPreparar, [switch]$SinCompilar)
$ErrorActionPreference = "Stop"
$Proyecto = "tadeogon/shikitari-tv"
$Clave = "93abb87fa35a57ec04ced6434aa8ab60aec22aad51956bbebb776306c9f5a1f1"  # huella (pública) de la firma de siempre
$Raiz = Split-Path $PSScriptRoot -Parent
$Salida = Join-Path $PSScriptRoot "salida"
$Gradlew = if ($env:OS -eq "Windows_NT") { "gradlew.bat" } else { "gradlew" }

function Compilar($carpeta, $tareas) {
    Write-Host "Compilando $carpeta..."
    Push-Location (Join-Path $Raiz $carpeta)
    try {
        & (Join-Path "." $Gradlew) @tareas --console=plain -q
        if ($LASTEXITCODE -ne 0) { throw "No se pudo compilar $carpeta." }
    } finally { Pop-Location }
}

if (-not $SinCompilar) {
    # El instalador lleva a los otros adentro: va último.
    Compilar "MiLauncherTV" @("assembleRelease")
    Compilar "PachiTV" @("assembleRelease")
    Compilar "ShikitariInstalador" @("assembleRelease")
}

$Sdk = @($env:ANDROID_HOME, $env:ANDROID_SDK_ROOT, "C:\Android\sdk", "$env:LOCALAPPDATA\Android\Sdk") | Where-Object { $_ -and (Test-Path (Join-Path $_ "build-tools")) } | Select-Object -First 1
if (-not $Sdk) { throw "No encuentro el SDK de Android." }
$Firmador = Get-ChildItem (Join-Path $Sdk "build-tools") -Recurse -Filter "apksigner.jar" | Sort-Object FullName | Select-Object -Last 1
$Java = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME "bin/java" } else { "java" }

New-Item -ItemType Directory -Force $Salida | Out-Null
$Apps = [ordered]@{}
$Archivos = @()
$Lista = @(
    @{ carpeta = "PachiTV/app/build/outputs/apk/pachi/release"; archivo = "Ziota.apk" },
    @{ carpeta = "PachiTV/app/build/outputs/apk/trabajo/release"; archivo = "Solari-TV.apk" },
    @{ carpeta = "ShikitariInstalador/app/build/outputs/apk/release"; archivo = "Shikitari-Instalador.apk" }
)
foreach ($a in $Lista) {
    $carpeta = Join-Path $Raiz $a.carpeta
    $datos = Get-Content (Join-Path $carpeta "output-metadata.json") -Raw | ConvertFrom-Json
    $destino = Join-Path $Salida $a.archivo
    Copy-Item (Join-Path $carpeta $datos.elements[0].outputFile) $destino -Force
    $firma = (& $Java -jar $Firmador.FullName verify --print-certs $destino) -join "`n"
    if ($LASTEXITCODE -ne 0 -or $firma -notmatch $Clave) { throw "$($a.archivo) no está firmada con la clave de siempre. No se publica nada: los aparatos la rechazarían." }
    $Apps[$datos.applicationId] = [ordered]@{
        codigo = [long]$datos.elements[0].versionCode
        version = $datos.elements[0].versionName
        archivo = $a.archivo
        bytes = (Get-Item $destino).Length
        sha256 = (Get-FileHash $destino -Algorithm SHA256).Hash.ToLower()
        novedades = $Novedades
    }
    $Archivos += $destino
}
$z = $Apps["com.pachi.tv"]; $i = $Apps["com.shikitari.instalador.nuevo"]
$Etiqueta = "z$($z.version)-i$($i.version)"
$Json = Join-Path $Salida "version.json"
# Sin la marca BOM que agrega PowerShell: las apps no la esperan.
[IO.File]::WriteAllText($Json, ([ordered]@{ etiqueta = $Etiqueta; apps = $Apps } | ConvertTo-Json -Depth 5), (New-Object Text.UTF8Encoding $false))
Write-Host "Listo para publicar: Ziota $($z.version) e Instalador $($i.version) ($Etiqueta)"
if ($SoloPreparar) { return }

$texto = "Ziota $($z.version) + Instalador $($i.version)"
& gh release create $Etiqueta @Archivos $Json --repo $Proyecto --target main --title $texto --notes "$Novedades" --latest
if ($LASTEXITCODE -ne 0) { throw "No se pudo publicar en GitHub." }
Write-Host "Publicado. Las apps lo van a ofrecer solas en las próximas 6 horas."
