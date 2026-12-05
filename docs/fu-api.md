# FU HTTP API

`POST /iba/api/fuSnapshot` reads a drive directly, without a PLC session.
Use `/api/fuSnapshot` when the service is hosted at the root rather than `/iba`.

Request (`Content-Type: application/json`):

```json
{
  "ip": "10.10.11.10",
  "profile": "9400-gci",
  "requestId": "fu-status-1",
  "parameters": ["183:0", "168:0"]
}
```

Supported profiles: `9400-gci` and `i550-gci`. The IP is the drive IP.
Omit `parameters` to read the profile's default selection. `requestId` is required.
No WebSocket `identifier` or `data` wrapper is accepted as the request format.

The response contains `ip`, `profile`, and `data`. `data` is the complete snapshot
object also sent in WebSocket `fu-snapshot.data`, including `requestId`, `values`,
raw bytes, timestamps, `ok`, errors and archive metadata. HTTP and WebSocket use
the same capture and archive implementation. Snapshots are saved to the configured
FU archive, including when requested repeatedly for polling.

Invalid requests return HTTP 400. At most two HTTP drive reads run concurrently;
busy requests return HTTP 503. Completed reads return HTTP 200: inspect `data.ok`,
`data.error` and individual entries in `data.values` for read failures.
Wait for each response before polling again.

`GET /iba/api/fuParameters?profile=9400-gci` (or `i550-gci`) returns the current
catalog in the existing WebSocket catalog format: `identifier`, `profile`, `data`.
Each parameter includes `id`, `name`, `address`, `code`, `subcode`, `count` and
`defaultSelected`. Send parameter `id` strings in the snapshot request.
