# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Lumen OS installer for the XGIMI Play 6 - Windows (PowerShell 5.1+). BETA: not yet tested on Windows.
# It is the only projector that needs a computer. Every other one gets Lumen OS from Lumen OS Live, on the projector itself.
#
#   lumen-install.cmd [command] -Ip ADDRESS[:PORT] [-Image FILE] [-Serial S] [-KeepData] [-Lang en|ru|...]
#                     [-UnsignedImage] [-Zip FILE] [-Remove] [-GappsZip FILE] [-Path FOLDER] [-PlatformTools DIR]
#   commands: (none = continue) | check | backup | flash | verify | stick -Path E:\ | gapps | gsf | status | reset
#   -Ip: the projector's Wi-Fi address (it has no USB debugging). It is saved after the first run.
#   gapps -Zip FILE: Google services from YOUR OWN MindTheGapps download (the guide names the one accepted file), in
#   their own partition lumen_gapps, then the data wipe (-KeepData: no wipe). gapps -Remove: takes them out. gapps: their state.
#   -GappsZip FILE: the full install (no command) with Google services in one pass (not with -KeepData).
#   -UnsignedImage: your own build without a signed SHA256SUMS (asks you to type UNSIGNED).
#   -Image: required when several lumen-os-play6-*-system.img lie next to the installer.
#   -PlatformTools DIR: the adb.exe and fastboot.exe in DIR (35 or newer), for a computer without internet access.
#
# Same steps and the same safety rules as lumen-install.sh (macOS/Linux). 'flash' writes system in fastboot mode over the
# A-to-A cable and the erase request for XGIMI's recovery, which erases the data before the first start of Lumen OS.
# Only system and the first 2 KiB of misc are written (Fb-Allowed), and 'gapps' creates, resizes or deletes lumen_gapps
# (formatted and filled on the projector over adb root, lib\play6\gapps_fill.sh). Every data wipe is carried out by
# XGIMI's recovery. Never vendor, boot, recovery, MBOOT, env, calibration or factory data. The model, its firmware
# versions and its image name: lib\projector.conf.
# A Windows USB driver for the projector's fastboot interface may be needed (Google USB Driver): when the
# projector does not show up in fastboot mode, the installer looks for a USB device without a driver and says how.
# adb and fastboot: never the ones on PATH. The first run downloads Google's Platform-Tools (pinned version and
# sha256) into tools\platform-tools next to this script. Own adb server on port 5038, time limits on every call.
param([string]$Command = "", [string]$Image = "", [string]$Serial = "", [switch]$KeepData,
      [string]$Lang = "", [switch]$UnsignedImage, [string]$Zip = "", [switch]$Remove, [string]$Ip = "",
      [string]$Device = "", [string]$Path = "", [string]$GappsZip = "", [string]$PlatformTools = "")
$ErrorActionPreference = "Continue"
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8

$Here = $PSScriptRoot
$StateDir = if ($env:LUMEN_STATE_DIR) { $env:LUMEN_STATE_DIR } else { Join-Path $HOME ".lumen-installer" }
$BackupRoot = if ($env:LUMEN_BACKUP_DIR) { $env:LUMEN_BACKUP_DIR } else { Join-Path $HOME "Lumen-backup" }
$GuideBase = "https://github.com/Project-Lumen-OS/lumen-os/blob/main/docs/install"   # the overview, the guide of this installer is computer-install/ below it
if (-not $Lang) {   # the language of the messages (lib\messages.tsv): from the Windows display language, or -Lang
  $cu = Get-Culture; $two = $cu.TwoLetterISOLanguageName
  $Lang = if ($two -eq "ru") { "ru" } elseif ($two -eq "zh") { if ($cu.Name -match '^zh-(TW|HK|MO|Hant)') { "zh-TW" } else { "zh-CN" } } `
          elseif (@("ar", "be", "de", "es", "fr", "it", "ja", "kk", "ko", "pl", "pt", "tr", "uk") -contains $two) { $two } else { "en" }
}
$MsgFile = Join-Path (Join-Path $Here "lib") "messages.tsv"   # every text the user reads, by id, in each language
function Msg-Load {  # the texts of -Lang (lib\messages.tsv; English where a text has no translation; the .win rows win)
  $script:Msg = @{}; $win = @{}; $c = -1
  if (-not (Test-Path -LiteralPath $MsgFile)) { Write-Host "lib\messages.tsv is missing: download the installer again. Nothing was done."; exit 1 }
  foreach ($l in [System.IO.File]::ReadAllLines($MsgFile, [System.Text.Encoding]::UTF8)) {
    if ($l -eq "" -or $l.StartsWith("#")) { continue }
    $f = $l.Split([char]9)
    if ($c -lt 0) { $c = [array]::IndexOf($f, $Lang); if ($c -lt 1) { $c = 1 }; continue }
    $s = if ($c -lt $f.Count -and $f[$c] -ne "") { $f[$c] } else { $f[1] }
    $s = [regex]::Replace($s, '\\(.)', { param($x) switch -CaseSensitive ($x.Groups[1].Value) { "n" { "`n" } "t" { "`t" } default { $x.Groups[1].Value } } })
    if ($f[0].EndsWith(".win")) { $win[$f[0].Substring(0, $f[0].Length - 4)] = $s } else { $script:Msg[$f[0]] = $s }
  }
  foreach ($k in $win.Keys) { $script:Msg[$k] = $win[$k] }
}
function M([string]$Id) {  # the text of Id in -Lang, {1}, {2}, ... filled in with the values that follow
  $s = $script:Msg[$Id]; if ($null -eq $s) { $s = "[$Id]" }
  $v = $args
  return [regex]::Replace($s, '\{([1-9][0-9]?)\}', { param($x) $i = [int]$x.Groups[1].Value; if ($i -le $v.Count) { "$($v[$i - 1])" } else { $x.Value } })
}
Msg-Load
$conf = @{}
$rc = Join-Path $Here "release.conf"
if (Test-Path $rc) { Get-Content $rc | Where-Object { $_ -match "^\s*([A-Z_]+)=(.*)$" } | ForEach-Object { $null = $_ -match "^\s*([A-Z_]+)=(.*)$"; $conf[$Matches[1]] = $Matches[2].Trim() } }
if ($Command -ne "gapps" -and ($Zip -or $Remove)) { Write-Host "-Zip / -Remove belong to 'gapps'"; exit 2 }
if ($Device -and $Device -ne "play6") { Write-Host "-Device play6"; exit 2 }   # accepted and not needed: there is no other projector
$script:SD = Join-Path $StateDir "play6"   # the progress of the install and its log
$script:AdbT = ""             # adb over Wi-Fi, ADDR:PORT ($script:Serial is the fastboot serial)
$script:ImgGlob = ""          # lumen-os-<token>-*-system.img (Load-Projector)
$script:EraseNow = $false; $script:WipedNow = $false

function Say($m) { Write-Host ("{0} {1}" -f (Get-Date -Format HH:mm:ss), $m) }
function Ok($m) { Say "  + $m" }
function Warn($m) { Say "  ! $m" }
function Die($m) { Say ((M stop) + ": $m"); Pt-Cleanup; exit 1 }
function Ask($q) {
  $a = Read-Host ("$q [" + (M yes_no) + "]")
  if (@("y","yes","Yes","YES","д","да","Да","ДА") -contains $a) { return $true }
  return ($a -and (@((M answer_yes) -split " ") -contains $a))   # the words of the language of the messages
}
function Sha256($f) { (Get-FileHash $f -Algorithm SHA256).Hash.ToLower() }
# identity of the file on disk (size, last write time): a cached check is only valid for exactly that file
function File-Key($f) { $i = Get-Item -LiteralPath $f; "{0}:{1}" -f $i.Length, $i.LastWriteTimeUtc.Ticks }

function State-Get($k) {
  $f = Join-Path $script:SD "state"
  if (-not (Test-Path $f)) { return "" }
  $l = Get-Content $f | Where-Object { $_ -like "$k=*" } | Select-Object -Last 1
  if ($l) { return $l.Substring($k.Length + 1) } else { return "" }
}
function State-Set($k, $v) {
  New-Item -ItemType Directory -Force -Path $script:SD | Out-Null
  $f = Join-Path $script:SD "state"
  $lines = @(); if (Test-Path $f) { $lines = @(Get-Content $f | Where-Object { $_ -notlike "$k=*" }) }
  $lines += "$k=$v"
  Set-Content -Path $f -Value $lines -Encoding UTF8
}

function Adb { Pt-Adb -s $script:AdbT @args 2>$null }
function Prop($p) { ((Adb shell getprop $p) | Out-String).Trim() }
function Fb { Pt-Fastboot -s $script:Serial @args 2>&1 | ForEach-Object { "$_" } }

# ------------------------------------------------------------------ adb and fastboot (own copy, time limits)
# Never the adb/fastboot on PATH: Pt-Setup downloads Google's Platform-Tools $PtVer into tools\platform-tools next
# to this script (sha256 pinned below; a platform-tools_r$PtVer-win.zip already in tools\ is checked and used
# without a download) or takes -PlatformTools DIR. Its adb server runs on its own port ($AdbPort), and only that
# server is stopped at the end. Every call runs through Pt-Call with a time limit: a call that hangs is stopped.
# The functions are Pt-Adb and Pt-Fastboot, never 'adb'/'fastboot': PowerShell names ignore case, and a function
# 'adb' (or the helper 'Adb') would be called instead of adb.exe.
$PtVer = "35.0.2"
$PtSha = @{ win = "2975a3eac0b19182748d64195375ad056986561d994fffbdc64332a516300bb9"
            darwin = "1820078db90bf21628d257ff052528af1c61bb48f754b3555648f5652fa35d78"
            linux = "acfdcccb123a8718c46c46c059b2f621140194e5ec1ac9d81715be3d6ab6cd0a" }
$PtUrl = "https://dl.google.com/android/repository"
$AdbPort = "5038"     # the installer's own adb server (adb's default is 5037)
$script:OnWindows = ($PSVersionTable.PSEdition -ne "Core") -or $IsWindows
$script:PtExt = if ($script:OnWindows) { ".exe" } else { "" }
$script:PtDir = ""; $script:PtServer = $false; $script:PtAdbV = ""; $script:PtFbV = ""; $script:PnpBefore = @()
function Pt-Adb { Pt-Call "adb" $args }
function Pt-Fastboot { Pt-Call "fastboot" $args }
function Pt-Watch {  # the watchdog: a timer that stops our adb/fastboot process when its time is up
  if ("LumenWatch" -as [type]) { return }
  Add-Type -TypeDefinition @"
using System;
using System.Diagnostics;
using System.Threading;
public static class LumenWatch {
  static Timer timer;
  static volatile bool fired;
  static string path;
  static DateTime since;
  public static void Arm(string exe, int seconds) {
    fired = false; path = exe; since = DateTime.Now.AddSeconds(-2);
    timer = new Timer(Fire, null, seconds * 1000L, Timeout.Infinite);
  }
  public static bool Disarm() {
    Timer t = timer; timer = null;
    if (t != null) t.Dispose();
    return fired;
  }
  static void Fire(object o) {
    fired = true;
    string name = System.IO.Path.GetFileNameWithoutExtension(path);
    foreach (Process p in Process.GetProcessesByName(name)) {
      try {
        if (p.StartTime < since) continue;   // started before this call: another program's, or our server
        string f = null;
        try { f = p.MainModule.FileName; } catch { }
        bool win = Environment.OSVersion.Platform == PlatformID.Win32NT;   // elsewhere: only the tests of this script
        if (f == null || !win || String.Equals(f, path, StringComparison.OrdinalIgnoreCase)) p.Kill();
      } catch { }
    }
  }
}
"@
}
function Pt-Cap($s) { if ($env:LUMEN_TIMEOUT_MAX -and [int]$s -gt [int]$env:LUMEN_TIMEOUT_MAX) { return [int]$env:LUMEN_TIMEOUT_MAX }; return [int]$s }   # tests only
function Pt-Sub($a) {  # the command word after the options (-s SERIAL, --fs-options=...)
  for ($i = 0; $i -lt $a.Count; $i++) {
    $w = "$($a[$i])"
    if ($w -eq "-s" -or $w -eq "-t") { $i++; continue }
    if ($w -eq "--version") { return "version" }
    if ($w.StartsWith("-")) { continue }
    return $w
  }
  return ""
}
function Pt-Limit($tool, $a) {  # seconds the call may take (generous: only a hang reaches it)
  $sub = Pt-Sub $a
  switch -Wildcard ("$tool $sub") {
    "* version" { return 20 }
    "adb devices" { return 20 }
    "adb start-server" { return 20 }
    "adb kill-server" { return 20 }
    "adb get-state" { return 20 }
    "adb get-serialno" { return 20 }
    "adb disconnect" { return 20 }
    "adb mdns" { return 20 }
    "adb connect" { return 30 }
    "adb root" { return 60 }
    "adb unroot" { return 60 }
    "adb reboot" { return 60 }
    "adb reconnect" { return 60 }
    "adb wait-for-*" { return 180 }
    "adb pull" { return 7200 }
    "adb shell" { return 1800 }
    "adb push" { return 1800 }
    "adb install*" { return 1800 }
    "fastboot devices" { return 20 }
    "fastboot getvar" { return 60 }
    "fastboot reboot*" { return 180 }
    "fastboot flash" {   # at least 2 MB/s from the disk to the projector (USB 2.0 does about 30)
      $f = "$($a[$a.Count - 1])"; $len = 0
      if (Test-Path -LiteralPath $f) { $len = (Get-Item -LiteralPath $f).Length }
      return [int](300 + $len / 2MB)
    }
  }
  return 600
}
function Pt-Call($tool, $a) {  # adb|fastboot, its arguments: our own copy, within the time limit of that call
  if (-not $script:PtDir) { Die "internal: $tool before the Platform-Tools check" }
  $a = @($a)
  $secs = Pt-Cap (Pt-Limit $tool $a)
  $exe = Join-Path $script:PtDir "$tool$($script:PtExt)"
  [LumenWatch]::Arm($exe, $secs)
  try { & $exe @a } finally { $fired = [LumenWatch]::Disarm() }
  if (-not $fired) { return }
  if ($tool -eq "fastboot" -and (Pt-Sub $a) -eq "flash") {   # the caller says what that means for the projector
    Warn (M fastboot_did_not_finish_s "$a" "$secs")
    $global:LASTEXITCODE = 124
    return
  }
  $hint = if ($tool -eq "fastboot") { Fb-Driver-Hint } else { "" }
  Die ((M did_not_answer_within_s "$tool" "$a" "$secs") + $hint)
}
function Pt-Files {  # what the installer runs (Windows: and adb's USB libraries)
  $f = @("adb", "fastboot") | ForEach-Object { "$_$($script:PtExt)" }
  if ($script:OnWindows) { $f += @("AdbWinApi.dll", "AdbWinUsbApi.dll") }
  return $f
}
function Pt-Marker-Ok($dir, $sha) {  # our checked unpack: zip sha256, and the sha256 of each file it runs
  $m = Join-Path $dir ".lumen-platform-tools"
  if (-not (Test-Path -LiteralPath $m)) { return $false }
  $lines = @(Get-Content -LiteralPath $m)
  if ($lines -notcontains "zip $sha") { return $false }
  foreach ($f in (Pt-Files)) {
    $want = $lines | Where-Object { $_ -like "* $f" } | ForEach-Object { ($_ -split " ")[0] } | Select-Object -First 1
    $p = Join-Path $dir $f
    if (-not $want -or -not (Test-Path -LiteralPath $p) -or (Sha256 $p) -ne $want) { return $false }
  }
  return $true
}
function Pt-Fetch($zip, $sha) {  # the pinned zip into tools\ (kept: a later run checks it again instead of downloading)
  $dir = Join-Path $Here "tools"; $url = "$PtUrl/$zip"; $dst = Join-Path $dir $zip; $part = "$dst.part"
  try { New-Item -ItemType Directory -Force -Path $dir -ErrorAction Stop | Out-Null; $w = Join-Path $dir ".write-test"; [IO.File]::WriteAllText($w, ""); [IO.File]::Delete($w) }
  catch { Die (M cannot_write_copy_installer_folder "$dir") }
  if ((Test-Path -LiteralPath $dst) -and (Sha256 $dst) -eq $sha) { return }
  Say (M downloading_googles_android_sdk "$PtVer" "$url")
  Remove-Item -LiteralPath $part -Force -ErrorAction SilentlyContinue
  $curl = if ($script:OnWindows) { Join-Path $env:SystemRoot "System32\curl.exe" } else { "/usr/bin/curl" }
  if (Test-Path -LiteralPath $curl) {
    # Windows' curl checks certificate revocation, which often cannot be reached (seen 2026-10-29): skip only that
    # check; the certificate itself is still checked, and the zip must match the pinned sha256 anyway
    # (each argument written out: PowerShell 5.1 mangled a splatted "--ssl-no-revoke" into "-:", 2026-10-29)
    if ($script:OnWindows) { & $curl -fsSL --ssl-no-revoke --retry 3 --connect-timeout 20 --speed-limit 1024 --speed-time 60 -o $part $url 2>$null }
    else { & $curl -fsSL --retry 3 --connect-timeout 20 --speed-limit 1024 --speed-time 60 -o $part $url 2>$null }
    if ($LASTEXITCODE -ne 0) { Remove-Item -LiteralPath $part -Force -ErrorAction SilentlyContinue }
  }
  if (-not (Test-Path -LiteralPath $part)) {   # no curl, or it failed: PowerShell's own download
    try {
      [Net.ServicePointManager]::SecurityProtocol = [Net.ServicePointManager]::SecurityProtocol -bor [Net.SecurityProtocolType]::Tls12
      $pp = $ProgressPreference; $ProgressPreference = "SilentlyContinue"
      Invoke-WebRequest -Uri $url -OutFile $part -UseBasicParsing -TimeoutSec 300 -ErrorAction Stop
      $ProgressPreference = $pp
    } catch { }
  }
  if (-not (Test-Path -LiteralPath $part)) { Die (M download_failed_no_internet "$url" "$dir") }
  if ((Sha256 $part) -ne $sha) { Remove-Item -LiteralPath $part -Force; Die (M downloaded_not_googles_file_sha256 "$zip") }
  Move-Item -LiteralPath $part -Destination $dst -Force
}
function Pt-Unpack($zip, $sha) {  # zip -> tools\platform-tools, with the marker that lets later runs reuse it
  $tools = Join-Path $Here "tools"; $new = Join-Path $tools ".platform-tools.new"; $dir = Join-Path $tools "platform-tools"
  Remove-Item -LiteralPath $new -Recurse -Force -ErrorAction SilentlyContinue
  try { Expand-Archive -LiteralPath (Join-Path $tools $zip) -DestinationPath $new -Force -ErrorAction Stop }
  catch { Remove-Item -LiteralPath $new -Recurse -Force -ErrorAction SilentlyContinue; Die (M cannot_unpack_nothing_done "$zip" "$($_.Exception.Message)") }
  $pt = Join-Path $new "platform-tools"
  if ($script:OnWindows) { Get-ChildItem -LiteralPath $pt -Recurse -File | Unblock-File -ErrorAction SilentlyContinue }
  else { foreach ($f in (Pt-Files)) { if (Test-Path -LiteralPath (Join-Path $pt $f)) { & chmod 755 (Join-Path $pt $f) } } }
  $m = @("zip $sha") + @(Pt-Files | Where-Object { Test-Path -LiteralPath (Join-Path $pt $_) } | ForEach-Object { "$(Sha256 (Join-Path $pt $_)) $_" })
  Set-Content -LiteralPath (Join-Path $pt ".lumen-platform-tools") -Value $m -Encoding ASCII
  Remove-Item -LiteralPath $dir -Recurse -Force -ErrorAction SilentlyContinue
  Move-Item -LiteralPath $pt -Destination $dir
  Remove-Item -LiteralPath $new -Recurse -Force -ErrorAction SilentlyContinue
}
function Pt-Major($text) { if ("$text" -match "(?m)^(Version|fastboot version) (\d+)\.") { return [int]$Matches[2] }; return 0 }
function Pt-Run-Quiet($exe, $a, $secs) {  # our tool outside Pt-Call (setup, cleanup): output as text; $null = it hung
  [LumenWatch]::Arm($exe, (Pt-Cap $secs))
  try { $o = (& $exe @a 2>&1 | ForEach-Object { "$_" }) -join "`n" } finally { $fired = [LumenWatch]::Disarm() }
  if ($fired) { return $null }
  return $o
}
function Pt-Setup {  # adb and fastboot of our own, checked; our own adb server started (it answers within seconds)
  Pt-Watch
  $os = if ($script:OnWindows) { "win" } elseif ($IsMacOS) { "darwin" } else { "linux" }
  $pt = if ($PlatformTools) { $PlatformTools } else { $env:LUMEN_PLATFORM_TOOLS }
  if ($pt) {
    $dir = (Resolve-Path -LiteralPath $pt -ErrorAction SilentlyContinue).ProviderPath
    if (-not $dir -or -not (Test-Path -LiteralPath (Join-Path $dir "adb$($script:PtExt)")) -or -not (Test-Path -LiteralPath (Join-Path $dir "fastboot$($script:PtExt)"))) {
      Die (M platform_tools_no_adb_fastboot "$pt")
    }
    $src = $dir
  } else {
    $sha = $PtSha[$os]; $zip = "platform-tools_r$PtVer-$os.zip"; $dir = Join-Path (Join-Path $Here "tools") "platform-tools"
    if (-not (Pt-Marker-Ok $dir $sha)) {
      Pt-Fetch $zip $sha; Pt-Unpack $zip $sha
      if (-not (Pt-Marker-Ok $dir $sha)) { Die "internal: the unpacked Platform-Tools do not check out" }
    }
    $src = "tools\platform-tools, " + (M checked)
  }
  $env:ANDROID_ADB_SERVER_PORT = $AdbPort
  Remove-Item Env:ADB_SERVER_SOCKET -ErrorAction SilentlyContinue
  $adb = Join-Path $dir "adb$($script:PtExt)"; $fb = Join-Path $dir "fastboot$($script:PtExt)"
  $av = Pt-Run-Quiet $adb @("version") 20; $fv = Pt-Run-Quiet $fb @("--version") 20
  if ((Pt-Major $av) -lt 35 -or (Pt-Major $fv) -lt 35) { Die (M adb_fastboot_too_old_not "$dir") }
  $script:PtAdbV = (("$av" -split "`n")[0] -split " ")[-1].Trim(); $script:PtFbV = ((("$fv" -split "`n")[0]) -split " ")[2].Trim()
  $script:PtDir = $dir
  if ($script:OnWindows) { $script:PnpBefore = @(Usb-Problem-Ids) }
  $script:PtServer = $true
  $s = Pt-Run-Quiet $adb @("start-server") 20
  if ($null -eq $s) { Die (M adb_did_not_start_within "$AdbPort") }
  if ($LASTEXITCODE -ne 0) { Die (M adb_did_not_start_port "$AdbPort") }
  Ok ("Platform-Tools $(($script:PtFbV -split '-')[0]) ($src), " + (M own_adb_server_port) + " $AdbPort")
  Slow-Drive-Warn $Here
  if ($script:Image) { Slow-Drive-Warn (Split-Path -Parent ([IO.Path]::GetFullPath($script:Image))) }
}
function Pt-Cleanup {  # only our own adb server, never another program's
  if (-not $script:PtServer) { return }
  $script:PtServer = $false
  $null = Pt-Run-Quiet (Join-Path $script:PtDir "adb$($script:PtExt)") @("kill-server") 10
}
function Usb-Problem-Ids {  # Windows: USB devices that have no working driver (Device Manager's yellow mark)
  try { return @(Get-PnpDevice -PresentOnly -ErrorAction Stop | Where-Object { $_.Status -ne "OK" -and $_.InstanceId -like "USB\*" } | ForEach-Object { $_.InstanceId }) }
  catch {
    try { return @(& pnputil /enum-devices /problem 2>$null | Where-Object { $_ -match "^\s*Instance ID:\s+(USB\\\S+)" } | ForEach-Object { $Matches[1] }) } catch { return @() }
  }
}
function Fb-Driver-Hint {  # Windows: the projector is on the cable in fastboot mode, but Windows has no driver for it
  if (-not $script:OnWindows) { return "" }
  $new = @(Usb-Problem-Ids | Where-Object { $script:PnpBefore -notcontains $_ })
  $named = @()
  try { $named = @(Get-PnpDevice -PresentOnly -ErrorAction Stop | Where-Object { $_.Status -ne "OK" -and ($_.InstanceId -match "VID_18D1|VID_0E8D" -or "$($_.FriendlyName)" -match "Android|fastboot|ADB") }) } catch { }
  if ($new.Count -eq 0 -and $named.Count -eq 0) { return "" }
  return " " + (M windows_sees_usb_device_without)
}
function Slow-Drive-Warn($folder) {  # Windows: the installer or the image on a USB stick, card or network drive
  if (-not $script:OnWindows -or -not $folder) { return }
  try {
    $full = [IO.Path]::GetFullPath($folder)
    $slow = $full.StartsWith("\\")
    if (-not $slow) {
      $root = [IO.Path]::GetPathRoot($full); $d = New-Object IO.DriveInfo($root)
      $slow = @("Removable", "Network", "CDRom") -contains "$($d.DriveType)"
      if (-not $slow) { try { $slow = ((Get-Partition -DriveLetter $root.Substring(0, 1) -ErrorAction Stop | Get-Disk -ErrorAction Stop).BusType -eq "USB") } catch { } }
    }
    if ($slow) { Warn (M usb_stick_card_external_network "$full") }
  } catch { }
}

