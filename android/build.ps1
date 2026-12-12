# Builds glass.apk without Gradle: aapt2 -> javac -> d8 -> zipalign -> apksigner
$ErrorActionPreference = 'Continue'
$sdk = "$env:LOCALAPPDATA\Android\Sdk"
$bt = "$sdk\build-tools\34.0.0"
$jar = "$sdk\platforms\android-34\android.jar"
if (-not $env:JAVA_HOME) { throw 'Set JAVA_HOME to a JDK 17 folder' }
$jdk = Join-Path $env:JAVA_HOME 'bin'
Set-Location $PSScriptRoot

function Assert-Ok($step) { if ($LASTEXITCODE -ne 0) { throw "$step failed" } }

Remove-Item -Recurse -Force out -ErrorAction SilentlyContinue
New-Item -ItemType Directory out\classes, out\gen | Out-Null

& "$bt\aapt2.exe" compile --dir res -o out\res.zip; Assert-Ok 'aapt2 compile'
& "$bt\aapt2.exe" link -o out\base.apk -I $jar --manifest AndroidManifest.xml --java out\gen `
    --min-sdk-version 33 --target-sdk-version 34 --version-code 8 --version-name 2.5 out\res.zip; Assert-Ok 'aapt2 link'
$sources = (Get-ChildItem src, out\gen -Recurse -Filter *.java).FullName
& "$jdk\javac.exe" -encoding utf-8 -source 8 -target 8 -Xlint:-options -classpath $jar -d out\classes $sources; Assert-Ok 'javac'
& "$bt\d8.bat" --lib $jar --min-api 33 --output out (Get-ChildItem out\classes -Recurse -Filter *.class).FullName; Assert-Ok 'd8'

Copy-Item out\base.apk out\app.zip
Push-Location out; & "$jdk\jar.exe" uf app.zip classes.dex; Pop-Location; Assert-Ok 'jar'
& "$bt\zipalign.exe" -f 4 out\app.zip out\aligned.apk; Assert-Ok 'zipalign'

# keep this keystore: an update must be signed with the same key
if (-not (Test-Path debug.keystore)) {
    & "$jdk\keytool.exe" -genkeypair -keystore debug.keystore -storepass android -keypass android `
        -alias k -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=glass"; Assert-Ok 'keytool'
}
& "$bt\apksigner.bat" sign --ks debug.keystore --ks-pass pass:android --key-pass pass:android --out glass.apk out\aligned.apk; Assert-Ok 'apksigner'
Remove-Item glass.apk.idsig -ErrorAction SilentlyContinue

& "$bt\apksigner.bat" verify glass.apk; Assert-Ok 'verify'
"built: $PSScriptRoot\glass.apk ($([math]::Round((Get-Item glass.apk).Length / 1KB)) KB)"
