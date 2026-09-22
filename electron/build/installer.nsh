!macro customInstall
  DetailPrint "Preparing local PostgreSQL (existing installations are preserved)..."
  ExecWait '"$SYSDIR\WindowsPowerShell\v1.0\powershell.exe" -NoProfile -ExecutionPolicy Bypass -File "$INSTDIR\resources\postgresql\setup-postgresql.ps1" -ConfigPath "$APPDATA\iba-electron\application.properties"' $0
  ${If} $0 == 10
    MessageBox MB_OK|MB_ICONINFORMATION "Existing PostgreSQL or database settings detected. They have been preserved. Configure db-server, db-user, db-password and db-database in $APPDATA\iba-electron\application.properties if needed."
  ${ElseIf} $0 != 0
    MessageBox MB_OK|MB_ICONEXCLAMATION "PLC analyzer was installed, but PostgreSQL setup did not finish (code $0). Run resources\postgresql\setup-postgresql.ps1 again, or configure an existing database. Your recording data has not been removed."
  ${EndIf}
!macroend