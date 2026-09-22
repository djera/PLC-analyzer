# PLC analyzer

The existing IBA React view in a standalone Windows x64 application. The enclosing web application's sidebar/header and Redux connection are omitted. The IBA view's own monitoring panels, sessions and groups remain intact.

## Run

- Installer: release/PLC-analyzer-1.0.5-x64.exe
- Portable distribution: release/PLC-analyzer-1.0.5-x64.zip
- Unpacked application: release/win-unpacked/PLC analyzer.exe

The installer and ZIP include Electron, the Java runtime, and the Java core. Users do not need Node, Java, a browser server, or development tools. Extract the entire ZIP before running; do not distribute its executable by itself.

The executable always opens the UI. It connects to an existing local IBA core if available; otherwise it starts its bundled core. Closing the window stops only a core process it started. Existing headless usage remains unchanged.

On first launch, application.properties is copied from the bundled core into Electron's user-data directory (normally %APPDATA%/iba-electron). Edit that copy to change ws-port. Core logs are under logs/core.log in the same directory. React's IndexedDB session/group cache is also kept in this Electron profile, independently of your browser's cache.

Arguments:

- --remote: connect to ws://127.0.0.1:9000/ws without starting a core.
- --endpoint=ws://host:9000/ws: use a remote/existing core; implies remote mode.
- --user-data=C:/path/to/profile: use a separate configuration/cache directory.

The Windows installer is unsigned; signing can be added when a distribution certificate is available.

## PostgreSQL

Version 1.0.4 bundles automatic local PostgreSQL setup in the Windows installer. Existing installations and configured profiles are preserved. See [release notes](RELEASE-1.0.4.md) for setup, credentials, recovery and portable usage.

## Develop / rebuild

Use Node 24+, npm, a full JDK 21+, and Maven 3.9+. Set JAVA_HOME to the JDK.

    npm ci
    powershell -ExecutionPolicy Bypass -File scripts/prepare-core.ps1 -CorePath ..
    npm run build
    npm start

prepare-core.ps1 builds a temporary copy of the core and bundles a Java runtime. It does not change the original core. Binary resource filtering is disabled only in that build copy. Optional parameters: -Maven <mvn.cmd>, -MavenRepository <cache>, -RuntimePath <existing compatible runtime>.

    npm test
    node --test tests/core-lifecycle.test.cjs
    npm run test:ui
    npm run package:win
    node tests/packaged-start.cjs

Packaging generates an NSIS installer, a portable ZIP, and win-unpacked/. Run the UI test against the packaged executable by setting IBA_TEST_EXE to its absolute path before running npm run test:ui. UI tests use a local simulated PLC and isolated temporary profiles; no real device writes occur.

## Sync future React changes

    npm run sync:iba -- C:/path/to/frontend/src/app/containers/IBA
    npm run build
    npm run test:ui
    npm run package:win

The sync script copies all IBA JavaScript, CSS, SVG and PNG files, then applies two small desktop adaptations: remove the unused outer-app imports/Redux wrapper, and obtain the WebSocket endpoint from Electron's read-only preload value. It records source hashes in react-baseline.json and fails if the expected adapter points change.

Edit the original React UI first, then sync. Avoid independent edits to src/iba because a sync replaces those copies. Electron-specific code lives in electron/, scripts/, and src/main.jsx.

## Verification

- Configuration, protocol probe, remote-mode and core ownership tests.
- Real bundled-core startup, existing-core reuse, and owned-core shutdown.
- React rendered in Electron with simulated readings, value write validation/payloads, hidden unreadable selection, session refresh, gzip/base64 session responses, graph pause/resume, markers, and subgroup drag/drop.
- Renderer has no Node access; context isolation and sandbox are enabled.
- Packaged executable tested with its bundled Java core.

Live PLC operation and sustained production workloads still need testing on your system.


## External PLC keys

The complete key tree is shipped as ordinary files in resources/keys next to PLC analyzer.exe. It is outside app.asar and outside the JAR. Add new keys in the appropriate subfolder there; no rebuild is needed. Keep your added keys backed up when replacing or reinstalling a distribution.

Version 1.0.1 also launches the legacy Java core with the Java 21 java.util compatibility option required for session UUID snapshots. The packaged core was verified against PLC 10.9.250.88 and returned 11 databases.


