@echo off
setlocal EnableExtensions
title AskAsciiImage - one click APK builder
cd /d "%~dp0"

set "ROOT=%~dp0"
if "%ROOT:~-1%"=="\" set "ROOT=%ROOT:~0,-1%"

rem Everything that gets downloaded lives here (only once, reused on every run).
set "TOOLS=%LOCALAPPDATA%\AskAsciiTools"
set "DL=%TOOLS%\downloads"
set "JDK_DIR=%TOOLS%\jdk17"
set "SDK_DIR=%TOOLS%\android-sdk"
set "GRADLE_VER=8.7"
set "GRADLE_DIR=%TOOLS%\gradle-%GRADLE_VER%"
set "OUT_APK=%ROOT%\AskAsciiImage-Liquid.apk"

echo.
echo  ============================================================
echo    AskAsciiImage  -  one click APK builder
echo    First run downloads about 1 GB (JDK, Android SDK, Gradle).
echo    Next runs are much faster.
echo  ============================================================
echo.

where curl.exe >nul 2>&1
if errorlevel 1 (
  echo ERROR: curl.exe not found. This script needs Windows 10 or newer.
  goto :fail
)
where tar.exe >nul 2>&1
if errorlevel 1 (
  echo ERROR: tar.exe not found. This script needs Windows 10 or newer.
  goto :fail
)

if not exist "%DL%" mkdir "%DL%"

rem ------------------------------------------------------------------ 1/5 JDK 17
if exist "%JDK_DIR%\bin\java.exe" goto :jdk_ok
echo [1/5] Downloading JDK 17 ...
curl.exe -L --fail --retry 3 -o "%DL%\jdk17.zip" "https://api.adoptium.net/v3/binary/latest/17/ga/windows/x64/jdk/hotspot/normal/eclipse"
if errorlevel 1 goto :fail
if exist "%TOOLS%\_jdk_tmp" rmdir /s /q "%TOOLS%\_jdk_tmp"
mkdir "%TOOLS%\_jdk_tmp"
tar -xf "%DL%\jdk17.zip" -C "%TOOLS%\_jdk_tmp"
if errorlevel 1 goto :fail
for /d %%D in ("%TOOLS%\_jdk_tmp\*") do move "%%D" "%JDK_DIR%" >nul
rmdir /s /q "%TOOLS%\_jdk_tmp" 2>nul
if not exist "%JDK_DIR%\bin\java.exe" goto :fail
:jdk_ok
echo [1/5] JDK 17 ready.

set "JAVA_HOME=%JDK_DIR%"
set "ANDROID_HOME=%SDK_DIR%"
set "ANDROID_SDK_ROOT=%SDK_DIR%"
set "PATH=%JAVA_HOME%\bin;%PATH%"

rem ------------------------------------------------------------------ 2/5 Android command line tools
set "SDKM=%SDK_DIR%\cmdline-tools\latest\bin\sdkmanager.bat"
if exist "%SDKM%" goto :cmd_ok
echo [2/5] Downloading Android command line tools ...
curl.exe -L --fail --retry 3 -o "%DL%\cmdtools.zip" "https://dl.google.com/android/repository/commandlinetools-win-11076708_latest.zip"
if errorlevel 1 goto :fail
if exist "%TOOLS%\_cmd_tmp" rmdir /s /q "%TOOLS%\_cmd_tmp"
mkdir "%TOOLS%\_cmd_tmp"
tar -xf "%DL%\cmdtools.zip" -C "%TOOLS%\_cmd_tmp"
if errorlevel 1 goto :fail
if not exist "%SDK_DIR%\cmdline-tools" mkdir "%SDK_DIR%\cmdline-tools"
move "%TOOLS%\_cmd_tmp\cmdline-tools" "%SDK_DIR%\cmdline-tools\latest" >nul
rmdir /s /q "%TOOLS%\_cmd_tmp" 2>nul
if not exist "%SDKM%" goto :fail
:cmd_ok
echo [2/5] Android command line tools ready.

rem ------------------------------------------------------------------ 3/5 SDK packages
if exist "%SDK_DIR%\platforms\android-34\android.jar" if exist "%SDK_DIR%\build-tools\34.0.0\aapt2.exe" goto :pkgs_ok
echo [3/5] Installing Android SDK platform 34 and build tools ...
(for /l %%i in (1,1,60) do @echo y) > "%TOOLS%\yes.txt"
call "%SDKM%" --sdk_root="%SDK_DIR%" --licenses < "%TOOLS%\yes.txt" >nul
call "%SDKM%" --sdk_root="%SDK_DIR%" "platform-tools" "platforms;android-34" "build-tools;34.0.0" < "%TOOLS%\yes.txt"
if errorlevel 1 goto :fail
if not exist "%SDK_DIR%\platforms\android-34\android.jar" goto :fail
:pkgs_ok
echo [3/5] Android SDK ready.

rem ------------------------------------------------------------------ 4/5 Gradle + signing key
if exist "%GRADLE_DIR%\bin\gradle.bat" goto :gradle_ok
echo [4/5] Downloading Gradle %GRADLE_VER% ...
curl.exe -L --fail --retry 3 -o "%DL%\gradle.zip" "https://services.gradle.org/distributions/gradle-%GRADLE_VER%-bin.zip"
if errorlevel 1 goto :fail
tar -xf "%DL%\gradle.zip" -C "%TOOLS%"
if errorlevel 1 goto :fail
if not exist "%GRADLE_DIR%\bin\gradle.bat" goto :fail
:gradle_ok
echo [4/5] Gradle ready.

if exist "%ROOT%\release.keystore" goto :key_ok
echo        Creating a signing key (release.keystore) - keep this file to update the app later.
"%JAVA_HOME%\bin\keytool.exe" -genkeypair -keystore "%ROOT%\release.keystore" -alias askascii -keyalg RSA -keysize 2048 -validity 10000 -storepass android -keypass android -dname "CN=AskAsciiImage, O=Local, C=IN" >nul 2>&1
:key_ok

rem ------------------------------------------------------------------ 5/5 Build
echo [5/5] Building the APK (this takes a few minutes the first time) ...
echo.
if exist "%OUT_APK%" del /q "%OUT_APK%"
call "%GRADLE_DIR%\bin\gradle.bat" -p "%ROOT%" --no-daemon --console=plain assembleRelease
if errorlevel 1 goto :fail

set "BUILT=%ROOT%\app\build\outputs\apk\release\app-release.apk"
if not exist "%BUILT%" goto :fail
copy /y "%BUILT%" "%OUT_APK%" >nul

echo.
echo  ============================================================
echo    DONE!  Your APK:
echo    %OUT_APK%
echo  ============================================================
echo.

rem ------------------------------------------------------------------ Optional: install on a USB-connected phone
set "ADB=%SDK_DIR%\platform-tools\adb.exe"
set "HASDEV="
if exist "%ADB%" for /f "skip=1 tokens=2" %%S in ('"%ADB%" devices 2^>nul') do if "%%S"=="device" set "HASDEV=1"
if not defined HASDEV goto :open_folder
choice /m "A phone is connected with USB debugging. Install the app on it now"
if errorlevel 2 goto :open_folder
"%ADB%" install -r "%OUT_APK%"

:open_folder
explorer /select,"%OUT_APK%"
echo.
pause
exit /b 0

:fail
echo.
echo  ============================================================
echo    Something went wrong - scroll up to read the error above.
echo    Common fixes: check your internet connection, then run
echo    this file again (it continues where it stopped).
echo  ============================================================
echo.
pause
exit /b 1
