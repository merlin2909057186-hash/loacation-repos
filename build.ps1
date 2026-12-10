# Requires PowerShell 7, JDK 17+, Android SDK Platform 36 and Build Tools 36.0.0.
$ErrorActionPreference = 'Stop'
Set-Location -LiteralPath $PSScriptRoot
$bt = Join-Path $env:ANDROID_HOME 'build-tools/36.0.0'
$android = Join-Path $env:ANDROID_HOME 'platforms/android-36/android.jar'
$work = Join-Path $PSScriptRoot 'build'
# A fresh directory prevents stale classes and resources from entering a release.
$stage = Join-Path $work ([guid]::NewGuid().ToString('N'))
$gen = Join-Path $stage 'generated'
$classes = Join-Path $stage 'classes'
$dex = Join-Path $stage 'dex'
New-Item -Force -ItemType Directory $gen,$classes,$dex | Out-Null
function Invoke-BuildTool($exe,[string[]]$arguments) {
    & $exe @arguments
    if ($LASTEXITCODE -ne 0) { throw "Build failed in $exe ($LASTEXITCODE)" }
}
Invoke-BuildTool "$bt/aapt2.exe" @('compile','--dir','app/src/main/res','-o',"$stage/res.zip")
Invoke-BuildTool "$bt/aapt2.exe" @('link','-o',"$stage/base.apk",'--manifest','app/src/main/AndroidManifest.xml','-I',$android,'--java',$gen,"$stage/res.zip")
$sources = @(Get-ChildItem 'app/src/main/java',$gen -Recurse -Filter '*.java' | ForEach-Object FullName)
Invoke-BuildTool 'javac' (@('-encoding','UTF-8','-source','8','-target','8','-Xlint:-options','-bootclasspath',"$android$([IO.Path]::PathSeparator)$bt/core-lambda-stubs.jar",'-d',$classes)+$sources)
Invoke-BuildTool 'jar' @('cf',"$stage/classes.jar",'-C',$classes,'.')
Invoke-BuildTool "$bt/d8.bat" @('--release','--min-api','26','--lib',$android,'--output',$dex,"$stage/classes.jar")
Invoke-BuildTool 'jar' @('uf',"$stage/base.apk",'-C',$dex,'classes.dex','-C','app/src/main','assets')
Invoke-BuildTool "$bt/zipalign.exe" @('-f','-p','4',"$stage/base.apk","$stage/aligned.apk")
$keyDir=Join-Path $env:USERPROFILE '.android/luodian-release'
New-Item -Force -ItemType Directory $keyDir | Out-Null
$store=Join-Path $keyDir 'release.p12'
$passFile=Join-Path $keyDir 'password.dpapi'
if (!(Test-Path $passFile)) {
    if (Test-Path $store) {throw 'Restore the signing password from backup.'}
    $secret=[Convert]::ToBase64String([Security.Cryptography.RandomNumberGenerator]::GetBytes(32))
    ConvertFrom-SecureString (ConvertTo-SecureString $secret -AsPlainText -Force) | Set-Content -LiteralPath $passFile
}
$secure=Get-Content -Raw -LiteralPath $passFile
$env:LUODIAN_SIGN_PASS=[System.Net.NetworkCredential]::new('',(ConvertTo-SecureString $secure.Trim())).Password
try {
    if (!(Test-Path $store)) {
        Invoke-BuildTool 'keytool' @('-genkeypair','-storetype','PKCS12','-keystore',$store,'-storepass:env','LUODIAN_SIGN_PASS','-keypass:env','LUODIAN_SIGN_PASS','-alias','luodian','-keyalg','RSA','-keysize','3072','-validity','10000','-dname','CN=Luodian Android Release')
    }
    $apk=Join-Path $PSScriptRoot '落点-1.0.2.apk'
    Invoke-BuildTool "$bt/apksigner.bat" @('sign','--ks',$store,'--ks-pass','env:LUODIAN_SIGN_PASS','--ks-key-alias','luodian','--v4-signing-enabled','false','--out',"$stage/signed.apk","$stage/aligned.apk")
    Invoke-BuildTool "$bt/apksigner.bat" @('verify','--verbose',"$stage/signed.apk")
    Copy-Item "$stage/signed.apk" $apk -Force
    Get-Item $apk | Select-Object FullName,Length
} finally {
    Remove-Item Env:LUODIAN_SIGN_PASS -ErrorAction SilentlyContinue
}