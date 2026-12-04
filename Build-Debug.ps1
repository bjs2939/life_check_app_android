param(
    [string]$Sdk = "$env:USERPROFILE\AppData\Local\Android\Sdk",
    [string]$Java = 'C:\Program Files\Android\Android Studio\jbr',
    [string]$SigningKey = "$env:USERPROFILE\.android\debug.keystore"
)
$ErrorActionPreference = 'Stop'

function Invoke-BuildTool {
    param([string]$Tool, [string[]]$Arguments)
    & $Tool @Arguments
    if ($LASTEXITCODE -ne 0) { throw "$Tool failed ($LASTEXITCODE)." }
}

$project = $PSScriptRoot
$source = Join-Path $project 'app\src\main'
$platform = Join-Path $Sdk 'platforms\android-34\android.jar'
$tools = Join-Path $Sdk 'build-tools\35.0.0'
$gradle = Get-Content -Raw -LiteralPath (Join-Path $project 'app\build.gradle')
$config = @{}
foreach ($key in @('applicationId','minSdk','targetSdk','versionCode','versionName')) {
    if ($gradle -notmatch "(?m)^\s*$key\s+['""]?([\w.]+)") {
        throw "Missing $key in app/build.gradle."
    }
    $config[$key] = $Matches[1]
}

if (-not (Test-Path -LiteralPath $SigningKey)) {
    [void][IO.Directory]::CreateDirectory((Split-Path -Parent $SigningKey))
    Invoke-BuildTool "$Java\bin\keytool.exe" @('-genkeypair','-keystore',$SigningKey,
        '-storepass','android','-keypass','android','-alias','androiddebugkey',
        '-dname','CN=Android Debug,O=Android,C=US','-keyalg','RSA','-keysize','2048','-validity','10000')
}

$staging = Join-Path $project ('build\debug-' + [Guid]::NewGuid().ToString('N'))
$classes = Join-Path $staging 'classes'
$dex = Join-Path $staging 'dex'
$generated = Join-Path $staging 'generated'
foreach ($directory in @($classes,$dex,$generated)) { [void][IO.Directory]::CreateDirectory($directory) }

$env:JAVA_HOME = $Java
$env:Path = "$Java\bin;$env:Path"
try {
    [xml]$manifest = Get-Content -Raw -LiteralPath "$source\AndroidManifest.xml"
    $android = 'http://schemas.android.com/apk/res/android'
    $root = $manifest.DocumentElement
    $root.SetAttribute('package', $config.applicationId)
    [void]$root.SetAttribute('versionCode', $android, $config.versionCode)
    [void]$root.SetAttribute('versionName', $android, $config.versionName)
    $usesSdk = $manifest.CreateElement('uses-sdk')
    [void]$usesSdk.SetAttribute('minSdkVersion', $android, $config.minSdk)
    [void]$usesSdk.SetAttribute('targetSdkVersion', $android, $config.targetSdk)
    [void]$root.PrependChild($usesSdk)
    $manifest.Save("$staging\AndroidManifest.xml")

    Invoke-BuildTool "$tools\aapt2.exe" @('compile','--dir',"$source\res",'-o',"$staging\resources.zip")
    Invoke-BuildTool "$tools\aapt2.exe" @('link','-I',$platform,'--manifest',"$staging\AndroidManifest.xml",
        '--java',$generated,'-o',"$staging\unsigned.apk","$staging\resources.zip")
    $javaSources = @(Get-ChildItem -LiteralPath "$source\java",$generated -Filter '*.java' -Recurse |
        Select-Object -ExpandProperty FullName)
    Invoke-BuildTool "$Java\bin\javac.exe" (@('--release','8','-Xlint:-options','-encoding','UTF-8',
        '-classpath',$platform,'-d',$classes) + $javaSources)
    $classFiles = @(Get-ChildItem -LiteralPath $classes -Filter '*.class' -Recurse |
        Select-Object -ExpandProperty FullName)
    Invoke-BuildTool "$tools\d8.bat" (@('--lib',$platform,'--min-api',$config.minSdk,'--output',$dex) + $classFiles)

    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $zip = [IO.Compression.ZipFile]::Open("$staging\unsigned.apk", [IO.Compression.ZipArchiveMode]::Update)
    try {
        foreach ($file in Get-ChildItem -LiteralPath $dex -Filter '*.dex') {
            [void][IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip,$file.FullName,$file.Name)
        }
    } finally { $zip.Dispose() }
    Invoke-BuildTool "$tools\zipalign.exe" @('-f','4',"$staging\unsigned.apk","$staging\aligned.apk")
    Invoke-BuildTool "$tools\apksigner.bat" @('sign','--v4-signing-enabled','false','--ks',$SigningKey,
        '--ks-pass','pass:android','--key-pass','pass:android','--ks-key-alias','androiddebugkey',
        '--out',"$staging\LifeCheck.apk","$staging\aligned.apk")
    Invoke-BuildTool "$tools\apksigner.bat" @('verify','--verbose',"$staging\LifeCheck.apk")
    Copy-Item -LiteralPath "$staging\LifeCheck.apk" -Destination "$project\LifeCheck.apk" -Force
    Write-Output "$project\LifeCheck.apk"
} finally {
    $resolved = (Resolve-Path -LiteralPath $staging).Path
    $buildRoot = (Resolve-Path -LiteralPath (Join-Path $project 'build')).Path
    if ($resolved.StartsWith($buildRoot + '\', [StringComparison]::OrdinalIgnoreCase)) {
        Remove-Item -LiteralPath $resolved -Recurse -Force
    }
}
