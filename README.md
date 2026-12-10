# Siemens CPU analyzer

Siemens PLC CPU analyzer is a root memory area analyzer, reader, and recorder with a standalone desktop GUI. It combines a Java core for Siemens S7CommPlus V3 communication (along with encryption digest calculation needed since Tia 17) with an Electron/React interface for browsing PLC data, selecting signals, and monitoring values and graphs. Although slightly dangerous, it is also able to set signals to PLC if needed.

Run the packaged Windows application for an integrated GUI and core, or run only the Java core and connect your own client through WebSocket. PLC compatibility and available data depend on the CPU, firmware, access settings, and supported protocol features.

![PLC analyzer preview](electron/preview.png)

### Tested on
- S7-1500 (1515-2 PN, compiled in Tia 19)
- S7-1500 (1517-3 PN/DP, compiled in Tia 21)

## Features

- PLC sessions and address-book discovery, including nested DB structures and symbolic LID paths.
- Signal groups, live values, graphs, and recording-session metadata.
- Writes for supported scalar datatypes.
- Session and observing-list hashes for client-side caching.
- Compressed session snapshots and separate live-value broadcasts.
- Standalone Windows installer and portable ZIP, including the Java core and runtime.

Recording can be toggled through the WebSocket `record-session` command. Recording history is available through the HTTP API below; sample export is not yet exposed.

## Running the standalone GUI

Install `PLC-analyzer-<version>-x64.exe`, or extract the entire portable ZIP and run `PLC analyzer.exe`. End users do not need Node.js, Maven, or a separate Java installation.

The GUI connects to an existing local core when available; otherwise it starts the bundled core. Closing the GUI stops only the core process that it started.

Optional launch arguments:

| Argument | Behavior |
| --- | --- |
| `--remote` | Connect to `ws://127.0.0.1:9000/ws` without starting a core. |
| `--endpoint=ws://host:9000/ws` | Connect to the specified core; implies remote mode. |
| `--user-data=C:/path/to/profile` | Use a separate configuration and GUI cache directory. |

The default profile is normally `%APPDATA%/iba-electron`. Its `application.properties` is copied from the bundle on first launch; core logs are in `logs/core.log`. PLC keys are external files under the packaged application's `resources/keys` directory.

## Running only the core

Build the core using the instructions below. From the repository root, run:

```powershell
$env:PROPERTIES = (Resolve-Path .\resources\application.properties).Path
java -jar .\electron\resources\core\iba-core.jar
```

The `PROPERTIES` environment variable selects an external configuration file. If unset, the core loads its bundled `application.properties`. The WebSocket listener is configured with:

```properties
ws-port=9000
```

The endpoint is `ws://localhost:9000/ws`; the server binds to all network interfaces. The current handler has no authentication, and write commands can modify PLC values, so expose it only to trusted clients. Keep the external `resources/keys` tree accessible relative to the core's working directory.

## PostgreSQL connection and saved data

PostgreSQL persistence is optional. To enable it, create a database owned by your application role. The examples below use `app_user` and `YOUR_DATABASE_PASSWORD` as placeholders; replace them with your own credentials. Run this as a PostgreSQL administrator, assuming your login role already exists:

```sql
CREATE DATABASE iba OWNER app_user;
```

Add these settings to the configuration file used by the running core:

```properties
ws-port=9000
db-server=localhost:5432
db-database=iba
db-user=app_user
db-password=YOUR_DATABASE_PASSWORD
```

`db-server` accepts a hostname or IP with an optional port, not a JDBC URL. The role must be able to connect and create tables in the database's active schema. The core creates and migrates its tables automatically. If the database is missing, it attempts creation through the `postgres` database; this requires `CREATEDB` permission. Creating it explicitly as above avoids that requirement.

For **core-only operation**, set `PROPERTIES` to the configuration file's absolute path before starting Java. For the **desktop application**, edit the existing profile's `application.properties` (normally `%APPDATA%/iba-electron/application.properties`), then restart the core. Editing the bundled template does not overwrite an existing profile. If the GUI reused an already running core, configure and restart that process. Keep database passwords out of committed configuration files and distributed installers.

Omit `db-server` to leave PostgreSQL persistence disabled. Connection and persistence failures are logged by the core.

### What is saved currently

| Table | Contents | When it is written |
| --- | --- | --- |
| `sessions` | One row per PLC IP: `sessionIp`, `sessionHash`, Java-serialized `bytePayload`, and `lastUpdateTime`. The snapshot contains session metadata, DB definitions, observing selection, and recording-session metadata. | Inserted when an IP is first encountered. Updated alongside a newly saved completed discovery snapshot. |
| `session_discovery` | One row per PLC IP: `sessionIp`, `sessionHash`, gzip-compressed Java-serialized `rootObject` in `gzipPayload`, and `lastUpdateTime`. | After discovery finishes and the address book is compiled, if no discovery row exists or the schema hash changed. |

