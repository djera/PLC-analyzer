/*eslint-disable block-scoped-var, id-length, no-control-regex, no-magic-numbers, no-mixed-operators, no-prototype-builtins, no-redeclare, no-shadow, no-var, sort-vars, default-case, jsdoc/require-param*/
import $protobuf from "protobufjs/minimal.js";

const $Reader = $protobuf.Reader, $util = $protobuf.util;
const $Object = $util.global.Object, $undefined = $util.global.undefined, $Error = $util.global.Error, $RangeError = $util.global.RangeError, $TypeError = $util.global.TypeError, $String = $util.global.String, $parseInt = $util.global.parseInt, $BigInt = $util.global.BigInt, $Number = $util.global.Number, $Boolean = $util.global.Boolean, $isFinite = $util.global.isFinite;

const $root = $protobuf.roots["default"] || ($protobuf.roots["default"] = {});

export const iba = $root.iba = (() => {

    const iba = {};

    iba.protocol = (function() {

        const protocol = {};

        protocol.ActualValues = (function() {

            const ActualValues = function (p) {
                this.actualValues = {};
                if (p)
                    for (var ks = $Object.keys(p), i = 0; i < ks.length; ++i)
                        if (p[ks[i]] != null && ks[i] !== "__proto__")
                            this[ks[i]] = p[ks[i]];
            };

            ActualValues.prototype.ip = "";
            ActualValues.prototype.actualValues = $util.emptyObject;
            ActualValues.prototype.baseTimestampMs = null;

            let $oneOfFields;

            // Virtual OneOf for proto3 optional field
            $Object.defineProperty(ActualValues.prototype, "_baseTimestampMs", {
                get: $util.oneOfGetter($oneOfFields = ["baseTimestampMs"]),
                set: $util.oneOfSetter($oneOfFields)
            });

            ActualValues.decode = function (r, l, z, q, g) {
                if (!(r instanceof $Reader))
                    r = $Reader.create(r);
                if (q === $undefined)
                    q = 0;
                if (q > $Reader.recursionLimit)
                    throw $Error("max depth exceeded");
                var c, m, k, v;
                if (l === $undefined)
                    c = r.len;
                else {
                    c = r.pos + l;
                    if (c > r.len)
                        throw $RangeError("index out of range");
                    l = r.len;
                    r.len = c;
                }
                m = g || new $root.iba.protocol.ActualValues();
                while (r.pos < c) {
                    var s = r.pos;
                    var t = r.tag();
                    if (t === z) {
                        z = $undefined;
                        break;
                    }
                    var u = t & 7;
                    switch (t >>>= 3) {
                    case 1: {
                            if (u !== 2)
                                break;
                            if ((v = r.stringVerify()).length)
                                m.ip = v;
                            else
                                delete m.ip;
                            continue;
                        }
                    case 2: {
                            if (u !== 2)
                                break;
                            if (m.actualValues === $util.emptyObject)
                                m.actualValues = {};
                            var c2 = r.size() + r.pos;
                            if (c2 > r.len)
                                throw $RangeError("index out of range");
                            r.len = c2;
                            k = "";
                            v = null;
                            while (r.pos < c2) {
                                var t2 = r.tag();
                                u = t2 & 7;
                                switch (t2 >>>= 3) {
                                case 1:
                                    if (u !== 2)
                                        break;
                                    k = r.stringVerify();
                                    continue;
                                case 2:
                                    if (u !== 2)
                                        break;
                                    v = $root.iba.protocol.ActualValue.decode(r, r.size(), $undefined, q + 1, v);
                                    continue;
                                }
                                r.skipType(u, q, t2);
                            }
                            if (r.pos !== c2)
                                throw $RangeError("index out of range");
                            r.len = c;
                            if (k === "__proto__")
                                $util.makeProp(m.actualValues, k);
                            m.actualValues[k] = v || new $root.iba.protocol.ActualValue();
                            continue;
                        }
                    case 3: {
                            if (u !== 0)
                                break;
                            m.baseTimestampMs = r.uint64();
                            m._baseTimestampMs = "baseTimestampMs";
                            continue;
                        }
                    }
                    r.skipType(u, q, t);
                    if (!r.discardUnknown) {
                        $util.makeProp(m, "$unknowns", false);
                        (m.$unknowns || (m.$unknowns = [])).push(r.raw(s, r.pos));
                    }
                }
                if (l !== $undefined) {
                    if (r.pos !== c)
                        throw $RangeError("index out of range");
                    r.len = l;
                }
                if (z !== $undefined)
                    throw $Error("missing end group");
                return m;
            };

            ActualValues.fromObject = function (d, q) {
                if (d instanceof $root.iba.protocol.ActualValues)
                    return d;
                if (!$util.isObject(d))
                    throw $TypeError(".iba.protocol.ActualValues: object expected");
                if (q === $undefined)
                    q = 0;
                if (q > $util.recursionLimit)
                    throw $Error("max depth exceeded");
                var m = new $root.iba.protocol.ActualValues();
                if (d.ip != null) {
                    if (typeof d.ip !== "string" || d.ip.length) {
                        m.ip = $String(d.ip);
                    }
                }
                if (d.actualValues) {
                    if (!$util.isObject(d.actualValues))
                        throw $TypeError(".iba.protocol.ActualValues.actualValues: object expected");
                    m.actualValues = {};
                    for (var ks = $Object.keys(d.actualValues), i = 0; i < ks.length; ++i) {
                        if (ks[i] === "__proto__")
                            $util.makeProp(m.actualValues, ks[i]);
                        if (!$util.isObject(d.actualValues[ks[i]]))
                            throw $TypeError(".iba.protocol.ActualValues.actualValues: object expected");
                        m.actualValues[ks[i]] = $root.iba.protocol.ActualValue.fromObject(d.actualValues[ks[i]], q + 1);
                    }
                }
                if (d.baseTimestampMs != null) {
                    if ($util.Long)
                        m.baseTimestampMs = $util.Long.fromValue(d.baseTimestampMs, true);
                    else if (typeof d.baseTimestampMs === "string")
                        m.baseTimestampMs = $parseInt(d.baseTimestampMs, 10);
                    else if (typeof d.baseTimestampMs === "number")
                        m.baseTimestampMs = d.baseTimestampMs;
                    else if (typeof d.baseTimestampMs === "object")
                        m.baseTimestampMs = new $util.LongBits(d.baseTimestampMs.low >>> 0, d.baseTimestampMs.high >>> 0).toNumber(true);
                }
                return m;
            };

            ActualValues.toObject = function (m, o, q) {
                if (!o)
                    o = {};
                if (q === $undefined)
                    q = 0;
                if (q > $util.recursionLimit)
                    throw $Error("max depth exceeded");
                var d = {};
                if (o.objects || o.defaults) {
                    d.actualValues = {};
                }
                if (o.defaults) {
                    d.ip = "";
                }
                if (m.ip != null && $Object.hasOwnProperty.call(m, "ip")) {
                    d.ip = m.ip;
                }
                var ks2;
                if (m.actualValues && (ks2 = $Object.keys(m.actualValues)).length) {
                    d.actualValues = {};
                    for (var j = 0; j < ks2.length; ++j) {
                        if (ks2[j] === "__proto__")
                            $util.makeProp(d.actualValues, ks2[j]);
                        d.actualValues[ks2[j]] = $root.iba.protocol.ActualValue.toObject(m.actualValues[ks2[j]], o, q + 1);
                    }
                }
                if (m.baseTimestampMs != null && $Object.hasOwnProperty.call(m, "baseTimestampMs")) {
                    if (typeof $BigInt !== "undefined" && o.longs === $BigInt)
                        d.baseTimestampMs = typeof m.baseTimestampMs === "number" ? $BigInt(m.baseTimestampMs) : $util.Long.fromBits(m.baseTimestampMs.low >>> 0, m.baseTimestampMs.high >>> 0, true).toBigInt();
                    else if (typeof m.baseTimestampMs === "number")
                        d.baseTimestampMs = o.longs === $String ? $String(m.baseTimestampMs) : m.baseTimestampMs;
                    else
                        d.baseTimestampMs = o.longs === $String ? $util.Long.prototype.toString.call(m.baseTimestampMs) : o.longs === $Number ? new $util.LongBits(m.baseTimestampMs.low >>> 0, m.baseTimestampMs.high >>> 0).toNumber(true) : m.baseTimestampMs;
                }
                return d;
            };

            ActualValues.prototype.toJSON = function() {
                return ActualValues.toObject(this, $protobuf.util.toJSONOptions);
            };

            return ActualValues;
        })();

        protocol.ActualValue = (function() {

            const ActualValue = function (p) {
                if (p)
                    for (var ks = $Object.keys(p), i = 0; i < ks.length; ++i)
                        if (p[ks[i]] != null && ks[i] !== "__proto__")
                            this[ks[i]] = p[ks[i]];
            };

            ActualValue.prototype.lastUpdateTime = $util.Long ? $util.Long.fromBits(0,0,true) : 0;
            ActualValue.prototype.updateOffsetMs = $util.Long ? $util.Long.fromBits(0,0,false) : 0;
            ActualValue.prototype.boolValue = null;
            ActualValue.prototype.signedValue = null;
            ActualValue.prototype.unsignedValue = null;
            ActualValue.prototype.realValue = null;
            ActualValue.prototype.lrealValue = null;
            ActualValue.prototype.stringValue = null;

            let $oneOfFields;

            $Object.defineProperty(ActualValue.prototype, "reading", {
                get: $util.oneOfGetter($oneOfFields = ["boolValue", "signedValue", "unsignedValue", "realValue", "lrealValue", "stringValue"]),
                set: $util.oneOfSetter($oneOfFields)
            });

            ActualValue.decode = function (r, l, z, q, g) {
                if (!(r instanceof $Reader))
                    r = $Reader.create(r);
                if (q === $undefined)
                    q = 0;
                if (q > $Reader.recursionLimit)
                    throw $Error("max depth exceeded");
                var c, m, v;
                if (l === $undefined)
                    c = r.len;
                else {
                    c = r.pos + l;
                    if (c > r.len)
                        throw $RangeError("index out of range");
                    l = r.len;
                    r.len = c;
                }
                m = g || new $root.iba.protocol.ActualValue();
                while (r.pos < c) {
                    var s = r.pos;
                    var t = r.tag();
                    if (t === z) {
                        z = $undefined;
                        break;
                    }
                    var u = t & 7;
                    switch (t >>>= 3) {
                    case 1: {
                            if (u !== 0)
                                break;
                            if (typeof (v = r.uint64()) === "object" ? v.low || v.high : v !== 0)
                                m.lastUpdateTime = v;
                            else
                                delete m.lastUpdateTime;
                            continue;
                        }
                    case 8: {
                            if (u !== 0)
                                break;
                            if (typeof (v = r.sint64()) === "object" ? v.low || v.high : v !== 0)
                                m.updateOffsetMs = v;
                            else
                                delete m.updateOffsetMs;
                            continue;
                        }
                    case 2: {
                            if (u !== 0)
                                break;
                            m.boolValue = r.bool();
                            m.reading = "boolValue";
                            continue;
                        }
                    case 3: {
                            if (u !== 0)
                                break;
                            m.signedValue = r.sint64();
                            m.reading = "signedValue";
                            continue;
                        }
                    case 4: {
                            if (u !== 0)
                                break;
                            m.unsignedValue = r.uint64();
                            m.reading = "unsignedValue";
                            continue;
                        }
                    case 5: {
                            if (u !== 5)
                                break;
                            m.realValue = r.float();
                            m.reading = "realValue";
                            continue;
                        }
                    case 6: {
                            if (u !== 1)
                                break;
                            m.lrealValue = r.double();
                            m.reading = "lrealValue";
                            continue;
                        }
                    case 7: {
                            if (u !== 2)
                                break;
                            m.stringValue = r.stringVerify();
                            m.reading = "stringValue";
                            continue;
                        }
                    }
                    r.skipType(u, q, t);
                    if (!r.discardUnknown) {
                        $util.makeProp(m, "$unknowns", false);
                        (m.$unknowns || (m.$unknowns = [])).push(r.raw(s, r.pos));
                    }
                }
                if (l !== $undefined) {
                    if (r.pos !== c)
                        throw $RangeError("index out of range");
                    r.len = l;
                }
                if (z !== $undefined)
                    throw $Error("missing end group");
                return m;
            };

            ActualValue.fromObject = function (d, q) {
                if (d instanceof $root.iba.protocol.ActualValue)
                    return d;
                if (!$util.isObject(d))
                    throw $TypeError(".iba.protocol.ActualValue: object expected");
                if (q === $undefined)
                    q = 0;
                if (q > $util.recursionLimit)
                    throw $Error("max depth exceeded");
                var m = new $root.iba.protocol.ActualValue();
                if (d.lastUpdateTime != null) {
                    if (typeof d.lastUpdateTime === "object" ? d.lastUpdateTime.low || d.lastUpdateTime.high : $Number(d.lastUpdateTime) !== 0) {
                        if ($util.Long)
                            m.lastUpdateTime = $util.Long.fromValue(d.lastUpdateTime, true);
                        else if (typeof d.lastUpdateTime === "string")
                            m.lastUpdateTime = $parseInt(d.lastUpdateTime, 10);
                        else if (typeof d.lastUpdateTime === "number")
                            m.lastUpdateTime = d.lastUpdateTime;
                        else if (typeof d.lastUpdateTime === "object")
                            m.lastUpdateTime = new $util.LongBits(d.lastUpdateTime.low >>> 0, d.lastUpdateTime.high >>> 0).toNumber(true);
                    }
                }
                if (d.updateOffsetMs != null) {
                    if (typeof d.updateOffsetMs === "object" ? d.updateOffsetMs.low || d.updateOffsetMs.high : $Number(d.updateOffsetMs) !== 0) {
                        if ($util.Long)
                            m.updateOffsetMs = $util.Long.fromValue(d.updateOffsetMs, false);
                        else if (typeof d.updateOffsetMs === "string")
                            m.updateOffsetMs = $parseInt(d.updateOffsetMs, 10);
                        else if (typeof d.updateOffsetMs === "number")
                            m.updateOffsetMs = d.updateOffsetMs;
                        else if (typeof d.updateOffsetMs === "object")
                            m.updateOffsetMs = new $util.LongBits(d.updateOffsetMs.low >>> 0, d.updateOffsetMs.high >>> 0).toNumber();
                    }
                }
                if (d.boolValue != null) {
                    m.boolValue = $Boolean(d.boolValue);
                }
                if (d.signedValue != null) {
                    if ($util.Long)
                        m.signedValue = $util.Long.fromValue(d.signedValue, false);
                    else if (typeof d.signedValue === "string")
                        m.signedValue = $parseInt(d.signedValue, 10);
                    else if (typeof d.signedValue === "number")
                        m.signedValue = d.signedValue;
                    else if (typeof d.signedValue === "object")
                        m.signedValue = new $util.LongBits(d.signedValue.low >>> 0, d.signedValue.high >>> 0).toNumber();
                }
                if (d.unsignedValue != null) {
                    if ($util.Long)
                        m.unsignedValue = $util.Long.fromValue(d.unsignedValue, true);
                    else if (typeof d.unsignedValue === "string")
                        m.unsignedValue = $parseInt(d.unsignedValue, 10);
                    else if (typeof d.unsignedValue === "number")
                        m.unsignedValue = d.unsignedValue;
                    else if (typeof d.unsignedValue === "object")
                        m.unsignedValue = new $util.LongBits(d.unsignedValue.low >>> 0, d.unsignedValue.high >>> 0).toNumber(true);
                }
                if (d.realValue != null) {
                    m.realValue = $Number(d.realValue);
                }
                if (d.lrealValue != null) {
                    m.lrealValue = $Number(d.lrealValue);
                }
                if (d.stringValue != null) {
                    m.stringValue = $String(d.stringValue);
                }
                return m;
            };

            ActualValue.toObject = function (m, o, q) {
                if (!o)
                    o = {};
                if (q === $undefined)
                    q = 0;
                if (q > $util.recursionLimit)
                    throw $Error("max depth exceeded");
                var d = {};
                if (o.defaults) {
                    if ($util.Long) {
                        var n = new $util.Long(0, 0, true);
                        d.lastUpdateTime = o.longs === $String ? n.toString() : o.longs === $Number ? n.toNumber() : typeof $BigInt !== "undefined" && o.longs === $BigInt ? n.toBigInt() : n;
                    } else
                        d.lastUpdateTime = o.longs === $String ? "0" : typeof $BigInt !== "undefined" && o.longs === $BigInt ? $BigInt("0") : 0;
                    if ($util.Long) {
                        var n = new $util.Long(0, 0, false);
                        d.updateOffsetMs = o.longs === $String ? n.toString() : o.longs === $Number ? n.toNumber() : typeof $BigInt !== "undefined" && o.longs === $BigInt ? n.toBigInt() : n;
                    } else
                        d.updateOffsetMs = o.longs === $String ? "0" : typeof $BigInt !== "undefined" && o.longs === $BigInt ? $BigInt("0") : 0;
                }
                if (m.lastUpdateTime != null && $Object.hasOwnProperty.call(m, "lastUpdateTime")) {
                    if (typeof $BigInt !== "undefined" && o.longs === $BigInt)
                        d.lastUpdateTime = typeof m.lastUpdateTime === "number" ? $BigInt(m.lastUpdateTime) : $util.Long.fromBits(m.lastUpdateTime.low >>> 0, m.lastUpdateTime.high >>> 0, true).toBigInt();
                    else if (typeof m.lastUpdateTime === "number")
                        d.lastUpdateTime = o.longs === $String ? $String(m.lastUpdateTime) : m.lastUpdateTime;
                    else
                        d.lastUpdateTime = o.longs === $String ? $util.Long.prototype.toString.call(m.lastUpdateTime) : o.longs === $Number ? new $util.LongBits(m.lastUpdateTime.low >>> 0, m.lastUpdateTime.high >>> 0).toNumber(true) : m.lastUpdateTime;
                }
                if (m.boolValue != null && $Object.hasOwnProperty.call(m, "boolValue")) {
                    d.boolValue = m.boolValue;
                    if (o.oneofs)
                        d.reading = "boolValue";
                }
                if (m.signedValue != null && $Object.hasOwnProperty.call(m, "signedValue")) {
                    if (typeof $BigInt !== "undefined" && o.longs === $BigInt)
                        d.signedValue = typeof m.signedValue === "number" ? $BigInt(m.signedValue) : $util.Long.fromBits(m.signedValue.low >>> 0, m.signedValue.high >>> 0, false).toBigInt();
                    else if (typeof m.signedValue === "number")
                        d.signedValue = o.longs === $String ? $String(m.signedValue) : m.signedValue;
                    else
                        d.signedValue = o.longs === $String ? $util.Long.prototype.toString.call(m.signedValue) : o.longs === $Number ? new $util.LongBits(m.signedValue.low >>> 0, m.signedValue.high >>> 0).toNumber() : m.signedValue;
                    if (o.oneofs)
                        d.reading = "signedValue";
                }
                if (m.unsignedValue != null && $Object.hasOwnProperty.call(m, "unsignedValue")) {
                    if (typeof $BigInt !== "undefined" && o.longs === $BigInt)
                        d.unsignedValue = typeof m.unsignedValue === "number" ? $BigInt(m.unsignedValue) : $util.Long.fromBits(m.unsignedValue.low >>> 0, m.unsignedValue.high >>> 0, true).toBigInt();
                    else if (typeof m.unsignedValue === "number")
                        d.unsignedValue = o.longs === $String ? $String(m.unsignedValue) : m.unsignedValue;
                    else
                        d.unsignedValue = o.longs === $String ? $util.Long.prototype.toString.call(m.unsignedValue) : o.longs === $Number ? new $util.LongBits(m.unsignedValue.low >>> 0, m.unsignedValue.high >>> 0).toNumber(true) : m.unsignedValue;
                    if (o.oneofs)
                        d.reading = "unsignedValue";
                }
                if (m.realValue != null && $Object.hasOwnProperty.call(m, "realValue")) {
                    d.realValue = o.json && !$isFinite(m.realValue) ? $String(m.realValue) : m.realValue;
                    if (o.oneofs)
                        d.reading = "realValue";
                }
                if (m.lrealValue != null && $Object.hasOwnProperty.call(m, "lrealValue")) {
                    d.lrealValue = o.json && !$isFinite(m.lrealValue) ? $String(m.lrealValue) : m.lrealValue;
                    if (o.oneofs)
                        d.reading = "lrealValue";
                }
                if (m.stringValue != null && $Object.hasOwnProperty.call(m, "stringValue")) {
                    d.stringValue = m.stringValue;
                    if (o.oneofs)
                        d.reading = "stringValue";
                }
                if (m.updateOffsetMs != null && $Object.hasOwnProperty.call(m, "updateOffsetMs")) {
                    if (typeof $BigInt !== "undefined" && o.longs === $BigInt)
                        d.updateOffsetMs = typeof m.updateOffsetMs === "number" ? $BigInt(m.updateOffsetMs) : $util.Long.fromBits(m.updateOffsetMs.low >>> 0, m.updateOffsetMs.high >>> 0, false).toBigInt();
                    else if (typeof m.updateOffsetMs === "number")
                        d.updateOffsetMs = o.longs === $String ? $String(m.updateOffsetMs) : m.updateOffsetMs;
                    else
                        d.updateOffsetMs = o.longs === $String ? $util.Long.prototype.toString.call(m.updateOffsetMs) : o.longs === $Number ? new $util.LongBits(m.updateOffsetMs.low >>> 0, m.updateOffsetMs.high >>> 0).toNumber() : m.updateOffsetMs;
                }
                return d;
            };

            ActualValue.prototype.toJSON = function() {
                return ActualValue.toObject(this, $protobuf.util.toJSONOptions);
            };

            return ActualValue;
        })();

        return protocol;
    })();

    return iba;
})();

export {
  $root as default
};
