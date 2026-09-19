# Web status publication

`Line` collects `@WSMAnnotation` fields into a fresh `WebStatusMap` at a 100 ms publication interval, after rebuilding the DB display values. `WebStatusSnapshot` detaches these values into immutable maps, lists and scalar values. `WsComm.setWsMap` only publishes that finished snapshot through a volatile reference. The slower WebSocket loop reads the reference once and serializes/compresses it without acquiring the acquisition lock. Intermediate snapshots may be skipped; there is no snapshot queue.

The annotation field metadata is cached. The collector replaces existing entries, so replacing an annotated object is visible on the next publication.

## Ownership rules

- Ordinary annotated values must be stable while the owner builds a snapshot. The snapshot builder does not make a concurrent deep copy of arbitrary mutable objects safe.
- Override `WebStatusUpdater.readWebStatusField` for shared registries. `SessionManager` copies its session registry under its existing lock, then releases that lock before any recursive copying or serialization.
- Concurrently owned objects implement `WebStatusSnapshotProvider`. Its return value must be detached and immutable. `Session` captures metadata and completed list references under a short lock, then copies the lists outside that lock.
- Session DB lists and observing lists are built before assignment and replaced as a whole. Do not mutate their DBValue elements or children after assigning them. Strings and other immutable scalar values are safely shared.
- PLC actual readings use concurrent map entries with immutable value/timestamp pairs, so the display builder can read them while the PLC worker publishes replacements. Different signals may represent different acquisition timestamps; this is not an atomic PLC-wide sample.
- Snapshot copying still costs producer time, but occurs at publication frequency. JSON generation, path exclusions, hashing, gzip and network operations run in `WsComm`.

The wire shape remains `map.sessions[IP]`, with the same session, database and DBValue fields. Runtime-only fields are not included. The path exclusion list still applies when serializing the snapshot.

`WebStatusSnapshotSmokeTest.java` covers nested isolation, immutable containers, annotation replacement, path exclusions, nonblocking publication while the old locks are held, and fast publication alongside slower serialization. `PathExcludingJsonTest.java` covers the exclusion rules. Compile against the project's Java 8 API level and its existing dependencies; tests do not connect to a PLC or WebSocket server.
