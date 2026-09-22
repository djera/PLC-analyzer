# PLC analyzer 1.0.4

- Synced all 26 IBA frontend source/assets from the local universal frontend, including recording views and raw-reading charts.
- Rebuilt Java core with current recording APIs, Gson 2.14.0, integer BOOL storage, and corrected initialization SQL.
- Allowed the selected core's HTTP(S) API origin in Electron's content security policy.
- Bundled the official signed PostgreSQL 18.6 Windows x64 installer for offline setup.

## Local PostgreSQL setup

The Windows installer runs automatic setup when no PostgreSQL installation or complete database configuration is detected. Windows requests administrator approval for service installation. Setup creates the plc-analyzer-postgresql service, a liba database, and a dedicated nonsuperuser plcanalyzer login with a randomly generated password. It chooses port 5432 or the next unused port and restricts the server to localhost. Only the server and command-line tools are installed.

Credentials are written to the installing user's %APPDATA%/iba-electron/application.properties with restricted permissions. Administrative recovery state is kept in %ProgramData%/PLC analyzer/PostgreSQL/setup.json, accessible only to administrators and SYSTEM. Data resides under that PostgreSQL directory. The app uninstaller does not delete PostgreSQL or its data.

Existing PostgreSQL installations and configured profiles are preserved. Their credentials cannot be inferred; configure the four db-* settings manually when reusing them. PostgreSQL detection uses Windows services and EDB registry entries; unmanaged external instances may require manual configuration. The release configuration templates contain no developer database credentials.

The portable ZIP includes PostgreSQL setup but does not run it automatically. To provision from the extracted application directory:

    powershell -NoProfile -ExecutionPolicy Bypass -File resources/postgresql/setup-postgresql.ps1

The same command can retry a failed setup. If Windows administrator approval is declined, the application remains installed but database recording requires setup or an existing configured database.

## Build

Run scripts/prepare-core.ps1, then npm run package:win. PostgreSQL preparation verifies the pinned SHA-256 and publisher signature. Package outputs are release/PLC-analyzer-1.0.4-x64.exe and release/PLC-analyzer-1.0.4-x64.zip.

Java and renderer builds completed. Automated tests and a live PostgreSQL installation were not run. Manually verify a clean Windows installation (including UAC), an existing PostgreSQL installation, and recording/chart retrieval before deployment.
