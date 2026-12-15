# Conuse build helper for Windows.
# The upstream repo ships only the Unix `gradlew`; this runs the same wrapper with Java directly.
#
#   .\conuse-tools\build.ps1                                          # debug APK (ABIs: conuse.debugAbis in local.properties)
#   .\conuse-tools\build.ps1 -Task :TMessagesProj_App:assembleAfatRelease   # release, all ABIs
#
# JAVA_HOME defaults to the JDK 17 already on this laptop; override with -JavaHome.
param(
    [string]$Task = ":TMessagesProj_App:assembleAfatDebug",
    [string]$Abis = "",   # optional; injected ABI builds only the FIRST abi and marks the APK test-only. Prefer conuse.debugAbis in local.properties.
    [string]$JavaHome = "E:\AndroidDev\jdk-17.0.21+9",
    [string]$Log = "",
    [string[]]$Extra = @()  # more Gradle arguments, e.g. -Extra ":TMessagesProj:testDebugUnitTest","-PAPP_VERSION_CODE=7409"
)
# Not "Stop": Windows PowerShell 5.1 turns Gradle's stderr warnings into terminating errors.
$ErrorActionPreference = "Continue"
$root = Split-Path -Parent $PSScriptRoot
# Java's internal socket files break when TEMP has spaces in its path; use a short temp folder.
$tmp = Join-Path (Split-Path -Parent $root) "tmp"
New-Item -ItemType Directory -Force $tmp | Out-Null
$env:JAVA_HOME = $JavaHome
$env:TMP = $tmp; $env:TEMP = $tmp
$jvm = "-Xmx8g -XX:MaxMetaspaceSize=1g -Djdk.net.unixdomain.tmpdir=$tmp -Djava.io.tmpdir=$tmp -Dfile.encoding=UTF-8"
$gradleArgs = @("-Djdk.net.unixdomain.tmpdir=$tmp", "-Djava.io.tmpdir=$tmp", "-Dorg.gradle.appname=gradlew",
    "-classpath", (Join-Path $root "gradle\wrapper\gradle-wrapper.jar"), "org.gradle.wrapper.GradleWrapperMain",
    "-Dorg.gradle.jvmargs=$jvm", $Task, "--console=plain")
if ($Abis) { $gradleArgs += "-Pandroid.injected.build.abi=$Abis" }
if ($Extra) { $gradleArgs += $Extra }
Push-Location $root
try {
    if ($Log) { & (Join-Path $JavaHome "bin\java.exe") @gradleArgs *> $Log } else { & (Join-Path $JavaHome "bin\java.exe") @gradleArgs }
    $code = $LASTEXITCODE
} finally { Pop-Location }
exit $code