The worker checks five seconds after startup, then waits five seconds after each check completes. Unchanged discovery hashes skip large payload writes. Saving a completed discovery updates both tables in one transaction. `lastUpdateTime` is a PostgreSQL timestamp with time zone reflecting the database save, not the most recent PLC sample; legacy session rows may have a null timestamp.

On startup, the core restores stored sessions and matching discovery data. Live connections and threads are recreated, connection status is reset, and the address lookup is rebuilt. Saved recording state is restored from `recording_sessions` when available. The payloads are Java object snapshots, not JSON, and compatibility depends on the serialized Java classes.

Historical recording uses separate `recordings`, `recording_signals`, and `samples` tables. While recording is enabled, a background writer flushes samples every second or when 1,000 samples accumulate. Each start creates a new recording UUID while preserving observing selections. `delete-session` removes the live session and its snapshots but retains recording history. Uncommitted samples remain memory-only.

## HTTP API

HTTP and WebSocket share the Jetty listener configured by `ws-port` (default `9000`). WebSocket upgrades use `/ws`; HTTP API requests are routed separately under `/api/*` by `ApiServlet`.

The API is currently accessible to network clients without authentication, on all interfaces (`0.0.0.0`). No clientUUID or WebSocket connection is required. Cross-origin browser access is not configured; use the same origin or a reverse proxy for browser clients.

### POST /api/traceSignal

Accepts a single signal request:

```json
{"plc_signal":{"ip":"10.9.250.88","db":216,"type":"BOOL","offset":0,"bit":0,"name":"exitTestState"}}
```

Currently returns HTTP 200 with `{"trace":false}` as a placeholder. No PLC read is performed. A missing or non-object `plc_signal`, or malformed JSON, returns HTTP 400.

### GET /api/getSessionList

Returns recorded-session history, not the list of currently connected PLC sessions.

- `GET http://localhost:9000/api/getSessionList`: all recordings, newest first.
- `GET http://localhost:9000/api/getSessionList?ip=10.9.250.90`: recordings for one PLC IP, including removed live sessions.

Replace localhost with the core server's hostname or IP when accessing over the network. The response is a JSON array:

```json
[
  {
    "recordingId": "8bd74335-5625-4e9c-b8b3-1c1398921ba1",
    "ip": "10.9.250.90",
    "startedAt": 1790078400000,
    "endedAt": null,
    "sampleCount": 12345,
    "signals": []
  }
]
```

Each recording includes a `signals` array with the signal metadata from `getSignalList` (identifier, recordingId, memAddress, definition, minValue, maxValue). It is empty when the recording has no stored signals. Raw samples are not included.

Times are Unix epoch milliseconds. endedAt is null for an active recording. sampleCount counts committed individual signal readings, not read cycles. Results come from the bulk writer's in-memory history cache, refreshed after write passes (normally around one second); they may lag pending samples. An empty list is returned when no matching history is loaded, including before the initial database refresh or when recording persistence is not configured.

An explicitly empty ip returns HTTP 400, an unknown API path returns HTTP 404, and an uninitialized session manager returns HTTP 503. These errors have the JSON shape `{"error":"message"}`. Responses disable HTTP caching. This endpoint currently has no pagination and does not return sample values.

### GET /api/getSignalList

Returns one signal per memory address for a recording, including all committed raw readings:

`GET http://localhost:9000/api/getSignalList?recordingId=<recording UUID>`

Each array entry contains `identifier` (`<recording UUID>-<memAddress>`), `recordingId`, `memAddress`, `definition`, `minValue`, `maxValue`, and `rawData`. The definition includes the signal name, type, address, offset, relation ID, LID, RID, StdO, and controller-area flag. Unknown recordings return an empty array. Missing or malformed recordingId returns HTTP 400; unavailable recording storage returns HTTP 503.

`rawData` is an array of `{ "timestamp": 1790078400000, "timestampNs": "1790078400000000000", "value": 12.5 }` objects, sorted oldest first. `timestamp` is Unix epoch milliseconds; `timestampNs` is an exact decimal string to avoid JavaScript integer precision loss. Values are JSON numbers, strings, or null; BOOL readings use numeric 1/0 in integer_value. Startup converts existing bool_value readings and removes that column; nonfinite floating-point values are strings. Signals without samples have `rawData: []`. Unknown recordings return `[]`. This endpoint returns the entire recording without pagination, so long recordings can produce large responses and high memory usage. The `getSessionList` endpoint still returns metadata only.

Signal definitions are queued when observing selections change and when recording starts or is restored. They are persisted by the background writer even before the first sample. Removed signals remain in the recording's historical list. Starting a new recording creates separate signal entities and ranges. Raw samples reference these entities through the existing numeric signal_id foreign key; the public identifier is derived from their unique recording UUID and memory address.

