# IBA Electron 1.0.2

Windows x64 release, built on 2026-09-18.

- Rebuilt the bundled Java core from revision `fda5f4b2661d4f3d350d9dad50cb4d4bd1f1cd0e`, including current parser and monitoring changes.
- Synchronized the latest universal frontend IBA view; source file hashes are recorded in `react-baseline.json`.
- Includes automatic session groups on selection, subgroup drops, shared subgroup graph scales, and observing hash version 2.
- Added PNG support to the React synchronization and renderer build.
- Bundles Java 21 and the external PLC key tree. No separate Java or Node installation is required.

Artifacts in `release/`:

- `IBA-Electron-1.0.2-x64.exe`: Windows installer.
- `IBA-Electron-1.0.2-x64.zip`: portable application; extract the entire archive.
- `SHA256SUMS-1.0.2.txt`: artifact checksums.

Validation covers core supervisor configuration/protocol tests, bundled core ownership and shutdown, Electron UI workflows with a simulated PLC, and packaged core startup. Java regressions cover enclosing subparts (`CURRENT.Order`), primitive array addresses, and session schema hashes. Tests use isolated application profiles. Live PLC operation and the installer installation/uninstallation flow were not exercised for this release.

The installer remains unsigned, as in the previous release.
