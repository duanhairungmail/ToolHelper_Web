@echo off
setlocal EnableExtensions DisableDelayedExpansion
set "release_exit=1"

if not exist "%~dp0release-menu.ps1" (
    echo [ERROR] release-menu.ps1 was not found next to this file.
    goto done
)
if not exist "%~dp0release.ps1" (
    echo [ERROR] release.ps1 was not found next to this file.
    goto done
)
rem Check standard MSI locations even if Explorer has an older PATH.
set "release_pwsh="
if defined ProgramW6432 if exist "%ProgramW6432%\PowerShell\7\pwsh.exe" set "release_pwsh=%ProgramW6432%\PowerShell\7\pwsh.exe"
if not defined release_pwsh if exist "%ProgramFiles%\PowerShell\7\pwsh.exe" set "release_pwsh=%ProgramFiles%\PowerShell\7\pwsh.exe"
if not defined release_pwsh for %%I in (pwsh.exe) do set "release_pwsh=%%~$PATH:I"
if not defined release_pwsh (
    echo [ERROR] PowerShell 7 ^(pwsh.exe^) was not found in the standard installation folders or PATH.
    echo Install the Windows x64 MSI, or add your existing PowerShell 7 folder to PATH:
    echo https://learn.microsoft.com/powershell/scripting/install/install-powershell-on-windows
    goto done
)

rem Run from the repository root, regardless of the caller's working directory.
pushd "%~dp0.."
if errorlevel 1 goto done
"%release_pwsh%" -NoProfile -File "%~dp0release-menu.ps1"
set "release_exit=%errorlevel%"
popd

:done
if "%release_exit%"=="0" (
    echo [OK] Build complete. See the release directory.
    explorer.exe "%~dp0..\release"
) else if "%release_exit%"=="2" (
    echo [INFO] Build cancelled.
) else (
    echo [ERROR] Build failed ^(exit code %release_exit%^). See the output above.
)
pause
endlocal & exit /b %release_exit%