Min/max is updated once per signal per bulk batch, in the same transaction as the samples. Numeric values retain numeric ranges, BOOL uses 0/1, and text or nonfinite values do not contribute. Bounds remain null until an eligible sample is committed. Existing samples are preserved but are not scanned to backfill historical min/max; ranges begin with writes made after this change. Startup schema initialization adds the two nullable range columns to recording_signals.

## Core WebSocket API

Messages are JSON text frames. Every client command requires a non-empty `identifier` and `clientUUID`. Generate a stable UUID for your client connection. The `iba-*` protocol names remain unchanged despite the application rename.

Most commands place their arguments in `data`. **`request-data` instead uses top-level `type` and `ip`.** Send `data` as a JSON object; there is no need to stringify it again.

### Client commands

| Identifier | Arguments | Behavior |
| --- | --- | --- |
| `iba-connect` | `data.currentSchema`: signed 32-bit integer | Compare the client's cached aggregate schema with the current core state. Use `0` when none is cached. No immediate acknowledgment is sent. |
| `iba-address-book` | `data.ip` | Open a PLC session and start discovery. Replaces an existing session for that IP. |
| `iba-refresh-session` | `data.ip` | Reset the existing PLC connection state to trigger reconnection. |
| `peek-item` | `data.ip`, `data.DBValue` | Store the latest peek selection on the session. Does not issue a PLC read or send a response yet. |
| `iba-observe-upload` | `data.ip`, `data.group.objects` | Replace the session's observed signal selection. Each object must contain a `value` holding a discovered DBValue. |
| `iba-update-value` | `data.ip`, `data.DBValue`, `data.value` | Queue a scalar write. `value` must be a string; the DBValue type determines parsing. |
| `iba-subscribe` | `data.sessionUUID` | Store subscription metadata on the socket. Currently does **not** filter broadcasts. |
| `request-data` | Top-level `ip`, `type`: `session` or `observing` | Return a session snapshot or observing list to the requesting socket. |

Connect and discover a PLC:

```json
{"identifier":"iba-connect","clientUUID":"0b9746de-c0d1-450b-857a-b8ccb7b7abd7","data":{"currentSchema":0}}
```

```json
{"identifier":"iba-address-book","clientUUID":"0b9746de-c0d1-450b-857a-b8ccb7b7abd7","data":{"ip":"10.9.250.90"}}
```

Request its session after discovery:

```json
{"identifier":"request-data","clientUUID":"0b9746de-c0d1-450b-857a-b8ccb7b7abd7","type":"session","ip":"10.9.250.90"}
```

Upload observed signals using the full DBValue objects returned by discovery:

```javascript
socket.send(JSON.stringify({
  identifier: 'iba-observe-upload',
  clientUUID,
  data: {
    ip: '10.9.250.90',
    group: { id: 'group-1', title: 'Selected signals', objects: [{ value: discoveredDBValue }] }
  }
}));
```

Only select members with `readable: true`. A member can have a LID and still be ineligible for DB reads. Sending an empty `objects` array clears the selection. The observed selection belongs to the PLC session, not to an individual WebSocket client.

Write a value using its discovered address and type:

```javascript
socket.send(JSON.stringify({
  identifier: 'iba-update-value',
  clientUUID,
  data: { ip: '10.9.250.90', DBValue: discoveredDBValue, value: '888' }
}));
```

BOOL accepts `"true"` or `"false"`; supported integer types accept decimal integer strings; REAL accepts decimal strings such as `"888.88"`. Invalid, out-of-range, or unsupported values are rejected. Reuse the discovered `relationId`, complete `lid` array, and type rather than deriving them from a displayed DB offset.

Command failures are currently logged by the core; there is no standardized error response or write-completion acknowledgment. Observe subsequent PLC values to confirm a write.

### Server messages

| Identifier | Payload and timing |
| --- | --- |
| `current-state` | Broadcast approximately every second. `data.sessionManagerhash` is the aggregate integer hash; `data.sessions` maps PLC IPs to `sessionHash`, `connectionState`, and `connected`; `data.observing` maps IPs to observing hashes. |
| `actual-values` | Scheduled every 10 ms for sessions with values. `data.ip` identifies the PLC; `data.actualValues` maps address keys to `{ memAddress, value, lastUpdateTime }`. Timestamps are Unix milliseconds. This is a broadcast schedule, not a guaranteed PLC sampling rate. |
| `request-data` | Direct response with `dataType`, `ip`, `clientUUID`, and `data`. Session data is compressed; observing data is an ordinary JSON list. |

Broadcasts currently go to all connected sockets. Live-value payloads contain the current available values, not exclusively changes. Clients should filter by PLC IP and use timestamps as needed.

A session response has this envelope:

