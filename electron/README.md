# PLC analyzer

The existing IBA React view in a standalone Windows x64 application. The enclosing web application's sidebar/header and Redux connection are omitted. The IBA view's own monitoring panels, sessions and groups remain intact.

## Run

- Installer: release/PLC-analyzer-1.0.9-x64.exe
- Portable distribution: release/PLC-analyzer-1.0.9-x64.zip
- Unpacked application: release/win-unpacked/PLC analyzer.exe

The installer and ZIP include Electron, the Java runtime, and the Java core. Users do not need Node, Java, a browser server, or development tools. Extract the entire ZIP before running; do not distribute its executable by itself.

The executable always opens the UI. It connects to an existing local IBA core if available; otherwise it starts its bundled core. Closing the window stops only a core process it started. Existing headless usage remains unchanged.

On first launch, application.properties is copied from the bundled core into Electron's user-data directory (normally %APPDATA%/iba-electron). Set `ws-server=localhost` and `ws-port=9000` there for the default local backend, or set `ws-server` to another backend's hostname or IP address. Remote hosts are connected directly without starting a local Java core. Localhost and IPv4 loopback hosts reuse an existing backend or start the bundled core. Use a host only for `ws-server`; use `--endpoint` for a complete `ws://` or `wss://` URL. Restart Electron after editing the settings; existing user configuration is preserved, and a missing `ws-server` defaults to localhost. Core logs are under logs/core.log in the same directory. React's IndexedDB session/group cache is also kept in this Electron profile, independently of your browser's cache.

When using a remote backend, configure its database credentials on the remote core. The desktop's `db-*` settings apply only to a core it starts locally.
The `localhost` setting follows normal system IPv4/IPv6 resolution. Only the local cache key is mapped to the previous `127.0.0.1` key, preserving cached sessions and groups without changing the network destination.

Arguments:

- --remote: use the configured ws-server and ws-port without starting a core.
- --endpoint=ws://host:9000/ws: override the configured backend; implies remote mode.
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

## Java core obfuscation

`scripts/prepare-core.ps1` now obfuscates the Java core with ProGuard 7.10.0 before copying it to `resources/core/iba-core.jar`. ProGuard is a build-only download, pinned by its official release SHA-256. A full JDK is required. Regular Maven builds remain unobfuscated for development.

The rules in `build/proguard-core.pro` rename application implementation classes/methods. Shrinking and optimization are disabled. Persisted class names, fields, enum constants, reflective JSON properties, callback methods and serialization signatures are preserved, including conservative rules for models without explicit serialVersionUID. Third-party class bytes, service descriptors, resources, and multi-release dependency entries are copied unchanged. Package names remain stable for package-relative resource loading.

To obfuscate an existing unobfuscated core without recompiling it, from `electron`:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/obfuscate-core.ps1 -InputJar resources/core/iba-core.jar -OutputJar resources/core/iba-core.jar -JavaHome $env:JAVA_HOME
```

Already-obfuscated input is rejected. Each run keeps `mapping.txt`, diagnostics, and `artifact-sha256.txt` under its own `tools/obfuscation-*/` directory. Archive that directory privately alongside the release: mappings are needed to decode stack traces and must not be shipped. The installer only includes the resulting core JAR and configuration, not these build files. Obfuscation raises the effort of reverse engineering; it does not encrypt the implementation.

After changing the obfuscation rules, manually verify restoring an existing saved session, PLC discovery/read/write, recording, and HTTP/WebSocket JSON responses. Repackage the installer to distribute an updated core; existing release EXEs/ZIPs are not changed by core preparation.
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