function Fb-Allowed($act, $part) {
  # system, and the Google services add-on partition lumen_gapps ('gapps': create, resize, delete. It is formatted and
  # filled on the projector). Never format, erase or another flash.
  # misc: only the 2 KiB erase request for XGIMI's recovery (P6-Bcb-Write checks its bytes before the write).
  if ("${act}:$part" -ceq "flash:misc" -and $script:P6BcbOk) { return $true }
  return (@("flash:system", "create:lumen_gapps", "resize:lumen_gapps", "delete:lumen_gapps") -ccontains "${act}:$part")
}
function Fb-Do($act, $part, $arg) {
  if (-not (Fb-Allowed $act $part)) { Die "internal: $act $part is not on the allow-list" }
  switch ($act) {
    "flash"  { Fb flash $part $arg | Out-Host }
    "create" { Fb create-logical-partition $part $arg | Out-Host }
    "resize" { Fb resize-logical-partition $part $arg | Out-Host }
    "delete" { Fb delete-logical-partition $part | Out-Host }
  }
  return ($LASTEXITCODE -eq 0)
}

function Find-Image {
  if ($script:Image) { if (-not (Test-Path $script:Image)) { Die (M no_image "$($script:Image)") }; return }
  $g = $script:ImgGlob
  $c = @(Get-ChildItem -Path (Join-Path $Here $g), (Join-Path (Split-Path -Parent $Here) $g) -ErrorAction SilentlyContinue)
  if ($c.Count -lt 1) { Die (M no_found_use_image_file "$g") }
  # never pick one of several by name order
  if ($c.Count -gt 1) { Die (M several_images_found_without) }
  $script:Image = $c[0].FullName
}

function Check-Tools {  # Pt-Setup ran: adb and fastboot of our own, 35 or newer
  Ok "adb $($script:PtAdbV), fastboot $($script:PtFbV)"
}

function Cmd-Backup {
  if (-not (Play6-Adb 60)) { Die (P6-NoConn) }
  $d = Join-Path $BackupRoot ("play6-" + (Get-Date -Format "yyyyMMdd-HHmm"))
  New-Item -ItemType Directory -Force -Path (Join-Path $d "apps"), (Join-Path $d "sdcard"), (Join-Path $d "settings") | Out-Null
  Say (M backup "$d")
  Say (M over_wi_fi_takes_about)
  $n = 0
  foreach ($p in @(Adb shell pm list packages -3 | ForEach-Object { "$_".Trim() -replace "^package:", "" } | Where-Object { $_ })) {
    foreach ($path in @(Adb shell pm path $p | ForEach-Object { "$_".Trim() -replace "^package:", "" } | Where-Object { $_ })) {
      $t = Join-Path (Join-Path $d "apps") $p; New-Item -ItemType Directory -Force -Path $t | Out-Null
      Adb pull $path $t | Out-Null; if ($LASTEXITCODE -eq 0) { $n++ }
    }
  }
  Ok (M apk_files_apps_app_data "$n")
  foreach ($p in @("Download","Movies","Music","Pictures","DCIM","Documents")) { Adb pull "/sdcard/$p" (Join-Path $d "sdcard") | Out-Null }
  foreach ($p in @("global","secure","system")) { Adb shell settings list $p | Set-Content -Encoding UTF8 (Join-Path (Join-Path $d "settings") "$p.txt") }
  State-Set backup $d; State-Set step_backup done
  Ok (M backup_done)
}

# ------------------------------------------------------------------ the projector (lib\projector.conf)
# What the Play 6 IS comes from lib\projector.conf, which is made of devices/g0058/model.toml: data only, checked line by
# line here and never run. What the installer DOES stays in this script, so that file cannot widen what is written.
$ProjectorConf = Join-Path (Join-Path $Here "lib") "projector.conf"
$PKeys = @("NAME", "MODEL", "BOARD", "FB_PRODUCT", "VENDOR_OK", "CERT", "IMAGE_TOKEN", "IMAGE_FS", "VERSION_PROP", "LUMEN_PROP",
           "LOGICAL", "SUPER_RESERVE", "RESTORE_BIN", "RESTORE_MD5", "RESTORE_URL")
