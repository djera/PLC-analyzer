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
const floating = (value, real) => {
  const raw = value.trim().replace(/^(REAL|LREAL)#/i, '');
  if (!/^[+-]?(?:[0-9]+(?:\.[0-9]*)?|\.[0-9]+)(?:[eE][+-]?[0-9]+)?$/.test(raw)) return NaN;
  const result = real ? Math.fround(Number(raw)) : Number(raw);
  return Number.isFinite(result) ? result : NaN;
};
const finite = value => Number.isFinite(value);
const position = state => Number(state.position || 0);
const character = (text, offset) => offset >= text.length ? '' : text.substring(offset, offset + 1);
const digit = value => /^[0-9]$/.test(value);
const letter = value => /^[A-Za-z_]$/.test(value);
const fail = message => { throw new Error(message); };
const errorMessage = error => error.message || 'Invalid calculation';
const roundValue = (value, real) => real ? Math.fround(value) : value;
const roundedInteger = value => {
  const lower = Math.floor(value), fraction = value - lower;
  const rounded = fraction < 0.5 ? lower : fraction > 0.5 ? lower + 1 : lower % 2 === 0 ? lower : lower + 1;
  return BigInt(rounded).toString();
};
const scaleDecimal = value => {
  const raw = String(value);
  if (!raw.includes('e')) return raw;
  const [mantissa, exponent] = raw.split('e'), sign = mantissa.startsWith('-') ? '-' : '';
  const unsigned = sign ? mantissa.slice(1) : mantissa, digits = unsigned.replace('.', '');
  const point = (unsigned.includes('.') ? unsigned.indexOf('.') : unsigned.length) + Number(exponent);
  return sign + (point <= 0 ? '0.' + '0'.repeat(-point) + digits : point >= digits.length
    ? digits + '0'.repeat(point - digits.length) : digits.slice(0, point) + '.' + digits.slice(point));
};
const orBits = (first, second, width) => {
  const parse = value => {
    let raw = value.trim().replaceAll('_', '').toUpperCase().replace(/^(BOOL|BYTE|WORD|DWORD|LWORD|B|W|DW|LW)#/, '');
    if (raw === 'TRUE') raw = '1'; else if (raw === 'FALSE') raw = '0';
    let prefix = ''; let digits = /^[0-9]+$/;
    if (raw.startsWith('16#')) { raw = raw.substring(3); prefix = '0x'; digits = /^[0-9A-F]+$/; }
    else if (raw.startsWith('8#')) { raw = raw.substring(2); prefix = '0o'; digits = /^[0-7]+$/; }
    else if (raw.startsWith('2#')) { raw = raw.substring(2); prefix = '0b'; digits = /^[01]+$/; }
    else if (raw.startsWith('0X')) { raw = raw.substring(2); prefix = '0x'; digits = /^[0-9A-F]+$/; }
    if (!digits.test(raw)) throw new Error('Invalid bit-string operand');
    const result = BigInt(prefix + raw);
    if (result >= (1n << BigInt(width))) throw new Error('Operand outside selected type range');
    return result;
  };
  return (parse(first) | parse(second)).toString();
};
const localPattern = name => name.replace(/[|\\{}()[\]^$+*?.]/g, '\\$&') + '(?![A-Za-z0-9_])';
const localToken = (value,name) => new RegExp(localPattern(name)).test(value);
const replaceLocalToken = (value,name,replacement) => value.replace(new RegExp(localPattern(name),'g'), () => replacement);
const shiftRight = (value, positions, type) => {
  const name = normalized(type);
  const width = {byte:8,sint:8,usint:8,word:16,int:16,uint:16,dword:32,dint:32,udint:32,lword:64,lint:64,ulint:64}[name];
  if (!width) throw new Error('Unsupported SHR type: ' + type);
  const raw = positions.trim().replace(/_/g,'').replace(/^(USINT|UINT|UDINT|ULINT)#/i,'');
  if (!/^[+]?[0-9]+$/.test(raw)) throw new Error('SHR requires a nonnegative shift count');
  const count = BigInt(raw);
  if (count > 18446744073709551615n) throw new Error('SHR count outside ULINT range');
  const distance = count > BigInt(width) ? BigInt(width) : count;
  const input = ['byte','word','dword','lword'].includes(name) ? BigInt(orBits(value,'0',width)) : BigInt(integerOperation('ADD',[value],name));
  return (input >> distance).toString();
};
const stringCapacity = type => {
  const match = /^(W?STRING)(?:\[([0-9]+)\])?$/.exec(type.trim().toUpperCase());
  if (!match) throw new Error('S_MOVE requires STRING or WSTRING');
  const maximum = match[1] === 'WSTRING' ? 65534 : 254;
  const length = match[2] === undefined ? maximum : Number(match[2]);
  if (length < 1 || length > maximum) throw new Error('Invalid string capacity');
  return length;
};
const orderedNetworks = program => [...list(program, 'networks')].sort((a,b) => number(a,'position') - number(b,'position'));
const integerOperation = (operation, values, type) => {
  const name = normalized(type);
  const widths = {sint:8,usint:8,int:16,uint:16,dint:32,udint:32,lint:64,ulint:64};
  const width = widths[name];
  if (!width) throw new Error('Unsupported integer type: ' + type);
  const unsigned = name.startsWith('u');
  const minimum = unsigned ? 0n : -(1n << BigInt(width-1));
  const maximum = (1n << BigInt(unsigned ? width : width-1)) - 1n;
  const operands = values.map(value => {
    const raw = String(value).trim().replace(/^(SINT|USINT|INT|UINT|DINT|UDINT|LINT|ULINT)#/i,'');
    if (!/^[+-]?[0-9]+$/.test(raw)) throw new Error('Integer operand unavailable');
    const parsed = BigInt(raw);
    if (parsed < minimum || parsed > maximum) throw new Error('Integer operand outside ' + type + ' range');
    return parsed;
  });
  let result = operands[0];
  if (operation === 'INC') result += 1n;
  else if (operation === 'DEC') result -= 1n;
  else if (operation === 'ABS') result = result < 0n ? -result : result;
  else for (const next of operands.slice(1)) {
    if (operation === 'ADD') result += next;
    else if (operation === 'SUB') result -= next;
    else if (operation === 'MUL') result *= next;
    else if (operation === 'DIV') {
      if (next === 0n) throw new Error('Division by zero');
      result /= next;
    }
  }
  if (result < minimum || result > maximum) throw new Error('Integer result outside ' + type + ' range');
  return result.toString();
};
const integerComparison = (first, second, operator, type) => {
  const a = BigInt(integerOperation('ADD',[first],type));
  const b = BigInt(integerOperation('ADD',[second],type));
  return (operator === '==' ? a === b : operator === '<>' ? a !== b : operator === '>' ? a > b
    : operator === '>=' ? a >= b : operator === '<=' ? a <= b : a < b) ? 'ON' : 'OFF';
};

    export function assignmentInstruction(instruction) {
        return eq(instruction, "SHR") || eq(instruction, "S_MOVE") || eq(instruction, "MOVE") || eq(instruction, "ADD") || eq(instruction, "SUB") || eq(instruction, "MUL")
            || eq(instruction, "DIV") || eq(instruction, "ABS") || eq(instruction, "FLOOR") || eq(instruction, "INC") || eq(instruction, "DEC")
            || eq(instruction, "LIMIT") || eq(instruction, "SCALE_X");
    }

    export function scaleNumber(value, real) {
        let result = floating(value, real);
        if (!finite(result)) fail("SCALE_X input/result is not finite");
        if (result != 0 && Math.abs(result) < (real ? 1.1754943508222875e-38 : 2.2250738585072014e-308)) fail("SCALE_X number outside normalized floating-point range");
        return result;
    }

    export function calculateScale(values, sourceType, destinationType) {
        let result = object(); let source = normalized(sourceType); let destination = normalized(destinationType);
        try {
            for (const pin of parts("min|value|max", "|"))
                if (!has(values, pin) || eq(text(values, pin), "") || eq(normalized(text(values, pin)), "unknown")) fail("SCALE_X input is unavailable: " + pin);
            if (!eq(source, "real") && !eq(source, "lreal")) fail("SCALE_X source type is unavailable or unsupported");
            if (eq(destination, "")) fail("SCALE_X destination type is unavailable");
            let integer = !eq(destination, "real") && !eq(destination, "lreal");
            let lower = text(values, "min"); let upper = text(values, "max");
            if (integer) {
                if (eq(integerComparison(lower, upper, ">=", destination), "ON")) fail("SCALE_X MIN must be less than MAX (range error)");
                let bounds = array(); add(bounds, lower); lower = integerOperation("ADD", bounds, destination);
                bounds = array(); add(bounds, upper); upper = integerOperation("ADD", bounds, destination);
            }
            let mn = scaleNumber(lower, eq(destination, "real")); let mx = scaleNumber(upper, eq(destination, "real"));
            if (!integer && mn >= mx) fail("SCALE_X MIN must be less than MAX (range error)");
            let input = scaleNumber(text(values, "value"), eq(source, "real"));
            let real = eq(source, "real") && !eq(destination, "lreal");
            mn = roundValue(mn, real); mx = roundValue(mx, real);
            let span = roundValue(mx - mn, real);
            let product = roundValue(input * span, real);
            let scaled = roundValue(product + mn, real);
            if (!finite(span) || !finite(product) || !finite(scaled)) fail("SCALE_X result is not finite");
            if (integer) {
                let output = array(); add(output, roundedInteger(scaled));
                put(result, "value", integerOperation("ADD", output, destination));
            } else put(result, "value", scaleDecimal(scaleNumber(numeric(roundValue(scaled, eq(destination, "real"))), eq(destination, "real"))));
            put(result, "status", "OK"); put(result, "reason", "");
        } catch (error) {
            let reason = errorMessage(error);
            put(result, "status", reason.includes("unavailable") || reason.includes("unsupported") || reason.includes("Unsupported") ? "UNKNOWN" : "ERROR");
            put(result, "value", "UNKNOWN"); put(result, "reason", reason);
        }
        put(result, "outputType", destination); put(result, "sourceType", source);
        return result;
    }

    export function scaleSourceType(program, element) {
        let type = text(child(element, "templateValues"), "SrcType");
        if (!eq(type, "")) return type;
        for (const pin of keys(child(element, "operandRefs"))) if (eq(pinName(canonicalPin(element, pin)), "value")) {
            type = text(child(element, "pinTypes"), canonicalPin(element, pin));
            if (!eq(type, "")) return type;
            return text(child(child(program, "symbols"), text(child(element, "operandRefs"), pin)), "type");
        }
        return "";
    }

    export function valueState(value) {
        let raw = normalized(value);
        return eq(raw, "true") || eq(raw, "1") ? "ON" : eq(raw, "false") || eq(raw, "0") ? "OFF" : "UNKNOWN";
    }

    export function calculateAssignment(instruction, values, type) {
        let result = object(); let name = normalized(type);
        try {
            let operands = array();
            if (eq(instruction, "SHR")) {
                if (!has(values, "in") || !has(values, "n") || eq(text(values, "in"), "UNKNOWN") || eq(text(values, "n"), "UNKNOWN")) fail("SHR input is unavailable");
                add(operands, text(values, "in")); add(operands, text(values, "n"));
            } else if (eq(instruction, "S_MOVE") || eq(instruction, "MOVE") || eq(instruction, "ABS") || eq(instruction, "FLOOR")) {
                if (!has(values, "in") || eq(text(values, "in"), "UNKNOWN")) fail("Input is unavailable");
                add(operands, text(values, "in"));
            } else if (eq(instruction, "INC") || eq(instruction, "DEC")) {
                let pin = has(values, "inout") ? "inout" : "operand";
                if (!has(values, pin) || eq(text(values, pin), "UNKNOWN")) fail("Previous operand is unavailable");
                add(operands, text(values, pin));
            } else if (eq(instruction, "LIMIT")) {
                for (const pin of parts("mn|in|mx", "|")) {
                    if (!has(values, pin) || eq(text(values, pin), "UNKNOWN")) fail("LIMIT input is unavailable");
                    add(operands, text(values, pin));
                }
            } else {
                for (let index = 1; index <= 1024; index++) {
                    let pin = "in" + numeric(index);
                    if (!has(values, pin)) break;
                    if (eq(text(values, pin), "UNKNOWN")) fail("Input is unavailable");
                    add(operands, text(values, pin));
                }
                if (length(operands) < 2) fail("Two numeric inputs are required");
            }
            if (eq(instruction, "SHR")) put(result, "value", shiftRight(string(operands[0]), string(operands[1]), type));
            else if (eq(instruction, "S_MOVE")) {
                let value = string(operands[0]);
                put(result, "value", slice(value, 0, stringCapacity(type)));
            } else if (eq(instruction, "MOVE")) {
                let value = string(operands[0]);
                if (eq(name, "bool")) {
                    if (eq(valueState(value), "UNKNOWN")) fail("Boolean input is unavailable");
                    value = eq(valueState(value), "ON") ? "true" : "false";
                }
                put(result, "value", value);
            } else if (eq(instruction, "FLOOR")) {
                let value = floating(string(operands[0]), false);
                if (!finite(value) || Math.floor(value) < -2147483648.0 || Math.floor(value) > 2147483647.0) fail("FLOOR result is outside DINT range");
                put(result, "value", numeric(Math.floor(value))); name = "dint";
            } else if (eq(instruction, "LIMIT")) {
                let lower = string(operands[0]); let value = string(operands[1]); let upper = string(operands[2]);
                if (eq(name, "real") || eq(name, "lreal")) {
                    let real = eq(name, "real");
                    let mn = floating(lower, real); let inputValue = floating(value, real); let mx = floating(upper, real);
                    if (!finite(mn) || !finite(inputValue) || !finite(mx)) fail("Numeric input is unavailable");
                    if (mn > mx) fail("MN exceeds MX");
                    put(result, "value", numeric(roundValue(Math.max(mn, Math.min(inputValue, mx)), real)));
                } else {
                    if (eq(integerComparison(lower, upper, ">", name), "ON")) fail("MN exceeds MX");
                    if (eq(integerComparison(value, lower, "<", name), "ON")) value = lower;
                    else if (eq(integerComparison(value, upper, ">", name), "ON")) value = upper;
                    let selected = array(); add(selected, value);
                    put(result, "value", integerOperation("ADD", selected, name));
                }
            } else if (eq(name, "real") || eq(name, "lreal")) {
                let real = eq(name, "real");
                let value = floating(string(operands[0]), real);
                if (!finite(value)) fail("Numeric input is unavailable");
                if (eq(instruction, "ABS")) value = Math.abs(value);
                else if (eq(instruction, "INC") || eq(instruction, "DEC")) fail("INC/DEC requires an integer type");
                else for (let index = 1; index < length(operands); index++) {
                    let next = floating(string(operands[index]), real);
                    if (!finite(next)) fail("Numeric input is unavailable");
                    value = eq(instruction, "ADD") ? value + next : eq(instruction, "SUB") ? value - next : eq(instruction, "MUL") ? value * next : value / next;
                    value = roundValue(value, real);
                }
                if (!finite(value)) fail("Numeric result is not finite");
                put(result, "value", numeric(value));
            } else put(result, "value", integerOperation(instruction, operands, name));
            put(result, "status", "OK"); put(result, "reason", ""); put(result, "outputType", name);
        } catch (error) {
            let reason = errorMessage(error);
            put(result, "status", reason.includes("range") || reason.includes("shift count") || reason.includes("zero") || reason.includes("not finite") || reason.includes("MN exceeds MX") ? "ERROR" : "UNKNOWN");
            put(result, "value", "UNKNOWN"); put(result, "reason", reason);
        }
        return result;
    }

    export function assignmentType(program, element) {
        if (eq(text(element, "instruction"), "S_MOVE")) {
            for (const pin of keys(child(element, "operandRefs"))) if (writesOperand(element, pin)) {
                let symbol = child(child(program, "symbols"), text(child(element, "operandRefs"), pin));
                let type = text(symbol, "type"); if (eq(type, "")) type = "STRING";
                if (has(symbol, "stringMaxLength")) return "STRING[" + numeric(number(symbol, "stringMaxLength")) + "]";
                return type;
            }
            return "STRING";
        }
        for (const key of parts(eq(text(element, "instruction"), "SCALE_X") ? "DestType" : "DestType|SrcType|Type", "|")) if (!eq(text(child(element, "templateValues"), key), "")) return text(child(element, "templateValues"), key);
        for (const pin of keys(child(element, "operandRefs"))) {
            if (!writesOperand(element, pin)) continue;
            let type = text(child(element, "pinTypes"), canonicalPin(element, pin));
            if (!eq(type, "")) return type;
            type = text(child(child(program, "symbols"), text(child(element, "operandRefs"), pin)), "type");
            if (!eq(type, "")) return type;
        }
        return "";
    }

    export function operandDirection(element, pin) {
        let name = canonicalPin(element, pin);
        for (const candidate of keys(child(element, "pinDirections"))) if (eq(pinName(candidate), pinName(name))) return text(child(element, "pinDirections"), candidate);
        if (pinName(pin).startsWith("out")) for (const candidate of keys(child(element, "pinDirections")))
            if (eq(pinName(candidate), "out1")) return text(child(element, "pinDirections"), candidate);
        return "";
    }

    export function indexedLocalRefs(program, ref) {
        let result = array(); let source = text(child(child(program, "symbols"), ref), "name");
        if (localKey(program, ref).startsWith("local:")) return result;
        let seen = object();
        for (const candidate of keys(child(program, "symbols"))) {
            let key = localKey(program, candidate); let name = text(child(child(program, "symbols"), candidate), "name");
            if (key.startsWith("local:") && !eq(name, "") && !has(seen, key) && localToken(source, name)) {
                add(result, candidate); put(seen, key, true);
            }
        }
        return result;
    }

    export function operandReadKeys(program, element, pin) {
        let result = array(); let ref = text(child(element, "operandRefs"), pin);
        let retaining = (!eq(coilMode(element), "") && eq(pin, "operand")) || assignmentInstruction(text(element, "instruction"));
        if (!writesOperand(element, pin) || retaining || eq(operandDirection(element, pin), "IN_OUT")) add(result, localKey(program, ref));
        for (const entry of indexedLocalRefs(program, ref)) {
            let key = localKey(program, string(entry)); if (!contains(result, key)) add(result, key);
        }
        return result;
    }

    export function initialLocalMemory(program, capturedAt) {
        let memory = object();
        for (const ref of keys(child(program, "symbols"))) {
            let key = localKey(program, ref); if (!key.startsWith("local:") || has(memory, key)) continue;
            if (eq(text(child(child(program, "symbols"), ref), "scope"), "STL_STATE")
                    || eq(text(child(child(program, "symbols"), ref), "scope"), "SCL_STATE")
                    || eq(text(child(child(program, "symbols"), ref), "runtimeValuePolicy"), "CPU_CAPTURE_ONLY")
                    || eq(text(child(child(program, "symbols"), ref), "runtimeValuePolicy"), "CALLER_LOCAL")
                    || eq(text(child(child(program, "symbols"), ref), "runtimeValuePolicy"), "PROJECTED_CALL_INPUT")) {
                let unknown = object(); put(unknown, "value", "UNKNOWN"); put(unknown, "state", "UNKNOWN");
                put(unknown, "assumed", false); put(unknown, "source", eq(text(child(child(program, "symbols"), ref), "scope"), "STL_STATE")
                    ? "No established STL accumulator/status value" : "No established input value; resolve its writer or capture from CPU");
                put(memory, key, unknown); continue;
            }
            let bool = eq(normalized(text(child(child(program, "symbols"), ref), "type")), "bool");
            for (const entry of list(program, "networks")) for (const id of keys(child(object(entry), "elements"))) {
                let element = child(child(object(entry), "elements"), id);
                for (const pin of keys(child(element, "operandRefs"))) if (eq(localKey(program, text(child(element, "operandRefs"), pin)), key)
                    && (eq(text(element, "kind"), "CONTACT") || eq(text(element, "kind"), "COIL") || eq(normalized(text(child(element, "pinTypes"), pin)), "bool"))) bool = true;
            }
            let stored = object(); put(stored, "state", "OFF");
            let localType = normalized(text(child(child(program, "symbols"), ref), "type"));
            if (localType.startsWith("string") || localType.startsWith("wstring")) { put(stored, "value", ""); put(stored, "state", "UNKNOWN"); }
            else if (bool) put(stored, "value", false); else put(stored, "value", "0");
            put(stored, "assumed", true); put(stored, "source", "Assumed local initialization (FALSE/0)");
            put(stored, "sourceElementId", ""); put(stored, "sourceNetworkRefId", ""); put(stored, "lastUpdateTime", capturedAt);
            put(memory, key, stored);
        }
        put(memory, "$localWrites", array());
        return memory;
    }
    export function calculateOr(inputs, type, count) {
        let result = object();
        try {
            let name = normalized(type);
            let width = eq(name, "bool") ? 1 : eq(name, "byte") ? 8 : eq(name, "word") ? 16 : eq(name, "dword") ? 32 : eq(name, "lword") ? 64 : 0;
            if (width == 0) fail("OR requires BOOL, BYTE, WORD, DWORD or LWORD");
            if (count < 2 || count > 1024 || count != Math.floor(count)) fail("Invalid OR cardinality");
            let values = object(); for (const pin of keys(inputs)) put(values, normalized(pin), inputs[pin]);
            let value = "0";
            for (let index = 1; index <= count; index++) {
                let pin = "in" + numeric(index);
                if (!has(values, pin)) fail("Unknown or missing input: " + pin);
                value = orBits(value, text(values, pin), width);
            }
            if (width == 1) put(result, "value", eq(value, "1")); else put(result, "value", value);
            put(result, "outputType", width == 1 ? "BOOL" : width == 8 ? "BYTE" : width == 16 ? "WORD" : width == 32 ? "DWORD" : "LWORD");
            put(result, "status", "OK"); put(result, "reason", "");
        } catch (error) {
            put(result, "value", "UNKNOWN"); put(result, "status", "UNKNOWN"); put(result, "reason", errorMessage(error));
        }
        return result;
    }
    export function skipSpaces(state) {
        let expression = text(state, "expression");
        while (position(state) < stringLength(expression) && eq(normalized(character(expression, position(state))), "")) put(state, "position", position(state) + 1);
    }

    export function nextCharacter(state) { skipSpaces(state); return character(text(state, "expression"), position(state)); }

    export function checkedValue(value, state) {
        let result = roundValue(value, flag(state, "real"));
        return finite(result) ? result : fail("Calculation produced a non-finite value");
    }

    export function expression(state) {
        let value = term(state);
        while (eq(nextCharacter(state), "+") || eq(nextCharacter(state), "-")) {
            let operator = nextCharacter(state); put(state, "position", position(state) + 1);
            let right = term(state); value = checkedValue(eq(operator, "+") ? value + right : value - right, state);
        }
        return value;
    }

    export function term(state) {
        let value = unary(state);
        while (eq(nextCharacter(state), "*") || eq(nextCharacter(state), "/")) {
            let operator = nextCharacter(state); put(state, "position", position(state) + 1);
            let right = unary(state);
            if (eq(operator, "/") && right == 0) return fail("Division by zero");
            value = checkedValue(eq(operator, "*") ? value * right : value / right, state);
        }
        return value;
    }

    export function unary(state) {
        if (number(state, "depth") >= 64) return fail("Equation nesting is too deep");
        put(state, "depth", number(state, "depth") + 1);
        let token = nextCharacter(state); let result = 0;
        if (eq(token, "+") || eq(token, "-")) {
            put(state, "position", position(state) + 1); result = unary(state); if (eq(token, "-")) result = -result;
        } else result = primary(state);
        put(state, "depth", number(state, "depth") - 1);
        return checkedValue(result, state);
    }

    export function primary(state) {
        let token = nextCharacter(state); let source = text(state, "expression");
        if (eq(token, "(")) {
            put(state, "position", position(state) + 1); let value = expression(state);
            if (!eq(nextCharacter(state), ")")) return fail("Missing closing parenthesis");
            put(state, "position", position(state) + 1); return value;
        }
        if (digit(token) || eq(token, ".")) {
            let start = position(state);
            while (digit(character(source, position(state))) || eq(character(source, position(state)), ".")) put(state, "position", position(state) + 1);
            if (eq(normalized(character(source, position(state))), "e")) {
                put(state, "position", position(state) + 1);
                if (eq(character(source, position(state)), "+") || eq(character(source, position(state)), "-")) put(state, "position", position(state) + 1);
                while (digit(character(source, position(state)))) put(state, "position", position(state) + 1);
            }
            let value = floating(slice(source, start, position(state)), flag(state, "real"));
            return finite(value) ? value : fail("Invalid numeric literal");
        }
        if (letter(token)) {
            let start = position(state);
            while (letter(character(source, position(state))) || digit(character(source, position(state)))) put(state, "position", position(state) + 1);
            let name = normalized(slice(source, start, position(state)));
            if (eq(name, "sqrt") || eq(name, "abs")) {
                if (!eq(nextCharacter(state), "(")) return fail("Function requires parentheses");
                put(state, "position", position(state) + 1); let value = expression(state);
                if (!eq(nextCharacter(state), ")")) return fail("Missing function closing parenthesis");
                put(state, "position", position(state) + 1);
                return checkedValue(eq(name, "sqrt") ? Math.sqrt(value) : Math.abs(value), state);
            }
            if (!has(child(state, "values"), name)) return fail("Unknown or missing input: " + name);
            let value = floating(text(child(state, "values"), name), flag(state, "real"));
            return finite(value) ? value : fail("Input is not a finite number: " + name);
        }
        return fail("Unexpected token in equation");
    }

    export function calculateEquation(equation, inputs, type) {
        let result = object();
        try {
            if (stringLength(equation) == 0 || stringLength(equation) > 4096) fail("Equation is empty or too long");
            if (!eq(normalized(type), "real") && !eq(normalized(type), "lreal")) fail("CALCULATE requires REAL or LREAL");
            let state = object(); let values = object();
            for (const name of keys(inputs)) put(values, normalized(name), inputs[name]);
            put(state, "values", values); put(state, "expression", equation); put(state, "position", 0); put(state, "depth", 0);
            put(state, "real", eq(normalized(type), "real"));
            let value = expression(state);
            if (!eq(nextCharacter(state), "")) fail("Unexpected text after equation");
            put(result, "value", checkedValue(value, state)); put(result, "reason", ""); put(result, "status", "OK");
        } catch (error) {
            put(result, "value", "UNKNOWN"); put(result, "reason", errorMessage(error)); put(result, "status", "UNKNOWN");
        }
        return result;
    }

    export function coilMode(element) {
        if (eq(text(element, "gate"), "SCoil") || eq(text(element, "instruction"), "---( S )---")) return "S";
        if (eq(text(element, "gate"), "RCoil") || eq(text(element, "instruction"), "---( R )---")) return "R";
        return "";
    }

    export function dataInputs(program, element, samples, memory, nodes) {
        let values = object();
        for (const pin of keys(child(element, "operandRefs"))) {
            if (writesOperand(element, pin) && !eq(operandDirection(element, pin), "IN_OUT")) continue;
            let ref = text(child(element, "operandRefs"), pin); let identity = localKey(program, ref);
            let symbol = child(child(program, "symbols"), ref); let name = pinName(canonicalPin(element, pin));
            if (eq(text(symbol, "scope"), "Constant")) put(values, name, constantText(symbol));
            else {
                let stored = has(memory, identity) && length(indexedLocalRefs(program, ref)) == 0 ? child(memory, identity) : child(samples, ref);
                if (has(stored, "value")) put(values, name, stored["value"]);
                else if (has(memory, identity)) put(values, name, "UNKNOWN");
            }
        }
        for (const entry of list(element, "incoming")) {
            let edge = object(entry); let outputs = child(child(nodes, text(edge, "fromElementId")), "dataOutputs");
            for (const pin of keys(outputs)) if (eq(pinName(pin), pinName(text(edge, "fromPin")))) put(values, pinName(canonicalPin(element, text(edge, "toPin"))), outputs[pin]);
        }
        return values;
    }

    export function floatingComparison(program, element, samples, values) {
        let leftRef = ""; let rightRef = "";
        for (const pin of keys(child(element, "operandRefs"))) {
            let name = pinName(pin);
            if (eq(name, "operand1") || eq(name, "in1")) leftRef = text(child(element, "operandRefs"), pin);
            if (eq(name, "operand2") || eq(name, "in2")) rightRef = text(child(element, "operandRefs"), pin);
        }
        let left = child(child(program, "symbols"), leftRef); let right = child(child(program, "symbols"), rightRef);
        let type = normalized(text(child(element, "templateValues"), "SrcType"));
        if (eq(type, "")) type = normalized(text(child(element, "templateValues"), "Type"));
        if (eq(type, "")) type = normalized(text(left, "type"));
        let a = eq(text(left, "scope"), "Constant") ? constantText(left) : text(child(samples, leftRef), "value");
        let b = eq(text(right, "scope"), "Constant") ? constantText(right) : text(child(samples, rightRef), "value");
        if (has(values, "operand1")) a = text(values, "operand1"); else if (has(values, "in1")) a = text(values, "in1");
        if (has(values, "operand2")) b = text(values, "operand2"); else if (has(values, "in2")) b = text(values, "in2");
        let op = comparison(text(element, "instruction"));
        if (eq(type, "bool")) {
            if (eq(valueState(a), "UNKNOWN") || eq(valueState(b), "UNKNOWN")) return "UNKNOWN";
            return eq(op, "==") ? eq(valueState(a), valueState(b)) ? "ON" : "OFF" : eq(op, "<>") ? !eq(valueState(a), valueState(b)) ? "ON" : "OFF" : "UNKNOWN";
        }
        if (!eq(type, "real") && !eq(type, "lreal")) {
            try { return integerComparison(a, b, op, eq(type, "") ? "lint" : type); }
            catch (error) { return "UNKNOWN"; }
        }
        let first = floating(a, eq(type, "real")); let second = floating(b, eq(type, "real"));
        if (!finite(first) || !finite(second)) return "UNKNOWN";
        return (eq(op, "==") ? first == second : eq(op, "<>") ? first != second : eq(op, ">") ? first > second : eq(op, ">=") ? first >= second : eq(op, "<=") ? first <= second : first < second) ? "ON" : "OFF";
    }

    export function localKey(program, refId) {
        let symbol = child(child(program, "symbols"), refId);
        if (eq(text(symbol, "bindingStatus"), "Unresolved")) return "symbol:" + refId;
        if (!eq(text(symbol, "contextKey"), "")) return "local:" + text(symbol, "contextKey");
        let name = text(symbol, "name");
        let address = text(symbol, "memAddress");
        let member = text(symbol, "timerMember");
        return name.startsWith("#") || eq(text(symbol, "scope"), "Local") || eq(text(symbol, "scope"), "STL_STATE") || eq(text(symbol, "scope"), "SCL_STATE") ? "local:" + name : !eq(address, "") ? "address:" + address + (eq(member, "") ? "" : ":timer:" + member) : "symbol:" + refId;
    }

    export function writesOperand(element, pin) {
        let direction = operandDirection(element, pin);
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
        let timerSymbol = child(child(program, "symbols"), text(child(element, "operandRefs"), "operand"));
        let timerRoot = text(timerSymbol, "timerMemAddress");
        if (eq(text(element, "kind"), "CONTACT") && !eq(timerRoot, "")) {
            for (const candidateId of keys(child(network, "elements"))) {
                let candidate = child(child(network, "elements"), candidateId);
                if (packedTimer(candidate) && eq(text(candidate, "timerMemAddress"), timerRoot))
                    requireElement(candidateId, program, network, required);
            }
        }
        for (const pin of keys(child(element, "operandRefs"))) {
          for (const keyEntry of operandReadKeys(program, element, pin)) {
            let key = string(keyEntry);
            if (eq(key, "")) continue;
            for (const entry of list(network, "executionOrder")) {
                let writer = string(entry); if (eq(writer, id)) break;
                let candidate = child(child(network, "elements"), writer);
                for (const outputPin of keys(child(candidate, "operandRefs")))
                    if (writesOperand(candidate, outputPin) && eq(localKey(program, text(child(candidate, "operandRefs"), outputPin)), key)) requireElement(writer, program, network, required);
            }
          }
        }
    }

    export function requiredElements(program, network, writerIds) {
        let required = object();
        for (const entry of writerIds) requireElement(string(entry), program, network, required);
        return required;
    }

    export function planNetwork(program, network, writerIds, plan, planned) {
        let networkId = text(network, "refId");
        if (!has(planned, networkId)) {
            let step = object(); put(step, "networkRefId", networkId); put(step, "writerIds", array());
            put(planned, networkId, step); add(plan, step);
        }
        let ids = list(child(planned, networkId), "writerIds"); let added = array();
        for (const writer of writerIds) if (!contains(ids, string(writer))) { add(ids, writer); add(added, writer); }
        if (length(added) == 0) return;
        let required = requiredElements(program, network, added);
        for (const id of keys(required)) {
            let element = child(child(network, "elements"), id);
            let timerSymbol = child(child(program, "symbols"), text(child(element, "operandRefs"), "operand"));
            let timerRoot = text(timerSymbol, "timerMemAddress");
            if (eq(text(element, "kind"), "CONTACT") && !eq(timerRoot, "")) {
                for (const candidateEntry of list(program, "networks")) {
                    let candidate = object(candidateEntry);
                    if (eq(text(candidate, "refId"), networkId)) continue;
                    let timers = array();
                    for (const candidateId of keys(child(candidate, "elements"))) {
                        let producer = child(child(candidate, "elements"), candidateId);
                        if (packedTimer(producer) && eq(text(producer, "timerMemAddress"), timerRoot)) add(timers, candidateId);
                    }
                    if (length(timers) > 0) planNetwork(program, candidate, timers, plan, planned);
                }
            }
            for (const pin of keys(child(element, "operandRefs"))) {
              for (const keyEntry of operandReadKeys(program, element, pin)) {
                let key = string(keyEntry);
                if (!key.startsWith("local:")) continue;
                for (const candidateEntry of list(program, "networks")) {
                    let candidate = object(candidateEntry);
                    if (number(candidate, "position") >= number(network, "position")) continue;
                    let earlierIds = array();
                    for (const order of list(candidate, "executionOrder")) {
                        let candidateId = string(order); let candidateElement = child(child(candidate, "elements"), candidateId);
                        for (const outputPin of keys(child(candidateElement, "operandRefs"))) {
                            if (writesOperand(candidateElement, outputPin) && eq(localKey(program, text(child(candidateElement, "operandRefs"), outputPin)), key)
                                && !contains(earlierIds, candidateId)) add(earlierIds, candidateId);
                        }
                    }
                    if (length(earlierIds) > 0) planNetwork(program, candidate, earlierIds, plan, planned);
                }
              }
            }
        }
    }

    export function explorationPlan(program, network, writerIds) {
        let plan = array(); planNetwork(program, network, writerIds, plan, object()); return plan;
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
                put(heights, row, 100);
            }
            for (let row = 1; row <= number(state, "maxRow"); row++) {
                let offset = number(offsets, numeric(row - 1)) + 100;
                for (const lowerEntry of ids) for (const upperEntry of ids) {
                    let lower = string(lowerEntry); let upper = string(upperEntry);
                    if (number(rows, lower) != row || number(rows, upper) >= row || number(ranks, lower) != number(ranks, upper)) continue;
                    let upperSize = child(sizes, upper); let lowerSize = child(sizes, lower);
                    offset = Math.max(offset, number(offsets, numeric(number(rows, upper))) + (has(upperSize, "height") ? number(upperSize, "height") : 30) + (has(lowerSize, "topExtent") ? number(lowerSize, "topExtent") : 60) + 10);
                }
                put(offsets, numeric(row), offset);
            }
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
            let rungBottom = baseY;
            for (const item of ids) {
                let id = string(item);
                rungBottom = Math.max(rungBottom, number(child(positions, id), "y") + (has(child(sizes, id), "height") ? number(child(sizes, id), "height") : 35));
            }
            baseY = rungBottom + 100;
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

    export function constantText(symbol) {
        return has(symbol, "constantValue") ? text(symbol, "constantValue") : text(symbol, "name");
    }

    export function sample(refId, program, readings, connected, capturedAt, samples) {
        if (has(samples, refId)) return child(samples, refId);
        let symbol = child(child(program, "symbols"), refId);
        let address = text(symbol, "memAddress");
        let reading = child(readings, address);
        let timerMember = text(symbol, "timerMember");
        if (!eq(timerMember, "")) {
            // The root actualValue is a packed payload, never a scalar member value.
            reading = copy(reading);
            let values = child(reading, "timerValues");
            put(reading, "actualValue", values[timerMember]);
        }
        let constant = eq(text(symbol, "scope"), "Constant");
        let fresh = has(readings, address) && has(reading, "actualValue");
        let raw = constant ? normalized(constantText(symbol)) : fresh ? normalized(text(reading, "actualValue")) : "";
        let state = eq(raw, "true") || eq(raw, "1") ? "ON" : eq(raw, "false") || eq(raw, "0") ? "OFF" : "UNKNOWN";
        let reason = !eq(state, "UNKNOWN") ? "" : !connected ? "Disconnected" : eq(address, "") ? "No matching readable address" : !has(readings, address) ? "Not observed" : !fresh ? "No known value" : "Not a Boolean reading";
        let result = object();
        put(result, "refId", refId); put(result, "name", eq(text(symbol, "name"), "") ? refId : text(symbol, "name"));
        put(result, "address", text(symbol, "address")); put(result, "state", state); put(result, "reason", reason);
        put(result, "memAddress", address); put(result, "available", !eq(state, "UNKNOWN"));
        put(result, "lastUpdateTime", reading["lastUpdateTime"]); put(result, "value", reading["actualValue"]);
        put(result, "source", constant ? "Constant" : fresh ? "Actual values" : "Unavailable");
        if (!eq(timerMember, "")) {
            put(result, "timerMember", timerMember); put(result, "timerMemAddress", address);
            put(result, "source", fresh ? "Packed IEC_TIMER member" : "Unavailable packed IEC_TIMER member");
        }
        if (constant) put(result, "value", constantText(symbol));
        let literal = normalized(text(symbol, "name"));
        if (eq(address, "") && eq(text(symbol, "address"), "") && (eq(literal, "1") || eq(literal, "0"))) {
            let value = eq(literal, "1");
            put(result, "state", value ? "ON" : "OFF"); put(result, "reason", "");
            put(result, "value", value);
            put(result, "source", "Constant");
            put(result, "available", true);
        }
        put(samples, refId, result);
        return result;
    }

    export function negativeContact(element) {
        return eq(text(element, "instruction"), "--|N|--") || eq(text(element, "gate"), "NContact");
    }

    export function s5Timer(element) {
        let instruction = text(element, "instruction"); let gate = text(element, "gate");
        return eq(instruction, "SP") || eq(gate, "Sp") || eq(instruction, "---( SP )")
            || eq(instruction, "SD") || eq(instruction, "SF") || eq(gate, "Sd") || eq(gate, "Sf")
            || eq(instruction, "---( SD )") || eq(instruction, "---( SF )");
    }

    export function packedTimer(element) {
        return eq(text(element, "instruction"), "TON") || eq(text(element, "instruction"), "TOF");
    }

    export function timerDiagnosticsEnabled() { return false; }

    export function timerReading(element, readings) {
        let result = object(); let address = text(element, "timerMemAddress");
        let reading = child(readings, address); let values = copy(child(reading, "timerValues"));
        put(result, "memAddress", address); put(result, "values", values);
        put(result, "lastUpdateTime", reading["lastUpdateTime"]);
        let q = normalized(text(values, "Q"));
        let output = eq(q, "true") || eq(q, "1") ? "ON" : eq(q, "false") || eq(q, "0") ? "OFF" : "UNKNOWN";
        put(result, "output", output); put(result, "state", output);
        put(result, "status", eq(output, "UNKNOWN") ? "UNKNOWN" : "OK");
        put(result, "reason", eq(output, "UNKNOWN") ? "Captured timer Q is unavailable" : "Q from captured packed IEC_TIMER decoding");
        put(result, "source", "Packed IEC_TIMER");
        return result;
    }

    export function memorySample(ref, program, readings, connected, capturedAt, samples, memory) {
        let value = copy(sample(ref, program, readings, connected, capturedAt, samples));
        if (eq(text(child(child(program, "symbols"), ref), "runtimeValuePolicy"), "CPU_CAPTURE_ONLY")) {
            let address = text(child(child(program, "symbols"), ref), "memAddress");
            let reading = child(readings, address);
            let captured = has(reading, "actualValue") && !eq(normalized(text(reading, "actualValue")), "unknown");
            put(value, "assumed", false); put(value, "available", captured);
            if (!captured) { put(value, "value", "UNKNOWN"); put(value, "state", "UNKNOWN"); }
            put(value, "source", captured ? "CPU-captured external I/O value" : "Unavailable external I/O value");
            put(value, "reason", captured ? "" : "No established input value; resolve its writer or capture from CPU");
            put(samples, ref, value); return value;
        }
        let resolvedName = text(child(child(program, "symbols"), ref), "name");
        let indices = object(); let indexed = false;
        for (const entry of indexedLocalRefs(program, ref)) {
            indexed = true; let indexRef = string(entry); let name = text(child(child(program, "symbols"), indexRef), "name");
            let stored = child(memory, localKey(program, indexRef)); put(indices, name, stored["value"]);
            if (has(stored, "value") && !eq(text(stored, "value"), "UNKNOWN")) resolvedName = replaceLocalToken(resolvedName, name, text(stored, "value"));
        }
        if (indexed) {
            put(value, "value", "UNKNOWN"); put(value, "state", "UNKNOWN"); put(value, "available", false);
            put(value, "resolvedName", resolvedName); put(value, "indexValues", indices);
            let reading = child(readings, resolvedName);
            if (has(reading, "actualValue")) {
                put(value, "value", reading["actualValue"]); put(value, "state", valueState(text(reading, "actualValue")));
                put(value, "available", true); put(value, "reason", ""); put(value, "source", "Resolved indexed reading");
            }
            put(samples, ref, value);
        }
        let key = localKey(program, ref);
        if (indexed || !has(memory, key)) return value;
        let stored = child(memory, key);
        put(value, "value", stored["value"]); put(value, "state", text(stored, "state"));
        put(value, "available", has(stored, "value") && !eq(text(stored, "value"), "UNKNOWN"));
        put(value, "reason", flag(value, "available") ? "" : "Earlier assignment is unknown");
        put(value, "source", flag(stored, "assumed") ? "Assumed local initialization (FALSE/0)" : "Calculated assignment");
        put(value, "assumed", flag(stored, "assumed"));
        put(value, "sourceElementId", text(stored, "sourceElementId")); put(value, "writerId", text(stored, "sourceElementId"));
        put(value, "sourceNetworkRefId", text(stored, "sourceNetworkRefId")); put(value, "lastUpdateTime", capturedAt);
        put(samples, ref, value);
        return value;
    }

    export function outputPower(node, pin) {
        if (eq(pinName(pin), "q") && has(child(node, "timer"), "Q")) return text(child(node, "timer"), "Q");
        for (const name of keys(child(node, "powerOutputs")))
            if (eq(pinName(name), pinName(pin))) return text(child(node, "powerOutputs"), name);
        return has(node, "output") ? text(node, "output") : "UNKNOWN";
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
                add(list(pinStates, pin), !dataWire && has(nodes, parent) ? outputPower(child(nodes, parent), text(edge, "fromPin")) : "UNKNOWN");
            } else {
                if (!dataWire) evaluate(parent, program, network, readings, connected, capturedAt, nodes, samples, visiting, issues, memory, false);
                add(list(pinStates, pin), dataWire ? "UNKNOWN" : outputPower(child(nodes, parent), text(edge, "fromPin")));
            }
        }
        let inputs = array();
        for (const pin of keys(pinStates)) {
            let state = any(list(pinStates, pin));
            add(inputs, contains(list(element, "negatedPins"), pin) ? invert(state) : state);
        }
        if (eq(kind, "OR") && length(inputs) < number(child(element, "templateValues"), "Card")) add(inputs, "UNKNOWN");
        let input = any(inputs);
        let localInputs = object();
        let indexInputs = object();
        for (const pin of keys(child(element, "operandRefs"))) {
            let ref = text(child(element, "operandRefs"), pin);
            for (const entry of indexedLocalRefs(program, ref)) {
                let indexRef = string(entry); put(indexInputs, indexRef, copy(memorySample(indexRef, program, readings, connected, capturedAt, samples, memory)));
            }
            if (writesOperand(element, pin) && !eq(operandDirection(element, pin), "IN_OUT")) continue;
            let value = memorySample(ref, program, readings, connected, capturedAt, samples, memory);
            if (localKey(program, ref).startsWith("local:")) put(localInputs, pin, copy(value));
        }
        let refId = text(child(element, "operandRefs"), "operand");
        let operand = object();
        if (!eq(refId, "")) operand = copy(localKey(program, refId).startsWith("local:")
            ? memorySample(refId, program, readings, connected, capturedAt, samples, memory) : sample(refId, program, readings, connected, capturedAt, samples));
        let key = localKey(program, refId);
        if (eq(kind, "CONTACT") && eq(text(child(child(program, "symbols"), refId), "timerMember"), "") && has(memory, key)) {
            let stored = child(memory, key);
            put(operand, "state", text(stored, "state")); put(operand, "value", stored["value"]);
            put(operand, "reason", eq(text(stored, "state"), "UNKNOWN") ? "Earlier assignment is unknown" : ""); put(operand, "sourceElementId", text(stored, "sourceElementId"));
            put(operand, "source", flag(stored, "assumed") ? "Assumed local initialization (FALSE/0)" : "Calculated from assignment " + text(stored, "sourceElementId"));
            put(operand, "sourceNetworkRefId", text(stored, "sourceNetworkRefId"));
            put(operand, "writerId", text(stored, "sourceElementId")); put(operand, "available", has(stored, "value") && !eq(text(stored, "value"), "UNKNOWN"));
            put(operand, "lastUpdateTime", capturedAt);
        }
        for (const pin of keys(child(element, "operandRefs"))) sample(text(child(element, "operandRefs"), pin), program, readings, connected, capturedAt, samples);
        let dataValues = dataInputs(program, element, samples, memory, nodes);
        if (eq(kind, "FUNCTION") || eq(kind, "CALL")) {
            for (const pin of keys(child(element, "operandRefs"))) if (powerPin(element, pin, false) && has(dataValues, pinName(canonicalPin(element, pin))))
                add(inputs, valueState(text(dataValues, pinName(canonicalPin(element, pin)))));
            input = any(inputs);
        }
        if (eq(kind, "FUNCTION") || eq(kind, "CALL")) for (const pin of keys(child(element, "operandRefs"))) {
            if (powerPin(element, pin, false) || (writesOperand(element, pin) && !eq(operandDirection(element, pin), "IN_OUT"))) continue;
            let ref = text(child(element, "operandRefs"), pin); let name = pinName(canonicalPin(element, pin));
            let value = child(samples, ref);
            if (has(dataValues, name) && !eq(text(dataValues, name), "UNKNOWN") && !eq(normalized(text(dataValues, name)), "")) {
                put(value, "value", dataValues[name]); put(value, "available", true); put(value, "reason", "");
            }
        }
        let negated = contains(list(element, "negatedPins"), "operand");
        let condition = "UNKNOWN";
        let output = "UNKNOWN";
        let expected = "UNKNOWN";
        let defaultedToFalse = false;
        let calculation = object();
        if (packedTimer(element)) {
            calculation = timerReading(element, readings);
            output = text(calculation, "output");
            condition = output;
            put(samples, "$timer:" + id, copy(calculation));
            if (eq(output, "UNKNOWN") || timerDiagnosticsEnabled()) add(issues, text(element, "instruction") + " " + id + ": " + text(calculation, "reason"));
        }
        else if (s5Timer(element)) {
            let offDelay = eq(text(element, "instruction"), "SF") || eq(text(element, "gate"), "Sf")
                || eq(text(element, "instruction"), "---( SF )");
            let start = "UNKNOWN"; let reset = "OFF";
            for (const pin of keys(pinStates)) {
                let canonical = pinName(canonicalPin(element, pin));
                if (eq(canonical, "in")) start = any(list(pinStates, pin));
                if (eq(canonical, "r")) reset = any(list(pinStates, pin));
            }
            if (has(dataValues, "in")) start = valueState(text(dataValues, "in"));
            if (has(dataValues, "r")) reset = valueState(text(dataValues, "r"));
            input = start;
            let q = "UNKNOWN";
            for (const pin of keys(child(element, "operandRefs"))) {
                let canonical = pinName(canonicalPin(element, pin));
                if (!eq(canonical, "operand2") && !eq(canonical, "timer")) continue;
                let ref = text(child(element, "operandRefs"), pin);
                let raw = normalized(text(child(samples, ref), "value"));
                if (eq(raw, "true") || eq(raw, "false")) q = eq(raw, "true") ? "ON" : "OFF";
            }
            if (!offDelay && eq(input, "OFF")) q = "OFF";
            if (offDelay && eq(input, "ON")) q = "ON";
            if (eq(reset, "ON")) q = "OFF";
            else if (eq(reset, "UNKNOWN") && !eq(q, "OFF")) q = "UNKNOWN";
            output = input; condition = q;
            put(calculation, "reset", reset);
            put(calculation, "status", eq(q, "UNKNOWN") ? "UNKNOWN" : "OBSERVED");
            put(calculation, "output", q); put(calculation, "Q", q);
            put(calculation, "reason", "S5 timer start preserves rung power; Q requires a Boolean timer-status reading or timing history.");
            if (eq(q, "UNKNOWN")) add(issues, text(element, "instruction") + " " + id + ": " + text(calculation, "reason"));
        }
        else if (negativeContact(element)) {
            let signal = has(dataValues, "operand1") ? valueState(text(dataValues, "operand1"))
                : has(operand, "state") ? text(operand, "state") : "UNKNOWN";
            let previous = "UNKNOWN";
            for (const pin of keys(child(element, "operandRefs"))) {
                if (!eq(pinName(canonicalPin(element, pin)), "operand1") && !eq(pin, "operand")) continue;
                let ref = text(child(element, "operandRefs"), pin);
                let address = text(child(child(program, "symbols"), ref), "memAddress");
                let reading = child(readings, address);
                if (has(reading, "previousValue")) previous = valueState(text(reading, "previousValue"));
            }
            condition = eq(signal, "ON") || eq(previous, "OFF") ? "OFF"
                : eq(signal, "OFF") && eq(previous, "ON") ? "ON" : "UNKNOWN";
            let states = array(); add(states, input); add(states, condition); output = all(states);
            put(calculation, "status", eq(condition, "UNKNOWN") ? "UNKNOWN" : "OK");
            put(calculation, "reason", "Falling-edge contact requires the previous PLC scan; sampled edge memory is not a previous-scan observation.");
            if (eq(condition, "UNKNOWN") && !eq(input, "OFF")) add(issues, "NContact " + id + ": " + text(calculation, "reason"));
        }
        else if (eq(kind, "POWER_RAIL")) output = "ON";
        else if (eq(text(element, "instruction"), "SR") || eq(text(element, "instruction"), "RS")) {
            output = has(operand, "state") ? text(operand, "state") : "UNKNOWN";
            condition = output;
        }
        else if (eq(kind, "NOT")) output = invert(input);
        else if (eq(text(element, "instruction"), "--|P|--") || eq(text(element, "gate"), "PContact")) { output = input; condition = "ON"; }
        else if (eq(kind, "CONTACT")) {
            condition = has(operand, "state") ? text(operand, "state") : "UNKNOWN";
            if (negated) condition = invert(condition);
            let states = array(); add(states, input); add(states, condition); output = eq(input, "UNKNOWN") || eq(condition, "UNKNOWN") ? "UNKNOWN" : all(states);
        } else if (eq(kind, "COIL")) {
            output = input; expected = negated ? invert(input) : input;
            let mode = coilMode(element);
            if (!eq(mode, "")) {
                let previous = has(memory, key) ? text(child(memory, key), "state") : has(operand, "state") ? text(operand, "state") : "UNKNOWN";
                let written = eq(mode, "S") ? "ON" : "OFF";
                expected = eq(input, "ON") ? written : eq(input, "OFF") ? previous : eq(previous, written) ? written : "UNKNOWN";
            }
        }
        else if (!eq(comparison(text(element, "instruction")), "")) {
            condition = floatingComparison(program, element, samples, dataValues);
            let states = array(); add(states, input); add(states, condition); output = all(states);
            if (eq(condition, "UNKNOWN")) add(issues, "Comparison " + id + " requires known compatible operands");
        }
        else if (eq(kind, "OR")) output = any(inputs);
        else if (assignmentInstruction(text(element, "instruction"))) {
            if (!eq(input, "OFF") && (!eq(text(element, "instruction"), "SCALE_X") || eq(input, "ON")))
                calculation = eq(text(element, "instruction"), "SCALE_X") ? calculateScale(dataValues, scaleSourceType(program, element), assignmentType(program, element))
                    : calculateAssignment(text(element, "instruction"), dataValues, assignmentType(program, element));
            else { put(calculation, "status", "UNKNOWN"); put(calculation, "value", "UNKNOWN"); put(calculation, "reason", "Assignment is disabled or its enable is unknown"); }
            put(calculation, "inputs", copy(dataValues));
            output = eq(input, "OFF") ? "OFF" : eq(input, "UNKNOWN") ? "UNKNOWN" : eq(text(calculation, "status"), "OK") ? "ON" : eq(text(calculation, "status"), "ERROR") ? "OFF" : "UNKNOWN";
            if (eq(input, "ON") && !eq(text(calculation, "status"), "OK")) add(issues, text(element, "instruction") + " " + id + ": " + text(calculation, "reason"));
        }
        else if (eq(text(element, "instruction"), "CALCULATE") || eq(text(element, "instruction"), "OR")) {
            let values = dataValues;
            let operation = text(element, "instruction"); let type = text(child(element, "templateValues"), "SrcType");
            if (eq(type, "")) type = text(child(element, "templateValues"), "Type");
            if (eq(input, "ON")) calculation = eq(operation, "OR") ? calculateOr(values, type, has(child(element, "templateValues"), "Card") ? number(child(element, "templateValues"), "Card") : 2) : calculateEquation(text(element, "equation"), values, type);
            else {
                put(calculation, "value", "UNKNOWN"); put(calculation, "status", "UNKNOWN");
                put(calculation, "reason", operation + (eq(input, "OFF") ? " is disabled" : " enable input is unknown"));
            }
            put(calculation, "inputs", values); put(calculation, "equation", text(element, "equation"));
            output = eq(input, "OFF") ? "OFF" : eq(input, "UNKNOWN") ? "UNKNOWN" : eq(text(calculation, "status"), "OK") ? "ON" : "OFF";
            if (!eq(text(calculation, "status"), "OK")) add(issues, operation + " " + id + ": " + text(calculation, "reason"));
        }
        else if ((eq(kind, "FUNCTION") || eq(kind, "CALL")) && powerPin(element, "EN", false) && powerPin(element, "ENO", true)) output = any(inputs);
        else add(issues, "Unsupported element " + id + ": " + text(element, "gate"));
        let powerOutputs = object(); let enableInput = "";
        if ((eq(kind, "FUNCTION") || eq(kind, "CALL")) && powerPin(element, "EN", false) && powerPin(element, "ENO", true)) {
            let enableStates = array();
            for (const pin of keys(pinStates)) if (eq(pinName(canonicalPin(element, pin)), "en")) {
                let state = any(list(pinStates, pin));
                add(enableStates, contains(list(element, "negatedPins"), pin) ? invert(state) : state);
            }
            if (has(dataValues, "en")) add(enableStates, valueState(text(dataValues, "en")));
            enableInput = any(enableStates);
            let enableOutput = eq(text(element, "instruction"), "SCALE_X") ? output : enableInput;
            put(powerOutputs, "ENO", enableOutput);
            // Enable power is independent of calculations. Explicit outputs
            // such as timer/latch Q retain their own instruction behavior.
            let otherOutput = packedTimer(element) || eq(text(element, "instruction"), "SR") || eq(text(element, "instruction"), "RS");
            for (const pin of list(element, "powerOutputs")) if (!eq(pinName(string(pin)), "eno")) otherOutput = true;
            if (!otherOutput) output = enableOutput;
        }
        if (contains(list(element, "negatedPins"), "out")) output = invert(output);
        let writeHistory = array();
        for (const pin of keys(child(element, "operandRefs"))) {
            if (negativeContact(element) || s5Timer(element) || eq(text(element, "instruction"), "--|P|--") || eq(text(element, "gate"), "PContact")) break;
            if (!writesOperand(element, pin)) continue;
            let writtenKey = localKey(program, text(child(element, "operandRefs"), pin));
            if (eq(writtenKey, "") || length(indexedLocalRefs(program, text(child(element, "operandRefs"), pin))) > 0) continue;
            let previous = has(memory, writtenKey) ? copy(child(memory, writtenKey)) : object();
            let conditionalWrite = (eq(kind, "FUNCTION") || eq(kind, "CALL")) && !packedTimer(element)
                && !eq(text(element, "instruction"), "SR") && !eq(text(element, "instruction"), "RS");
            if (conditionalWrite && (eq(input, "OFF") || eq(text(calculation, "status"), "ERROR"))) continue;
            let stored = object();
            let state = eq(kind, "COIL") ? expected : "UNKNOWN";
            if (eq(text(element, "instruction"), "SR") || eq(text(element, "instruction"), "RS")) state = output;
            put(stored, "state", state); put(stored, "sourceElementId", id);
            put(stored, "sourceNetworkRefId", text(network, "refId"));
            if (packedTimer(element)) {
                let timerPin = eq(pinName(canonicalPin(element, pin)), "q") ? "Q" : eq(pinName(canonicalPin(element, pin)), "et") ? "ET" : "";
                if (!eq(timerPin, "") && has(child(calculation, "values"), timerPin)) {
                    let timerValues = child(calculation, "values");
                    put(stored, "value", timerValues[timerPin]);
                    if (eq(timerPin, "Q")) put(stored, "state", output);
                }
            }
            if (!eq(state, "UNKNOWN")) put(stored, "value", eq(state, "ON"));
            if (eq(text(calculation, "status"), "OK") && (assignmentInstruction(text(element, "instruction"))
                    || eq(pinName(pin), "out"))) {
                put(stored, "value", calculation["value"]);
                put(stored, "state", valueState(text(calculation, "value")));
            }
            if (conditionalWrite && eq(input, "UNKNOWN")) {
                if (has(previous, "value") && has(stored, "value") && eq(text(previous, "value"), text(stored, "value"))) stored = copy(previous);
                else { put(stored, "value", "UNKNOWN"); put(stored, "state", "UNKNOWN"); put(stored, "conditional", true); }
            }
            put(memory, writtenKey, stored);
            if (writtenKey.startsWith("local:")) {
                let write = object(); put(write, "name", text(child(child(program, "symbols"), text(child(element, "operandRefs"), pin)), "name"));
                put(write, "elementId", id); put(write, "networkRefId", text(network, "refId")); put(write, "networkPosition", number(network, "position"));
                put(write, "instruction", text(element, "instruction")); put(write, "pin", pin); put(write, "enabled", input);
                put(write, "before", previous["value"]); put(write, "after", stored["value"]);
                add(writeHistory, write); if (has(memory, "$localWrites")) add(list(memory, "$localWrites"), write);
            }
            state = text(stored, "state");
                if (eq(pin, "operand") && eq(text(child(child(program, "symbols"), refId), "memAddress"), "")) {
                put(operand, "state", state); put(operand, "value", stored["value"]);
                put(operand, "reason", "Computed local write"); put(operand, "lastUpdateTime", capturedAt);
                put(operand, "sourceElementId", "");
                put(operand, "available", has(stored, "value") && !eq(text(stored, "value"), "UNKNOWN"));
            }
        }
        let node = object();
        put(node, "id", id); put(node, "kind", kind); put(node, "gate", text(element, "gate"));
        put(node, "input", input); put(node, "condition", condition); put(node, "output", output);
        if (!eq(enableInput, "")) { put(node, "enableInput", enableInput); put(node, "powerOutputs", powerOutputs); }
        put(node, "inputStates", pinStates);
        put(node, "localInputs", localInputs); put(node, "indexInputs", indexInputs); put(node, "localWrites", writeHistory);
        if (eq(text(element, "instruction"), "SR") || eq(text(element, "instruction"), "RS")) {
            let latchOutputs = object();
            if (eq(output, "UNKNOWN")) put(latchOutputs, "Q", "UNKNOWN");
            else put(latchOutputs, "Q", eq(output, "ON"));
            put(node, "dataOutputs", latchOutputs);
        }
        put(node, "expectedValue", expected); put(node, "negated", negated);
        put(node, "defaultedToFalse", defaultedToFalse);
        if (eq(kind, "FUNCTION") || eq(kind, "CALL")) put(node, "dataInputs", dataValues);
        if (s5Timer(element) || negativeContact(element)) put(node, "calculation", calculation);
        if (s5Timer(element)) {
            put(node, "timer", calculation); let timerOutputs = object();
            let q = text(calculation, "Q");
            if (eq(q, "UNKNOWN")) put(timerOutputs, "Q", "UNKNOWN"); else put(timerOutputs, "Q", eq(q, "ON"));
            put(timerOutputs, "BI", "UNKNOWN"); put(timerOutputs, "BCD", "UNKNOWN");
            put(node, "dataOutputs", timerOutputs);
        }
        if (packedTimer(element)) {
            put(node, "timer", calculation); put(node, "calculation", calculation);
            let timerOutputs = object(); let timerValues = child(calculation, "values");
            put(timerOutputs, "Q", has(timerValues, "Q") ? text(timerValues, "Q") : "UNKNOWN");
            put(timerOutputs, "ET", has(timerValues, "ET") ? text(timerValues, "ET") : "UNKNOWN");
            put(node, "dataOutputs", timerOutputs);
        }
        if (assignmentInstruction(text(element, "instruction")) || eq(text(element, "instruction"), "CALCULATE") || eq(text(element, "instruction"), "OR")) {
            put(node, "calculation", calculation); let dataOutputs = object();
            if (assignmentInstruction(text(element, "instruction"))) {
                for (const pin of keys(child(element, "pinDirections"))) if ((eq(operandDirection(element, pin), "OUTPUT") || eq(operandDirection(element, pin), "RETURN")) && !powerPin(element, pin, true)) put(dataOutputs, pin, calculation["value"]);
                for (const pin of keys(child(element, "operandRefs"))) if (writesOperand(element, pin) && !powerPin(element, pin, true)) put(dataOutputs, pin, calculation["value"]);
            } else put(dataOutputs, "OUT", calculation["value"]);
            put(node, "dataOutputs", dataOutputs);
        }
        let comparisonOperands = array();
        if (!eq(comparison(eq(text(element, "instruction"), "") ? text(element, "gate") : text(element, "instruction")), "")) {
            for (const pin of keys(child(element, "operandRefs"))) {
                let name = pinName(pin);
                if (!eq(name, "operand1") && !eq(name, "operand2") && !eq(name, "in1") && !eq(name, "in2")) continue;
                let ref = text(child(element, "operandRefs"), pin);
                let value = copy(sample(ref, program, readings, connected, capturedAt, samples));
                if (has(dataValues, name)) put(value, "value", dataValues[name]);
                put(value, "pin", pin); put(value, "available", has(value, "value"));
                if (has(value, "value")) put(value, "reason", "");
                add(comparisonOperands, value); put(samples, ref, copy(value));
            }
        }
        put(node, "comparisonOperands", comparisonOperands);
        if (!eq(refId, "")) put(node, "operand", operand);
        if (!eq(refId, "") && !eq(key, "")) put(samples, refId, copy(operand));
        put(nodes, id, node); put(visiting, id, false);
        return output;
    }

    export function traceOff(id, network, nodes, visited, blockers) {
        if (has(visited, id) || !has(nodes, id) || !eq(text(child(nodes, id), "output"), "OFF")) return;
        put(visited, id, true);
        let node = child(nodes, id);
        let source = text(child(node, "operand"), "sourceElementId");
        // A local coil dependency continues the trace; it is not another root blocker.
        if (eq(text(node, "kind"), "CONTACT") && eq(text(node, "condition"), "OFF") && eq(source, "")) add(blockers, id);
        if (!eq(source, "") && eq(text(child(node, "operand"), "sourceNetworkRefId"), text(network, "refId"))) traceOff(source, network, nodes, visited, blockers);
        for (const edge of list(child(child(network, "elements"), id), "incoming")) traceOff(text(object(edge), "fromElementId"), network, nodes, visited, blockers);
    }

    export function captureSnapshot(program, network, writerIds, readings, connected, capturedAt) {
        let memory = initialLocalMemory(program, capturedAt); let result = object(); let allSamples = object();
        let plan = explorationPlan(program, network, writerIds);
        for (const networkEntry of orderedNetworks(program)) {
            let candidate = object(networkEntry);
            for (const stepEntry of plan) {
                let step = object(stepEntry);
                if (eq(text(candidate, "refId"), text(step, "networkRefId"))) {
                    result = captureNetworkSnapshot(program, candidate, list(step, "writerIds"), readings, connected, capturedAt, memory);
                    let capturedSamples = child(result, "samples");
                    for (const ref of keys(capturedSamples)) put(allSamples, ref, capturedSamples[ref]);
                }
            }
        }
        if (!has(result, "nodes")) result = captureNetworkSnapshot(program, network, writerIds, readings, connected, capturedAt, memory);
        let capturedSamples = child(result, "samples");
        for (const ref of keys(capturedSamples)) put(allSamples, ref, capturedSamples[ref]);
        put(result, "samples", allSamples);
        return result;
    }

    export function captureNetworkSnapshot(program, network, writerIds, readings, connected, capturedAt, memory) {
        if (eq(text(network, "executionModel"), "CONTROL_FLOW")) {
            let result = object(); let issues = array();
            add(issues, "Indexed STL/SCL requires control-flow and expression/state evaluation; no output values are inferred by the linear LAD evaluator.");
            for (const ref of keys(child(program, "symbols"))) {
                let key = localKey(program, ref);
                if (!key.startsWith("local:")) continue;
                let unknown = object(); put(unknown, "value", "UNKNOWN"); put(unknown, "state", "UNKNOWN");
                put(unknown, "assumed", false); put(unknown, "source", "STL/SCL execution not evaluated"); put(memory, key, unknown);
            }
            put(result, "capturedAt", capturedAt); put(result, "nodes", object()); put(result, "samples", object());
            put(result, "localValues", object()); put(result, "localWrites", array()); put(result, "executionOrder", array());
            put(result, "writerIds", writerIds); put(result, "issues", issues); put(result, "simulated", false);
            put(result, "evaluationStatus", "requires_control_flow_evaluation");
            put(result, "networkRefId", text(network, "refId")); return result;
        }

        let nodes = object(); let samples = object(); let issues = array();
        let blockers = array(); let explained = object(); let connections = array();
        let dependencies = array();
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
            let writer = text(child(child(nodes, id), "operand"), "sourceElementId");
            if (!eq(writer, "")) {
                let dependency = object(); put(dependency, "reader", id); put(dependency, "writer", writer);
                put(dependency, "writerNetworkRefId", text(child(child(nodes, id), "operand"), "sourceNetworkRefId")); add(dependencies, dependency);
            }
            for (const pin of keys(child(child(nodes, id), "localInputs"))) {
                let value = child(child(child(nodes, id), "localInputs"), pin);
                let source = text(value, "sourceElementId");
                if (eq(source, "") || (eq(pin, "operand") && eq(source, writer))) continue;
                let dependency = object(); put(dependency, "reader", id); put(dependency, "pin", pin); put(dependency, "writer", source);
                put(dependency, "writerNetworkRefId", text(value, "sourceNetworkRefId")); add(dependencies, dependency);
            }
            for (const entry of list(child(child(network, "elements"), id), "incoming")) {
                if (has(nodes, text(object(entry), "fromElementId"))) add(connections, entry);
            }
        }
        let result = object();
        put(result, "capturedAt", capturedAt); put(result, "programName", text(program, "name"));
        put(result, "relationId", program["relationId"]); put(result, "networkRefId", text(network, "refId"));
        put(result, "coilId", coilId); put(result, "writerIds", writerIds); put(result, "nodes", nodes); put(result, "samples", samples);
        put(result, "executionOrder", executionOrder);
        put(result, "signalDependencies", dependencies); put(result, "simulated", false);
        let localValues = object();
        for (const key of keys(memory)) if (key.startsWith("local:")) put(localValues, slice(key, 6, stringLength(key)), child(memory, key));
        put(result, "localValues", localValues); put(result, "localWrites", list(memory, "$localWrites"));
        put(result, "localInitialization", "Assumed FALSE/0 at block entry");
        put(result, "blockingContactIds", blockers); put(result, "issues", issues); put(result, "connections", connections);
        return result;
    }

    export function color(id, snapshot) {
        if (eq(id, "$power")) return "#32e600";
        if (!has(snapshot, "nodes")) return stateColor("UNKNOWN");
        let nodes = child(snapshot, "nodes");
        if (!has(nodes, id)) return stateColor("UNKNOWN");
        let state = text(child(nodes, id), "output");
        return wireColor(state);
    }

    export function stateColor(state) { return eq(state, "ON") ? "#32e600" : eq(state, "OFF") ? "#2455ff" : "#cbd0d8"; }

    export function wireColor(state) { return eq(state, "OFF") ? "#2455ff" : stateColor(state); }

    export function wireStyle(stroke) { return " stroke=\"" + stroke + "\" stroke-linecap=\"round\"" + (eq(stroke, "#2455ff") || eq(stroke, "#cbd0d8") ? " stroke-dasharray=\"3 4\"" : ""); }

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
        if (eq(text(element, "instruction"), "SR") || eq(text(element, "instruction"), "RS")) {
            if (output && eq(pinName(pin), "q")) return true;
            if (!output && (eq(pinName(pin), "s") || eq(pinName(pin), "s1") || eq(pinName(pin), "r") || eq(pinName(pin), "r1"))) return true;
        }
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

    export function instructionTitle(element) {
        let title = eq(text(element, "instruction"), "") ? text(element, "gate") : text(element, "instruction");
        if (eq(text(element, "kind"), "CALL") && !eq(title, "") && !title.startsWith("\"")) title = "\"" + title + "\"";
        return title;
    }

    export function instanceLabelLines(element) {
        let lines = array();
        if (has(element, "instanceDbNumber")) add(lines, "%DB" + numeric(number(element, "instanceDbNumber")));
        let name = text(element, "instanceName");
        if (eq(text(element, "kind"), "CALL") && !eq(name, "") && !name.startsWith("\"") && !name.startsWith("#")) name = "\"" + name + "\"";
        for (let offset = 0; offset < stringLength(name); offset += 26) add(lines, slice(name, offset, offset + 26));
        return lines;
    }

    export function instructionGeometry(program, network, id) {
        let element = child(child(network, "elements"), id); let pins = object();
        if (flag(child(child(program, "symbols"), text(element, "calleeSymbolRefId")), "failSafe") && powerPin(element, "EN", false))
            addPin(pins, element, "EN", "INPUT", "");
        for (const name of keys(child(element, "pinDirections"))) addPin(pins, element, name, text(child(element, "pinDirections"), name), "");
        for (const name of keys(child(element, "operandRefs"))) {
            let ref = text(child(element, "operandRefs"), name);
            addPin(pins, element, name, text(child(element, "pinDirections"), canonicalPin(element, name)), symbolText(program, ref));
            if (flag(child(child(program, "symbols"), ref), "failSafe"))
                put(child(pins, pinName(canonicalPin(element, name))), "failSafe", true);
        }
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
        for (let priority = 0; priority < 2; priority++) for (const group of groups) for (const key of keys(pins)) {
            let pin = child(pins, key); if (!eq(text(pin, "direction"), string(group))) continue;
            let name = pinName(text(pin, "name"));
            let timerFlow = s5Timer(element) && (eq(name, "in") || eq(name, "out") || eq(name, "q"));
            if ((priority == 0) != timerFlow) continue;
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
        let title = instructionTitle(element);
        let leftLabel = 0; let rightLabel = 0;
        for (const pin of left) leftLabel = Math.max(leftLabel, measure(text(object(pin), "name"), 10));
        for (const pin of right) rightLabel = Math.max(rightLabel, measure(text(object(pin), "name"), 10));
        let half = Math.ceil(Math.max(Math.max(144, leftLabel + rightLabel + 30), Math.max(measure(title, 11) + 24, measure(join(types, " / "), 10) + 24)) / 2);
        if (!eq(text(element, "equation"), "")) half = Math.max(half, Math.ceil((measure(text(element, "equation"), 10) + 24) / 2));
        let leftY = 0; let rightY = 0; let leftExtent = half; let rightExtent = half;
        for (const entry of left) { let pin = object(entry); put(pin, "y", leftY); leftY += number(pin, "rowHeight"); if (!flag(pin, "power")) leftExtent = Math.max(leftExtent, half + number(pin, "cardWidth") + 20); }
        for (const entry of right) { let pin = object(entry); put(pin, "y", rightY); rightY += number(pin, "rowHeight"); if (!flag(pin, "power")) rightExtent = Math.max(rightExtent, half + number(pin, "cardWidth") + 20); }
        let result = object();
        put(result, "left", left); put(result, "right", right); put(result, "types", types); put(result, "halfWidth", half);
        put(result, "top", length(types) > 0 ? -42 : -28); put(result, "bottom", Math.max(Math.max(leftY, rightY), 28) - 14);
        if (eq(text(element, "kind"), "CALL") && has(element, "calleeBlockNumber")) put(result, "top", number(result, "top") - 14);
        if (!eq(text(element, "equation"), "")) put(result, "top", number(result, "top") - 16);
        let instanceLabels = instanceLabelLines(element);
        let instanceLines = length(instanceLabels);
        for (const line of instanceLabels) {
            leftExtent = Math.max(leftExtent, measure(string(line), 10) / 2 + 6);
            rightExtent = Math.max(rightExtent, measure(string(line), 10) / 2 + 6);
        }
        let operandLabelLines = array();
        if (eq(title, "SR") || eq(title, "RS")) {
            let operandSymbol = child(child(program, "symbols"), text(child(element, "operandRefs"), "operand"));
            if (!eq(text(operandSymbol, "address"), "")) add(operandLabelLines, text(operandSymbol, "address"));
            for (const line of wrapSignal(text(operandSymbol, "name"))) if (!eq(string(line), "")) add(operandLabelLines, line);
            for (const line of operandLabelLines) {
                leftExtent = Math.max(leftExtent, measure(string(line), 10) / 2 + 6);
                rightExtent = Math.max(rightExtent, measure(string(line), 10) / 2 + 6);
            }
        }
        put(result, "operandLabelLines", operandLabelLines);
        instanceLines += length(operandLabelLines);
        put(result, "topExtent", Math.max(65, -number(result, "top") + 18 + Math.max(0, instanceLines - 1) * 12));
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
                put(result, "operand" + numeric(index) + "FailSafe", flag(pin, "failSafe"));
            }
            extent = Math.max(extent, half + 18); leftExtent = extent; rightExtent = extent;
            put(result, "comparison", cmp); put(result, "halfWidth", half); put(result, "top", -16);
            put(result, "bottom", 25 + length(list(result, "operand2Lines")) * 12); put(result, "topExtent", 25 + length(list(result, "operand1Lines")) * 12);
        }
        if (packedTimer(element) && timerDiagnosticsEnabled()) { leftExtent = Math.max(leftExtent, 110); rightExtent = Math.max(rightExtent, 110); }
        put(result, "leftExtent", leftExtent); put(result, "rightExtent", rightExtent); put(result, "width", leftExtent + rightExtent);
        put(result, "height", number(result, "bottom") + (packedTimer(element) && timerDiagnosticsEnabled() ? 30 : 0));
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

    export function railAnchored(element) {
        for (const entry of list(element, "incoming")) if (eq(text(object(entry), "fromElementId"), "$power") && eq(pinName(text(object(entry), "toPin")), "en")) return true;
        return false;
    }

    export function incomingChain(id, elements, positions, chain) {
        if (eq(id, "$power") || !has(positions, id) || has(chain, id) || railAnchored(child(elements, id))) return;
        put(chain, id, true);
        for (const entry of list(child(elements, id), "incoming")) incomingChain(text(object(entry), "fromElementId"), elements, positions, chain);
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
                        let below = number(pin, "rowHeight");
                        for (const edgeEntry of list(child(elements, id), "incoming")) {
                            let edge = object(edgeEntry); let source = text(edge, "fromElementId");
                            if (!eq(pinName(text(edge, "toPin")), pinName(text(pin, "name"))) || !has(positions, source)) continue;
                            let value = number(child(positions, source), "y") + (has(blocks, source) ? number(pinPoint(child(blocks, source), text(edge, "fromPin"), true), "y") : 0) - number(position, "y");
                            if (railAnchored(child(elements, id))) {
                                let chain = object(); incomingChain(source, elements, positions, chain);
                                if (has(chain, source)) {
                                    let above = 0;
                                    let outputY = number(position, "y") + value;
                                    for (const ancestor of keys(chain)) {
                                        let size = child(blocks, ancestor);
                                        let relativeY = number(child(positions, ancestor), "y") - outputY;
                                        above = Math.max(above, (has(size, "topExtent") ? number(size, "topExtent") : 60) - relativeY);
                                        below = Math.max(below, relativeY + (has(size, "bottom") ? number(size, "bottom") : 35) + 10);
                                    }
                                    let destination = Math.max(sourceY, nextY + above);
                                    let delta = destination - value;
                                    for (const ancestor of keys(chain)) put(child(positions, ancestor), "y", number(child(positions, ancestor), "y") + delta);
                                    value = destination;
                                }
                            }
                            sourceY = found ? Math.max(sourceY, value) : value; found = true;
                        }
                        let y = Math.max(nextY, sourceY); put(pin, "y", y); nextY = y + below;
                    }
                    put(block, "bottom", Math.max(number(block, "bottom"), nextY - 14));
                }
            }
            let finalTop = nextTop; let firstPosition = true;
            for (const id of byX(ids, positions)) {
                let block = child(blocks, id);
                let value = number(child(positions, id), "y") - (has(block, "topExtent") ? number(block, "topExtent") : 60);
                finalTop = firstPosition ? value : Math.min(finalTop, value); firstPosition = false;
            }
            let compactShift = nextTop - finalTop;
            for (const id of byX(ids, positions)) {
                let position = child(positions, id); let block = child(blocks, id);
                put(position, "y", number(position, "y") + compactShift);
                nextTop = Math.max(nextTop, number(position, "y") + (has(blocks, id) ? number(block, "bottom") : 35) + 35);
            }
        }
        put(layout, "height", Math.max(185, nextTop));
        let result = object(); put(result, "layout", layout); put(result, "blocks", blocks); return result;
    }

    export function relationBlockType(relationId) {
        let family = Math.floor(relationId / 65536) % 65536;
        if (family == 0x8a12) return "FB";
        if (family == 0x8a13) return "FC";
        if (family == 0x8a32) return "OB";
        return "";
    }

    export function programBlockType(program) {
        let type = text(program, "blockType");
        if (eq(type, "FB") || eq(type, "FC") || eq(type, "OB")) return type;
        type = relationBlockType(number(program, "relationId"));
        return eq(type, "") ? "BLOCK" : type;
    }

    export function callBlockType(program, element) {
        let type = text(element, "calleeBlockType");
        if (eq(type, "")) type = text(child(child(program, "symbols"), text(element, "calleeSymbolRefId")), "calleeBlockType");
        if (eq(type, "")) type = text(child(child(program, "symbols"), text(element, "interfaceSymbolRefId")), "calleeBlockType");
        if (eq(type, "")) type = relationBlockType(number(element, "calleeRelationId"));
        return eq(type, "FB") || eq(type, "OB") ? type : "FC";
    }

    export function svgText(x, y, anchor, fill, size, value) {
        return "<text x=\"" + numeric(x) + "\" y=\"" + numeric(y) + "\" text-anchor=\"" + anchor + "\" fill=\"" + fill + "\" font-size=\"" + numeric(size) + "\">" + escape(value) + "</text>";
    }

    export function svgLabel(x, y, anchor, fill, size, value, failSafe) {
        let background = "";
        if (failSafe && !eq(value, "")) {
            let width = measure(value, size);
            let left = x - (eq(anchor, "middle") ? width / 2 : eq(anchor, "end") ? width : 0) - 3;
            background = "<rect class=\"fail-safe-label\" data-fail-safe=\"true\" x=\"" + numeric(left) + "\" y=\"" + numeric(y - size) + "\" width=\"" + numeric(width + 6) + "\" height=\"" + numeric(size + 3) + "\" fill=\"#ffff40\" pointer-events=\"none\"/>";
        }
        return background + svgText(x, y, anchor, fill, size, value);
    }

    export function drawInstruction(program, element, block, stroke, inputStroke, calculation, node) {
        let half = number(block, "halfWidth"); let top = number(block, "top"); let bottom = number(block, "bottom");
        let svg = "<g font-family=\"Arial\">";
        if (has(block, "comparison")) {
            svg += "<rect x=\"" + numeric(-half) + "\" y=\"-16\" width=\"" + numeric(half * 2) + "\" height=\"32\" fill=\"white\"/>";
            svg += "<path d=\"M " + numeric(-half) + " -16 V 16 M " + numeric(half) + " -16 V 16\" stroke=\"#15212b\"/>";
            svg += "<line x1=\"" + numeric(-half - 18) + "\" x2=\"" + numeric(-half) + "\"" + wireStyle(inputStroke) + "/><line x1=\"" + numeric(half) + "\" x2=\"" + numeric(half + 18) + "\"" + wireStyle(stroke) + "/>";
            svg += svgText(0, -3, "middle", "#15212b", 11, text(block, "comparison")) + svgText(0, 11, "middle", "#15212b", 10, join(list(block, "types"), " / "));
            for (let side = 1; side <= 2; side++) {
                let lines = list(block, "operand" + numeric(side) + "Lines"); let index = 0;
                for (const line of lines) { let value = string(line); svg += svgLabel(0, side == 1 ? -23 - (length(lines) - index - 1) * 12 : 28 + index * 12, "middle", value.startsWith("%") ? "#1599aa" : "#155b8c", 10, value, !value.startsWith("%") && flag(block, "operand" + numeric(side) + "FailSafe")); index++; }
            }
        } else {
            let instances = instanceLabelLines(element);
            let instanceLines = length(instances);
            let instanceSafe = flag(child(child(program, "symbols"), text(element, "instanceSymbolRefId")), "failSafe");
            let operandSafe = flag(child(child(program, "symbols"), text(child(element, "operandRefs"), "operand")), "failSafe");
            for (const line of list(block, "operandLabelLines")) add(instances, line);
            let index = 0; for (const line of instances) { svg += svgLabel(0, top - 8 - (length(instances) - index - 1) * 12, "middle", string(line).startsWith("%") ? "#1599aa" : eq(text(element, "kind"), "CALL") ? "#15212b" : "#155b8c", 10, string(line), !string(line).startsWith("%") && (index < instanceLines ? instanceSafe : operandSafe)); index++; }
            svg += "<rect x=\"" + numeric(-half) + "\" y=\"" + numeric(top) + "\" width=\"" + numeric(half * 2) + "\" height=\"" + numeric(bottom - top) + "\" fill=\"#e1e1e9\" stroke=\"#b9bcc8\"/>";
            svg += "<rect x=\"" + numeric(-half) + "\" y=\"" + numeric(top) + "\" width=\"" + numeric(half * 2) + "\" height=\"" + numeric(-14 - top) + "\" fill=\"#c8cad7\"/>";
            let titleOffset = 0;
            if (eq(text(element, "kind"), "CALL") && has(element, "calleeBlockNumber")) {
                svg += svgText(0, top + 12, "middle", "#1599aa", 10, "%" + callBlockType(program, element) + numeric(number(element, "calleeBlockNumber")));
                titleOffset = 14;
            }
            let blockSafe = flag(child(child(program, "symbols"), text(element, "calleeSymbolRefId")), "failSafe");
            if (blockSafe) svg += "<rect class=\"fail-safe-block-name\" data-fail-safe=\"true\" x=\"" + numeric(-half) + "\" y=\"" + numeric(top + titleOffset) + "\" width=\"" + numeric(half * 2) + "\" height=\"16\" fill=\"#ffff40\" pointer-events=\"none\"/>";
            svg += svgText(0, top + 12 + titleOffset, "middle", "#15212b", 11, instructionTitle(element));
            if (length(list(block, "types")) > 0) svg += svgText(0, top + 26 + titleOffset, "middle", "#205c70", 10, join(list(block, "types"), " / "));
            if (!eq(text(element, "equation"), "")) svg += svgText(0, -19, "middle", "#15212b", 10, text(element, "equation"));
            for (let side = -1; side <= 1; side += 2) for (const entry of list(block, side < 0 ? "left" : "right")) {
                let pin = object(entry); let x = side * half; let y = number(pin, "y");
                let pinStroke = flag(pin, "power") ? side < 0 ? inputStroke : stroke : "#e49a16";
                if (flag(pin, "power") && side > 0) pinStroke = wireColor(outputPower(node, text(pin, "name")));
                if (flag(pin, "power") && side < 0 && eq(pinName(text(pin, "name")), "en") && has(node, "enableInput")) pinStroke = wireColor(text(node, "enableInput"));
                if (side < 0 && s5Timer(element) && eq(pinName(text(pin, "name")), "r")) pinStroke = wireColor(text(calculation, "reset"));
                if (side < 0 && flag(pin, "power") && (eq(text(element, "instruction"), "SR") || eq(text(element, "instruction"), "RS"))) {
                    pinStroke = wireColor("UNKNOWN");
                    for (const inputPin of keys(child(node, "inputStates"))) if (eq(pinName(inputPin), pinName(text(pin, "name")))) pinStroke = wireColor(any(list(child(node, "inputStates"), inputPin)));
                }
                if (flag(element, "disableENO") && eq(pinName(text(pin, "name")), "eno")) pinStroke = "#8993a3";
                svg += "<g transform=\"translate(0," + numeric(y) + ")\"><title>" + escape(text(pin, "name") + ": " + join(list(pin, "connections"), "; ")) + "</title>";
                svg += "<line x1=\"" + numeric(x) + "\" x2=\"" + numeric(x + side * 18) + "\" stroke-width=\"1.5\"" + wireStyle(pinStroke) + "/>";
                let label = eq(text(pin, "direction"), "IN_OUT") ? "↔ " + text(pin, "name") : text(pin, "name");
                if (s5Timer(element)) {
                    let name = pinName(text(pin, "name"));
                    label = eq(name, "in") ? "S" : eq(name, "operand1") ? "TV" : eq(name, "operand2") ? "TIMER"
                        : eq(name, "bi") ? "RT" : eq(name, "bcd") ? "RTBCD" : text(pin, "name");
                }
                if (eq(normalized(label), "box input") || eq(normalized(label), "box output")) label = "";
                svg += svgText(x - side * 5, 4, side < 0 ? "start" : "end", flag(pin, "power") ? pinStroke : "#15212b", 10, label);
                if (!flag(pin, "power")) {
                    svg += "<rect x=\"" + numeric(side < 0 ? x - 20 - number(pin, "cardWidth") : x + 20) + "\" y=\"-10\" width=\"" + numeric(number(pin, "cardWidth")) + "\" height=\"" + numeric(number(pin, "cardHeight")) + "\" rx=\"2\" fill=\"#f8fafc\" stroke=\"#dce2e9\"/>";
                    let lineIndex = 0;
                    for (const line of list(pin, "labelLines")) { svg += svgLabel(x + side * 24, 4 + lineIndex * 12, side < 0 ? "end" : "start", "#155b8c", 10, string(line), flag(pin, "failSafe")); lineIndex++; }
                }
                svg += "</g>";
            }
        }
        if (eq(text(element, "instruction"), "SR") || eq(text(element, "instruction"), "RS")) svg += "<rect x=\"" + numeric(-half) + "\" y=\"" + numeric(top) + "\" width=\"" + numeric(half * 2) + "\" height=\"" + numeric(bottom - top) + "\" fill=\"none\" stroke-width=\"2\"" + wireStyle(stroke) + "/>";
        if (eq(text(element, "instruction"), "CALCULATE") || eq(text(element, "instruction"), "OR")) svg += svgText(0, bottom + 16, "middle", "#155b8c", 11, "OUT: " + (eq(text(calculation, "status"), "OK") ? eq(text(element, "instruction"), "OR") ? text(calculation, "value") : numeric(number(calculation, "value")) : "UNKNOWN"));
        if (packedTimer(element) && timerDiagnosticsEnabled()) {
            let values = child(calculation, "values");
            svg += "<title>Packed timer: IN=" + escape(text(values, "IN")) + " PT=" + escape(text(values, "PT")) + "ms Q=" + escape(text(values, "Q")) + " ET=" + escape(text(values, "ET")) + "ms</title>";
            svg += svgText(0, bottom + 14, "middle", "#946611", 9, eq(text(calculation, "status"), "OK") ? "IN=" + text(values, "IN") + " Q=" + text(values, "Q") : "Timer: UNKNOWN");
            if (eq(text(calculation, "status"), "OK")) svg += svgText(0, bottom + 26, "middle", "#946611", 9, "ET/PT=" + text(values, "ET") + "/" + text(values, "PT") + " ms");
        }
        return svg + "</g>";
    }

    export function halfWidth(element) { return eq(text(element, "kind"), "OR") ? 0 : eq(text(element, "kind"), "CONTACT") || eq(text(element, "kind"), "COIL") || eq(text(element, "kind"), "NOT") ? 70 : 18; }

    export function addWireSegment(segments, axis, fixed, start, end, state) {
        if (start == end) return;
        let segment = object(); put(segment, "axis", axis); put(segment, "fixed", fixed);
        put(segment, "start", Math.min(start, end)); put(segment, "end", Math.max(start, end)); put(segment, "state", state);
        add(segments, segment);
    }

    export function mergeWireSegments(segments) {
        let groups = object();
        for (const entry of segments) {
            let segment = object(entry); let key = text(segment, "axis") + ":" + numeric(number(segment, "fixed"));
            if (!has(groups, key)) put(groups, key, array());
            add(list(groups, key), segment);
        }
        let result = array();
        for (const key of keys(groups)) {
            let group = list(groups, key); let first = object(group[0]);
            let cursor = number(first, "start"); let stop = number(first, "end");
            for (const entry of group) { cursor = Math.min(cursor, number(object(entry), "start")); stop = Math.max(stop, number(object(entry), "end")); }
            let run = object();
            while (cursor < stop) {
                let next = stop;
                for (const entry of group) {
                    let segment = object(entry);
                    if (number(segment, "start") > cursor) next = Math.min(next, number(segment, "start"));
                    if (number(segment, "end") > cursor) next = Math.min(next, number(segment, "end"));
                }
                let states = array();
                for (const entry of group) {
                    let segment = object(entry);
                    if (number(segment, "start") <= cursor && number(segment, "end") >= next) add(states, text(segment, "state"));
                }
                if (length(states) == 0) run = object();
                else {
                    let state = any(states);
                    if (has(run, "state") && eq(text(run, "state"), state) && number(run, "end") == cursor) put(run, "end", next);
                    else {
                        run = object(); put(run, "axis", text(first, "axis")); put(run, "fixed", number(first, "fixed"));
                        put(run, "start", cursor); put(run, "end", next); put(run, "state", state); add(result, run);
                    }
                }
                cursor = next;
            }
        }
        return result;
    }

    export function renderSvg(program, network, snapshot) {
        if (eq(text(network, "language"), "SCL") || eq(text(network, "language"), "STL")) {
            let source = text(network, eq(text(network, "language"), "STL") ? "stlText" : "sclText");
            let lines = array(); for (const line of parts(source, "\n")) add(lines, line);
            let width = 820;
            for (const line of lines) width = Math.max(width, measure(string(line), 12) + 60);
            let svg = "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"" + numeric(width) + "\" height=\"" + numeric(Math.max(60, length(lines) * 18 + 30)) + "\"><rect width=\"100%\" height=\"100%\" fill=\"white\"/><g font-family=\"monospace\" xml:space=\"preserve\">";
            let index = 0;
            for (const line of lines) { svg += svgText(16, 24 + index * 18, "start", "#15212b", 12, string(line)); index++; }
            return svg + "</g></svg>";
        }
        let drawing = scene(program, network); let layout = child(drawing, "layout"); let blocks = child(drawing, "blocks");
        let positions = child(layout, "positions"); let elements = child(network, "elements");
        let width = number(layout, "width"); let height = number(layout, "height");
        let svg = "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 " + numeric(width) + " " + numeric(height) + "\" role=\"img\" aria-label=\"Ladder network " + numeric(number(network, "position")) + ": " + escape(text(network, "title")) + "\" style=\"display:block;width:100%;min-width:" + numeric(width) + "px;font-family:Arial,sans-serif\">";
        svg += "<rect width=\"" + numeric(width) + "\" height=\"" + numeric(height) + "\" fill=\"white\"/><text x=\"18\" y=\"22\" fill=\"#15212b\" font-size=\"13\" font-weight=\"bold\">" + escape(text(program, "name")) + " · Network " + numeric(number(network, "position")) + ": " + escape(text(network, "title")) + "</text>";
        svg += "<line x1=\"44\" x2=\"44\" y1=\"65\" y2=\"" + numeric(height - 25) + "\" stroke=\"" + color("$power", snapshot) + "\" stroke-width=\"2\"/>";
        let wireSegments = array();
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
                let state = eq(from, "$power") ? "ON" : outputPower(child(child(snapshot, "nodes"), from), text(edge, "fromPin"));
                if (y1 == y2) addWireSegment(wireSegments, "H", y1, x1, x2, state);
                else {
                    addWireSegment(wireSegments, "H", y1, x1, bend, state);
                    addWireSegment(wireSegments, "V", bend, y1, y2, state);
                    addWireSegment(wireSegments, "H", y2, bend, x2, state);
                }
            }
        }
        for (const entry of mergeWireSegments(wireSegments)) {
            let segment = object(entry); let horizontal = eq(text(segment, "axis"), "H");
            let path = "M " + numeric(horizontal ? number(segment, "start") : number(segment, "fixed")) + " " + numeric(horizontal ? number(segment, "fixed") : number(segment, "start"))
                + (horizontal ? " H " : " V ") + numeric(number(segment, "end"));
            svg += "<path class=\"ladder-wire-segment\" d=\"" + path + "\" fill=\"none\"" + wireStyle(wireColor(text(segment, "state"))) + " stroke-width=\"2\"/>";
        }
        for (const id of keys(positions)) {
            let point = child(positions, id); let element = child(elements, id);
            let symbol = child(child(program, "symbols"), text(child(element, "operandRefs"), "operand"));
            let kind = text(element, "kind"); let coil = eq(kind, "COIL");
            let latch = eq(text(element, "instruction"), "SR") || eq(text(element, "instruction"), "RS");
            if (eq(kind, "OR")) continue;
            let negated = contains(list(element, "negatedPins"), "operand");
            let label = text(symbol, "name"); if (eq(label, "")) label = eq(kind, "OR") ? "" : text(element, "gate");
            let stroke = color(id, snapshot); let node = child(child(snapshot, "nodes"), id);
            let sourceNetwork = text(child(node, "operand"), "sourceNetworkRefId");
            let sourceElement = text(child(node, "operand"), "sourceElementId");
            let externalWriter = !eq(sourceNetwork, "") && !eq(sourceNetwork, text(network, "refId")) && !eq(sourceElement, "");
            let blockCall = eq(kind, "CALL");
            let timerContact = eq(kind, "CONTACT") && (eq(normalized(text(symbol, "type")), "timer")
                || (!eq(text(symbol, "timerMemAddress"), "") && !eq(text(symbol, "timerMember"), "")));
            let pContact = negativeContact(element) || eq(text(element, "instruction"), "--|P|--") || eq(text(element, "gate"), "PContact");
            let displayState = has(node, "operand") ? text(child(node, "operand"), "state") : "UNKNOWN";
            if (coil) displayState = has(node, "expectedValue") ? text(node, "expectedValue") : "UNKNOWN";
            if (eq(kind, "CONTACT") && !pContact && negated) displayState = invert(displayState);
            let symbolStroke = eq(kind, "CONTACT") ? wireColor(displayState) : stateColor(displayState);
            if (pContact) symbolStroke = wireColor(text(node, "output"));
            svg += "<g data-element-id=\"" + escape(id) + "\" transform=\"translate(" + numeric(number(point, "x")) + "," + numeric(number(point, "y")) + ")\"";
            if (externalWriter) svg += " data-writer-network=\"" + escape(sourceNetwork) + "\" data-writer-element=\"" + escape(sourceElement) + "\"";
            if (blockCall) svg += " data-program-call=\"" + escape(id) + "\"";
            if (timerContact) svg += " data-timer-contact=\"true\"";
            if (coil || latch || externalWriter || blockCall || timerContact || s5Timer(element) || packedTimer(element)) svg += " role=\"button\" tabindex=\"0\" aria-label=\"" + (blockCall ? "Open " + callBlockType(program, element) + numeric(number(element, "calleeBlockNumber")) : "Explain " + escape(label)) + "\" style=\"cursor:pointer\"";
            svg += "><title>" + escape(text(symbol, "address") + " " + label) + "</title>";
            if (coil) svg += "<rect x=\"-30\" y=\"-65\" width=\"60\" height=\"85\" fill=\"transparent\"/>";
            if (contains(list(snapshot, "blockingContactIds"), id)) svg += "<rect x=\"-30\" y=\"-18\" width=\"60\" height=\"36\" rx=\"5\" fill=\"#edf0f3\" stroke=\"#2455ff\"/>";
            if (contains(list(snapshot, "writerIds"), id) || eq(text(snapshot, "coilId"), id)) svg += "<rect x=\"-29\" y=\"-19\" width=\"58\" height=\"38\" rx=\"5\" fill=\"#eef3ff\" stroke=\"#497bcc\"/>";
            if (externalWriter) {
                let sourcePosition = sourceNetwork;
                let sourceBlock = programBlockType(program) + numeric(number(program, "blockNumber"));
                for (const networkEntry of list(program, "networks")) if (eq(text(object(networkEntry), "refId"), sourceNetwork)) {
                    sourcePosition = numeric(number(object(networkEntry), "position"));
                    let projection = child(object(networkEntry), "inputProjection");
                    if (!eq(text(projection, "parameter"), "")) {
                        sourcePosition = numeric(number(projection, "callerNetworkPosition"));
                        sourceBlock = text(projection, "callerBlockType") + numeric(number(projection, "callerBlockNumber"));
                    }
                }
                svg += "<rect x=\"-29\" y=\"-19\" width=\"58\" height=\"38\" rx=\"5\" fill=\"#eef3ff\" stroke=\"#497bcc\"/><g transform=\"translate(20,-14)\"><title>Written in network " + escape(sourcePosition) + "; open source element " + escape(sourceElement) + "</title><path d=\"M -6 1 V -5 H 0 M -3 4 V -2 H 3 M 0 7 V 1 H 6\" fill=\"none\" stroke=\"#497bcc\" stroke-width=\"1.5\"/></g>";
                svg += svgText(34, -16, "start", "#497bcc", 10, sourceBlock + " · Network " + sourcePosition);
            }
            if (eq(kind, "CONTACT") || coil) {
                svg += "<line x1=\"-70\" x2=\"-18\"" + wireStyle(wireColor(text(node, "input"))) + " stroke-width=\"2\"/><line x1=\"18\" x2=\"70\"" + wireStyle(stroke) + " stroke-width=\"2\"/>";
                let path = coil ? "M -7 -12 Q -18 0 -7 12 M 7 -12 Q 18 0 7 12" : pContact ? "M -12 -11 V 11 M 12 -11 V 11" : "M -6 -11 V 11 M 6 -11 V 11";
                let leads = coil || pContact ? "M -18 0 H -12 M 12 0 H 18" : "M -18 0 H -6 M 6 0 H 18";
                svg += "<g stroke=\"" + symbolStroke + "\" stroke-width=\"2\" fill=\"none\"><path d=\"" + leads + "\"" + wireStyle(symbolStroke) + "/><path d=\"" + path + "\"" + wireStyle(symbolStroke) + "/>";
                if (negated) svg += "<path d=\"M -10 12 L 10 -12\"" + wireStyle(symbolStroke) + "/>";
                if (coil && !eq(coilMode(element), "")) svg += "<text x=\"0\" y=\"4\" text-anchor=\"middle\" font-size=\"11\" font-weight=\"normal\" stroke=\"none\" fill=\"" + symbolStroke + "\">" + coilMode(element) + "</text>";
                if (pContact) svg += "<text x=\"0\" y=\"4\" text-anchor=\"middle\" font-size=\"11\" font-weight=\"normal\" stroke=\"none\" fill=\"" + symbolStroke + "\">" + (negativeContact(element) ? "N" : "P") + "</text>";
                svg += "</g>";
            } else if (eq(kind, "OR")) svg += "<line x1=\"-70\" x2=\"0\"" + wireStyle(wireColor(text(node, "input"))) + " stroke-width=\"2\"/><line x1=\"0\" x2=\"70\"" + wireStyle(stroke) + " stroke-width=\"2\"/><circle r=\"3\" fill=\"" + stroke + "\"/>";
            else if (eq(kind, "NOT")) {
                svg += "<line x1=\"-70\" x2=\"-18\"" + wireStyle(wireColor(text(node, "input"))) + " stroke-width=\"2\"/><line x1=\"18\" x2=\"70\"" + wireStyle(stroke) + " stroke-width=\"2\"/>";
                svg += "<path d=\"M -18 -11 V 11 M 18 -11 V 11\" stroke=\"#15212b\" stroke-width=\"2\"/>" + svgText(0, 4, "middle", "#15212b", 10, "NOT");
            }
            else if (has(blocks, id)) svg += drawInstruction(program, element, child(blocks, id), stroke, wireColor(text(node, "input")), child(node, "calculation"), node);
            else svg += "<rect x=\"-18\" y=\"-14\" width=\"36\" height=\"28\" fill=\"#fff3d4\" stroke=\"#b67b17\"/><text text-anchor=\"middle\" y=\"4\" fill=\"#80500b\" font-size=\"11\">?</text>";
            if (!eq(kind, "OR") && !eq(kind, "NOT") && !has(blocks, id)) {
                svg += "<g font-size=\"12\" text-anchor=\"middle\" fill=\"#007e9b\"><text y=\"-52\">" + escape(text(symbol, "address")) + "</text>";
                let split = stringLength(label) < 28 ? stringLength(label) : lastDot(label) > 0 ? lastDot(label) + 1 : 27;
                svg += svgLabel(0, -36, "middle", "#007e9b", 12, slice(label, 0, split), flag(symbol, "failSafe"));
                if (split < stringLength(label)) svg += svgLabel(0, -22, "middle", "#007e9b", 12, slice(label, split, stringLength(label)), flag(symbol, "failSafe"));
                svg += "</g>";
            }
            if (has(node, "operand") || coil) {
                svg += "<text y=\"30\" text-anchor=\"middle\" fill=\"#5b6778\" font-size=\"10\">Value: " + escape(displayState);
                svg += "</text>";
            }
            if (flag(point, "terminal")) svg += "<line x1=\"" + numeric(has(blocks, id) ? number(child(blocks, id), "halfWidth") : halfWidth(element)) + "\" x2=\"" + numeric(has(blocks, id) ? number(child(blocks, id), "halfWidth") + 28 : width - 30 - number(point, "x")) + "\"" + wireStyle(stroke) + " stroke-width=\"2\"/>";
            svg += "</g>";
        }
        return svg + "</svg>";
    }