```json
{
  "identifier": "request-data",
  "type": "request-data",
  "dataType": "session",
  "ip": "10.9.250.90",
  "clientUUID": "0b9746de-c0d1-450b-857a-b8ccb7b7abd7",
  "encoding": "gzip-base64",
  "data": "<Base64-encoded gzip bytes>"
}
```

Decode in this order: **Base64 → gzip decompression → UTF-8 → JSON**. For example, with the GUI's existing `pako` dependency:

```javascript
import { ungzip } from 'pako';

const bytes = Uint8Array.from(atob(message.data), character => character.charCodeAt(0));
const session = JSON.parse(ungzip(bytes, { to: 'string' }));
```

The decoded session includes `dbList`, `schemaHash`, `observingList`, `observingHash`, connection status, and `recordingSession`. Cache definitions per PLC IP and fetch them when `sessionHash` changes. Fetch `type: "observing"` when the corresponding observing hash changes. A newly connected client can discover existing sessions from `current-state` and request their snapshots.

## How to build

### Prerequisites on Windows

- Node.js 24+ and npm.
- A full JDK 21+ with `javac.exe` and `jlink.exe`.
- Maven 3.9+ with its `bin` directory on `Path`.
- `JAVA_HOME` pointing to the JDK root, without quotes or a trailing `\bin`.

Open a new PowerShell after changing Windows environment variables, then verify:

```powershell
node --version
npm.cmd --version
mvn.cmd -v
$env:JAVA_HOME
Test-Path "$env:JAVA_HOME\bin\javac.exe"
Test-Path "$env:JAVA_HOME\bin\jlink.exe"
```

Both path checks must return `True`. Use `npm.cmd` to avoid PowerShell blocking `npm.ps1` under a restrictive execution policy. Stop and resolve errors before continuing to the next build step.

### Build the core and desktop application

From the repository root:

```powershell
cd electron
npm.cmd ci
powershell -ExecutionPolicy Bypass -File scripts/prepare-core.ps1 -CorePath ..
npm.cmd run build
npm.cmd start
```

The preparation script builds a temporary copy of the Java source, disables binary resource filtering in that copy, and bundles the dependency JAR, configuration, PLC keys, and a Java runtime. The Maven entry point is `djera.control.Main`.

For a core-only build, run the preparation script without the npm steps. Its runnable JAR is `electron/resources/core/iba-core.jar`. If Maven is not on `Path`, pass `-Maven "C:\path\to\maven\bin\mvn.cmd"`. Optional script arguments also include `-MavenRepository` and `-RuntimePath`.

### Increase the version and package Windows releases

From `electron`:

```powershell
# Run once per release: e.g. 1.0.3 becomes 1.0.4.
npm.cmd version patch --no-git-tag-version

# Rebuild the backend so the release contains current Java changes.
powershell -ExecutionPolicy Bypass -File scripts/prepare-core.ps1 -CorePath ..

npm.cmd test
npm.cmd run package:win
```

Use `npm.cmd version 1.1.0 --no-git-tag-version` instead for an explicit version. The command updates `package.json` and `package-lock.json`; commit both files. It does not change the Java Maven artifact version.

Packaging builds the renderer and produces:

- `electron/release/PLC-analyzer-<version>-x64.exe` — Windows installer.
- `electron/release/PLC-analyzer-<version>-x64.zip` — portable distribution.
- `electron/release/win-unpacked/PLC analyzer.exe` — unpacked application.

The installer is currently unsigned. Existing release files are not rebuilt simply by changing the version.

Additional checks, from `electron` after preparing the core and building the UI:

```powershell
node --test tests/core-lifecycle.test.cjs
npm.cmd run test:ui
# After packaging:
node tests/packaged-start.cjs
```

### Sync changes from the original React UI

```powershell
npm.cmd run sync:iba -- C:/path/to/frontend/src/app/containers/IBA
npm.cmd run build
npm.cmd run test:ui
npm.cmd run package:win
```

The sync replaces the copied UI under `electron/src/iba`, applies the desktop adapters and PLC analyzer heading, and records source hashes. Make shared UI changes in the original frontend before syncing.

## JavaScript ladder renderer API

Root DB and direct structure peeks can return different wire formats. Optimized whole-DB blob item 5 uses little-endian numeric values and the detected DB prefix. A direct typed-structure response with format flag 2 uses big-endian numbers and the reported offset table relative to the selected structure, with no whole-DB prefix. The decoder retains this distinction; DB63 root/mirror full-response fixtures verify identical results for all thirteen mirror fields. Both frontends receive the decoded values through the existing reading stream.

Refused variable reads retain the PLC's return code instead of decoding diagnostic bytes as values. Peek shows an inline error on the selected object in Electron and Universal IBA, and the backend logs the same message; the captured `Invalid meta type` rejection is reported with code `0x20278000009A0013`. Pending API reads receive that failure and the connection remains usable. Array requests remain unchanged, with no automatic element batching or retries.