$script:Prof = @{}
function Load-Projector {  # $script:Prof. Stops on a missing file, a broken line, an unknown key, a key given twice or left out
  if (-not (Test-Path -LiteralPath $ProjectorConf)) { Die "internal: lib\projector.conf is missing: re-download the installer" }
  $script:Prof = @{}; $n = 0
  foreach ($l in @(Get-Content -LiteralPath $ProjectorConf -Encoding UTF8)) {
    $n++
    if ($l -eq "" -or $l.StartsWith("#")) { continue }
    $good = $false
    if ($l -cmatch '^([A-Z0-9_]+)=([A-Za-z0-9 ._:/,-]+)$') {
      $k = $Matches[1]; $v = $Matches[2]
      if (($PKeys -ccontains $k) -and -not $script:Prof.ContainsKey($k)) { $script:Prof[$k] = $v; $good = $true }
    }
    if (-not $good) { Die "internal: lib\projector.conf line $n is not valid: re-download the installer" }
  }
  foreach ($k in $PKeys) { if (-not $script:Prof[$k]) { Die "internal: lib\projector.conf has no ${k}: re-download the installer" } }
  if ($script:Prof["SUPER_RESERVE"] -notmatch '^[0-9]+$') { Die "internal: lib\projector.conf: SUPER_RESERVE" }
  if ($script:Prof["LUMEN_PROP"] -notmatch ' ') { Die "internal: lib\projector.conf: LUMEN_PROP" }
  $script:ImgGlob = "lumen-os-$($script:Prof['IMAGE_TOKEN'])-*-system.img"
}
function Join-And($items) {  # "a, b and c" (M and)
  $items = @($items)
  if ($items.Count -le 1) { return ($items -join "") }
  return (($items[0..($items.Count - 2)] -join ", ") + " " + (M and) + " " + $items[-1])
}

