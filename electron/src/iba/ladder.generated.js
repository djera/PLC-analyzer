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

    export function localKey(program, refId) {
        let symbol = child(child(program, "symbols"), refId);
        let name = text(symbol, "name");
        return eq(text(symbol, "memAddress"), "") && name.startsWith("#") ? name : "";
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
            if (writesOperand(element, pin) && !eq(text(child(element, "pinDirections"), pin), "IN_OUT")) continue;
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
        let elements = child(network, "elements");
        let positions = object();
        let issues = array();
        let baseRow = 0;
        for (const entry of list(network, "rungs")) {
            let ids = list(object(entry), "elementIds");
            let members = object();
            let ranks = object();
            let visiting = object();
            let rows = object();
            let state = object();
            let terminals = array();
            for (const item of ids) put(members, string(item), true);
            let lastColumn = 3;
            for (const item of ids) lastColumn = Math.max(lastColumn, rank(string(item), elements, members, ranks, visiting, issues));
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
            for (const item of ids) {
                let id = string(item);
                if (!has(rows, id)) place(id, number(state, "maxRow") + 1, elements, members, rows, state);
                let point = object();
                let terminal = contains(terminals, id);
                put(point, "x", 140 + ((terminal ? lastColumn : number(ranks, id)) - 1) * 210);
                put(point, "y", 100 + (baseRow + number(rows, id)) * 105);
                put(point, "terminal", terminal);
                put(positions, id, point);
            }
            baseRow += number(state, "maxRow") + 1.45;
        }
        let width = 820;
        let height = 185;
        for (const id of keys(positions)) {
            width = Math.max(width, number(child(positions, id), "x") + 95);
            height = Math.max(height, number(child(positions, id), "y") + 65);
        }
        for (const id of keys(positions)) {
            let point = child(positions, id);
            if (flag(point, "terminal")) put(point, "x", width - 90);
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
        let age = capturedAt - number(reading, "lastUpdateTime");
        let fresh = connected && has(readings, address) && has(reading, "lastUpdateTime") && !flag(reading, "stale") && age >= -1000 && age <= 2000;
        let raw = fresh ? normalized(text(reading, "actualValue")) : "";
        let state = eq(raw, "true") || eq(raw, "1") ? "ON" : eq(raw, "false") || eq(raw, "0") ? "OFF" : "UNKNOWN";
        let reason = !connected ? "Disconnected" : eq(address, "") ? "No matching readable address" : !has(readings, address) ? "Not observed" : !fresh ? "Reading outside the 2-second snapshot window" : eq(state, "UNKNOWN") ? "Not a Boolean reading" : "";
        let result = object();
        put(result, "refId", refId); put(result, "name", eq(text(symbol, "name"), "") ? refId : text(symbol, "name"));
        put(result, "address", text(symbol, "address")); put(result, "state", state); put(result, "reason", reason);
        put(result, "lastUpdateTime", reading["lastUpdateTime"]); put(result, "value", reading["actualValue"]);
        let literal = normalized(text(symbol, "name"));
        if (eq(address, "") && eq(text(symbol, "address"), "") && (eq(literal, "1") || eq(literal, "0"))) {
            let value = eq(literal, "1");
            put(result, "state", value ? "ON" : "OFF"); put(result, "reason", "");
            put(result, "value", value);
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
        put(visiting, id, true);
        let pinStates = object();
        for (const entry of list(element, "incoming")) {
            let edge = object(entry);
            let pin = text(edge, "toPin");
            if (!has(pinStates, pin)) put(pinStates, pin, array());
            let parent = text(edge, "fromElementId");
            if (ordered) {
                if (!has(nodes, parent)) add(issues, "Upstream element " + parent + " was not evaluated before " + id);
                add(list(pinStates, pin), has(nodes, parent) ? text(child(nodes, parent), "output") : "UNKNOWN");
            } else add(list(pinStates, pin), evaluate(parent, program, network, readings, connected, capturedAt, nodes, samples, visiting, issues, memory, false));
        }
        let inputs = array();
        for (const pin of keys(pinStates)) {
            let state = any(list(pinStates, pin));
            add(inputs, contains(list(element, "negatedPins"), pin) ? invert(state) : state);
        }
        let kind = text(element, "kind");
        if (eq(kind, "OR") && length(inputs) < number(child(element, "templateValues"), "Card")) add(inputs, "UNKNOWN");
        let input = any(inputs);
        let refId = text(child(element, "operandRefs"), "operand");
        let operand = object();
        if (!eq(refId, "")) operand = copy(sample(refId, program, readings, connected, capturedAt, samples));
        let key = localKey(program, refId);
        if (!eq(key, "") && has(memory, key)) {
            let stored = child(memory, key);
            put(operand, "state", text(stored, "state")); put(operand, "value", stored["value"]);
            put(operand, "reason", "Computed from preceding write"); put(operand, "sourceElementId", text(stored, "sourceElementId"));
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
            if (eq(pin, "operand")) {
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
        if (!has(snapshot, "nodes")) return "#15212b";
        let nodes = child(snapshot, "nodes");
        if (!has(nodes, id)) return "#cbd2da";
        let state = text(child(nodes, id), "output");
        return eq(state, "ON") ? "#128446" : eq(state, "OFF") ? "#c23636" : "#8993a3";
    }

    export function halfWidth(element) { return eq(text(element, "kind"), "OR") ? 0 : 18; }

    export function renderSvg(program, network, snapshot) {
        let layout = layoutNetwork(network);
        let positions = child(layout, "positions"); let elements = child(network, "elements");
        let width = number(layout, "width"); let height = number(layout, "height");
        let svg = "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 " + numeric(width) + " " + numeric(height) + "\" role=\"img\" aria-label=\"Ladder network " + numeric(number(network, "position")) + ": " + escape(text(network, "title")) + "\" style=\"display:block;width:100%;min-width:750px;font-family:Arial,sans-serif\">";
        svg += "<rect width=\"" + numeric(width) + "\" height=\"" + numeric(height) + "\" fill=\"white\"/><text x=\"18\" y=\"22\" fill=\"#15212b\" font-size=\"13\" font-weight=\"bold\">" + escape(text(program, "name")) + " · Network " + numeric(number(network, "position")) + ": " + escape(text(network, "title")) + "</text>";
        if (has(snapshot, "capturedAt")) svg += "<text x=\"18\" y=\"42\" fill=\"#5b6778\" font-size=\"11\">Snapshot: " + numeric(number(snapshot, "capturedAt")) + " · green: power ON · red: power OFF · gray: unknown</text>";
        svg += "<line x1=\"44\" x2=\"44\" y1=\"65\" y2=\"" + numeric(height - 25) + "\" stroke=\"" + color("$power", snapshot) + "\" stroke-width=\"2\"/>";
        for (const id of keys(elements)) {
            for (const entry of list(child(elements, id), "outgoing")) {
                let edge = object(entry);
                let from = text(edge, "fromElementId"); let to = text(edge, "toElementId");
                if (!has(positions, to) || (!has(positions, from) && !eq(from, "$power"))) continue;
                let source = child(positions, from); let target = child(positions, to);
                let x1 = has(positions, from) ? number(source, "x") + halfWidth(child(elements, from)) : 44;
                let y1 = has(positions, from) ? number(source, "y") : number(target, "y");
                let x2 = number(target, "x") - halfWidth(child(elements, to)); let y2 = number(target, "y");
                let bend = eq(text(child(elements, to), "kind"), "OR") ? x2 : x1 + Math.min(48, (x2 - x1) / 2);
                let path = "M " + numeric(x1) + " " + numeric(y1) + " H " + numeric(x2);
                if (y1 != y2) path = "M " + numeric(x1) + " " + numeric(y1) + " H " + numeric(bend) + " V " + numeric(y2) + " H " + numeric(x2);
                let stroke = has(snapshot, "nodes") && !has(child(snapshot, "nodes"), to) ? "#cbd2da" : color(from, snapshot);
                svg += "<path d=\"" + path + "\" fill=\"none\" stroke=\"" + stroke + "\" stroke-width=\"2\"/>";
            }
        }
        for (const id of keys(positions)) {
            let point = child(positions, id); let element = child(elements, id);
            let symbol = child(child(program, "symbols"), text(child(element, "operandRefs"), "operand"));
            let kind = text(element, "kind"); let coil = eq(kind, "COIL");
            let negated = contains(list(element, "negatedPins"), "operand");
            let label = text(symbol, "name"); if (eq(label, "")) label = eq(kind, "OR") ? "" : text(element, "gate");
            let stroke = color(id, snapshot);
            svg += "<g data-element-id=\"" + escape(id) + "\" transform=\"translate(" + numeric(number(point, "x")) + "," + numeric(number(point, "y")) + ")\"";
            if (coil) svg += " role=\"button\" tabindex=\"0\" aria-label=\"Explain coil " + escape(label) + "\" style=\"cursor:pointer\"";
            svg += "><title>" + escape(text(symbol, "address") + " " + label) + "</title>";
            if (coil) svg += "<rect x=\"-30\" y=\"-65\" width=\"60\" height=\"85\" fill=\"transparent\"/>";
            if (contains(list(snapshot, "blockingContactIds"), id)) svg += "<rect x=\"-30\" y=\"-18\" width=\"60\" height=\"36\" rx=\"5\" fill=\"#ffe5e5\" stroke=\"#c23636\"/>";
            if (contains(list(snapshot, "writerIds"), id) || eq(text(snapshot, "coilId"), id)) svg += "<rect x=\"-29\" y=\"-19\" width=\"58\" height=\"38\" rx=\"5\" fill=\"#eef3ff\" stroke=\"#497bcc\"/>";
            if (eq(kind, "CONTACT") || coil) {
                let path = coil ? "M -18 0 H -12 M 12 0 H 18 M -7 -12 Q -18 0 -7 12 M 7 -12 Q 18 0 7 12" : "M -18 0 H -6 M 6 0 H 18 M -6 -11 V 11 M 6 -11 V 11";
                svg += "<g stroke=\"" + stroke + "\" stroke-width=\"2\" fill=\"none\"><path d=\"" + path + "\"/>";
                if (negated) svg += "<path d=\"M -10 12 L 10 -12\"/>";
                svg += "</g>";
            } else if (eq(kind, "OR")) svg += "<circle r=\"3\" fill=\"" + stroke + "\"/>";
            else svg += "<rect x=\"-18\" y=\"-14\" width=\"36\" height=\"28\" fill=\"#fff3d4\" stroke=\"#b67b17\"/><text text-anchor=\"middle\" y=\"4\" fill=\"#80500b\" font-size=\"11\">?</text>";
            if (!eq(kind, "OR")) {
                svg += "<g font-size=\"12\" text-anchor=\"middle\" fill=\"#007e9b\"><text y=\"-52\">" + escape(text(symbol, "address")) + "</text>";
                let split = stringLength(label) < 28 ? stringLength(label) : lastDot(label) > 0 ? lastDot(label) + 1 : 27;
                svg += "<text y=\"-36\">" + escape(slice(label, 0, split)) + "</text>";
                if (split < stringLength(label)) svg += "<text y=\"-22\">" + escape(slice(label, split, stringLength(label))) + "</text>";
                svg += "</g>";
            }
            let node = child(child(snapshot, "nodes"), id);
            if (has(node, "operand")) {
                svg += "<text y=\"30\" text-anchor=\"middle\" fill=\"#5b6778\" font-size=\"10\">Value: " + escape(text(child(node, "operand"), "state"));
                if (coil) svg += " · expected: " + escape(text(node, "expectedValue"));
                svg += "</text>";
            }
            if (flag(point, "terminal")) svg += "<line x1=\"18\" x2=\"46\" y1=\"0\" y2=\"0\" stroke=\"" + stroke + "\" stroke-width=\"2\"/>";
            svg += "</g>";
        }
        return svg + "</svg>";
    }
    