Confirmed optimized values use compact debug offset strings such as `ODB123.DBD448` (REAL/DWORD-sized value) or `ODB123.DBX736` (BOOL). `O` denotes optimized and the final decimal number is a bit offset from the DB's packed-data origin, excluding transport/payload prefixes. Nested member labels accumulate parent reported offsets. These strings are not PLC absolute addresses. LID-based `memAddress` identifiers remain unchanged. Program symbols bind by exact qualified DB/member name and type before offset fallback, avoiding collisions between packed and source offset coordinate systems.

For optimized whole-DB reads, reported offsets may be relative to the data after a packed prefix. For instance DBs, the decoder verifies the four-byte little-endian type word against the response envelope's FB type RID before shifting a zero-origin offset table by four bytes. Known field ranges must fit after that header; packed-only timer placeholders do not describe byte ranges. This detection uses type metadata rather than DB names or numbers. Other formats retain the eight-byte prefix detection based on a complete fixed-width table and its extent, including trailing alignment padding. Both inspection and value decoding use the same calculation, exposed as `packedInspection.packedDataOffset`. Existing tables that already account for their prefix, headerless payloads, nested blobs, and standard layouts are not shifted. Decoded values reach both frontends through the existing actual-values stream; no frontend byte-offset correction is applied. Regression tests cover the full XC_STATISTICS response, unrelated FB type IDs, and the existing DB123/DB63 eight-byte formats.

DB JSON exports include `optimized`, initialized while building the address book from the DB actual-value envelope already included in the discovery response (attribute 2550). Standard data in section 3 selects `false`; otherwise variable data beyond the four-byte header in section 5 selects `true`. Retained data in section 4 together with the section 5 type header also identifies an optimized DB, including retained-only blocks. A header alone leaves the layout unknown (`null`); section 4 without a section 5 header retains the older standard fallback. No Peek or extra PLC read is needed. The flag is propagated to the indexed DB root, member addresses and program bindings before publication, and included in the schema hash so frontend caches refresh. Fresh discovery takes precedence over older packed inspections. Peek preserves a known layout and never rebuilds program bindings or the signal-writer index; changed DB definitions require rereading the address book. A packed inspection can still supply a layout when discovery left it unknown. Nested-structure/scalar reads and offset differences alone do not classify a DB.

DB members preserve effective `retained` metadata from `@Remanence`, inherited through arrays and structures with explicit child overrides. Optimized whole-DB decoding reads retained members from section 4 and volatile members from section 5, using each section's reported offsets and little-endian values. Prefix detection applies only to volatile members; retained section offsets already start at their data origin. Standard whole-DB reads continue to use section 3 with standard offsets and big-endian values, and direct structure/array reads decode their own payload without section routing. `HW_IO` RID `0x02000095` is mapped to WORD, alongside `HW_SUBMODULE`. The DB97 response fixture covers retained hardware IDs, numeric and BOOL values, the volatile BOOL, and mixed-section Peek/API decoding. Rebuild Java and reread the address book after upgrading to discover the hardware type and populate retention metadata; schema hashes include retention, while observing hashes keep their existing format.

TON/TOF ladder instructions bind to standalone system timer instance DBs by instance DB number (or an exact, unique instance name). Snapshot capture reads those roots as packed structures alongside scalar inputs. Timer readings use `{ "timerValues": { "IN": "false", "PT": "1000", "Q": "true", "ET": "250" }, "lastUpdateTime": 1234 }`, keyed by the timer root's memory address. The renderer uses decoded Q as the current timer output, propagates Q/ET to downstream pins, and retains captured IN/Q and ET/PT without provisional labels. It does not simulate timing history or infer TOF state from elapsed time alone; unavailable instance bindings or packed readings produce UNKNOWN. Rebuild the core and refresh the address book/programs to populate `timerMemAddress` bindings.

Standalone system timer DBs are marked `systemDb: true`. Both the browser IBA frontend and Electron address book hide them by default; enable **Show system structs** to display and inspect them. Ordinary DBs containing nested timers are not classified as system DBs. Schema hashes include this flag so frontend caches refresh after upgrading the core.

IEC_TIMER inspection: library-only timer DBs and timer members show packed-only `IN`, `PT`, `Q`, and `ET` fields. Use the magnifying glass on the timer block to read its packed CPU response. The expanded block shows a `packedInspection` JSON capture with the instance address, timestamp, returned datatype/IDs, and each blob's `byteLength` and `payloadHex`. The DB JSON download includes the raw capture and verified decoding metadata. Individual fields have no fabricated LIDs or offsets and cannot be selected, dragged, or written. The verified decoder reports status `OK` for the observed 24-byte blob with a four-byte little-endian IEC_TIMER type prefix: PT is at blob byte 12, ET at byte 16 (signed milliseconds), and IN/Q are independent bits 1/2 of byte 20. Published layout offsets are relative to the four-byte type prefix, so PT/ET/flags are 8/12/16. Three TON captures verify PT=5000, ET=5000 or 1880, and Q true or false while IN remains true. The Java core and generated frontend renderers use captured Q. Missing or invalid Q remains UNKNOWN regardless of IN; no IN-based fallback is applied. Unsupported payloads retain raw data, report `UNSUPPORTED`, and clear previous readings. Refresh the address book after rebuilding the core to discover timer DBs that were previously omitted.

