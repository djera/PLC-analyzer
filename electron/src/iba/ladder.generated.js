// Generated from src/djera/analyzer/program/LadderRenderer.java. Do not edit.
const object = value => value && typeof value === 'object' && !Array.isArray(value) ? value : {};
const copy = value => ({ ...value });
const array = () => [];
const child = (value, key) => object(value[key]);
const list = (value, key) => Array.isArray(value[key]) ? value[key] : [];
const text = (value, key) => value[key] == null ? '' : String(value[key]);
const number = (value, key) => value[key] == null ? 0 : Number(value[key]);
const flag = (value, key) => value[key] === true;
const has = (value, key) => Object.prototype.hasOwnProperty.call(value, key) && value[key] != null;
const keys = value => Object.keys(value);
const length = value => value.length;
const string = value => String(value);
const contains = (value, item) => value.includes(item);
const add = (value, item) => { value.push(item); };
const put = (value, key, item) => { Object.defineProperty(value, key, { value: item ?? null, enumerable: true, configurable: true, writable: true }); };
const eq = (a, b) => a === b;
const normalized = value => value.trim().toLowerCase();
const numeric = value => String(value);
const escape = value => value.replaceAll('&', '&amp;').replaceAll('<', '&lt;').replaceAll('>', '&gt;').replaceAll('"', '&quot;').replaceAll("'", '&#39;');
const stringLength = value => value.length;
const slice = (value, from, to) => value.substring(from, Math.min(to, value.length));
const lastDot = value => value.lastIndexOf('.', 30);
const pinName = value => normalized(value).replace(/[<>/]/g, '');
const parts = (value, delimiter) => value.split(delimiter);
const join = (values, delimiter) => values.join(delimiter);
const measure = (value, size) => Math.ceil(value.length * size * 0.6);
const comparison = value => /^CMP\s+(.+)$/i.exec(value)?.[1] || '';
const visible = value => value.replace(/ \[[^\]]+\](?= · |$)/g, '');
const head = value => value.split(' · ')[0];
const byX = (ids, positions) => ids.filter(id => has(positions, id)).sort((a, b) => positions[a].x - positions[b].x);

    export function localKey(program, refId) {
        let symbol = child(child(program, "symbols"), refId);
        let name = text(symbol, "name");
        let address = text(symbol, "memAddress");
        return !eq(address, "") ? "address:" + address : name.startsWith("#") ? "local:" + name : "symbol:" + refId;
    }

    export function writesOperand(element, pin) {
        let direction = text(child(element, "pinDirections"), pin);
        return (eq(text(element, "kind"), "COIL") && eq(pin, "operand")) || eq(direction, "OUTPUT") || eq(direction, "IN_OUT") || eq(direction, "RETURN");
    }

    export function precedingWriter(program, network, consumer, key) {
        let writer = "";
        for (const entry of list(network, "executionOrder")) {
            let id = string(entry);
            if (eq(id, consumer)) return writer;
            let element = child(child(network, "elements"), id);
            for (const pin of keys(child(element, "operandRefs"))) {
                if (writesOperand(element, pin) && eq(localKey(program, text(child(element, "operandRefs"), pin)), key)) writer = id;
            }
        }
        return "";
    }

    export function requireElement(id, program, network, required) {
        if (has(required, id)) return;
        put(required, id, true);
        let element = child(child(network, "elements"), id);
        for (const entry of list(element, "incoming")) requireElement(text(object(entry), "fromElementId"), program, network, required);
        for (const pin of keys(child(element, "operandRefs"))) {
            if (!eq(text(element, "kind"), "CONTACT") || !eq(pin, "operand")) continue;
            let key = localKey(program, text(child(element, "operandRefs"), pin));
            if (eq(key, "")) continue;
            let writer = precedingWriter(program, network, id, key);
            if (!eq(writer, "")) requireElement(writer, program, network, required);
        }
    }

    export function requiredElements(program, network, writerIds) {
        let required = object();
        for (const entry of writerIds) requireElement(string(entry), program, network, required);
        return required;
    }

    export function invert(state) {
        return eq(state, "ON") ? "OFF" : eq(state, "OFF") ? "ON" : "UNKNOWN";
    }

    export function any(states) {
        if (contains(states, "ON")) return "ON";
        return length(states) == 0 || contains(states, "UNKNOWN") ? "UNKNOWN" : "OFF";
    }

    export function all(states) {
        if (contains(states, "OFF")) return "OFF";
        return length(states) == 0 || contains(states, "UNKNOWN") ? "UNKNOWN" : "ON";
    }

    export function rank(id, elements, members, ranks, visiting, issues) {
        if (has(ranks, id)) return number(ranks, id);
        if (flag(visiting, id)) {
            if (!contains(issues, "A connection cycle needs a dedicated layout.")) add(issues, "A connection cycle needs a dedicated layout.");
            return 0;
        }
        put(visiting, id, true);
        let result = 0;
        for (const entry of list(child(elements, id), "incoming")) {
            let edge = object(entry);
            let parent = text(edge, "fromElementId");
            if (has(members, parent)) result = Math.max(result, rank(parent, elements, members, ranks, visiting, issues));
        }
        put(visiting, id, false);
        put(ranks, id, result + 1);
        return result + 1;
    }

    export function place(id, row, elements, members, rows, state) {
        if (has(rows, id)) return;
        put(rows, id, row);
        put(state, "maxRow", Math.max(number(state, "maxRow"), row));
        let parents = object();
        let first = true;
        for (const entry of list(child(elements, id), "incoming")) {
            let parent = text(object(entry), "fromElementId");
            if (!has(members, parent) || has(parents, parent)) continue;
            put(parents, parent, true);
            place(parent, first ? row : number(state, "maxRow") + 1, elements, members, rows, state);
            first = false;
        }
    }

    export function layoutNetwork(network) {
        return layoutSized(network, object());
    }

    export function layoutSized(network, sizes) {
        let elements = child(network, "elements");
        let positions = object();
        let issues = array();
        let baseY = 100;
        for (const entry of list(network, "rungs")) {
            let ids = list(object(entry), "elementIds");
            let members = object();
            let ranks = object();
            let visiting = object();
            let rows = object();
            let state = object();
            let terminals = array();
            for (const item of ids) put(members, string(item), true);
            let lastColumn = 0;
            for (const item of ids) lastColumn = Math.max(lastColumn, rank(string(item), elements, members, ranks, visiting, issues));
            let columns = object(); let columnX = object();
            for (const item of ids) {
                let id = string(item); let column = numeric(number(ranks, id));
                if (!has(columns, column)) put(columns, column, object());
                let size = child(sizes, id); let extents = child(columns, column);
                put(extents, "left", Math.max(number(extents, "left"), has(size, "leftExtent") ? number(size, "leftExtent") : has(size, "width") ? number(size, "width") / 2 : 70));
                put(extents, "right", Math.max(number(extents, "right"), has(size, "rightExtent") ? number(size, "rightExtent") : has(size, "width") ? number(size, "width") / 2 : 70));
            }
            let nextLeft = 64;
            for (let column = 1; column <= lastColumn; column++) {
                let extent = child(columns, numeric(column));
                let x = nextLeft + number(extent, "left"); put(columnX, numeric(column), x);
                nextLeft = x + number(extent, "right") + 20;
            }
            for (const item of ids) {
                let id = string(item);
                let terminal = true;
                for (const edge of list(child(elements, id), "outgoing")) {
                    if (has(members, text(object(edge), "toElementId"))) terminal = false;
                }
                if (terminal) add(terminals, id);
            }
            let first = true;
            for (const item of terminals) {
                place(string(item), first ? 0 : number(state, "maxRow") + 1, elements, members, rows, state);
                first = false;
            }
            let heights = object(); let offsets = object(); put(offsets, "0", 0);
            for (const item of ids) {
                let id = string(item);
                if (!has(rows, id)) place(id, number(state, "maxRow") + 1, elements, members, rows, state);
                let row = numeric(number(rows, id));
                put(heights, row, Math.max(has(heights, row) ? number(heights, row) : 105, (has(child(sizes, id), "height") ? number(child(sizes, id), "height") : 25) + 90));
            }
            for (let row = 0; row <= number(state, "maxRow"); row++) put(offsets, numeric(row + 1), number(offsets, numeric(row)) + (has(heights, numeric(row)) ? number(heights, numeric(row)) : 105));
            for (const item of ids) {
                let id = string(item);
                if (!has(rows, id)) place(id, number(state, "maxRow") + 1, elements, members, rows, state);
                let point = object();
                let terminal = contains(terminals, id);
                put(point, "x", number(columnX, numeric(number(ranks, id))));
                put(point, "y", baseY + number(offsets, numeric(number(rows, id))));
                put(point, "terminal", terminal);
                put(positions, id, point);
            }
            baseY += number(offsets, numeric(number(state, "maxRow") + 1)) + 45;
        }
        let width = 820;
        let height = 185;
        for (const id of keys(positions)) {
            let size = child(sizes, id);
            width = Math.max(width, number(child(positions, id), "x") + (has(size, "rightExtent") ? number(size, "rightExtent") : has(size, "width") ? number(size, "width") / 2 : 70) + 30);
            height = Math.max(height, number(child(positions, id), "y") + (has(size, "height") ? number(size, "height") : 35) + 30);
        }
        let result = object();
        put(result, "positions", positions); put(result, "width", width); put(result, "height", height); put(result, "issues", issues);
        return result;
    }

    export function sample(refId, program, readings, connected, capturedAt, samples) {
        if (has(samples, refId)) return child(samples, refId);
        let symbol = child(child(program, "symbols"), refId);
        let address = text(symbol, "memAddress");
        let reading = child(readings, address);
        let constant = eq(text(symbol, "scope"), "Constant");
        let fresh = has(readings, address) && has(reading, "actualValue");
        let raw = constant ? normalized(text(symbol, "name")) : fresh ? normalized(text(reading, "actualValue")) : "";
        let state = eq(raw, "true") || eq(raw, "1") ? "ON" : eq(raw, "false") || eq(raw, "0") ? "OFF" : "UNKNOWN";
        let reason = !eq(state, "UNKNOWN") ? "" : !connected ? "Disconnected" : eq(address, "") ? "No matching readable address" : !has(readings, address) ? "Not observed" : !fresh ? "No known value" : "Not a Boolean reading";
        let result = object();
        put(result, "refId", refId); put(result, "name", eq(text(symbol, "name"), "") ? refId : text(symbol, "name"));
        put(result, "address", text(symbol, "address")); put(result, "state", state); put(result, "reason", reason);
        put(result, "lastUpdateTime", reading["lastUpdateTime"]); put(result, "value", reading["actualValue"]);
        put(result, "source", constant ? "Constant" : fresh ? "Actual values" : "Unavailable");
        if (constant) put(result, "value", text(symbol, "name"));
        let literal = normalized(text(symbol, "name"));
        if (eq(address, "") && eq(text(symbol, "address"), "") && (eq(literal, "1") || eq(literal, "0"))) {
            let value = eq(literal, "1");
            put(result, "state", value ? "ON" : "OFF"); put(result, "reason", "");
            put(result, "value", value);
            put(result, "source", "Constant");
        }
        put(samples, refId, result);
        return result;
    }

    export function evaluate(id, program, network, readings, connected, capturedAt, nodes, samples, visiting, issues, memory, ordered) {
        if (has(nodes, id)) return text(child(nodes, id), "output");
        if (flag(visiting, id)) { add(issues, "Connection cycle at element " + id + "; its state is unknown."); return "UNKNOWN"; }
        let elements = child(network, "elements");
        if (!has(elements, id)) { add(issues, "Missing element " + id); return "UNKNOWN"; }
        let element = child(elements, id);
        let kind = text(element, "kind");
        put(visiting, id, true);
        let pinStates = object();
        for (const entry of list(element, "incoming")) {
            let edge = object(entry);
            let pin = text(edge, "toPin");
            if ((eq(kind, "FUNCTION") || eq(kind, "CALL")) && !powerPin(element, pin, false)) continue;
            if (!has(pinStates, pin)) put(pinStates, pin, array());
            let parent = text(edge, "fromElementId");
            let source = child(elements, parent);
            let dataWire = (eq(text(source, "kind"), "FUNCTION") || eq(text(source, "kind"), "CALL")) && !powerPin(source, text(edge, "fromPin"), true);
            if (ordered) {
                if (!has(nodes, parent)) add(issues, "Upstream element " + parent + " was not evaluated before " + id);
                add(list(pinStates, pin), !dataWire && has(nodes, parent) ? text(child(nodes, parent), "output") : "UNKNOWN");
            } else add(list(pinStates, pin), dataWire ? "UNKNOWN" : evaluate(parent, program, network, readings, connected, capturedAt, nodes, samples, visiting, issues, memory, false));
        }
        let inputs = array();
        for (const pin of keys(pinStates)) {
            let state = any(list(pinStates, pin));
            add(inputs, contains(list(element, "negatedPins"), pin) ? invert(state) : state);
        }
        if (eq(kind, "OR") && length(inputs) < number(child(element, "templateValues"), "Card")) add(inputs, "UNKNOWN");
        let input = any(inputs);
        let refId = text(child(element, "operandRefs"), "operand");
        let operand = object();
        if (!eq(refId, "")) operand = copy(sample(refId, program, readings, connected, capturedAt, samples));
        let key = localKey(program, refId);
        if (eq(kind, "CONTACT") && has(memory, key)) {
            let stored = child(memory, key);
            put(operand, "state", text(stored, "state")); put(operand, "value", stored["value"]);
            put(operand, "reason", eq(text(stored, "state"), "UNKNOWN") ? "Earlier coil result is unknown" : ""); put(operand, "sourceElementId", text(stored, "sourceElementId"));
            put(operand, "source", "Calculated from coil " + text(stored, "sourceElementId"));
            put(operand, "lastUpdateTime", capturedAt);
        }
        for (const pin of keys(child(element, "operandRefs"))) sample(text(child(element, "operandRefs"), pin), program, readings, connected, capturedAt, samples);
        let negated = contains(list(element, "negatedPins"), "operand");
        let condition = "UNKNOWN";
        let output = "UNKNOWN";
        let expected = "UNKNOWN";
        if (eq(kind, "POWER_RAIL")) output = "ON";
        else if (eq(kind, "CONTACT")) {
            condition = has(operand, "state") ? text(operand, "state") : "UNKNOWN";
            if (negated) condition = invert(condition);
            let states = array(); add(states, input); add(states, condition); output = all(states);
        } else if (eq(kind, "COIL")) { output = input; expected = negated ? invert(input) : input; }
        else if (eq(kind, "OR")) output = any(inputs);
        else if ((eq(kind, "FUNCTION") || eq(kind, "CALL")) && powerPin(element, "EN", false) && powerPin(element, "ENO", true)) output = any(inputs);
        else add(issues, "Unsupported element " + id + ": " + text(element, "gate"));
        if (contains(list(element, "negatedPins"), "out")) output = invert(output);
        for (const pin of keys(child(element, "operandRefs"))) {
            if (!writesOperand(element, pin)) continue;
            let writtenKey = localKey(program, text(child(element, "operandRefs"), pin));
            if (eq(writtenKey, "")) continue;
            let stored = object();
            let state = eq(kind, "COIL") ? expected : "UNKNOWN";
            put(stored, "state", state); put(stored, "sourceElementId", id);
            if (!eq(state, "UNKNOWN")) put(stored, "value", eq(state, "ON"));
            put(memory, writtenKey, stored);
                if (eq(pin, "operand") && eq(text(child(child(program, "symbols"), refId), "memAddress"), "")) {
                put(operand, "state", state); put(operand, "value", stored["value"]);
                put(operand, "reason", "Computed local write"); put(operand, "lastUpdateTime", capturedAt);
                put(operand, "sourceElementId", "");
            }
        }
        let node = object();
        put(node, "id", id); put(node, "kind", kind); put(node, "gate", text(element, "gate"));
        put(node, "input", input); put(node, "condition", condition); put(node, "output", output);
        put(node, "expectedValue", expected); put(node, "negated", negated);
        if (!eq(refId, "")) put(node, "operand", operand);
        if (!eq(refId, "") && !eq(key, "")) put(samples, refId, copy(operand));
        put(nodes, id, node); put(visiting, id, false);
        return output;
    }

    export function traceOff(id, network, nodes, visited, blockers) {
        if (has(visited, id) || !has(nodes, id) || !eq(text(child(nodes, id), "output"), "OFF")) return;
        put(visited, id, true);
        let node = child(nodes, id);
        if (eq(text(node, "kind"), "CONTACT") && eq(text(node, "condition"), "OFF")) add(blockers, id);
        let source = text(child(node, "operand"), "sourceElementId");
        if (!eq(source, "")) traceOff(source, network, nodes, visited, blockers);
        for (const edge of list(child(child(network, "elements"), id), "incoming")) traceOff(text(object(edge), "fromElementId"), network, nodes, visited, blockers);
    }

    export function captureSnapshot(program, network, writerIds, readings, connected, capturedAt) {
        let nodes = object(); let samples = object(); let issues = array();
        let blockers = array(); let explained = object(); let connections = array();
        let memory = object();
        let required = requiredElements(program, network, writerIds);
        let executionOrder = array();
        let ordered = length(list(network, "executionOrder")) > 0;
        if (ordered) {
            for (const entry of list(network, "executionOrder")) {
                let id = string(entry);
                if (has(required, id)) {
                    evaluate(id, program, network, readings, connected, capturedAt, nodes, samples, object(), issues, memory, true);
                    add(executionOrder, id);
                }
            }
        } else add(issues, "Execution order unavailable; local write dependencies cannot be resolved.");
        let coilId = "";
        for (const entry of writerIds) {
            let id = string(entry);
            if (eq(coilId, "")) coilId = id;
            if (!ordered) evaluate(id, program, network, readings, connected, capturedAt, nodes, samples, object(), issues, memory, false);
            else if (!has(nodes, id)) add(issues, "Writer " + id + " is missing from execution order");
            if (eq(text(child(nodes, id), "expectedValue"), "OFF")) traceOff(id, network, nodes, explained, blockers);
        }
        for (const id of keys(nodes)) {
            for (const entry of list(child(child(network, "elements"), id), "incoming")) {
                if (has(nodes, text(object(entry), "fromElementId"))) add(connections, entry);
            }
        }
        let result = object();
        put(result, "capturedAt", capturedAt); put(result, "programName", text(program, "name"));
        put(result, "relationId", program["relationId"]); put(result, "networkRefId", text(network, "refId"));
        put(result, "coilId", coilId); put(result, "writerIds", writerIds); put(result, "nodes", nodes); put(result, "samples", samples);
        put(result, "executionOrder", executionOrder);
        put(result, "blockingContactIds", blockers); put(result, "issues", issues); put(result, "connections", connections);
        return result;
    }

    export function color(id, snapshot) {
        if (eq(id, "$power")) return "#32e600";
        if (!has(snapshot, "nodes")) return "#c23636";
        let nodes = child(snapshot, "nodes");
        if (!has(nodes, id)) return "#c23636";
        let state = text(child(nodes, id), "output");
        return stateColor(state);
    }

    export function stateColor(state) { return eq(state, "ON") ? "#32e600" : eq(state, "OFF") ? "#2455ff" : "#c23636"; }

    export function wireStyle(stroke) { return " stroke=\"" + stroke + "\" stroke-linecap=\"round\"" + (eq(stroke, "#2455ff") ? " stroke-dasharray=\"3 4\"" : ""); }

    export function wrapSignal(value) {
        let lines = array(); let line = ""; let offset = 0;
        for (const part of parts(value, ".")) {
            let segment = part;
            if (offset + stringLength(part) < stringLength(value)) segment += ".";
            offset += stringLength(part) + 1;
            if (!eq(line, "") && stringLength(line) + stringLength(segment) > 25) { add(lines, line); line = ""; }
            line += segment;
        }
        if (!eq(line, "")) add(lines, line);
        return lines;
    }

    export function canonicalPin(element, name) {
        for (const alias of keys(child(element, "pinAliases"))) if (eq(pinName(alias), pinName(name))) return text(child(element, "pinAliases"), alias);
        let inout = ""; let count = 0;
        for (const pin of keys(child(element, "pinDirections"))) if (eq(text(child(element, "pinDirections"), pin), "IN_OUT")) { inout = pin; count++; }
        return eq(pinName(name), "operand") && count == 1 ? inout : name;
    }

    export function powerPin(element, pin, output) {
        let field = output ? "powerOutputs" : "powerInputs";
        if (!has(element, field)) return eq(pinName(pin), output ? "eno" : "en");
        for (const entry of list(element, field)) if (eq(pinName(string(entry)), pinName(pin))) return true;
        return false;
    }

    export function addPin(pins, element, name, direction, connection) {
        name = canonicalPin(element, name); let key = pinName(name);
        if (!has(pins, key)) {
            let pin = object(); put(pin, "name", name); put(pin, "direction", direction);
            put(pin, "power", powerPin(element, name, false) || powerPin(element, name, true)); put(pin, "connections", array()); put(pins, key, pin);
        }
        let pin = child(pins, key);
        if (eq(text(pin, "direction"), "") && !eq(direction, "")) put(pin, "direction", direction);
        if (!eq(connection, "") && !contains(list(pin, "connections"), connection)) add(list(pin, "connections"), connection);
    }

    export function symbolText(program, ref) {
        let symbol = child(child(program, "symbols"), ref);
        let label = eq(text(symbol, "name"), "") ? ref : text(symbol, "name");
        if (!eq(text(symbol, "memAddress"), "")) label += " [" + text(symbol, "memAddress") + "]";
        if (!eq(text(symbol, "type"), "")) label += " · " + text(symbol, "type");
        if (!eq(text(symbol, "address"), "")) label += " · " + text(symbol, "address");
        return label;
    }

    export function instructionGeometry(program, network, id) {
        let element = child(child(network, "elements"), id); let pins = object();
        for (const name of keys(child(element, "pinDirections"))) addPin(pins, element, name, text(child(element, "pinDirections"), name), "");
        for (const name of keys(child(element, "operandRefs"))) addPin(pins, element, name, text(child(element, "pinDirections"), canonicalPin(element, name)), symbolText(program, text(child(element, "operandRefs"), name)));
        for (const entry of list(element, "incoming")) {
            let edge = object(entry); let from = text(edge, "fromElementId"); let source = child(child(network, "elements"), from);
            addPin(pins, element, text(edge, "toPin"), "INPUT", eq(from, "$power") ? "Power rail" : (eq(text(source, "instruction"), "") ? text(source, "gate") : text(source, "instruction")) + " #" + from + "." + text(edge, "fromPin"));
        }
        for (const entry of list(element, "outgoing")) {
            let edge = object(entry); let to = text(edge, "toElementId"); let target = child(child(network, "elements"), to);
            addPin(pins, element, text(edge, "fromPin"), "OUTPUT", (eq(text(target, "instruction"), "") ? text(target, "gate") : text(target, "instruction")) + " #" + to + "." + text(edge, "toPin"));
        }
        for (const entry of list(network, "wires")) {
            let wire = object(entry);
            for (const ownEntry of list(wire, "pins")) {
                let own = object(ownEntry);
                if (!eq(text(own, "kind"), "ELEMENT") || !eq(text(own, "nodeId"), id)) continue;
                let name = text(own, "name"); addPin(pins, element, name, "", flag(wire, "powerRail") ? "Power rail" : "");
                for (const otherEntry of list(wire, "pins")) {
                    let other = object(otherEntry);
                    if (eq(text(other, "kind"), "OPERAND")) addPin(pins, element, name, "", symbolText(program, text(child(child(network, "operands"), text(other, "nodeId")), "symbolRefId")));
                    else if (eq(text(other, "kind"), "OPEN")) addPin(pins, element, name, "", "Open connection");
                    else if (!eq(text(other, "nodeId"), id)) {
                        let peer = child(child(network, "elements"), text(other, "nodeId"));
                        addPin(pins, element, name, "", (eq(text(peer, "instruction"), "") ? text(peer, "gate") : text(peer, "instruction")) + " #" + text(other, "nodeId") + "." + text(other, "name"));
                    }
                }
            }
        }
        let left = array(); let right = array(); let types = array();
        let groups = array(); add(groups, "INPUT"); add(groups, "OUTPUT"); add(groups, "RETURN"); add(groups, "IN_OUT"); add(groups, "");
        for (const group of groups) for (const key of keys(pins)) {
            let pin = child(pins, key); if (!eq(text(pin, "direction"), string(group))) continue;
            let labels = array();
            for (const connection of list(pin, "connections")) add(labels, head(visible(string(connection))));
            let label = length(labels) == 0 ? "Not connected" : join(labels, "; "); let lines = wrapSignal(label);
            let cardWidth = 18; for (const line of lines) cardWidth = Math.max(cardWidth, measure(string(line), 10) + 10);
            put(pin, "labelLines", lines); put(pin, "cardWidth", cardWidth); put(pin, "cardHeight", Math.max(20, length(lines) * 12 + 8));
            put(pin, "rowHeight", flag(pin, "power") ? 28 : number(pin, "cardHeight") + 8);
            if (eq(string(group), "OUTPUT") || eq(string(group), "RETURN")) add(right, pin); else add(left, pin);
        }
        for (const key of keys(child(element, "templateValues"))) {
            if (normalized(key).includes("type") && !contains(types, text(child(element, "templateValues"), key))) add(types, text(child(element, "templateValues"), key));
        }
        let title = eq(text(element, "instruction"), "") ? text(element, "gate") : text(element, "instruction");
        let leftLabel = 0; let rightLabel = 0;
        for (const pin of left) leftLabel = Math.max(leftLabel, measure(text(object(pin), "name"), 10));
        for (const pin of right) rightLabel = Math.max(rightLabel, measure(text(object(pin), "name"), 10));
        let half = Math.ceil(Math.max(Math.max(144, leftLabel + rightLabel + 30), Math.max(measure(title, 11) + 24, measure(join(types, " / "), 10) + 24)) / 2);
        let leftY = 0; let rightY = 0; let leftExtent = half; let rightExtent = half;
        for (const entry of left) { let pin = object(entry); put(pin, "y", leftY); leftY += number(pin, "rowHeight"); if (!flag(pin, "power")) leftExtent = Math.max(leftExtent, half + number(pin, "cardWidth") + 20); }
        for (const entry of right) { let pin = object(entry); put(pin, "y", rightY); rightY += number(pin, "rowHeight"); if (!flag(pin, "power")) rightExtent = Math.max(rightExtent, half + number(pin, "cardWidth") + 20); }
        let result = object();
        put(result, "left", left); put(result, "right", right); put(result, "types", types); put(result, "halfWidth", half);
        put(result, "top", length(types) > 0 ? -42 : -28); put(result, "bottom", Math.max(Math.max(leftY, rightY), 28) - 14);
        let cmp = comparison(title);
        if (!eq(cmp, "")) {
            let extent = 0; half = Math.max(18, Math.max(Math.ceil(measure(join(types, " / "), 10) / 2) + 5, Math.ceil(measure(cmp, 11) / 2) + 5));
            for (let index = 1; index <= 2; index++) {
                let lines = array(); let pin = child(pins, "operand" + numeric(index));
                if (!has(pin, "name")) pin = child(pins, "in" + numeric(index));
                for (const connection of list(pin, "connections")) {
                    let address = ""; let field = 0;
                    for (const part of parts(visible(string(connection)), " · ")) { if (field >= 2) address += (eq(address, "") ? "" : " · ") + part; field++; }
                    if (!eq(address, "")) add(lines, address);
                    for (const line of wrapSignal(head(visible(string(connection))))) add(lines, line);
                }
                if (length(lines) == 0) add(lines, "Not connected");
                for (const line of lines) extent = Math.max(extent, measure(string(line), 10) / 2 + 6);
                put(result, "operand" + numeric(index) + "Lines", lines);
            }
            extent = Math.max(extent, half + 18); leftExtent = extent; rightExtent = extent;
            put(result, "comparison", cmp); put(result, "halfWidth", half); put(result, "top", -16);
            put(result, "bottom", 25 + length(list(result, "operand2Lines")) * 12); put(result, "topExtent", 25 + length(list(result, "operand1Lines")) * 12);
        }
        put(result, "leftExtent", leftExtent); put(result, "rightExtent", rightExtent); put(result, "width", leftExtent + rightExtent);
        put(result, "height", number(result, "bottom"));
        return result;
    }

    export function pinPoint(block, name, output) {
        let result = object(); let x = (output ? 1 : -1) * number(block, "halfWidth"); let y = 0;
        if (eq(pinName(name), "operand")) {
            let count = 0; let inout = "";
            for (const entry of list(block, "left")) if (eq(text(object(entry), "direction"), "IN_OUT")) { count++; inout = text(object(entry), "name"); }
            if (count == 1) name = inout;
        }
        if (has(block, "comparison")) {
            if (eq(pinName(name), "operand1") || eq(pinName(name), "operand2")) { x = 0; y = eq(pinName(name), "operand1") ? -16 : 16; }
        } else {
            for (const entry of list(block, "left")) if (eq(pinName(text(object(entry), "name")), pinName(name))) { x = -number(block, "halfWidth"); y = number(object(entry), "y"); }
            for (const entry of list(block, "right")) if (eq(pinName(text(object(entry), "name")), pinName(name))) { x = number(block, "halfWidth"); y = number(object(entry), "y"); }
        }
        put(result, "x", x); put(result, "y", y); return result;
    }

    export function scene(program, network) {
        let blocks = object(); let elements = child(network, "elements");
        for (const id of keys(elements)) if (eq(text(child(elements, id), "kind"), "FUNCTION") || eq(text(child(elements, id), "kind"), "CALL")) put(blocks, id, instructionGeometry(program, network, id));
        let layout = layoutSized(network, blocks); let positions = child(layout, "positions"); let nextTop = 65;
        for (const entry of list(network, "rungs")) {
            let ids = list(object(entry), "elementIds"); let top = nextTop;
            let first = true;
            for (const id of byX(ids, positions)) { let extent = has(child(blocks, id), "topExtent") ? number(child(blocks, id), "topExtent") : 65; let value = number(child(positions, id), "y") - extent; top = first ? value : Math.min(top, value); first = false; }
            let shift = Math.max(0, nextTop - top);
            for (const id of byX(ids, positions)) put(child(positions, id), "y", number(child(positions, id), "y") + shift);
            for (const id of byX(ids, positions)) {
                let block = child(blocks, id); let position = child(positions, id);
                if (has(blocks, id) && !has(block, "comparison")) {
                    let nextY = 0;
                    for (const pinEntry of list(block, "left")) {
                        let pin = object(pinEntry); let sourceY = number(pin, "y"); let found = false;
                        for (const edgeEntry of list(child(elements, id), "incoming")) {
                            let edge = object(edgeEntry); let source = text(edge, "fromElementId");
                            if (!eq(pinName(text(edge, "toPin")), pinName(text(pin, "name"))) || !has(positions, source)) continue;
                            let value = number(child(positions, source), "y") + (has(blocks, source) ? number(pinPoint(child(blocks, source), text(edge, "fromPin"), true), "y") : 0) - number(position, "y");
                            sourceY = found ? Math.max(sourceY, value) : value; found = true;
                        }
                        let y = Math.max(nextY, sourceY); put(pin, "y", y); nextY = y + number(pin, "rowHeight");
                    }
                    put(block, "bottom", Math.max(number(block, "bottom"), nextY - 14));
                }
                nextTop = Math.max(nextTop, number(position, "y") + (has(blocks, id) ? number(block, "bottom") : 35) + 70);
                put(layout, "height", Math.max(number(layout, "height"), number(position, "y") + (has(blocks, id) ? number(block, "bottom") : 35) + 30));
            }
        }
        let result = object(); put(result, "layout", layout); put(result, "blocks", blocks); return result;
    }

    export function svgText(x, y, anchor, fill, size, value) {
        return "<text x=\"" + numeric(x) + "\" y=\"" + numeric(y) + "\" text-anchor=\"" + anchor + "\" fill=\"" + fill + "\" font-size=\"" + numeric(size) + "\">" + escape(value) + "</text>";
    }

    export function drawInstruction(element, block, stroke, inputStroke) {
        let half = number(block, "halfWidth"); let top = number(block, "top"); let bottom = number(block, "bottom");
        let svg = "<g font-family=\"Arial\">";
        if (has(block, "comparison")) {
            svg += "<rect x=\"" + numeric(-half) + "\" y=\"-16\" width=\"" + numeric(half * 2) + "\" height=\"32\" fill=\"white\"/>";
            svg += "<path d=\"M " + numeric(-half) + " -16 V 16 M " + numeric(half) + " -16 V 16\" stroke=\"#15212b\"/>";
            svg += "<line x1=\"" + numeric(-half - 18) + "\" x2=\"" + numeric(-half) + "\"" + wireStyle(inputStroke) + "/><line x1=\"" + numeric(half) + "\" x2=\"" + numeric(half + 18) + "\"" + wireStyle(stroke) + "/>";
            svg += svgText(0, -3, "middle", "#15212b", 11, text(block, "comparison")) + svgText(0, 11, "middle", "#15212b", 10, join(list(block, "types"), " / "));
            for (let side = 1; side <= 2; side++) {
                let lines = list(block, "operand" + numeric(side) + "Lines"); let index = 0;
                for (const line of lines) { let value = string(line); svg += svgText(0, side == 1 ? -23 - (length(lines) - index - 1) * 12 : 28 + index * 12, "middle", value.startsWith("%") ? "#1599aa" : "#155b8c", 10, value); index++; }
            }
        } else {
            let instances = array(); if (has(element, "instanceDbNumber")) add(instances, "%DB" + numeric(number(element, "instanceDbNumber")));
            let instance = text(element, "instanceName");
            for (let offset = 0; offset < stringLength(instance); offset += 26) add(instances, slice(instance, offset, offset + 26));
            let index = 0; for (const line of instances) { svg += svgText(0, top - 8 - (length(instances) - index - 1) * 12, "middle", index == 0 && has(element, "instanceDbNumber") ? "#1599aa" : "#155b8c", 10, string(line)); index++; }
            svg += "<rect x=\"" + numeric(-half) + "\" y=\"" + numeric(top) + "\" width=\"" + numeric(half * 2) + "\" height=\"" + numeric(bottom - top) + "\" fill=\"#e1e1e9\" stroke=\"#b9bcc8\"/>";
            svg += "<rect x=\"" + numeric(-half) + "\" y=\"" + numeric(top) + "\" width=\"" + numeric(half * 2) + "\" height=\"" + numeric(-14 - top) + "\" fill=\"#c8cad7\"/>";
            svg += svgText(0, top + 12, "middle", "#15212b", 11, eq(text(element, "instruction"), "") ? text(element, "gate") : text(element, "instruction"));
            if (length(list(block, "types")) > 0) svg += svgText(0, top + 26, "middle", "#205c70", 10, join(list(block, "types"), " / "));
            for (let side = -1; side <= 1; side += 2) for (const entry of list(block, side < 0 ? "left" : "right")) {
                let pin = object(entry); let x = side * half; let y = number(pin, "y");
                let pinStroke = flag(pin, "power") ? side < 0 ? inputStroke : stroke : "#e49a16";
                svg += "<g transform=\"translate(0," + numeric(y) + ")\"><title>" + escape(text(pin, "name") + ": " + join(list(pin, "connections"), "; ")) + "</title>";
                svg += "<line x1=\"" + numeric(x) + "\" x2=\"" + numeric(x + side * 18) + "\" stroke-width=\"1.5\"" + wireStyle(pinStroke) + "/>";
                let label = eq(text(pin, "direction"), "IN_OUT") ? "↔ " + text(pin, "name") : text(pin, "name");
                if (eq(normalized(label), "box input") || eq(normalized(label), "box output")) label = "";
                svg += svgText(x - side * 5, 4, side < 0 ? "start" : "end", flag(pin, "power") ? pinStroke : "#15212b", 10, label);
                if (!flag(pin, "power")) {
                    svg += "<rect x=\"" + numeric(side < 0 ? x - 20 - number(pin, "cardWidth") : x + 20) + "\" y=\"-10\" width=\"" + numeric(number(pin, "cardWidth")) + "\" height=\"" + numeric(number(pin, "cardHeight")) + "\" rx=\"2\" fill=\"#f8fafc\" stroke=\"#dce2e9\"/>";
                    let lineIndex = 0;
                    for (const line of list(pin, "labelLines")) { svg += svgText(x + side * 24, 4 + lineIndex * 12, side < 0 ? "end" : "start", "#155b8c", 10, string(line)); lineIndex++; }
                }
                svg += "</g>";
            }
        }
        return svg + "</g>";
    }

    export function halfWidth(element) { return eq(text(element, "kind"), "OR") || eq(text(element, "kind"), "CONTACT") || eq(text(element, "kind"), "COIL") ? 70 : 18; }

    export function renderSvg(program, network, snapshot) {
        let drawing = scene(program, network); let layout = child(drawing, "layout"); let blocks = child(drawing, "blocks");
        let positions = child(layout, "positions"); let elements = child(network, "elements");
        let width = number(layout, "width"); let height = number(layout, "height");
        let svg = "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 " + numeric(width) + " " + numeric(height) + "\" role=\"img\" aria-label=\"Ladder network " + numeric(number(network, "position")) + ": " + escape(text(network, "title")) + "\" style=\"display:block;width:100%;min-width:" + numeric(width) + "px;font-family:Arial,sans-serif\">";
        svg += "<rect width=\"" + numeric(width) + "\" height=\"" + numeric(height) + "\" fill=\"white\"/><text x=\"18\" y=\"22\" fill=\"#15212b\" font-size=\"13\" font-weight=\"bold\">" + escape(text(program, "name")) + " · Network " + numeric(number(network, "position")) + ": " + escape(text(network, "title")) + "</text>";
        svg += "<line x1=\"44\" x2=\"44\" y1=\"65\" y2=\"" + numeric(height - 25) + "\" stroke=\"" + color("$power", snapshot) + "\" stroke-width=\"2\"/>";
        for (const id of keys(elements)) {
            for (const entry of list(child(elements, id), "outgoing")) {
                let edge = object(entry);
                let from = text(edge, "fromElementId"); let to = text(edge, "toElementId");
                if (!has(positions, to) || (!has(positions, from) && !eq(from, "$power"))) continue;
                let source = child(positions, from); let target = child(positions, to);
                let sourcePin = pinPoint(child(blocks, from), text(edge, "fromPin"), true); let targetPin = pinPoint(child(blocks, to), text(edge, "toPin"), false);
                let x1 = has(positions, from) ? number(source, "x") + (has(blocks, from) ? number(sourcePin, "x") : halfWidth(child(elements, from))) : 44;
                let y2 = number(target, "y") + number(targetPin, "y");
                let y1 = has(positions, from) ? number(source, "y") + number(sourcePin, "y") : y2;
                let x2 = number(target, "x") + (has(blocks, to) ? number(targetPin, "x") : -halfWidth(child(elements, to)));
                let bend = eq(text(child(elements, to), "kind"), "OR") ? x2 : x1 + Math.min(48, (x2 - x1) / 2);
                let path = "M " + numeric(x1) + " " + numeric(y1) + " H " + numeric(x2);
                if (y1 != y2) path = "M " + numeric(x1) + " " + numeric(y1) + " H " + numeric(bend) + " V " + numeric(y2) + " H " + numeric(x2);
                let stroke = color(from, snapshot);
                svg += "<path d=\"" + path + "\" fill=\"none\"" + wireStyle(stroke) + " stroke-width=\"2\"/>";
            }
        }
        for (const id of keys(positions)) {
            let point = child(positions, id); let element = child(elements, id);
            let symbol = child(child(program, "symbols"), text(child(element, "operandRefs"), "operand"));
            let kind = text(element, "kind"); let coil = eq(kind, "COIL");
            let negated = contains(list(element, "negatedPins"), "operand");
            let label = text(symbol, "name"); if (eq(label, "")) label = eq(kind, "OR") ? "" : text(element, "gate");
            let stroke = color(id, snapshot); let node = child(child(snapshot, "nodes"), id);
            let symbolStroke = stateColor(has(node, "operand") ? text(child(node, "operand"), "state") : coil ? text(node, "expectedValue") : "UNKNOWN");
            svg += "<g data-element-id=\"" + escape(id) + "\" transform=\"translate(" + numeric(number(point, "x")) + "," + numeric(number(point, "y")) + ")\"";
            if (coil) svg += " role=\"button\" tabindex=\"0\" aria-label=\"Explain coil " + escape(label) + "\" style=\"cursor:pointer\"";
            svg += "><title>" + escape(text(symbol, "address") + " " + label) + "</title>";
            if (coil) svg += "<rect x=\"-30\" y=\"-65\" width=\"60\" height=\"85\" fill=\"transparent\"/>";
            if (contains(list(snapshot, "blockingContactIds"), id)) svg += "<rect x=\"-30\" y=\"-18\" width=\"60\" height=\"36\" rx=\"5\" fill=\"#edf0f3\" stroke=\"#2455ff\"/>";
            if (contains(list(snapshot, "writerIds"), id) || eq(text(snapshot, "coilId"), id)) svg += "<rect x=\"-29\" y=\"-19\" width=\"58\" height=\"38\" rx=\"5\" fill=\"#eef3ff\" stroke=\"#497bcc\"/>";
            if (eq(kind, "CONTACT") || coil) {
                svg += "<line x1=\"-70\" x2=\"-18\"" + wireStyle(stateColor(text(node, "input"))) + " stroke-width=\"2\"/><line x1=\"18\" x2=\"70\"" + wireStyle(stroke) + " stroke-width=\"2\"/>";
                let path = coil ? "M -7 -12 Q -18 0 -7 12 M 7 -12 Q 18 0 7 12" : "M -6 -11 V 11 M 6 -11 V 11";
                let leads = coil ? "M -18 0 H -12 M 12 0 H 18" : "M -18 0 H -6 M 6 0 H 18";
                svg += "<g stroke=\"" + symbolStroke + "\" stroke-width=\"2\" fill=\"none\"><path d=\"" + leads + "\"" + wireStyle(symbolStroke) + "/><path d=\"" + path + "\"/>";
                if (negated) svg += "<path d=\"M -10 12 L 10 -12\"/>";
                svg += "</g>";
            } else if (eq(kind, "OR")) svg += "<line x1=\"-70\" x2=\"0\"" + wireStyle(stateColor(text(node, "input"))) + " stroke-width=\"2\"/><line x1=\"0\" x2=\"70\"" + wireStyle(stroke) + " stroke-width=\"2\"/><circle r=\"3\" fill=\"" + stroke + "\"/>";
            else if (has(blocks, id)) svg += drawInstruction(element, child(blocks, id), stroke, stateColor(text(node, "input")));
            else svg += "<rect x=\"-18\" y=\"-14\" width=\"36\" height=\"28\" fill=\"#fff3d4\" stroke=\"#b67b17\"/><text text-anchor=\"middle\" y=\"4\" fill=\"#80500b\" font-size=\"11\">?</text>";
            if (!eq(kind, "OR") && !has(blocks, id)) {
                svg += "<g font-size=\"12\" text-anchor=\"middle\" fill=\"#007e9b\"><text y=\"-52\">" + escape(text(symbol, "address")) + "</text>";
                let split = stringLength(label) < 28 ? stringLength(label) : lastDot(label) > 0 ? lastDot(label) + 1 : 27;
                svg += "<text y=\"-36\">" + escape(slice(label, 0, split)) + "</text>";
                if (split < stringLength(label)) svg += "<text y=\"-22\">" + escape(slice(label, split, stringLength(label))) + "</text>";
                svg += "</g>";
            }
            if (has(node, "operand") || coil) {
                svg += "<text y=\"30\" text-anchor=\"middle\" fill=\"#5b6778\" font-size=\"10\">Value: " + escape(coil ? text(node, "expectedValue") : text(child(node, "operand"), "state"));
                svg += "</text>";
            }
            if (flag(point, "terminal")) svg += "<line x1=\"" + numeric(has(blocks, id) ? number(child(blocks, id), "halfWidth") : halfWidth(element)) + "\" x2=\"" + numeric(has(blocks, id) ? number(child(blocks, id), "halfWidth") + 28 : width - 30 - number(point, "x")) + "\"" + wireStyle(stroke) + " stroke-width=\"2\"/>";
            svg += "</g>";
        }
        return svg + "</svg>";
    }
    