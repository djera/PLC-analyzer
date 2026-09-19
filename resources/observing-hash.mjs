/** Matches SessionSchemaHash.calculateObserving (iba-observing-v1).
 * Pass observingList, or group.objects.map(item => item.value), in the same order.
 * Uses Web Crypto (HTTPS/localhost browsers or Node). Returns lowercase SHA-256 hex.
 * Missing properties use DBValue's Java defaults; explicit null stays null.
 * For 64-bit IDs beyond Number.MAX_SAFE_INTEGER, supply a decimal string or bigint.
 */
export async function calculateObservingHash(values, subtle = globalThis.crypto?.subtle) {
    if (!subtle) throw new Error("Web Crypto requires HTTPS or localhost");
    const bytes = [];
    const encoder = new TextEncoder();
    const int32 = value => {
        for (let shift = 24; shift >= 0; shift -= 8) bytes.push((value >>> shift) & 255);
    };
    const int64 = value => {
        if (typeof value === "number" && !Number.isSafeInteger(value)) {
            throw new Error("64-bit IDs must be safe integers, decimal strings, or bigint");
        }
        let bits = BigInt.asUintN(64, BigInt(value ?? 0));
        for (let shift = 56n; shift >= 0n; shift -= 8n) bytes.push(Number((bits >> shift) & 255n));
    };
    const text = value => {
        if (value == null) { int32(-1); return; }
        const encoded = encoder.encode(value);
        int32(encoded.length);
        for (const byte of encoded) bytes.push(byte);
    };
    const field = (value, key, fallback) => value[key] === undefined ? fallback : value[key];
    const members = list => {
        if (list == null) { int32(-1); return; }
        if (!Array.isArray(list)) throw new Error("Observing members must be an array");
        int32(list.length);
        for (const value of list) {
            bytes.push(value == null ? 0 : 1);
            if (value == null) continue;
            for (const key of ["name", "structName", "type", "rid", "offset", "stdO"]) {
                text(field(value, key, key === "type" ? null : ""));
            }
            int64(field(value, "relationId", 0));
            const lids = field(value, "lid", []);
            int32(lids == null ? -1 : lids.length);
            if (lids != null) for (const lid of lids) int64(lid);
            members(field(value, "children", []));
        }
    };
    text("iba-observing-v1");
    members(values);
    const digest = await subtle.digest("SHA-256", Uint8Array.from(bytes));
    return Array.from(new Uint8Array(digest), byte => byte.toString(16).padStart(2, "0")).join("");
}
