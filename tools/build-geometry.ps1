param([string]$CMake = "", [string]$Jdk = $env:JAVA_HOME)
$ErrorActionPreference = 'Stop'
$project = Split-Path $PSScriptRoot -Parent
if (!$CMake) {
    $command = Get-Command cmake -ErrorAction SilentlyContinue
    if ($command) { $CMake = $command.Source }
    else { $CMake = 'C:\Program Files\Microsoft Visual Studio\2022\Community\Common7\IDE\CommonExtensions\Microsoft\CMake\CMake\bin\cmake.exe' }
}
if (!$Jdk) { $Jdk = 'C:/Program Files/Eclipse Adoptium/jdk-17.0.18.8-hotspot' }
$Jdk = $Jdk.Replace('\','/')
$source = Join-Path $project 'native/phyworks_geometry'
$build = Join-Path $source 'build'
$dist = Join-Path $source 'dist'
& $CMake -S $source -B $build -A x64 "-DJAVA_HOME=$Jdk" -DPHYWORKS_PLATFORM=windows-x86_64
if ($LASTEXITCODE) { throw 'CMake configuration failed' }
& $CMake --build $build --config Release
if ($LASTEXITCODE) { throw 'C++ build failed' }
$ctest = Join-Path (Split-Path $CMake -Parent) 'ctest.exe'
& $ctest --test-dir $build -C Release --output-on-failure
if ($LASTEXITCODE) { throw 'C++ tests failed' }
& $CMake --install $build --config Release --prefix $dist
if ($LASTEXITCODE) { throw 'Native staging failed' }
