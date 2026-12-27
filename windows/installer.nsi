; SPDX-License-Identifier: AGPL-3.0-or-later
; Voice Notes for Windows: installs for this user only (no administrator rights needed).
Unicode true
!include "MUI2.nsh"
Name "Voice Notes"
OutFile "${OUT}"
InstallDir "$LOCALAPPDATA\Programs\Voice Notes"
RequestExecutionLevel user
SetCompressor /SOLID lzma
!define UKEY "Software\Microsoft\Windows\CurrentVersion\Uninstall\VoiceNotes"
!define MUI_ICON "${SRC}/resources/app/icon.ico"
!insertmacro MUI_PAGE_LICENSE "${SRC}/LICENSE.txt"
!insertmacro MUI_PAGE_INSTFILES
!define MUI_FINISHPAGE_RUN "$INSTDIR\VoiceNotes.exe"
!insertmacro MUI_PAGE_FINISH
!insertmacro MUI_UNPAGE_CONFIRM
!insertmacro MUI_UNPAGE_INSTFILES
!insertmacro MUI_LANGUAGE "English"
Section
  SetOutPath "$INSTDIR"
  File /r "${SRC}/*"
  WriteUninstaller "$INSTDIR\Uninstall.exe"
  CreateShortcut "$SMPROGRAMS\Voice Notes.lnk" "$INSTDIR\VoiceNotes.exe" "" "$INSTDIR\resources\app\icon.ico"
  CreateShortcut "$DESKTOP\Voice Notes.lnk" "$INSTDIR\VoiceNotes.exe" "" "$INSTDIR\resources\app\icon.ico"
  WriteRegStr HKCU "${UKEY}" "DisplayName" "Voice Notes"
  WriteRegStr HKCU "${UKEY}" "DisplayVersion" "${VERSION}"
  WriteRegStr HKCU "${UKEY}" "UninstallString" '"$INSTDIR\Uninstall.exe"'
SectionEnd
Section "Uninstall"
  Delete "$SMPROGRAMS\Voice Notes.lnk"
  Delete "$DESKTOP\Voice Notes.lnk"
  RMDir /r "$LOCALAPPDATA\Programs\Voice Notes"
  DeleteRegKey HKCU "${UKEY}"
SectionEnd