`POST /api/multiSignalTrace` accepts a non-empty array of signal addresses from one PLC session. Send JSON `{ "ip": "10.9.250.88", "memAddresses": ["00000050-0BC9", "00000052-000E"] }`. `Session.MAX_SIGNAL_REQUESTS = 80` limits each internal PLC read; larger requests are split into sequential batches and return one combined HTTP response after every batch finishes. Duplicate addresses are read once. The response is `{ "ip": "...", "readings": { "address": { "actualValue": "true", "lastUpdateTime": 1794050000000 } }, "errors": [] }`; values are strings decoded according to the PLC address book, including BOOL and REAL. `readings` can be passed directly into `captureSnapshot`.

Native Siemens DTL members (type RID `0x02000043`) are indexed as `DTL` and return `actualValue` as `YYYY-MM-DDTHH:mm:ss.nnnnnnnnn`, for example `2026-11-26T14:30:45.123456789`. The value preserves all nine nanosecond digits and has no timezone suffix because DTL contains calendar fields without a timezone. Single-signal reads and scalar peeks use the same format; standard and optimized packed DB reads also decode DTL members. Invalid dates or unsupported DTL payloads return `UNKNOWN`; multi-trace additionally lists the signal in `errors` while retaining other readings. A custom structure named `display_DTL` is resolved from its declared members; the name alone does not make it a native DTL. Rebuild the Java core and refresh the PLC address book to index previously omitted native DTL members.

Add `?names=true` to resolve qualified DB/member names or global PLC tag names instead of memory addresses:

```json
{
  "ip": "10.9.250.88",
  "memAddresses": ["\"OP_XC\".LUT_Mode", "\"OP_XC\".PC_data_ON"]
}
```

In this mode, `readings` is keyed by the requested names. Unquoted identifiers (`OP_XC.LUT_Mode`), nested members and literal array indices (`"OP_XC".Rows[0].Ready`) are supported. Lookup is case-sensitive, uses existing flat-list entries from the address book, and skips interface organization sections such as `Static`. Aliases of the same member share one physical read. Omitting `names`, or using `names=false`, retains memory-address result keys.

Global tags such as `"h-Waste-ON"` (or unquoted `h-Waste-ON`) resolve directly from the existing input/output/marker-area entries. Unqualified names do not search arbitrary DB members, and ambiguous matches are reported as errors. Names containing extra backslashes before identifier quotes are also accepted; the response retains the exact submitted spelling as its key. Already-valid PLC identifier syntax, including literal backslashes, is preserved.

Unknown, ambiguous, malformed or unreadable entries are omitted from `readings` and listed in `errors`, for example `{ "signal": "missing-address", "error": "Unknown signal: missing-address" }`. Known signals are still acquired and returned with HTTP 200. If every entry fails lookup/validation, the response contains empty `readings` and all errors without starting a PLC read. Structural request errors (such as an empty array) return 400; an unknown PLC session returns 404. Disconnected or failed PLC reads return 503, and timeouts return 504. The HTTP timeout allows 10 seconds per internal batch, and cancellation discards the remaining batches. Each reading retains its own acquisition timestamp; different batches need not belong to the same PLC scan. Poll again after the previous request finishes to avoid accumulating requests.

`GET /api/ladder-renderer` serves a standalone ES module with the same gate execution and SVG rendering logic as the Java core. It does not require a PLC session. Cross-origin module imports are supported.

FC/FB calls in Universal's program diagram open inside the same modal. The header keeps caller history and a **Back to OB1/FB…** button. `POST /api/programCall` accepts `ip` and a `callPath` array containing each caller's `programRelationId`, `networkRefId`, and `elementId`. It returns the called `program` with `instanceContext`, binding its interface members to the selected instance DB's existing symbolic paths. Nested multi-instances retain their enclosing DB and member path. Named constants retain `constantValue` and do not require PLC reads; Temp variables and missing/ambiguous members are not assigned invented memory addresses. Opening a call reads definitions only; capturing a coil acquires fresh values for that bound context through `multiSignalTrace`. Rebuild the core and reload the address book after upgrading so interface-section subparts and their nested DB members are indexed.

```js
import { captureSnapshot, renderSvg } from 'http://localhost:9000/api/ladder-renderer';

const snapshot = captureSnapshot(program, network, writerIds, readings, connected, Date.now());
const svg = renderSvg(program, network, snapshot);
```

