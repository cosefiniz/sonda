# Builds the debug APK into app/build/outputs/apk/debug/.
# Needs JDK 17+ (JAVA_HOME) and the Android SDK (ANDROID_HOME or sdk.dir in local.properties).
# Machine-specific paths can go in build.local.ps1 (git-ignored), e.g.:
#   $env:JAVA_HOME = "C:\path\to\jdk"; $env:ANDROID_HOME = "C:\path\to\android-sdk"
$local = Join-Path $PSScriptRoot "build.local.ps1"
if (Test-Path $local) { . $local }
& (Join-Path $PSScriptRoot "gradlew.bat") --no-daemon -q assembleDebug
exit $LASTEXITCODE