# ------------------------------------------------------------------ XGIMI Play 6 (see lumen-install.sh, section 'XGIMI Play 6')
# adb runs over Wi-Fi only ($script:AdbT = ADDR:PORT): the projector's one USB-A port is a host port under Android.
# fastbootd is reached with 'adb reboot fastboot' sent over Wi-Fi and a USB A-to-A cable in that port; the projector
# does not start while that cable is in, so it goes in only for the write. Steps: check (with the pre-checks: Wi-Fi
# chip, serial, firmware, power, the USB port; logged in $StateDir\play6\install.log) -> backup (asked) -> write
# (fastbootd: system, then the erase request for XGIMI's recovery in misc, the same 2 KiB that Android's factory reset
# writes there) -> boot_fresh (the recovery erases userdata and cache BEFORE the first start, so that first start is a
# light one on clean data) -> verify (optional, later). The earlier way stays as the fallback, and for -KeepData and
# installs begun by an older installer: boot1 (first start on the old data) -> wipe (Android's own factory reset as
# root over adb). Progress: $StateDir\play6\state.
$P6App = "org.lumen.projector"                      # the projector app of the image (1.0.8 and later)
$P6AppOld = "org.z9x.projector"                    # its name up to 1.0.7 (status of an older install)
$P6Tuner = "com.zacharee1.systemuituner"          # installed on stock to turn debugging on; a wipe removes it
$P6Marker = "/data/local/tmp/lumen-install-wipe"  # written before the wipe; a real wipe removes it
# the erase request (struct bootloader_message, 2048 bytes): "boot-recovery" at 0, the arguments at 64, zeros elsewhere
# (lumen-install.sh, P6_BCB_ARGS: what Android's factory reset writes at offset 0 of misc, without --locale)
$P6BcbArgs = "recovery`n--wipe_data`n--reason=lumen-install`n"
$P6BcbSha = "aa5a031e5dcedc6346b920fd73cc9ccf623ec0a795f31c246f77fd6c26ef16fc"
$P6MinBattery = 50                                 # percent, before any write and before the erase
# no double quotes in these: PowerShell 5.1 does not pass them to adb.exe intact
$P6UsbCmd = 'for d in /sys/bus/usb/devices/*; do [ -f $d/idVendor ] || continue; echo ${d##*/} $(cat $d/idVendor):$(cat $d/idProduct) $(cat $d/*:1.0/bInterfaceClass 2>/dev/null | head -n 1); done'
$P6PwrCmd = "logcat -d -v brief 2>/dev/null | grep -E 'POWER_BATTERY_LEVEL|IsAdapterPowered|AdapterOut|AdapterInsert|P6Battery' | tail -n 50"
$P6MntCmd = "grep ' /mnt/media_rw/' /proc/mounts"
# the vendor's own AIC8800 driver (the last firmware of VENDOR_OK: its wlan_dongle_detect loads it when dongle.cfg maps the chip)
$P6AicCmd = 'grep -c ''^[^#]*:368b:8d90:'' /vendor/lib/firmware/dongle.cfg'
$script:P6BcbOk = $false    # set only while P6-Bcb-Write writes its checked erase request into misc
$script:P6PreDone = $false  # the pre-checks of this run are done
function P6-LProp { return ($script:Prof["LUMEN_PROP"] -split " ", 2)[0] }
function P6-LVal { return ($script:Prof["LUMEN_PROP"] -split " ", 2)[1] }
function P6-Name { return $script:Prof["NAME"] }
function P6-Guide($dir = "computer-install/") { $l = if ($Lang -eq "ru") { "ru" } else { "en" }; return "$GuideBase/$dir$l.md" }   # with "" the overview of all projectors
$script:P6St = ""   # what 'adb get-state' said last in Wifi-Connect (unauthorized: the allow prompt was not accepted)
function P6-NoConn($secs) {  # why Wifi-Connect gave up, as the user can act on it
  $nm = P6-Name; $t = $script:AdbT
  if (-not $secs -or $secs -eq 60) { $w = (M within_minute) } else { $w = (M within_minutes "$([int]($secs / 60))") }
  if ($script:P6St -match "unauthorized") {
    return (M projector_did_not_allow_computer "$t" "$w")
  }
  return (M no_adb_connection_over_wi "$t" "$w" "$nm")
}
function P6-State { return ((@(Pt-Adb -s $script:AdbT get-state 2>&1 | ForEach-Object { "$_" }) -join "`n").Trim()) }
function P6-Alive {  # $true = the projector answers on a NEW connection (an old one may still say 'device' after a restart)
  Pt-Adb disconnect $script:AdbT 2>&1 | Out-Null
  Pt-Adb connect $script:AdbT 2>&1 | Out-Null
  return ((P6-State) -eq "device")
}
$P6NoMark = "lumen-install-no-check-file"
function P6-Marker {  # the wipe's check file: 'there' (no wipe since it was written), 'gone' (erased), '' (could not read)
  # Every attempt writes the file before it saves the token and before it asks for the reset, so a file that is
  # there, whatever token it holds, means that no wipe happened after the last request.
  $m = ((Adb shell "cat $P6Marker 2>/dev/null || echo $P6NoMark") | Out-String).Trim()
  if ($m -ceq $P6NoMark) { return "gone" }
  if ($m.StartsWith("lumen-")) { return "there" }
  return ""
}
function P6-Discover($ser) {  # ADDR:PORT of the one projector that 'adb mdns services' lists (with that serial), or ""
  $pre = if ($ser) { "adb-$ser-" } else { "" }
  $found = @(Pt-Adb mdns services 2>$null | ForEach-Object {
    $f = @("$_".Trim() -split "\s+")
    if ($f.Count -ge 3 -and $f[0] -like "adb-*" -and $f[1] -match '^_adb\._tcp\.?$' -and (-not $pre -or $f[0].StartsWith($pre))) { $f[-1] }
  } | Sort-Object -Unique)
  if ($found.Count -eq 1) { return $found[0] } else { return "" }
}
function Wifi-Connect($secs) {  # adb to $script:AdbT until it answers as 'device' ($true) or the time is up ($false)
  # The time counts both the pauses and the real clock (adb connect and get-state can take seconds each on a
  # network that drops packets), so "a minute" stays about a minute.
  $said = $false; $sw = [Diagnostics.Stopwatch]::StartNew()
  for ($i = 0; ; $i += 5) {
    Pt-Adb connect $script:AdbT 2>&1 | Out-Null
    $st = P6-State
    $script:P6St = $st
    if ($st -eq "device") { return $true }
    if ($st -match "unauthorized") {
      if (-not $said) { Say (M projector_allow_debugging_computer); $said = $true }
    } elseif ($st -match "offline") { Pt-Adb disconnect $script:AdbT 2>&1 | Out-Null }
    if ($i -ge $secs -or $sw.Elapsed.TotalSeconds -ge $secs) { return $false }
    # the address may have changed (DHCP): the projector's mDNS name carries its serial (only that projector, also
    # with -Ip: P6-Identity checks the serial again)
    if ($script:Serial -and ($i % 30) -eq 25) {
      $a = P6-Discover $script:Serial
      if ($a -and $a -ne $script:AdbT) { Say (M projector_answers_new_address "$a"); $script:AdbT = $a }
    }
    Start-Sleep 5
  }
}
function P6-Identity {  # the device at AdbT: this projector model, and the saved one (DHCP may give its address away)
  $code = Prop ro.boot.xgimi.modelname; $board = Prop ro.boot.hardware; $ser = Prop ro.serialno; $t = $script:AdbT
  if ($code -cne $script:Prof["MODEL"] -or $board -cne $script:Prof["BOARD"]) {
    Pt-Adb disconnect $t 2>&1 | Out-Null
    Die (M projector_not_supported_model "$code" "$board" "$($script:Prof['NAME']) ($($script:Prof['MODEL']))" "$(P6-Guide '')")
  }
  if (-not $ser) { Die (M projector_reports_no_serial_number "$t") }
  if ($script:Serial -and $script:Serial -cne $ser) {
    Pt-Adb disconnect $t 2>&1 | Out-Null
    $saved = $script:Serial
    if ($script:SerialFromState) { Die (M projector_has_serial_but_install "$t" "$ser" "$saved") }
    Die (M projector_has_serial_not_serial "$t" "$ser" "$saved")
  }
  $script:Serial = $ser
}
function Play6-Adb($secs) {  # adb over Wi-Fi to the Play 6 (-Ip, the saved address, or mDNS) and who it is; $false = no answer
  if (-not $script:AdbT) {
    $a = State-Get ip
    if (-not $a) {
      $a = P6-Discover ""
      if (-not $a -or -not (Ask (M projector_answers_yours_one "$a"))) {
        $nm = P6-Name
        Die (M give_projectors_wi_fi_address "$nm")
      }
    }
    $script:AdbT = $a
  }
  Say (M connecting_over_wi_fi "$($script:AdbT)")
  if (-not (Wifi-Connect $secs)) { return $false }
  P6-Identity
  return $true
}
function P6-Fw-List { return (Join-And @($script:Prof["VENDOR_OK"] -split " " | ForEach-Object { "V" + $_.Substring(1) })) }
function P6-Fw-First { return ("V" + ($script:Prof["VENDOR_OK"] -split " ")[0].Substring(1)) }
function P6-Fw-Last { return ("V" + @($script:Prof["VENDOR_OK"] -split " ")[-1].Substring(1)) }   # the newest (VENDOR_OK is oldest first)
function P6-Restore-Md5($v) {  # VERSION: md5 of its .bin (RESTORE_MD5 md5:version)
  foreach ($e in @("$($script:Prof["RESTORE_MD5"])" -split " ")) { $kv = $e -split ":", 2; if ($kv.Count -eq 2 -and $kv[1] -ceq $v) { return $kv[0] } }
  return ""
}
function P6-Restore-Url($v) {  # VERSION: the official URL of its .bin (RESTORE_URL version:url)
  foreach ($e in @("$($script:Prof["RESTORE_URL"])" -split " ")) { if ($e.StartsWith("$($v):", [StringComparison]::Ordinal)) { return $e.Substring($v.Length + 1) } }
  return ""
}
function P6-Fw-Back($chip, $pre) {  # the stock .bin that brings this unit back (lumen-install.sh p6_fw_back)
  if ($pre -ceq "XHF" -or "$chip" -clike "368b:*") { return (P6-Fw-Last) }
  $v = State-Get vendor
  if ($v -and @($script:Prof["VENDOR_OK"] -split " ") -ccontains $v) { return ("V" + $v.Substring(1)) }
  return (P6-Fw-First)
}
function P6-Vendor-Aic($fw) {  # $true = the running vendor drives the AIC chip itself (lumen-install.sh p6_vendor_aic)
  $n = (@(((Adb shell $P6AicCmd) | Out-String).Trim() -split "`r?`n") | Select-Object -Last 1)
  $n = "$n".Trim()
  if ($n -notmatch '^[0-9]+$') { return (("V" + "$fw".TrimStart('v')) -cne (P6-Fw-First)) }
  return ([int]$n -gt 0)
}
function Play6-Device {  # connected: firmware, single slot, stock or Lumen OS; saves serial, address, firmware
  $nm = P6-Name
  $vend = Prop ro.vendor.build.version.incremental; $slot = Prop ro.boot.slot_suffix; $lum = Prop (P6-LProp)
  if (@($script:Prof["VENDOR_OK"] -split " ") -cnotcontains $vend) {
    $all = P6-Fw-List; $first = P6-Fw-First
    Die (M xgimi_firmware_not_supported_lumen "$vend" "$nm" "$all" "$first")
  }
  if ($slot) { Die (M projector_has_second_system_slot "$slot" "$nm") }
  if (-not $lum) {
    State-Set dev_lumen 0; State-Set dev_version ""; $ver = M xgimi_stock
    # a downloaded XGIMI update arms the next restart; the installer's own restart into fastbootd does not run it
    $up = Prop xgimi.ota.update.onboot
    if (-not $up) { $up = ((Adb shell settings get system xgimi_ota_update) | Out-String).Trim() }
    if ($up -eq "1" -or $up -eq "2") { Warn (M downloaded_xgimi_update_waits_next) }
  } elseif ($lum -ceq (P6-LVal)) { $v = Prop $script:Prof['VERSION_PROP']; State-Set dev_lumen 1; State-Set dev_version $v; $ver = "Lumen OS $v" }
  else { Die (M projector_runs_lumen_os_another "$lum") }
  State-Set serial $script:Serial; State-Set ip $script:AdbT; State-Set vendor $vend
  Ok "$nm $($script:Serial) ($($script:AdbT)), $(M firmware) $vend, $(M system): $ver"
}
# ------------------------------------------------------------------ XGIMI Play 6: pre-checks, log, erase request, help
function P6-LogPath { return (Join-Path $script:SD "install.log") }
function P6-Log($m) {
  try {
    New-Item -ItemType Directory -Force -Path $script:SD | Out-Null
    Add-Content -LiteralPath (P6-LogPath) -Value ("{0} {1}" -f (Get-Date -Format "yyyyMMdd-HHmmss"), $m) -Encoding UTF8
  } catch { }
}
function P6-Chip-Name($id) {  # vid:pid -> the Wi-Fi and Bluetooth chip it is, or ""
  if ($id -ceq "0e8d:7663") { return "MediaTek MT7663 ($id)" }
  if ($id -ceq "0e8d:7961") { return "MediaTek MT7961 ($id)" }
  if ($id -clike "0e8d:*") { return "MediaTek ($id)" }
  if ($id -ceq "368b:8d90" -or $id -ceq "368b:8d91") { return "AIC8800 ($id)" }
  return ""
}
function P6-Usb-Parse($text) {  # "<name> <vid>:<pid> <class>" lines -> Chip, ChipId, Stick, Other (lumen-install.sh p6_usb_parse)
  $r = @{ Chip = ""; ChipId = ""; Stick = $false; Other = "" }
  foreach ($l in @("$text" -split "`r?`n")) {
    $f = @($l.Trim() -split "\s+")
    if ($f.Count -lt 2 -or -not $f[1]) { continue }
    $id = $f[1]; $cls = if ($f.Count -ge 3) { $f[2] } else { "" }
    if ($id -clike "1d6b:*") { continue }   # root hubs
    $n = P6-Chip-Name $id
    if ($n) { $r.Chip = $n; $r.ChipId = $id; continue }
    if ($cls -ceq "08") { $r.Stick = $true } else { $r.Other = ("$($r.Other) $id").Trim() }   # 08: mass storage
  }
  return $r
}
function P6-Power-Parse($text) {  # XGIMI's power log -> Lvl (percent), Ad ("1" adapter, "0" battery), "" when it does not tell
  $r = @{ Lvl = ""; Ad = "" }
  foreach ($l in @("$text" -split "`r?`n")) {
    if ($l -cmatch 'POWER_BATTERY_LEVEL[^0-9]*([0-9]+)') { $r.Lvl = $Matches[1] }
    elseif ($l -cmatch 'P6Battery: read level=([0-9]+)') { $r.Lvl = $Matches[1] }
    if ($l -cmatch 'IsAdapterPowered:1|AdapterInsert|adapter=true') { $r.Ad = "1" }
    if ($l -cmatch 'IsAdapterPowered:0|AdapterOut|adapter=false') { $r.Ad = "0" }
  }
  return $r
}
function P6-Usb-Scan { $script:P6Usb = ((Adb shell $P6UsbCmd) | Out-String).Trim(); $script:P6U = P6-Usb-Parse $script:P6Usb }
function P6-Prechecks {  # before any write, on the running system over adb: which unit, its power and its USB port (logged)
  if ($script:P6PreDone) { return }
  $nm = P6-Name; $min = $P6MinBattery; $fw1 = P6-Fw-First
  $ser = "$($script:Serial)"; $pre = if ($ser.Length -ge 3) { $ser.Substring(0, 3) } else { $ser }
  $model = Prop ro.boot.xgimi.modelname; $fw = Prop ro.vendor.build.version.incremental; $disp = Prop ro.build.display.id
  P6-Usb-Scan; $u = $script:P6U
  $pw = P6-Power-Parse ((Adb shell $P6PwrCmd) | Out-String); $lvl = $pw.Lvl; $ad = $pw.Ad
  $fs = ""
  foreach ($l in @(((Adb shell $P6MntCmd) | Out-String) -split "`r?`n")) { $f = @($l.Trim() -split "\s+"); if ($f.Count -ge 3) { $fs = $f[2]; break } }
  State-Set chip $(if ($u.ChipId) { $u.ChipId } else { "unknown" }); State-Set serial_prefix $pre
  $dt = if ($disp) { " ($disp)" } else { "" }
  P6-Log ("pre-check: serial $ser ($pre), model $model, firmware $fw$dt, chip $(if ($u.Chip) { $u.Chip } else { 'unknown' }), battery $(if ($lvl) { $lvl } else { '?' }), adapter $(if ($ad) { $ad } else { '?' }), usb [" + (($script:P6Usb -split "`r?`n") -join ";") + "], stick $(if ($fs) { $fs } else { '-' })")
  Ok "$(M unit): $(M serial) $ser ($pre), $(M model) $model, $(M firmware) $fw$dt"
  if ($u.Chip) { Ok "$(M wi_fi_bluetooth_chip): $($u.Chip)" }
  else { Warn ((M wi_fi_bluetooth_chip_not) + " (" + ((@($script:P6Usb -split "`r?`n") | ForEach-Object { $f = @($_.Trim() -split "\s+"); if ($f.Count -ge 2) { $f[1] } }) -join " ") + ")") }
  # the AIC chip runs only on XGIMI's own AIC driver (the last firmware of VENDOR_OK): Lumen OS brings none (lumen-install.sh p6_prechecks)
  if ($u.ChipId -clike "368b:*" -and -not (P6-Vendor-Aic $fw)) {
    P6-Log "pre-check: refused, AIC chip $($u.ChipId) on firmware $fw without XGIMI's AIC driver"
    $fwl = P6-Fw-Last
    Die (M aic_chip_firmware_no_driver "$nm" "$($u.Chip)" "$fw" "$fwl" "$(P6-Restore-Url $fwl)" "$(P6-Restore-Md5 $fwl)")
  }
  # power: an erase or a write cut off by an empty battery leaves the projector without a system
  if ($lvl -and [int]$lvl -lt $min) {
    P6-Log "pre-check: refused, battery $lvl"
    Die (M battery_charge_least_power_adapter "$lvl" "$min")
  }
  if ($ad -eq "0") {
    P6-Log "pre-check: refused, on battery"
    Die (M projector_runs_battery_connect)
  }
  if ($lvl -and $ad -eq "1") { Ok (M battery_power_adapter_connected "$lvl") }
  else {
    Say ((M installer_could_not_read_battery) + $(if ($lvl) { " ($lvl %)" } else { "" }))
    if (-not (Ask (M power_adapter_connected_projector "$min"))) { Die (M connect_power_adapter_charge "$min") }
    P6-Log "pre-check: power confirmed by the user"
  }
  # the newer batch: the first-batch stock .bin kills its Wi-Fi and Bluetooth
  if ($pre -ceq "XHF" -or $u.ChipId -clike "368b:*") {
    Write-Host ""
    $fwl = P6-Fw-Last
    Write-Host (M newer_batch_serial_xhf_aic "$nm" "$fw1" "$fwl" "$(P6-Restore-Url $fwl)" "$(P6-Restore-Md5 $fwl)")
    if (-not (Ask (M install_lumen_os_projector))) { Die (M cancelled_nothing_written) }
    P6-Log "pre-check: newer batch confirmed by the user"
  }
  # what is in the USB port at power-on matters: a FAT32 stick is good, a USB Ethernet adapter or an A-to-A cable is not
  if ($u.Other) {
    $o = $u.Other
    Warn (M usb_device_not_usb_stick "$o" "$nm")
    if (Ask (M device_projectors_only_connection)) {
      Say (M keep_now_when_installer_asks)
      P6-Log "pre-check: other USB device kept as the network: $o"
    } else {
      $null = Read-Host (M take_out_projectors_usb_port)
      P6-Usb-Scan
      if ($script:P6U.Other) { Die (M usb_device_still_projectors_usb "$($script:P6U.Other)") }
      Ok (M no_other_device_usb_port)
      P6-Log "pre-check: other USB device removed"
    }
  }
  if ($u.Stick -and $fs -and $fs -cne "vfat") { Warn (M usb_stick_projector_not_fat32 "$fs" "$nm") }
  Say (M every_power_during_install_keep)
  $script:P6PreDone = $true
}
function P6-Noboot-Help {  # the projector did not come back after a start: what to do, and the way back for its batch
  $nm = P6-Name; $fw1 = P6-Fw-First; $chip = State-Get chip; $pre = State-Get serial_prefix; $lp = P6-LogPath
  P6-Log "no start reported (serial $pre, chip $(if ($chip) { $chip } else { '?' }))"
  Write-Host ""
  Write-Host (M if_projector_not_come_back_2)
  Write-Host (M n1_usb_port_only_fat32)
  Write-Host (M n2_pull_power_adapter_wait)
  Write-Host (M n3_note_what_see_xgimi)
  Write-Host (M n4_find_cause_we_need "$lp")
  Write-Host (M n5_back_stock_erases_everything "$nm")
  $c = if ($chip) { $chip } else { "?" }
  $fwl = P6-Fw-Last
  if ($pre -ceq "XHF" -or $chip -clike "368b:*") { Write-Host (M projector_serial_chip_newer_batch "$pre" "$c" "$fw1" "$fwl" "$(P6-Restore-Url $fwl)" "$(P6-Restore-Md5 $fwl)") }
  elseif ($chip -clike "0e8d:*") { Write-Host (M projector_serial_mediatek_chip_bin "$pre" "$chip" "$(P6-Fw-Back $chip $pre)") }
  else { Write-Host (M serial_xhn_mediatek_wi_fi "$(P6-Fw-Back '' $pre)" "$fw1" "$fwl") }
  Write-Host ""
}
function P6-Marker-Write {  # the check file for 'verify' (a real wipe removes /data/local/tmp); $false = not written
  $tok = "lumen-$(Get-Date -Format 'yyyyMMddHHmmss')-$PID"
  Adb shell "echo $tok > $P6Marker" | Out-Null
  if (((Adb shell cat $P6Marker) | Out-String).Trim() -cne $tok) { return $false }
  State-Set wipe_marker $tok
  return $true
}
function P6-Bcb-Bytes {  # the erase request, 2048 bytes (see $P6BcbArgs)
  $b = New-Object byte[] 2048
  $c = [Text.Encoding]::ASCII.GetBytes("boot-recovery"); [Array]::Copy($c, 0, $b, 0, $c.Length)
  $a = [Text.Encoding]::ASCII.GetBytes($P6BcbArgs); [Array]::Copy($a, 0, $b, 64, $a.Length)
  return ,$b
}
function P6-Bcb-Write {  # fastbootd, system written: the erase request into misc; $false = not written (then the earlier way)
  New-Item -ItemType Directory -Force -Path $script:SD | Out-Null
  $f = Join-Path $script:SD "bcb.bin"
  [IO.File]::WriteAllBytes($f, (P6-Bcb-Bytes))
  if ((Get-Item -LiteralPath $f).Length -ne 2048 -or (Sha256 $f) -ne $P6BcbSha) { Remove-Item -LiteralPath $f -Force -ErrorAction SilentlyContinue; P6-Fb-Stop "internal: the erase request is not the known one." }
  Say (M writing_erase_request_xgimis)
  $script:P6BcbOk = $true
  try { $ok = Fb-Do flash misc $f } finally { $script:P6BcbOk = $false }
  Remove-Item -LiteralPath $f -Force -ErrorAction SilentlyContinue
  if ($ok) { State-Set step_bcb done; P6-Log "erase request written"; return $true }
  State-Set step_bcb failed; P6-Log "erase request refused by fastbootd"
  Warn (M fastboot_mode_did_not_take)
  return $false
}
function P6-Ne {  # "Nothing was erased." for the earlier way; "" after the erase before the first start
  if ((State-Get step_bcb) -eq "done") { return "" }
  return (M nothing_erased)
}
function Play6-Boot-Fresh {  # the start after the write: XGIMI's recovery erases the data, then the first, light start of Lumen OS
  if (-not $script:AdbT) { $script:AdbT = State-Get ip }
  Write-Host ""
  Write-Host (M projector_now_starts_xgimis)
  P6-Log "light first start: waiting for the user"
  if (-not (Ask (M wait_lumen_os_projector_first))) {
    P6-Log "light first start: not seen"
    P6-Noboot-Help
    Die (M when_lumen_os_shows_run)
  }
  # erased: the projector is off Wi-Fi now. Still answering with the old data: the recovery did not take the request.
  Say (M checking_old_data_gone_up)
  if ($script:AdbT -and (Wifi-Connect 60)) {
    P6-Identity
    $mk = P6-Marker
    if ($mk -eq "there") {
      P6-Log "light first start: the old data is still there"
      Warn (M projector_still_has_old_data)
      # from here on the earlier way: its messages ("Nothing was erased.") and a resumed run go straight to Boot1
      State-Set step_bcb ignored
      Play6-Boot1
      return
    } elseif ($mk -eq "gone") { Ok (M data_erased_check_file_written); State-Set step_wipe done }
    else { Warn (M check_file_could_not_read); State-Set step_wipe requested }
  } else {
    Ok (M projector_off_wi_fi_data)
    State-Set step_wipe requested
    $script:WipedNow = $true
  }
  P6-Log "light first start: done (step_wipe=$(State-Get step_wipe))"
  State-Set step_boot1 done
}
function P6-Gapps-Fresh-Fill {  # one pass after the light first start: debugging on again, the Google apps in, then one more reset
  $nm = P6-Name
  if (-not $GappsZip) { P6-Gapps-Fill-Step; return }   # asks whether to finish without Google
  Write-Host ""
  Write-Host (M lumen_os_runs_clean_data_2)
  Write-Host (M n1_settings_network_internet_join)
  Write-Host (M n2_settings_device_preferences)
  Write-Host (M n3_settings_device_preferences "$nm")
  Write-Host (M when_projector_asks_allow_usb)
  $null = Read-Host (M press_enter_when_done)
  if (-not $script:AdbT) { $script:AdbT = State-Get ip }
  if (-not (Wifi-Connect 600)) { Die ((P6-NoConn 600) + " " + (M run_same_command_again_continues)) }
  # the fill is followed by Android's factory reset (Play6-Install): the first start after it sets Google up.
  # The check file of the erase before the first start must not count for that reset.
  State-Set step_wipe ""; State-Set wipe_marker ""; $script:EraseNow = $true
  P6-Gapps-Fill-Step
}
function Read-Hex($f, $off, $n) {  # n bytes of file f at off, as lower-case hex ("" when the file is shorter)
  $fs = [IO.File]::OpenRead($f)
  try {
    if ($fs.Length -lt ($off + $n)) { return "" }
    $null = $fs.Seek($off, [IO.SeekOrigin]::Begin)
    $b = New-Object byte[] $n
    $null = $fs.Read($b, 0, $n)
    return (($b | ForEach-Object { $_.ToString("x2") }) -join "")
  } finally { $fs.Close() }
}
function Verify-Sig($sums, $sig, $cert) {  # SHA256SUMS.sig made with the key of this certificate
  $c = New-Object System.Security.Cryptography.X509Certificates.X509Certificate2 -ArgumentList $cert
  $rsa = [System.Security.Cryptography.X509Certificates.RSACertificateExtensions]::GetRSAPublicKey($c)
  return $rsa.VerifyData([IO.File]::ReadAllBytes($sums), [IO.File]::ReadAllBytes($sig),
         [System.Security.Cryptography.HashAlgorithmName]::SHA256, [System.Security.Cryptography.RSASignaturePadding]::Pkcs1)
}
function Play6-Check-Image([switch]$Force) {  # name, file system, size, signature, checksum, content
  Find-Image
  $img = $script:Image; $name = Split-Path -Leaf $img; $dir = Split-Path -Parent $img; $nm = P6-Name; $tok = $script:Prof["IMAGE_TOKEN"]
  $sums = Join-Path $dir "SHA256SUMS"; $sig = "$sums.sig"; $cert = Join-Path $Here ($script:Prof["CERT"] -replace '/', '\')
  if (-not $name.Contains($tok)) { Die (M not_image_name_must_contain "$name" "$nm" "$tok") }
  if ($name -cmatch "PRIVATE") { Die (M private_image_never_installed "$name" "$nm") }
  $nv = ""
  if (-not $UnsignedImage) {
    if ($name -notlike "*-nogms-*") { Die (M not_release_file_has_lumen "$name" "$nm") }
    # the release version is in the name, and the signed SHA256SUMS lists the image under that name: a file of another
    # release (signed with the same key) next to this installer stops here, before anything is written
    if (-not $conf["VERSION"]) { Die "internal: release.conf has no VERSION: re-download the installer of the $nm release" }
    if ($name -cmatch "^lumen-os-$([regex]::Escape($tok))-(.+)-nogms-system\.img$") { $nv = $Matches[1] }
    if (-not $nv) { Die (M not_named_like_release_file "$name" "$tok") }
    if ($nv -cne $conf["VERSION"]) { Die (M lumen_os_but_installer_download "$name" "$nv" "$($conf['VERSION'])" "$nm") }
  }
  # the file system, read without any tool: raw ext4 has 53 ef at byte 1080
  if ($script:Prof["IMAGE_FS"] -eq "ext4" -and (Read-Hex $img 1080 2) -ne "53ef") {
    if ((Read-Hex $img 0 4) -eq "3aff26ed") { Die (M sparse_image_not_release_file "$name") }
    Die (M not_ext4_system_image_nothing "$name")
  }
  if ((Get-Item -LiteralPath $img).Length % 4096 -ne 0) { Die (M has_size_not_multiple_4096 "$name") }
  if ((Test-Path -LiteralPath $sums) -and (Test-Path -LiteralPath $sig) -and (Test-Path -LiteralPath $cert)) {
    if (-not (Verify-Sig $sums $sig $cert)) { Die (M sha256sums_not_signed_lumen_os_2 "$nm") }
    Ok (M sha256sums_signature_lumen_os_key "$nm")
  } elseif ($UnsignedImage) {
    Warn (M unsigned_image_image_not)
    if ((State-Get unsigned_ok) -ne "${name}:$(File-Key $img)") {
      if ((Read-Host (M type_unsigned_install_anyway "$name")) -cne "UNSIGNED") { Die (M cancelled_nothing_written) }
      State-Set unsigned_ok "${name}:$(File-Key $img)"
    }
    if (-not (Test-Path -LiteralPath $sums)) {   # a list that names the image, or the image's own .sha256
      $sums = $null
      $cand = @(Get-ChildItem -Path (Join-Path $dir "SHA256SUMS*") -ErrorAction SilentlyContinue | Where-Object { $_.Name -notlike "*.sig" }) + @(Get-Item -LiteralPath "$img.sha256" -ErrorAction SilentlyContinue)
      foreach ($f in ($cand | Where-Object { $_ })) {
        if (Get-Content -LiteralPath $f.FullName | Where-Object { $_ -match "\s\*?$([regex]::Escape($name))$" }) { $sums = $f.FullName; break }
      }
    }
  } else {
    if (-not (Test-Path -LiteralPath $sums)) { Die (M no_sha256sums_next_image_cannot) }
    if (-not (Test-Path -LiteralPath $sig)) { Die (M no_sha256sums_sig_next_image) }
    Die (M installer_certificate_missing_re "$($script:Prof['CERT'])" "$nm")
  }
  if ($sums -and (Test-Path -LiteralPath $sums)) {
    $want = (Get-Content -LiteralPath $sums | Where-Object { $_ -match "\s\*?$([regex]::Escape($name))$" } | ForEach-Object { ($_ -split "\s+")[0] }) | Select-Object -First 1
    if (-not $want) { Die (M not_listed "$name" "$(Split-Path -Leaf $sums)") }
    if ($Force -or (State-Get image_ok) -ne "${want}:$(File-Key $img)") {
      Say (M checking_image_checksum_about)
      if ((Sha256 $img) -ne $want.ToLower()) { State-Set image_ok none; Die (M checksum_mismatch_image_damaged) }
      State-Set image_ok "${want}:$(File-Key $img)"
    }
    Ok "$name sha256 $($want.Substring(0,16))..."
  } else { Warn (M unsigned_image_without_any) }
  # what the image says about itself, when debugfs (e2fsprogs) is installed. Without it the name (its version, checked
  # above against release.conf) and the signed SHA256SUMS (which lists the file under that name) bind the image to
  # this release; this also catches a release built wrong. The files in the order init reads them: the last one wins.
  $bound = if ($nv) { M signed_sha256sums_lists_file_lumen "$nv" } else { M own_build_unsigned_image }
  if (Get-Command debugfs -ErrorAction SilentlyContinue) {
    $bp = @(foreach ($pf in @("/system/etc/prop.default", "/system/build.prop", "/system/system_ext/etc/build.prop", "/system/product/etc/build.prop")) { & debugfs -R "cat $pf" $img 2>$null })
    if ($bp.Count -gt 0) {
      $pv = { param($k) $l = $bp | Where-Object { $_ -like "$k=*" } | Select-Object -Last 1; if ($l) { $l.Substring($k.Length + 1).Trim() } else { "" } }
      $v = & $pv (P6-LProp)
      if ($v -cne (P6-LVal)) { Die (M not_lumen_os_nothing_written "$name" "$nm" "$(P6-LProp)" "$v") }
      $v = & $pv $script:Prof["VERSION_PROP"]; $sec = & $pv "ro.adb.secure"
      if (-not $UnsignedImage) {
        if ($v -cne $conf["VERSION"]) { Die (M holds_lumen_os_release_nothing "$name" "$v" "$($conf['VERSION'])") }
        if ($sec -ne "1") { Die (M test_build_ro_adb_secure "$name" "$sec") }
      }
      Ok (M image_lumen_os "$v" "$nm")
    } else { Warn (M debugfs_could_not_read_image "$bound") }
  } else { Say (M image_content_not_read_debugfs "$bound") }
  Ok (M edition_lumen_os_without_google)
}
function Play6-Check {
  Check-Tools
  if (-not (Play6-Adb 60)) { Die (P6-NoConn) }
  Play6-Device
  P6-Prechecks
  $free = (Get-PSDrive -Name (Get-Item -LiteralPath $HOME).PSDrive.Name -ErrorAction SilentlyContinue).Free
  if ($free -and $free -lt 4GB) { Warn (M less_4_gb_free_computer) }
  Play6-Check-Image
  Ok (M check_passed_nothing_written)
  State-Set step_check done
}
function P6-In-Fastboot {
  if (-not $script:Serial) { return $false }
  return (@(Pt-Fastboot devices 2>$null | ForEach-Object { ("$_".Trim() -split "\s+")[0] }) -ccontains $script:Serial)
}
function P6-Fb-Wait($secs) {  # the projector ($script:Serial) in fastboot mode on the cable
  for ($i = 0; $i -lt $secs; $i += 2) {
    if (P6-In-Fastboot) { return $true }
    if ($i -gt 0 -and ($i % 60) -eq 0) { Say (M still_waiting_fastboot_mode) }
    Start-Sleep 2
  }
  return $false
}
function P6-Fb-Stop($m) {  # leave fastbootd for the old system: nothing was written
  Fb reboot | Out-Null
  Die ($m + " " + (M nothing_written_unplug_cable))
}
function Gv-Val($gv, $k) { $l = $gv | Where-Object { "$_" -like "(bootloader) ${k}:*" } | Select-Object -First 1; if ($l) { return ("$l".Substring(("(bootloader) ${k}:").Length)).Trim() } else { return "" } }
function Gv-Size($gv, $name) {  # case-sensitive, as gv_size in lumen-install.sh (fastbootd's names are lowercase)
  $l = $gv | Where-Object { "$_" -clike "(bootloader) partition-size:${name}:*" } | Select-Object -First 1
  if (-not $l) { return $null }
  return [Convert]::ToInt64(($l.Substring(("(bootloader) partition-size:${name}:").Length)).Trim(), 16)
}
function Play6-Fbd-Check {  # fastbootd: this Play 6 (serial), its firmware and the known layout of super; returns 'getvar all'
  $gv = @(Fb getvar all); $nm = P6-Name; $why = ""
  if ((Gv-Val $gv "is-userspace") -ne "yes") { $why = M not_fastbootd }
  elseif ((Gv-Val $gv "product") -cne $script:Prof["FB_PRODUCT"]) { $why = (M fastbootd_not_one "$nm") + " ($(Gv-Val $gv 'product'))" }
  elseif ((Gv-Val $gv "unlocked") -ne "yes") { $why = M bootloader_locked }
  elseif ((Gv-Val $gv "serialno") -cne $script:Serial) { $why = (M another_projector_fastboot_mode) + " (serialno $(Gv-Val $gv 'serialno'), $(M expected) $($script:Serial))" }
  elseif (@("", "0") -notcontains (Gv-Val $gv "slot-count")) { $why = "slot-count $(Gv-Val $gv 'slot-count')" }
  elseif (Gv-Val $gv "current-slot") { $why = "current-slot $(Gv-Val $gv 'current-slot')" }
  elseif ((Gv-Val $gv "super-partition-name") -cne "super") { $why = "super-partition-name '$(Gv-Val $gv 'super-partition-name')'" }
  else {
    $l = (@($gv | ForEach-Object { if ("$_" -match '^\(bootloader\) is-logical:([^:]+):yes') { $Matches[1] } } | Sort-Object -Unique -CaseSensitive) -join " ")
    $want = (@($script:Prof["LOGICAL"] -split " " | Sort-Object -Unique -CaseSensitive) -join " ")
    # the Google services add-on ('gapps') adds one partition of its own
    $wantg = (@(@($script:Prof["LOGICAL"] -split " ") + @("lumen_gapps") | Sort-Object -Unique -CaseSensitive) -join " ")
    if ($l -cne $want -and $l -cne $wantg) { $why = (M partitions_super_not_known_ones) + " ($l)" }
    else {
      $fp = Gv-Val $gv "vendor-fingerprint"; $fw = $false
      foreach ($v in ($script:Prof["VENDOR_OK"] -split " ")) { if ($fp -like "*/$($v.Substring(1)):*") { $fw = $true } }
      if (-not $fw) { $why = (M xgimi_firmware_not_supported) + " ($fp)" }
    }
  }
  if ($why) { P6-Fb-Stop ((M fastboot_mode_check_failed) + ": $why.") }
  Ok (M fastboot_mode "$nm" "$($script:Serial)")
  return $gv
}
function P6-Room($gv, $gapps) {  # the image must fit into super next to the other logical partitions (each rounded up to 1 MiB);
  # with -GappsZip the image and lumen_gapps at $gapps bytes together (an existing lumen_gapps is resized to it)
  $sup = Gv-Size $gv "super"
  if ($null -eq $sup) { P6-Fb-Stop (M fastbootd_did_not_report_size) }
  $used = [int64]0
  foreach ($p in ($script:Prof["LOGICAL"] -split " ")) {
    if ($p -eq "system") { continue }
    $sz = Gv-Size $gv $p
    if ($null -eq $sz) { P6-Fb-Stop (M fastbootd_did_not_report_size_2 "$p") }
    $used += [int64]([math]::Ceiling($sz / 1MB) * 1MB)
  }
  $sz = Gv-Size $gv "lumen_gapps"   # the Google services add-on ('gapps') keeps its space
  if ($null -ne $sz -and -not $gapps) { $used += [int64]([math]::Ceiling($sz / 1MB) * 1MB) }
  $room = [int64]($sup - $used - [int64]$script:Prof["SUPER_RESERVE"])
  $len = (Get-Item -LiteralPath $script:Image).Length
  if ($gapps) {
    $need = [int64]([math]::Ceiling($len / 1MB) * 1MB) + [int64]([math]::Ceiling([int64]$gapps / 1MB) * 1MB)
    if ($need -gt $room) { P6-Fb-Stop (M image_google_services_not_fit "$([math]::Truncate($room / 1MB))" "$([math]::Truncate($need / 1MB))") }
    return
  }
  if ($len -gt $room) { P6-Fb-Stop (M image_not_fit_super_mb "$([math]::Truncate($room / 1MB))" "$([math]::Ceiling($len / 1MB))") }
}
function P6-Cable-Out {  # after 'fastboot reboot': the projector does not start while the computer's cable is in
  $nm = P6-Name
  Write-Host ""
  Write-Host (M written_unplug_cable_projector_now "$nm")
  $null = Read-Host (M press_enter_when_cable_out)
}
function Play6-Write {  # check, confirmation, cable, fastbootd, write system, restart (resumes in fastbootd)
  $nm = P6-Name; $infb = $false
  Check-Tools
  if ((State-Get step_fastboot) -and (State-Get step_flash) -ne "done" -and (P6-In-Fastboot)) {
    $infb = $true
    if ((State-Get step_flash_system) -eq "done") {   # fastboot said OKAY, the restart was not sent
      if ($GappsZip) { State-Set gapps_plan $script:P6gSha }
      if ((State-Get gapps_plan) -and (State-Get step_gapps_part) -ne "done") { $null = Play6-Fbd-Check; P6-Gapps-Add }
      if (-not $KeepData -and (State-Get wipe_plan) -eq "bcb" -and -not (State-Get step_bcb)) { $null = Play6-Fbd-Check; $null = P6-Bcb-Write }
      Ok (M system_already_written_restarting)
      Fb reboot | Out-Null
      State-Set step_flash done
      P6-Cable-Out
      return
    }
    Say (M projector_waits_fastboot_mode)
  } else {
    if (-not (Play6-Adb 60)) {
      # an earlier run sent the projector to fastboot mode: it is neither there (on the cable) nor back in its system
      if (State-Get step_fastboot) { Die (M projector_neither_fastboot_mode "$($script:AdbT)" "$nm") }
      Die (P6-NoConn)
    }
    Play6-Device
    P6-Prechecks
  }
  Play6-Check-Image -Force
  Write-Host ""
  if ($KeepData) {
    Write-Host (M writing_lumen_os_system_partition "$nm")
    if ((Read-Host (M type_write_continue)) -cne "WRITE") { Die (M cancelled_nothing_written) }
    State-Set wipe_plan keep
  } else {
    Write-Host (M writing_lumen_os_system_partition_2 "$nm")
    if ($GappsZip) {
      Write-Host (M gapps_zip_same_fastboot_session "$P6Gapps" "$([math]::Floor($script:P6gPart / 1MB))" "$($script:P6gName)")
    }
    if ((Read-Host (M type_erase_continue)) -cne "ERASE") { Die (M cancelled_nothing_written) }
    $script:EraseNow = $true
    State-Set erase_ok (Get-Date -Format "yyyyMMdd-HHmmss")
    State-Set wipe_plan bcb
  }
  # -GappsZip: the Google services of this install (P6-Gapps-Fill-Step adds them after the first start). A new write
  # takes this run's choice; a write resumed in fastboot mode keeps the saved one unless -GappsZip is given.
  if (-not $infb -or $GappsZip -or $KeepData) { State-Set gapps_plan $script:P6gSha }
  if (-not $infb) {
    foreach ($k in @("step_fastboot", "step_flash_system", "step_flash", "step_boot1", "step_wipe", "step_verify", "wipe_marker", "step_gapps_part", "step_gapps_fill", "step_bcb")) { State-Set $k "" }
    # the proof for 'verify' and for the light first start: /data/local/tmp does not survive the erase
    if (-not $KeepData -and -not (P6-Marker-Write)) { Die (M could_not_write_check_file "$P6Marker") }
    Write-Host ""
    Write-Host (M take_usb_stick_whatever_out)
    $null = Read-Host (M press_enter_when_cable)
    Say (M restarting_fastboot_mode_about_30)
    # saved first: a restart that happens although adb reports an error (the Wi-Fi connection drops with it) is still
    # continued in fastboot mode by the next run
    State-Set step_fastboot (Get-Date -Format "yyyyMMdd-HHmmss")
    Adb reboot fastboot | Out-Null
    if ($LASTEXITCODE -ne 0 -and (P6-Alive)) {
      State-Set step_fastboot ""
      Die (M adb_reboot_fastboot_failed)
    }
    Pt-Adb disconnect $script:AdbT 2>&1 | Out-Null
  }
  if (-not (P6-Fb-Wait 180)) { Die ((M projector_did_not_appear_cable_5) + (Fb-Driver-Hint)) }
  $gv = Play6-Fbd-Check
  P6-Room $gv (P6-Plan-Part)
  Say (M writing_system_about_1_minute)
  if (-not (Fb-Do flash system $script:Image)) { Die (M system_not_written_completely) }
  State-Set step_flash_system done
  if (State-Get gapps_plan) { P6-Gapps-Add }
  if (-not $KeepData -and (State-Get wipe_plan) -eq "bcb") { $null = P6-Bcb-Write }
  Fb reboot | Out-Null
  State-Set step_flash done
  P6-Cable-Out
}
function P6-Write-Again {  # the write did not take effect: the next run (or 'flash') writes system again from the start
  foreach ($k in @("step_fastboot", "step_flash_system", "step_flash", "step_bcb")) { State-Set $k "" }
}
function Play6-Boot1 {  # the first start of Lumen OS on the old data: Wi-Fi and debugging carry over from stock
  $nm = P6-Name
  if (-not $script:AdbT) { $script:AdbT = State-Get ip }
  if (-not $script:AdbT) { Die "internal: no saved address of the projector" }
  Say (M waiting_lumen_os_over_wi)
  if (-not (Wifi-Connect 600)) {
    if ($script:P6St -match "unauthorized") { Die (M lumen_os_runs_but_did) }
    P6-Noboot-Help
    Die (M lumen_os_did_not_answer "$nm")
  }
  P6-Identity
  $sw = [Diagnostics.Stopwatch]::StartNew()
  for ($i = 0; (Prop sys.boot_completed) -ne "1"; $i += 5) {
    if ($i -ge 300 -or $sw.Elapsed.TotalSeconds -ge 300) { Die (M lumen_os_did_not_finish) }
    Start-Sleep 5
  }
  $lum = Prop (P6-LProp)
  if (-not $lum) {
    P6-Write-Again
    Die (M projector_still_runs_xgimis_system)
  }
  if ($lum -cne (P6-LVal)) { Die (M projector_runs_lumen_os_another_2 "$lum") }
  $v = Prop $script:Prof["VERSION_PROP"]
  if (-not $UnsignedImage -and $conf["VERSION"] -and $v -cne $conf["VERSION"]) {
    if ((State-Get dev_lumen) -eq "1" -and $v -ceq (State-Get dev_version)) {
      P6-Write-Again
      Die (M projector_still_runs_lumen_os "$v")
    }
    # the image was checked against this release before the write (name, signature, checksum): only its own version
    # name differs, which does not make the wipe of this projector any less right
    Warn (M lumen_os_runs_installer_download "$v" "$($conf['VERSION'])")
  }
  Ok ((M lumen_os_started "$v") + " ($($script:Serial), $($script:AdbT))")
  if (((Adb shell pidof $P6App) | Out-String).Trim()) { Ok (M projector_app_running) } else { Warn (M projector_app_not_running_yet "$P6App") }
  State-Set ip $script:AdbT
  State-Set step_boot1 done
}
function P6-Root {  # adb root restarts adbd, so connect again. 0 = root; 1 = this system gives no root (not userdebug);
  # 2 = no answer after 'adb root' (the allow prompt was not accepted, or the network): try again later
  # 3 = Developer options > Rooted debugging is off (LineageOS adbd: "ADB Root access is disabled by system setting")
  if ((Prop ro.debuggable) -ne "1") { return 1 }
  if (((Adb shell id "-u") | Out-String).Trim() -eq "0") { return 0 }
  $t = if ($script:AdbT) { $script:AdbT } else { $script:Serial }
  $out = (Pt-Adb -s $t root 2>&1) | Out-String   # both streams: the refusal text decides return 3
  if ($out -match "disabled by system setting") { return 3 }
  Start-Sleep 3
  if (-not (Wifi-Connect 60)) { return 2 }
  if (((Adb shell id "-u") | Out-String).Trim() -eq "0") { return 0 } else { return 1 }
}
function Play6-Wipe {  # Android's own factory reset on the first Lumen OS start; XGIMI's recovery carries it out
  $nm = P6-Name
  if ((State-Get step_boot1) -ne "done") { Die "internal: no factory reset before Lumen OS has started" }
  if ($KeepData) { Die "internal: no factory reset with -KeepData" }
  if (-not $script:AdbT) { $script:AdbT = State-Get ip }
  if (-not (Wifi-Connect 120)) {
    # a factory reset asked for by an earlier run (cut off before it saved that) erases Wi-Fi and turns debugging off
    if ((State-Get wipe_marker) -and $script:P6St -notmatch "unauthorized") { Die (M projector_not_answer_over_wi "$($script:AdbT)" "$nm") }
    Die (P6-NoConn 120)
  }
  P6-Identity
  if ((Prop (P6-LProp)) -cne (P6-LVal)) { Die (M projector_not_run_lumen_os_2 "$nm") }
  # an earlier run asked for the reset and was cut off before it saved that: the check file tells what happened
  if ((State-Get wipe_marker) -and (P6-Marker) -eq "gone") {
    Ok (M data_already_erased_check_file)
    State-Set step_wipe done
    return
  }
  if (-not $script:EraseNow) {
    Write-Host ""
    if ((State-Get step_bcb) -eq "done" -and (State-Get step_gapps_fill) -eq "done") {
      Write-Host (M google_apps_copied_next_androids)
    } else {
      Write-Host (M lumen_os_runs_old_data)
    }
    if ((Read-Host (M type_erase_continue)) -cne "ERASE") { Die (M cancelled_nothing_erased) }
    $script:EraseNow = $true
  }
  # the proof for 'verify': /data/local/tmp does not survive a real wipe
  if (-not (P6-Marker-Write)) { Die (M could_not_write_check_file_2 "$P6Marker") }
  $rc = P6-Root
  if ($rc -eq 2) { Die (M after_adb_root_projector_did) }
  if ($rc -ne 0) {
    if ($rc -eq 3) { Say (M root_debugging_off_settings_device) }
    Warn (M adb_root_not_possible_system_2)
    Say (M projector_settings_device)
    State-Set step_wipe manual
    return
  }
  Say (M asking_android_factory_reset)
  # --user 0: MasterClearReceiver wipes only the sending user when that is not user 0
  $out = ((Adb shell am broadcast "--user" "0" "-a" "android.intent.action.FACTORY_RESET" "-p" "android" "--receiver-foreground" "--es" "android.intent.extra.REASON" "lumen-install") | Out-String).Trim()
  if ($out -notmatch "Broadcast completed") { Die (M factory_reset_not_accepted_data "$out") }
  # the projector restarts into XGIMI's recovery: it stops answering. Asked on a new connection each time, since the
  # computer's old one can still say 'device' for a while after the projector went away.
  $sw = [Diagnostics.Stopwatch]::StartNew()
  for ($i = 0; (P6-Alive); $i += 5) {
    if ($i -ge 60 -or $sw.Elapsed.TotalSeconds -ge 60) { Die (M projector_still_answers_minute) }
    Start-Sleep 5
  }
  Pt-Adb disconnect $script:AdbT 2>&1 | Out-Null
  State-Set step_wipe requested
  $script:WipedNow = $true
  Write-Host ""
  Write-Host (M projector_restarts_xgimis_recovery)
  if (Ask (M wait_lumen_home_projector_up)) { Ok (M lumen_os_started_clean) }
  else { Warn (M press_power_button_once_if "$nm") ; P6-Noboot-Help }
}
function Play6-Verify($secs) {  # over Wi-Fi, after the wipe (the user joined Wi-Fi and turned debugging on again)
  $nm = P6-Name
  if (-not $script:AdbT) { $script:AdbT = State-Get ip }
  if (-not $script:AdbT -and $script:Serial) { $script:AdbT = P6-Discover $script:Serial }   # only this projector, by its serial
  $script:P6St = ""
  if (-not $script:AdbT -or -not (Wifi-Connect $secs)) {
    if ($script:P6St -match "unauthorized") { Warn (M projector_did_not_allow_computer_2 "$($script:AdbT)") }
    else { Warn (M no_adb_connection_projector_over "$nm") }
    return
  }
  P6-Identity
  if ((Prop sys.boot_completed) -eq "1") { Ok (M started) } else { Warn "sys.boot_completed=$(Prop sys.boot_completed)" }
  if ((Prop (P6-LProp)) -cne (P6-LVal)) { Die (M projector_not_run_lumen_os_3 "$nm") }
  $v = Prop $script:Prof["VERSION_PROP"]; $sec = Prop ro.adb.secure
  if (-not $UnsignedImage -and $conf["VERSION"] -and $v -cne $conf["VERSION"]) { Warn "Lumen OS $v ($(M expected_2) $($conf['VERSION']))" } else { Ok "Lumen OS $v ($($script:Serial), $($script:AdbT))" }
  if ($sec -eq "1") { Ok (M debugging_asks_before_new_computer) } else { Warn "ro.adb.secure=$sec ($(M test_build))" }
  $st = State-Get step_wipe
  if (@("requested", "manual", "done") -contains $st) {
    $mk = P6-Marker
    if ($mk -eq "there") {
      Warn (M data_not_erased_check_file)
      if (Ask (M erase_all_data_now_androids)) { $script:EraseNow = $false; Play6-Wipe; return }
    } elseif ($mk -eq "gone") {
      Ok (M data_erased_check_file_before)
      State-Set step_wipe done
    } else { Warn (M check_file_factory_reset_could) }
    if (-not ((Adb shell pm path $P6Tuner) | Out-String).Trim()) { Ok (M systemui_tuner_stock_gone) } else { Warn (M systemui_tuner_stock_still) }
    $n = @(Adb shell pm list packages "-3" | Where-Object { "$_" -like "package:*" }).Count
    if ($n -eq 0) { Ok (M no_apps_before) } else { Say (M user_apps "$n") }
  } elseif ($st -eq "keep") { Ok (M data_kept_keep_data) }
  $flags = ""
  foreach ($s in @(@("global", "device_provisioned"), @("secure", "user_setup_complete"), @("secure", "tv_user_setup_complete"))) { $flags += ((Adb shell settings get $s[0] $s[1]) | Out-String).Trim() }
  if ($flags -eq "111") { Ok (M projector_marked_set_up_home) }
  else { Warn (M projector_not_marked_set_up "$flags") }
  if (((Adb shell pidof $P6App $P6AppOld) | Out-String).Trim()) { Ok (M projector_app_running) } else { Warn (M projector_app_not_running "$P6App") }
  if ((Adb shell dumpsys media.audio_policy) -match "Output") { Ok (M audio_outputs_present) } else { Warn (M no_audio_outputs_listed) }
  State-Set step_verify done
}
function Play6-Install {  # write (with the erase request), first start, wipe: each step once, continued where it stopped
  if ((State-Get step_flash) -ne "done") { Play6-Write }
  if ((State-Get step_boot1) -ne "done") {
    # the erase request in misc: XGIMI's recovery erases before the first start. Without it (-KeepData, refused by
    # fastboot mode, or an install begun by an older installer): the first start on the old data, the wipe after it
    if (-not $KeepData -and (State-Get step_bcb) -eq "done") { Play6-Boot-Fresh } else { Play6-Boot1 }
  }
  if ((State-Get gapps_plan) -and (State-Get step_gapps_fill) -ne "done") {
    $w = State-Get step_wipe
    if (-not $w) { P6-Gapps-Fill-Step }                                                                 # on the old data, as before
    elseif (($w -eq "requested" -or $w -eq "done") -and (State-Get step_bcb) -eq "done") { P6-Gapps-Fresh-Fill }   # on clean data
  }
  if (-not (State-Get step_wipe)) { if ($KeepData) { State-Set step_wipe keep } else { Play6-Wipe } }
}
function Play6-Done {
  $nm = P6-Name; $w = State-Get step_wipe
  Write-Host ""
  if ($w -eq "keep") {
    if ((State-Get step_verify) -ne "done") { Play6-Verify 30 }
    Write-Host (M done_lumen_os_runs_data "$nm")
  } elseif ($w -eq "manual") {
    Write-Host (M lumen_os_written_finish_factory)
  } else {
    # a later run: the projector may answer again (Wi-Fi joined, debugging on): then check it
    if (-not $script:WipedNow -and (State-Get step_verify) -ne "done") {
      if (-not $script:AdbT) { $script:AdbT = State-Get ip }
      if ($script:AdbT -and (Wifi-Connect 0)) { Play6-Verify 0; Write-Host "" }
    }
    Write-Host (M done_projector_settings_network "$nm")
    if ((State-Get gapps_plan) -and (State-Get step_gapps_fill) -eq "done") {
      Ok (M google_services_after_joining_wi "$nm")
    }
  }
  Write-Host "  $(M guide): $(P6-Guide)"
}
function Play6-Flash {  # the 'flash' command: a new write, unless a write waits in fastbootd (then it continues there)
  if (-not ((State-Get step_fastboot) -and (State-Get step_flash) -ne "done" -and (P6-In-Fastboot))) {
    # a finished earlier write leaves nothing to continue: its step_fastboot must not count for this new write
    if ((State-Get step_flash) -eq "done") { P6-Write-Again }
  }
  Play6-Install
  Play6-Done
}
function Play6-All {
  if ($GappsZip) { P6-Gapps-Plan }
  if ((State-Get step_check) -ne "done") { Play6-Check }
  if (-not (State-Get step_backup) -and -not (P6-In-Fastboot)) {
    if (Ask (M make_backup_apps_files_first)) { Cmd-Backup } else { State-Set step_backup skipped }
  }
  Play6-Install
  Play6-Done
}
function Stick-Check {  # the stock-restore USB stick of this projector, read only (it never formats anything)
  $nm = P6-Name; $bin = $script:Prof["RESTORE_BIN"]; $bad = $false
  $m = if ($Path) { $Path } elseif ($script:Image) { $script:Image } else { "" }   # 'stick E:\' binds E:\ to -Image
  if (-not $m) { Die (M which_stick_lumen_install_cmd) }
  if (-not (Test-Path -LiteralPath $m -PathType Container)) { Die (M not_folder "$m") }
  Say (M checking_stock_restore_stick_read "$m")
  # the partition table and the file system (MBOOT reads only MBR + one FAT32 partition)
  $pt = ""
  try {
    $drv = (Get-Item -LiteralPath $m).PSDrive.Name
    $part = Get-Partition -DriveLetter $drv -ErrorAction Stop
    $pt = "$((Get-Disk -Number $part.DiskNumber -ErrorAction Stop).PartitionStyle)"
    $parts = @(Get-Partition -DiskNumber $part.DiskNumber -ErrorAction Stop).Count
    $fs = "$((Get-Volume -DriveLetter $drv -ErrorAction Stop).FileSystem)"
  } catch { $pt = "" }
  if (-not $pt) { Warn (M partition_table_could_not_read) }
  else {
    if ($pt -eq "MBR") { Ok (M partition_table_mbr) } else { Warn (M partition_table_must_mbr_master "$pt"); $bad = $true }
    if ($parts -eq 1) { Ok (M one_partition) } else { Warn (M partitions_there_must_exactly_one "$parts"); $bad = $true }
    if ($fs -eq "FAT32") { Ok (M file_system_fat32) } else { Warn (M file_system_must_fat32 "$fs"); $bad = $true }
  }
  # exactly the firmware file and an empty factory.txt (folders the computer makes itself do no harm)
  foreach ($e in @(Get-ChildItem -LiteralPath $m -Force -ErrorAction SilentlyContinue)) {
    $n = $e.Name
    if (@($bin, "factory.txt", ".fseventsd", ".Spotlight-V100", ".Trashes", ".TemporaryItems", "System Volume Information") -ccontains $n) { continue }
    if ($n.StartsWith("._")) { Warn (M macos_helper_file_delete "$n"); $bad = $true }
    else { Warn (M nothing_else_may_stick "$n"); $bad = $true }
  }
  $ft = Join-Path $m "factory.txt"
  if (Test-Path -LiteralPath $ft) {
    if ((Get-Item -LiteralPath $ft).Length -gt 0) { Warn (M factory_txt_must_empty); $bad = $true } else { Ok (M factory_txt_empty) }
  } else { Warn (M no_factory_txt_create_empty); $bad = $true }
  $bf = Join-Path $m $bin
  if (Test-Path -LiteralPath $bf) {
    Say (M checking_md5_about_minute "$bin")
    $sum = (Get-FileHash -LiteralPath $bf -Algorithm MD5).Hash.ToLower()
    $ver = ""
    foreach ($e in ($script:Prof["RESTORE_MD5"] -split " ")) { $kv = $e -split ":", 2; if ($kv[0] -eq $sum) { $ver = $kv[1] } }
    if ($ver) { Ok "${bin}: $(M xgimi_firmware) $ver (md5 $sum)" }
    else { Warn (M not_firmware_file_installer_knows "$bin" "$sum"); $bad = $true }
  } else { Warn (M no_stick_exactly_name "$bin"); $bad = $true }
  if ($bad) { Die (M stick_not_ready_fix_lines "$nm") }
  Ok (M stick_ready_restore_power_cable)
}
# ------------------------------------------------------------------ XGIMI Play 6: gapps and gsf (see lumen-install.sh, same section)
# -Zip FILE (only a MindTheGapps zip whose sha256 is in lib\play6\gapps_allow.txt) goes into the logical partition
# lumen_gapps in super, which the image's lumen_gapps.sh mounts read-only at every start (sys.lumen.gapps). Checks,
# then lib\play6\gapps_fill.sh 'off' (the next starts leave the partition unmounted), fastboot mode over the cable:
# create or resize lumen_gapps (room in super checked first), back in Lumen OS: adb root, the zip pushed,
# gapps_fill.sh formats and fills it on the projector (no e2fsprogs on this computer), then Android's factory reset
# (not with -KeepData). -Remove deletes the partition in fastboot mode, with the same wipe. 'gapps': the state.
$P6Gapps = "lumen_gapps"
$GappsDir = "/data/local/tmp/lumen-gapps"
function P6-Gapps-Lib($f) { return (Join-Path (Join-Path (Join-Path $Here "lib") "play6") $f) }
function P6-Gapps-Lf($f) {  # a copy of lib\play6\<f> with LF line ends (whatever a Windows checkout made of it); its path
  New-Item -ItemType Directory -Force -Path $StateDir | Out-Null
  $tmp = Join-Path $StateDir "play6-$f"
  [IO.File]::WriteAllText($tmp, ([IO.File]::ReadAllText((P6-Gapps-Lib $f)) -replace "`r", ""))
  return $tmp
}
function Gapps-Field($line, $key) { foreach ($w in ("$line" -split " ")) { if ($w.StartsWith("$key=")) { return $w.Substring($key.Length + 1) } }; return "" }
function Gapps-Sh { ((Adb shell sh "$GappsDir/fill.sh" @args) | Out-String).Trim() }
function P6-Gapps-Line($sha) { Get-Content (P6-Gapps-Lf "gapps_allow.txt") | Where-Object { $_ -like "zip=$sha *" } | Select-Object -First 1 }
function P6-Gapps-Push {  # fill.sh, the allow-list and the sysconfig layer into $GappsDir on the projector
  Adb shell rm -rf $GappsDir | Out-Null
  Adb shell mkdir -p $GappsDir | Out-Null
  foreach ($f in @(@("gapps_fill.sh", "fill.sh"), @("gapps_allow.txt", "allow.txt"), @("lumen-gapps.xml", "lumen-gapps.xml"))) {
    Adb push (P6-Gapps-Lf $f[0]) "$GappsDir/$($f[1])" | Out-Null
    if ($LASTEXITCODE -ne 0) { Die "adb push lib\play6\$($f[0])" }
  }
}
function P6-Lumen-Only {  # connected: Lumen OS for this projector runs (Play6-Device said so), else STOP
  $nm = P6-Name
  if ((State-Get dev_lumen) -ne "1") { Die (M projector_runs_xgimis_system "$nm") }
}
function P6-Root-Or-Die {  # adb root over Wi-Fi, else STOP
  $rc = P6-Root
  if ($rc -eq 2) { Die (M after_adb_root_projector_did_2) }
  if ($rc -eq 3) { Die (M root_debugging_off_projector_turn) }
  if ($rc -ne 0) { Die (M adb_root_not_possible_system) }
}
function P6-Wait-Lumen($why) {  # after a restart: Lumen OS of this projector back over Wi-Fi and started (else STOP)
  $nm = P6-Name
  Say (M waiting_lumen_os_over_wi_2)
  if (-not (Wifi-Connect 600)) { Die ((M lumen_os_did_not_answer_2) + " $why") }
  P6-Identity
  $sw = [Diagnostics.Stopwatch]::StartNew()
  for ($i = 0; (Prop sys.boot_completed) -ne "1"; $i += 5) {
    if ($i -ge 300 -or $sw.Elapsed.TotalSeconds -ge 300) { Die ((M lumen_os_did_not_finish_2) + " $why") }
    Start-Sleep 5
  }
  if ((Prop (P6-LProp)) -cne (P6-LVal)) { Die (M projector_not_run_lumen_os_3 "$nm") }
}
function P6-To-Fastboot {  # Lumen OS runs: cable in, restart into fastboot mode, check it there; returns 'getvar all'
  Write-Host ""
  Write-Host (M take_usb_stick_out_projectors)
  $null = Read-Host (M press_enter_when_cable)
  Say (M restarting_fastboot_mode_about_30)
  Adb reboot fastboot | Out-Null
  if ($LASTEXITCODE -ne 0 -and (P6-Alive)) { Die (M adb_reboot_fastboot_failed_2) }
  Pt-Adb disconnect $script:AdbT 2>&1 | Out-Null
  if (-not (P6-Fb-Wait 180)) { Die ((M projector_did_not_appear_cable_2) + (Fb-Driver-Hint)) }
  return (Play6-Fbd-Check)
}
function P6-Super-Free($gv) {  # bytes of super no logical partition uses (each rounded up to 1 MiB), minus SUPER_RESERVE
  $sup = Gv-Size $gv "super"
  if ($null -eq $sup) { return [int64]0 }
  $used = [int64]0
  $names = @($gv | ForEach-Object { if ("$_" -match "^\(bootloader\) is-logical:([^:]+):yes") { $Matches[1] } } | Sort-Object -Unique)
  foreach ($n in $names) { $sz = Gv-Size $gv $n; if ($null -ne $sz) { $used += [int64][math]::Ceiling($sz / 1MB) * 1MB } }
  return [int64]($sup - $used - [int64]$script:Prof["SUPER_RESERVE"])
}
function P6-Gapps-Wipe {  # the data wipe of the install (Android's factory reset), right after a 'gapps' change
  # Play6-Wipe works on Lumen OS that has started (step_boot1) and asks again unless ERASE was typed; a check file
  # of an earlier wipe must not count for this one
  State-Set step_boot1 done; State-Set wipe_marker ""; State-Set step_wipe ""; State-Set step_verify ""
  $script:EraseNow = $true
  Play6-Wipe
}
function Play6-Gapps-Install {
  $nm = P6-Name
  if (-not (Test-Path -LiteralPath $Zip)) { Die (M no_file "$Zip") }
  $zip = (Resolve-Path -LiteralPath $Zip).Path
  foreach ($f in @("gapps_allow.txt", "gapps_fill.sh", "lumen-gapps.xml")) { if (-not (Test-Path (P6-Gapps-Lib $f))) { Die "internal: lib\play6\$f is missing: re-download the installer of the $nm release" } }
  Check-Tools
  $zname = Split-Path -Leaf $zip
  Say (M checking "$zname")
  $zsha = Sha256 $zip
  $zl = P6-Gapps-Line $zsha
  if (-not $zl) { Die ((M not_mindthegapps_file_installer_2 "$zname" "$nm" "$($zsha.Substring(0,16))") + ". " + (M nothing_written)) }
  $name = ("$zl" -split " ")[1]; $part = [int64](Gapps-Field $zl "part"); $mb = [int64][math]::Floor($part / 1MB)
  if ((Sha256 (P6-Gapps-Lf "lumen-gapps.xml")) -ne (Gapps-Field $zl "sysconfig")) { Die "internal: lib\play6\lumen-gapps.xml is not the allow-listed one: re-download the installer" }
  Ok "$name, sha256 $($zsha.Substring(0,16))..."
  if (-not (Play6-Adb 60)) {
    # an earlier run may have stopped while the projector waited in fastboot mode on the cable
    if (P6-In-Fastboot) { Fb reboot | Out-Null; Die (M projector_waiting_fastboot_mode) }
    Die (P6-NoConn)
  }
  Play6-Device
  P6-Lumen-Only
  $have = Prop sys.lumen.gapps
  if (-not $have) { Die (M lumen_os_projector_has_no "$nm") }
  if ($have -like "mounted:*") { Ok (M google_services_already_added); return }
  if ($have -eq "none" -and (Prop ro.com.google.gmsversion)) { Die (M projector_runs_lumen_os_google_2) }
  P6-Root-Or-Die
  Write-Host ""
  if ($KeepData) {
    Write-Host (M adding_google_services_installer "$P6Gapps" "$mb" "$name")
    Say (M keep_data_sign_google_later_2)
    if ((Read-Host (M type_write_continue)) -cne "WRITE") { Die (M cancelled_nothing_written) }
  } else {
    Write-Host (M adding_google_services_installer_2 "$P6Gapps" "$mb" "$name")
    if ((State-Get step_backup) -ne "done" -and (Ask (M make_backup_apps_files_first))) { Cmd-Backup }
    if ((Read-Host (M type_erase_continue)) -cne "ERASE") { Die (M cancelled_nothing_written) }
  }
  # 1. the fill script's own checks on the projector, then the 'off' file (the next starts leave the partition alone)
  P6-Gapps-Push
  $o = Gapps-Sh pre $zsha (Get-Item -LiteralPath $zip).Length
  if (-not $o.StartsWith("OK pre ")) { Adb shell rm -rf $GappsDir | Out-Null; Die ((M projector_not_ready) + ": " + ($o -replace "^FAIL ", "") + ". " + (M nothing_written)) }
  $o = Gapps-Sh off $zsha
  Adb shell rm -rf $GappsDir | Out-Null
  if (-not $o.StartsWith("OK off")) { Die ((M projector_not_ready) + ": " + ($o -replace "^FAIL ", "") + ". " + (M nothing_written)) }
  # 2. fastboot mode: the partition
  $gv = P6-To-Fastboot
  $free = P6-Super-Free $gv; $cur = Gv-Size $gv $P6Gapps; if ($null -eq $cur) { $cur = [int64]0 }
  if (($free + [int64][math]::Ceiling($cur / 1MB) * 1MB) -lt $part) { P6-Fb-Stop (M not_enough_free_space_super_3 "$([math]::Truncate(($free + $cur) / 1MB))" "$mb") }
  if ($cur -eq 0) {
    Say (M creating_mb "$P6Gapps" "$mb")
    if (-not (Fb-Do create $P6Gapps $part)) { P6-Fb-Stop (M could_not_created_2 "$P6Gapps") }
  } elseif ($cur -ne $part) {
    Say (M resizing_mb "$P6Gapps" "$mb")
    if (-not (Fb-Do resize $P6Gapps $part)) { P6-Fb-Stop (M could_not_resized "$P6Gapps") }
  } else { Ok (M there_mb "$P6Gapps" "$mb") }
  Fb reboot | Out-Null
  P6-Cable-Out
  # 3. filled over Wi-Fi as root
  P6-Wait-Lumen (M still_empty_lumen_os_starts "$P6Gapps")
  P6-Root-Or-Die
  if ((Prop sys.lumen.gapps) -ne "off") { Die (M projector_did_not_leave_unmounted "$P6Gapps" "$(Prop sys.lumen.gapps)") }
  P6-Gapps-Push
  Say (M copying_projector_over_wi_fi "$name")
  Adb push $zip "$GappsDir/gapps.zip" | Out-Null
  if ($LASTEXITCODE -ne 0) { Adb shell rm -rf $GappsDir | Out-Null; Die (M adb_push_zip_failed_lumen) }
  Say (M formatting_copying_google_apps "$P6Gapps")
  $o = Gapps-Sh fill $zsha
  Adb shell rm -rf $GappsDir | Out-Null
  if (-not $o.StartsWith("OK fill ")) { Die ((M google_services_were_not_added) + ": " + ($o -replace "^FAIL ", "") + ". " + (M lumen_os_starts_without_them_2)) }
  Ok "${P6Gapps}: $($o.Substring(8)) $(M of) $name"
  State-Set gapps $name
  # 4. the wipe, so that the first start sets up Google services
  if ($KeepData) {
    Say (M restarting)
    Adb reboot | Out-Null
    for ($i = 0; (P6-Alive) -and $i -lt 60; $i += 5) { Start-Sleep 5 }   # until it goes away
    Pt-Adb disconnect $script:AdbT 2>&1 | Out-Null
    P6-Wait-Lumen ""
    $v = Prop sys.lumen.gapps
    if ($v -like "mounted:*") { Ok (M google_services_sign_settings) }
    else { Warn (M projector_not_use_google_services "$v") }
  } else {
    P6-Gapps-Wipe
    Ok (M done_join_wi_fi_projector "$nm")
  }
  State-Set step_gapps done
}
function Play6-Gapps-Remove {
  Check-Tools
  if (-not (Play6-Adb 60)) { Die (P6-NoConn) }
  Play6-Device
  P6-Lumen-Only
  $v = Prop sys.lumen.gapps
  if (-not $v -or $v -eq "none") { Ok (M projector_has_no_nothing_remove "$P6Gapps"); State-Set gapps ""; return }
  Write-Host ""
  if ($KeepData) {
    Write-Host (M removing_google_services_added_3 "$P6Gapps")
    if ((Read-Host (M type_write_continue)) -cne "WRITE") { Die (M cancelled_nothing_written) }
  } else {
    Write-Host (M removing_google_services_added_4 "$P6Gapps")
    if ((Read-Host (M type_erase_continue)) -cne "ERASE") { Die (M cancelled_nothing_written) }
  }
  $gv = P6-To-Fastboot
  $removed = $false
  if ($null -ne (Gv-Size $gv $P6Gapps)) {
    if (-not (Fb-Do delete $P6Gapps)) { P6-Fb-Stop (M could_not_deleted "$P6Gapps") }
    $removed = $true; Ok (M deleted "$P6Gapps")
  } else { Ok (M no_super_nothing_remove "$P6Gapps") }
  Fb reboot | Out-Null
  P6-Cable-Out
  State-Set gapps ""
  if ($removed -and -not $KeepData) { P6-Wait-Lumen ""; P6-Gapps-Wipe }
  Ok (M projector_starts_lumen_os_without)
}
function Play6-Gapps-Status {
  $nm = P6-Name
  if (-not (Play6-Adb 60)) { Die (P6-NoConn) }
  Play6-Device
  P6-Lumen-Only
  $v = Prop sys.lumen.gapps
  if ($v -like "mounted:*") { Ok ((M google_services_added) + " ($(Prop ro.com.google.gmsversion))") }
  elseif ($v -eq "none") {
    if (Prop ro.com.google.gmsversion) { Ok (M lumen_os_has_google_services) }
    else { Say (M no_google_services_added_add_2 "$nm") }
  }
  elseif ($v -eq "off") { Warn (M google_services_off_gapps_zip) }
  elseif (-not $v) { Say (M lumen_os_has_no_google_2) }
  else { Warn (M google_services_added_cannot_used "$v") }
}
function Play6-Gapps {
  if ($Zip -and $Remove) { Die "gapps: -Zip or -Remove, not both" }
  if ($Remove) { Play6-Gapps-Remove } elseif ($Zip) { Play6-Gapps-Install } else { Play6-Gapps-Status }
}
function Play6-Gsf {
  $nm = P6-Name
  Check-Tools
  if (-not (Play6-Adb 60)) { Die (P6-NoConn) }
  Play6-Device
  P6-Lumen-Only
  if (-not ((Adb shell pm path com.google.android.gsf) | Out-String).Trim()) {
    Ok (M lumen_os_has_no_google)
    Say (M add_them_bash_lumen_install_2 "$nm")
    return
  }
  P6-Root-Or-Die
  $id = ((Adb shell "sqlite3 /data/data/com.google.android.gsf/databases/gservices.db `"select value from main where name='android_id';`"") | Out-String).Trim()
  if (-not $id) { Die (M no_gsf_id_yet_connect) }
  Write-Host "GSF ID: $id"
  Write-Host (M register_https_www_google_com)
}
# ------------------------------------------------------------------ XGIMI Play 6: Lumen OS and Google services in one pass (-GappsZip FILE)
# See lumen-install.sh, same section: the zip checked first (P6-Gapps-Plan); the write's fastboot session counts the
# image and lumen_gapps together (P6-Room), writes system, then creates or resizes lumen_gapps (P6-Gapps-Add; a
# failure leaves Google out); the first start on the old data, then P6-Gapps-Fill-Step (adb root with the Rooted
# debugging pause, a lumen_gapps still in use turned off with one restart, gapps_fill.sh pre / zip / fill), then
# Play6-Wipe. State: gapps_plan, step_gapps_part, step_gapps_fill.
$script:P6gSha = ""; $script:P6gName = ""; $script:P6gPart = [int64]0; $script:P6gZip = ""
function P6-Plan-Part {  # lumen_gapps bytes of the saved plan ("" without one)
  $sha = State-Get gapps_plan
  if (-not $sha) { return "" }
  return (Gapps-Field (P6-Gapps-Line $sha) "part")
}
function P6-Gapps-Plan {  # -GappsZip, before anything else: the zip, and that the install saved here can take it
  $nm = P6-Name
  if (-not (Test-Path -LiteralPath $GappsZip)) { Die (M no_file "$GappsZip") }
  $script:P6gZip = (Resolve-Path -LiteralPath $GappsZip).Path
  foreach ($f in @("gapps_allow.txt", "gapps_fill.sh", "lumen-gapps.xml")) { if (-not (Test-Path (P6-Gapps-Lib $f))) { Die "internal: lib\play6\$f is missing: re-download the installer of the $nm release" } }
  $zname = Split-Path -Leaf $script:P6gZip
  Say (M checking "$zname")
  $script:P6gSha = Sha256 $script:P6gZip
  $zl = P6-Gapps-Line $script:P6gSha
  if (-not $zl) { Die ((M not_mindthegapps_file_installer_2 "$zname" "$nm" "$($script:P6gSha.Substring(0,16))") + ". " + (M nothing_written)) }
  $script:P6gName = ("$zl" -split " ")[1]; $script:P6gPart = [int64](Gapps-Field $zl "part")
  if ((Sha256 (P6-Gapps-Lf "lumen-gapps.xml")) -ne (Gapps-Field $zl "sysconfig")) { Die "internal: lib\play6\lumen-gapps.xml is not the allow-listed one: re-download the installer" }
  Ok "$($script:P6gName), sha256 $($script:P6gSha.Substring(0,16))..."
  if ((State-Get step_flash) -ne "done") { return }
  $plan = State-Get gapps_plan
  if (State-Get step_wipe) {
    if ((State-Get step_gapps_fill) -ne "done") { Die (M lumen_os_installed_here_without_2) }
  } elseif (-not $plan) {
    Die (M install_started_without_google)
  } elseif ($plan -ne $script:P6gSha) {
    Die (M install_started_another)
  }
}
function P6-Gapps-Add {  # fastboot mode, system written: lumen_gapps for the saved plan; a failure leaves Google out (warned)
  $nm = P6-Name
  $pt = P6-Plan-Part
  $gv = Fb getvar all   # system has its new size now
  $why = "internal: lib\play6\gapps_allow.txt part="
  if ($pt) {
    $part = [int64]$pt; $mb = [int64][math]::Floor($part / 1MB)
    $free = P6-Super-Free $gv; $cur = Gv-Size $gv $P6Gapps; if ($null -eq $cur) { $cur = [int64]0 }
    if (($free + [int64][math]::Ceiling($cur / 1MB) * 1MB) -lt $part) {
      $why = M not_enough_free_space_super_3 "$([math]::Truncate(($free + $cur) / 1MB))" "$mb"
    } elseif ($cur -eq 0) {
      Say (M creating_mb "$P6Gapps" "$mb")
      if (Fb-Do create $P6Gapps $part) { State-Set step_gapps_part done; return }
      $why = M could_not_created_2 "$P6Gapps"
    } elseif ($cur -ne $part) {
      Say (M resizing_mb "$P6Gapps" "$mb")
      if (Fb-Do resize $P6Gapps $part) { State-Set step_gapps_part done; return }
      $why = M could_not_resized "$P6Gapps"
    } else { Ok (M there_mb "$P6Gapps" "$mb"); State-Set step_gapps_part done; return }
  }
  Warn ($why + " " + (M lumen_os_installed_without_google "$nm"))
  State-Set gapps_plan ""
}
function Root-Setting-Wait {  # -GappsZip: Developer options > Rooted debugging is off; $true = the user turned it on, try again
  # (LineageOS adbd asks its adb_root service first: "ADB Root access is disabled by system setting"; never bypassed)
  Write-Host ""
  Write-Host (M root_debugging_off_projector)
  return (Ask (M rooted_debugging_now))
}
function P6-Root-Wait {  # adb root over Wi-Fi; Rooted debugging off: waits for the user; else STOP (the next run continues here)
  while ($true) {
    $rc = P6-Root
    if ($rc -eq 0) { return }
    if ($rc -eq 3) { if (-not (Root-Setting-Wait)) { Die (M turn_rooted_debugging_settings_2 "$(P6-Ne)") }; continue }
    if ($rc -eq 2) { Die (M after_adb_root_projector_did_3 "$(P6-Ne)") }
    Die (M adb_root_not_possible_system_3 "$(P6-Ne)")
  }
}
function P6-Gapps-Fill-Step {  # on the first start (old data): lumen_gapps filled as root; Google left out: plan cleared
  $nm = P6-Name
  $again = M run_same_command_again_continues_2 "$(P6-Ne)"
  if (-not $GappsZip) {
    Say (M install_started_google_services)
    if (-not (Ask (M finish_install_without_google_2))) { Die (M run_same_command_again_gapps_2 "$(P6-Ne)") }
    State-Set gapps_plan ""; return
  }
  if (-not $script:AdbT) { $script:AdbT = State-Get ip }
  if (-not (Wifi-Connect 120)) { Die ((P6-NoConn 120) + " " + (P6-Ne)) }
  P6-Identity
  if ((Prop (P6-LProp)) -cne (P6-LVal)) { Die (M projector_not_run_lumen_os_4 "$nm" "$(P6-Ne)") }
  $v = Prop sys.lumen.gapps
  if (-not $v -or $v -eq "none") {
    Warn (M lumen_os_shows_no_sys "$P6Gapps" "$v")
    State-Set gapps_plan ""; return
  }
  P6-Root-Wait
  if ((Prop sys.lumen.gapps) -like "mounted:*") {
    # Google from an earlier install is in use: the 'off' file, one restart, then the partition is free to format
    Say (M google_services_earlier_install)
    P6-Gapps-Push
    $o = Gapps-Sh off $script:P6gSha
    Adb shell rm -rf $GappsDir | Out-Null
    if (-not $o.StartsWith("OK off")) { Die ((M projector_not_ready) + ": " + ($o -replace "^FAIL ", "") + ". " + (P6-Ne)) }
    Adb reboot | Out-Null
    for ($i = 0; (P6-Alive) -and $i -lt 60; $i += 5) { Start-Sleep 5 }   # until it goes away
    Pt-Adb disconnect $script:AdbT 2>&1 | Out-Null
    P6-Wait-Lumen (P6-Ne)
    P6-Root-Wait
    if ((Prop sys.lumen.gapps) -ne "off") { Die (M projector_did_not_leave_unmounted_2 "$P6Gapps" "$(Prop sys.lumen.gapps)" "$(P6-Ne)") }
  }
  P6-Gapps-Push
  $o = Gapps-Sh pre $script:P6gSha (Get-Item -LiteralPath $script:P6gZip).Length
  if (-not $o.StartsWith("OK pre ")) { Adb shell rm -rf $GappsDir | Out-Null; Die ((M projector_not_ready) + ": " + ($o -replace "^FAIL ", "") + ". " + (P6-Ne)) }
  Say (M copying_projector_over_wi_fi "$($script:P6gName)")
  Adb push $script:P6gZip "$GappsDir/gapps.zip" | Out-Null
  if ($LASTEXITCODE -ne 0) { Adb shell rm -rf $GappsDir | Out-Null; Die ((M adb_push_zip_failed) + $again) }
  Say (M formatting_copying_google_apps "$P6Gapps")
  $o = Gapps-Sh fill $script:P6gSha
  Adb shell rm -rf $GappsDir | Out-Null
  if (-not $o.StartsWith("OK fill ")) { Die ((M google_services_were_not_added) + ": " + ($o -replace "^FAIL ", "") + ". " + $again) }
  Ok "${P6Gapps}: $($o.Substring(8)) $(M of) $($script:P6gName)"
  State-Set gapps $script:P6gName
  State-Set step_gapps_fill done
}

# ------------------------------------------------------------------ main
$script:Image = $Image; $script:Serial = $Serial; $script:SerialFromState = $false
if ($Ip) {
  if ($Ip -notmatch '^[A-Za-z0-9._-]+(:[0-9]+)?$') { Die (M ip_not_address_example_ip "$Ip") }
  $script:AdbT = if ($Ip -match ":") { $Ip } else { "${Ip}:5555" }
}
if ($Command -eq "status") {   # the saved progress only: no projector needed
  $s = Join-Path $script:SD "state"
  if (Test-Path -LiteralPath $s) { Write-Host "XGIMI Play 6:"; Get-Content -LiteralPath $s | ForEach-Object { "  $_" } }
  else { Write-Host (M no_saved_progress) }
  exit 0
}
if ($Command -eq "reset") {
  # -Device play6: only its folder, also when an installer of 2026 kept the progress of another projector beside it
  Remove-Item -Recurse -Force $(if ($Device) { $script:SD } else { $StateDir }) -ErrorAction SilentlyContinue
  Write-Host (M progress_forgotten)
  exit 0
}
if ($GappsZip) {   # one pass, one wipe: the full install only
  if ($Command) { Die (M gapps_zip_belongs_full_install) }
  if ($KeepData) { Die (M gapps_zip_installs_one_data) }
}
Load-Projector
if (-not $script:Serial) { $script:Serial = State-Get serial; if ($script:Serial) { $script:SerialFromState = $true } }
$steps = @{ all = { Play6-All }; check = { Play6-Check }; backup = { Cmd-Backup }; flash = { Play6-Flash }; verify = { Play6-Verify 60 }
            gapps = { Play6-Gapps }; gsf = { Play6-Gsf }; stick = { Stick-Check } }
$cmd = if ($Command) { $Command } else { "all" }
if (-not $steps.ContainsKey($cmd)) { Get-Content $PSCommandPath -TotalCount 14 | Select-Object -Skip 1; exit 2 }   # the usage lines above
if ($cmd -ne "stick") { Pt-Setup }
& $steps[$cmd]
Pt-Cleanup