`program` and `network` use the application's program graph format. `writerIds` is an array of target element IDs; `readings` maps memory addresses to reading objects (including `actualValue`). The module supplies logic, not PLC data.

After changing `LadderRenderer.java`, run `npm run generate:ladder` in `electron` before rebuilding the Java core. This updates both the frontend module and the classpath resource served by the API. The desktop core preparation script also generates the bundled module automatically.

## Roadmap

Next step is to record raw signals under session uuid so a later analysis is possible. Thinking of implementing it via grafana, TBD. Also need to break down the MULTI VAR SUB correctly, now it is made just to work and it is ugly. Needs DELETE_OBJECT at the end of the root request to cleanup although the CPU doesnt mind the current process. Also haven't looked yet at CREATE OBJECT subscription for variables, need to do the database part first.

## Credits

- [Thomas_v2, Wireshark dissector plugin](https://sourceforge.net/projects/s7commwireshark/) - excellent tool to dissect traffic (observed Tia/IBA communication to get to know how and what to send) - a Wireshark plugin used 
  for dissecting S7-Comm Plus packets.

- [bonk-dev](https://github.com/bonk-dev/HarpoS7) - Absolutely neccessary resource for understanding on how the encryption / challenge works under the hood, the auth was completely ripped from here

- [gijzaler](https://github.com/gijzelaerr/python-snap7) - Once initial requests were setup, I pulled the rest of the missing  requests / multi var get-set parsers from here

- [Cheng Lei, Li Donghong, Ma Liang, The spear to break the security wall of S7CommPlus](https://www.blackhat.com/docs/eu-17/materials/eu-17-Lei-The-Spear-To-Break%20-The-Security-Wall-Of-S7CommPlus-wp.pdf) - a document describing the S7-Comm Plus protocol

- [Eli Biham, Sara Bitan, Aviad Carmel Alon Dankner Uriel Malin Avishal Wool](https://i.blackhat.com/USA-19/Thursday/us-19-Bitan-Rogue7-Rogue-Engineering-Station-Attacks-On-S7-Simatic-PLCs-wp.pdf) - ditto

- [everyone else](http://www.alltheotherepos.com) - a lot of resources were read so if someone is missing, mi scusi

### Local values in ladder backtraces

Backtraces replay relevant local writes in network position and element execution order, preserving the value at each use. Locals provisionally start at FALSE/0 on each capture. Disabled conditional assignments retain their previous value; unknown conditions produce an unknown value unless both outcomes agree. MOVE, arithmetic, INC and DEC are evaluated with the selected numeric type, including integer range checks.

Snapshots include `localInputs`, `indexInputs`, `localValues` and executed `localWrites` with source elements and networks. Indexed symbol names expose their resolved indices; a resolved name alone does not supply a CPU address or reading. Missing external readings, unsupported calls and unavailable timer history remain unknown.

`/api/getMachineData` embeds `localTrace` inside each `programNodes` block definition. It contains final `localValues`, ordered `localWrites`, and `networks[].uses[elementId]` with point-of-use `localInputs` and `indexInputs`. Values use cached readings and provisional FALSE/0 initialization; exporting does not issue fresh PLC reads.

### Packed structures in multiSignalTrace

POST `/api/multiSignalTrace` with `{"ip":"10.9.250.88","memAddresses":["8A0E0063","8A0E0267"]}` to request DB99 and DB615 as two entries. Nested STRUCT/ARRAY entries use their exact catalog `memAddress`, including their LID path. Byte offsets are not LIDs. Scalar and packed entries may be mixed; each internal PLC batch contains at most 80 entries.

Each packed entry in `readings[address]` contains `payloadHex` (uppercase hexadecimal, two characters per byte), `byteLength`, `lastUpdateTime`, and decoded `members` (name, memAddress, type, actualValue, lastUpdateTime). Raw bytes remain unchanged, including any optimized-layout prefix. Member decoding uses the existing packed layout decoder. If decoding fails, raw bytes remain available with `decodingError` and unknown member values; packed-only timer internals are marked as skipped. Whole DB responses select the standard or optimized data section identified by their envelope, avoiding four-byte type headers being mistaken for variable data; nested UDT/ARRAY responses use their direct blob. Scalar responses and the existing special IEC_TIMER response are unchanged.

Typed packed responses honor the transport `Count2Present` bit (`0x0400`) independently of datatype array flags: the first byte count describes one element, and the optional second count supplies the actual payload length. Classic flags `0x0003`/`0x0403` use standard offsets; counted optimized images (`0x0402`) use reported offsets and native little-endian fields. Direct format `0x0002` retains its existing big-endian decoding. Nested array element origins are calculated separately for standard and optimized layouts using CPU type sizes and element alignment. The captured `XC_STATISTICS.previous_boards[0]` fixture covers all 262 fields in its 1046-byte response, including its position and cutlist arrays. Rebuild the Java core and reload the PLC address book after upgrading so existing array members acquire their element offsets.

Native scalar arrays use datatype flag `0x10`, a variable-length element count and individually encoded scalar values. Peek and multi-trace decode these directly into the discovered array children without requiring a packed blob or DB byte offsets. BOOL, byte/word values, signed and unsigned integers, REAL and LREAL use their scalar wire formats; negative INT values retain their sign. The `lamella-lengths-zeroing` response fixture covers 251 REAL elements (`81 7B` count), and tests check following response items, nonzero values and malformed/count-mismatched arrays. A count or datatype mismatch requires rereading the address book. PLC STRING values transported as USINT arrays retain their header-based string decoding.

Machine-data export snapshots session collections under a short lock, then computes block traces and builds the response outside that lock. Address-book readiness polling does not build machine-data exports. Local-trace calculation can still take time for large programs, but does not hold up queued PLC reads.

### Classic timers and negative-edge contacts

Exported `Sd`/`Sf` gates (also `SD`/`SF`) and `NContact` are recognized. SD and SF simulate on-delay and off-delay with encoded S5TIME presets in the Java instruction runtime. Timer-start instructions preserve rung power; their Q is separate timer status. A one-shot ladder backtrace uses a Boolean timer-status reading where available and otherwise leaves timing-dependent Q unknown. It does not advance or reset a CPU timer.

NContact renders as `--|N|--` and emits a pulse for a falling edge with incoming rung power. The Java runtime updates its explicit edge memory. One-shot snapshots do not mistake sampled edge-memory bits or provisional local initialization for a previous PLC scan. Optional `readings[address].previousValue` must represent the immediately preceding scan to resolve an edge; ordinary polling history does not establish this.

Exported `S_Move` gates map to `S_MOVE` string assignment. Copies honor declared or address-book destination capacity (STRING defaults to 254), truncate longer inputs, and retain destination storage when disabled. Local STRING/WSTRING values provisionally start empty. STRING symbol binding includes destination maximum-length metadata.

`Shr`/`SHR` shifts IN right by N bits. Unsigned and bit-string types use zero fill; signed integers use sign extension. Counts at or above the width are clamped to the type width, and 64-bit values retain exact precision. Disabled shifts retain the previous destination.

`Scale` and `SCALE_X` use the shared Java calculation `OUT = VALUE * (MAX - MIN) + MIN`; the frontend calculation is generated from that core. `SrcType` selects REAL/LREAL precision for VALUE, while `DestType` selects MIN/MAX/OUT types. Integer outputs round to nearest with ties to even and are checked against the selected signed/unsigned range. Values outside 0–1 extrapolate without clamping. Missing inputs or enable remain unknown; disabled instructions retain destination storage. Invalid ranges (`MIN >= MAX`), non-finite/subnormal inputs and overflow expose an unknown result with an error and lower ENO, without inventing CPU-specific overflow bytes. Snapshot `dataOutputs.OUT` feeds subsequent local assignments and comparisons. See the [Siemens SCALE_X reference](https://docs.tia.siemens.cloud/r/en-us/v20/lad-s7-1200-s7-1500/conversion-operations-s7-1200-s7-1500/scale_x-scale-s7-1200-s7-1500).

S5 box gates Sd/Sf/Sp use exported S (start), R (reset), TV (preset), TIMER (instance), Q (status), RT and RTBCD pins. These map to explicit input/output directions and power connections; Q flow is separate from start input flow. NContact exports its power input as `pre`, which maps to the contact input.

STL is exported as text and indexed operations in the existing `programNodes` structure. `executionModel=CONTROL_FLOW` requires following conditional edges rather than replaying source order. Unsupported operations/call effects are explicit, and STL output values are not inferred from assumed local zeros. See [the normalization contract](docs/stl-normalization.md) and [dump coverage](reports/stl-instruction-coverage.md).


### Polling request IDs and timings

`multiSignalTrace` echoes a validated `X-Request-ID` (or generates a UUID) and returns
`X-Poll-Timings` as JSON. Durations use a monotonic clock: `server_ms` covers endpoint
processing up to response writing, `queue_ms` covers collector waits including waits
between batches, `plc_read_ms` covers batch activation through response delivery to
Session, `decode_ms` covers value decoding, and `format_ms` covers response preparation.
The PLC duration includes collector/transport work; it is not pure PLC CPU time.
`batches`, `phase` and `outcome` explain partial/failed reads. Start/end logs share the
request ID, including timeouts and asynchronous errors. No live values or freshness
rules are changed. Final socket transfer and servlet/proxy queuing before entry are
outside `server_ms`; compare against the backend HTTP duration, not wall-clock timestamps.
