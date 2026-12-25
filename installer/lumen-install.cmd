@echo off
rem SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
rem Lumen OS installer for the XGIMI Play 6: Windows launcher (BETA). See lumen-install.ps1 and the guide.
chcp 65001 >nul
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0lumen-install.ps1" %*
