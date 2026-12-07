param(
    [string]$Sdk = "$env:USERPROFILE\AppData\Local\Android\Sdk",
    [string]$Java = 'C:\Program Files\Android\Android Studio\jbr',
    [string]$SigningKey = "$env:USERPROFILE\.android\debug.keystore",
    [switch]$IncludeWatch
)
$ErrorActionPreference = 'Stop'
$env:ANDROID_HOME = $Sdk
$env:JAVA_HOME = $Java

if (-not (Test-Path -LiteralPath $SigningKey)) {
    [void][IO.Directory]::CreateDirectory((Split-Path -Parent $SigningKey))
    $keyArgs = @('-genkeypair','-keystore',$SigningKey,'-storepass','android','-keypass','android',
        '-alias','androiddebugkey','-dname','CN=Android Debug,O=Android,C=US','-keyalg','RSA','-keysize','2048','-validity','10000')
    & "$Java\bin\keytool.exe" @keyArgs
    if ($LASTEXITCODE -ne 0) { throw 'Could not create the local Android debug key.' }
}

$targets = @(':app:assembleDebug')
if ($IncludeWatch) { $targets += ':wear:assembleDebug' }
& "$PSScriptRoot\gradlew.bat" -p $PSScriptRoot @targets "-PlifeCheckSigningKey=$SigningKey"
if ($LASTEXITCODE -ne 0) { throw 'Gradle build failed.' }

Copy-Item -LiteralPath "$PSScriptRoot\app\build\outputs\apk\debug\app-debug.apk" -Destination "$PSScriptRoot\LifeCheck.apk" -Force
if ($IncludeWatch) {
    Copy-Item -LiteralPath "$PSScriptRoot\wear\build\outputs\apk\debug\wear-debug.apk" -Destination "$PSScriptRoot\LifeCheck-Watch.apk" -Force
}
