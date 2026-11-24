"""Offline, ordered local-write catalogue with symbolic values at each program point.

Uses exported executionOrder, not element IDs. No PLC reads or writes are performed.
Unknown calls, timer history, edge detection and ENO faults remain symbolic.
"""
import argparse
import csv
import gzip
import json
import math
import re
import ast
from collections import OrderedDict
from pathlib import Path


UNKNOWN = object()


class Collector:
    def __init__(self, block, readings=None):
        self.block = block
        self.symbols = block['symbols']
        self.readings = readings or {}
        self.expressions = {}
        self.interned = {}
        self.evaluation_cache = {}
        self.state = {}
        self.writes = []
        self.reads = []
        self.locals = OrderedDict()
        boolean_names = set()
        for network in block['networks']:
            for element in network['elements'].values():
                for pin, ref in element.get('operandRefs', {}).items():
                    symbol = self.symbols.get(ref, {})
                    if element['kind'] in ('COIL', 'CONTACT') or element.get('pinTypes', {}).get(pin, '').lower() == 'bool':
                        boolean_names.add(symbol.get('name'))
        for ref, symbol in self.symbols.items():
            if symbol.get('scope') != 'Local':
                continue
            name = symbol['name']
            initial = False if name in boolean_names else 0
            value = self.expr('constant', value=initial)
            self.state[('local', name)] = value
            self.locals.setdefault(name, {'name': name, 'declaredType': symbol.get('type') or None,
                'assumedInitialValue': initial, 'initialState': value, 'writes': [], 'reads': []})
        self.local_pattern = re.compile('|'.join(re.escape(name) for name in sorted(self.locals, key=len, reverse=True)))

    def expr(self, op, args=(), **fields):
        data = {'op': op, 'args': list(args), **fields}
        key = json.dumps(data, sort_keys=True)
        if key not in self.interned:
            identifier = f'v{len(self.expressions) + 1:05d}'
            self.interned[key] = identifier
            self.expressions[identifier] = data
        return self.interned[key]

    def direction(self, element, pin):
        canonical = element.get('pinAliases', {}).get(pin, pin)
        directions = {key.lower(): value for key, value in element.get('pinDirections', {}).items()}
        if pin == 'operand' and element.get('instruction') in ('INC', 'DEC'):
            return 'IN_OUT'
        return directions.get(canonical.lower(), directions.get('out1') if re.match(r'out\d+$', pin, re.I) else None)

    def writes_operand(self, element, pin):
        return (element['kind'] == 'COIL' and pin == 'operand') or (
            element.get('instruction') in ('SR', 'RS') and pin == 'operand') or self.direction(element, pin) in ('OUTPUT', 'IN_OUT', 'RETURN')

    def symbol_key(self, ref):
        symbol = self.symbols.get(ref, {})
        name = symbol.get('name', f'UNRESOLVED({ref})')
        if symbol.get('scope') == 'Local':
            return ('local', name)
        indices = tuple(self.state[('local', match.group())] for match in self.local_pattern.finditer(name))
        if indices:
            return ('indexed', name, *indices)
        return ('global', symbol.get('memAddress') or name)

    def read_symbol(self, ref, event=None):
        symbol = self.symbols.get(ref, {})
        name = symbol.get('name', f'UNRESOLVED({ref})')
        if symbol.get('scope') == 'Constant':
            value = name.strip()
            try:
                value = float(value) if '.' in value or 'e' in value.lower() else int(value)
            except ValueError:
                if value.upper() in ('TRUE', 'FALSE'):
                    value = value.upper() == 'TRUE'
            return self.expr('constant', value=value)
        key = self.symbol_key(ref)
        if key not in self.state:
            matches = list(self.local_pattern.finditer(name))
            self.state[key] = self.expr('signal', [self.state[('local', m.group())] for m in matches],
                name=name, indexNames=[m.group() for m in matches], memAddress=symbol.get('memAddress'))
        value = self.state[key]
        if event and symbol.get('scope') == 'Local':
            read = {**event, 'variable': name, 'valueState': value, 'resolvedValue': self.resolved(value)}
            self.reads.append(read)
            self.locals[name]['reads'].append(read)
        return value

    def evaluate(self, identifier, cache=None):
        cache = self.evaluation_cache if cache is None else cache
        if identifier in cache:
            return cache[identifier]
        node = self.expressions[identifier]
        op = node['op']
        values = [self.evaluate(arg, cache) for arg in node['args']]
        known = all(value is not UNKNOWN for value in values)
        value = UNKNOWN
        if op == 'constant':
            value = node['value']
        elif op == 'signal':
            name = node['name']
            if known:
                replacements = iter(values)
                name = self.local_pattern.sub(lambda match: str(next(replacements)), name)
                value = self.readings.get(name, self.readings.get(node.get('memAddress'), UNKNOWN) if not values else UNKNOWN)
                if isinstance(value, dict):
                    value = value.get('actualValue', UNKNOWN)
                if isinstance(value, str):
                    if value.lower() in ('true', 'false'):
                        value = value.lower() == 'true'
                    else:
                        try:
                            value = float(value) if '.' in value or 'e' in value.lower() else int(value)
                        except ValueError:
                            pass
        elif op == 'version':
            value = values[0]
        elif op == 'success' and node.get('resultState'):
            result = self.evaluate(node['resultState'], cache)
            if result is not UNKNOWN and isinstance(result, (int, float)) and math.isfinite(result):
                limits = {'int': (-32768, 32767), 'dint': (-2147483648, 2147483647),
                          'uint': (0, 65535), 'udint': (0, 4294967295)}
                bounds = limits.get(node.get('type', '').lower())
                value = not bounds or bounds[0] <= result <= bounds[1]
        elif op == 'if':
            condition, yes, no = values
            if condition is not UNKNOWN:
                value = yes if condition else no
            elif yes is not UNKNOWN and no is not UNKNOWN and yes == no:
                value = yes
        elif op in ('and', 'or'):
            if op == 'and' and any(item is not UNKNOWN and not item for item in values):
                value = False
            elif op == 'or' and any(item is not UNKNOWN and item for item in values):
                value = True
            elif known:
                value = all(values) if op == 'and' else any(values)
        elif known:
            try:
                if op == 'not': value = not values[0]
                elif op == 'add': value = sum(values)
                elif op == 'sub': value = values[0] - values[1]
                elif op == 'mul': value = math.prod(values)
                elif op == 'div': value = values[0] / values[1]
                elif op == 'abs': value = abs(values[0])
                elif op == 'floor': value = math.floor(values[0])
                elif op == 'calculate':
                    bindings = dict(zip(node['inputNames'], values))
                    def arithmetic(expression):
                        if isinstance(expression, ast.Expression): return arithmetic(expression.body)
                        if isinstance(expression, ast.Name): return bindings[expression.id]
                        if isinstance(expression, ast.Constant) and type(expression.value) in (int, float): return expression.value
                        if isinstance(expression, ast.UnaryOp) and isinstance(expression.op, ast.USub): return -arithmetic(expression.operand)
                        if isinstance(expression, ast.BinOp):
                            a, b = arithmetic(expression.left), arithmetic(expression.right)
                            if isinstance(expression.op, ast.Add): return a + b
                            if isinstance(expression.op, ast.Sub): return a - b
                            if isinstance(expression.op, ast.Mult): return a * b
                            if isinstance(expression.op, ast.Div): return a / b
                        raise ValueError('Unsupported CALCULATE expression')
                    value = arithmetic(ast.parse(node['equation'], mode='eval'))
                elif op == 'compare':
                    a, b = values
                    value = {'==': lambda: a == b, '<>': lambda: a != b, '>': lambda: a > b,
                             '<': lambda: a < b, '>=': lambda: a >= b, '<=': lambda: a <= b}[node['operator']]()
            except (TypeError, ValueError, ZeroDivisionError, OverflowError, KeyError, SyntaxError):
                value = UNKNOWN
        cache[identifier] = value
        return value

    def resolved(self, identifier):
        value = self.evaluate(identifier)
        return {'known': False} if value is UNKNOWN else {'known': True, 'value': value}

    def pretty(self, identifier, depth=0):
        node = self.expressions[identifier]
        known = self.evaluate(identifier)
        if known is not UNKNOWN:
            return json.dumps(known, ensure_ascii=False)
        if depth > 8:
            return f'EXPR[{identifier}]'
        op = node['op']
        if op == 'version':
            return f"{node['variable']}@{node['writeId']}"
        if op == 'signal':
            if not node['args']:
                return node['name']
            args = iter(node['args'])
            return self.local_pattern.sub(lambda match: self.pretty(next(args), depth + 1), node['name'])
        if op in ('timer', 'edge', 'call', 'success', 'unknown', 'calculate'):
            return node.get('label', op) + '[' + identifier + ']'
        args = [self.pretty(arg, depth + 1) for arg in node['args']]
        binary = {'add': ' + ', 'sub': ' - ', 'mul': ' * ', 'div': ' / ', 'and': ' AND ', 'or': ' OR '}
        if op in binary:
            return '(' + binary[op].join(args) + ')'
        if op == 'compare': return '(' + f" {node['operator']} ".join(args) + ')'
        if op == 'if': return f'IF {args[0]} THEN {args[1]} ELSE {args[2]}'
        if op == 'not': return f'NOT ({args[0]})'
        return f'{op.upper()}(' + ', '.join(args) + ')'

    def collect(self):
        true = self.expr('constant', value=True)
        for network in sorted(self.block['networks'], key=lambda item: item['position']):
            outputs = {}
            elements = network['elements']
            order = network.get('executionOrder') or list(elements)
            if set(order) != set(elements) or len(order) != len(set(order)):
                raise ValueError(f"Incomplete execution order in network {network['position']}")
            for order_index, eid in enumerate(order):
                element = elements[eid]
                kind, instruction = element['kind'], element.get('instruction') or element['gate']
                event = {'network': network['position'], 'networkRefId': network['refId'],
                    'networkTitle': network['title'], 'elementId': eid, 'executionIndex': order_index, 'instruction': instruction}
                inputs = {}
                for pin, ref in element.get('operandRefs', {}).items():
                    if self.writes_operand(element, pin) and self.direction(element, pin) != 'IN_OUT':
                        continue
                    inputs[pin.lower()] = self.read_symbol(ref, {**event, 'pin': pin})
                wired = {}
                for wire in element.get('incoming', []):
                    key = wire['toPin'].lower()
                    source = outputs.get((wire['fromElementId'], wire['fromPin'].lower()))
                    if source is None:
                        source = self.expr('unknown', label=f"N{network['position']}.E{wire['fromElementId']}.{wire['fromPin']}")
                    wired.setdefault(key, []).append(source)
                for pin, sources in wired.items():
                    inputs[pin] = self.expr('or', sources)
                negated = {pin.lower() for pin in element.get('negatedPins', [])}
                for pin in list(inputs):
                    if pin in negated:
                        inputs[pin] = self.expr('not', [inputs[pin]])
                power = [pin.lower() for pin in element.get('powerInputs', [])]
                if kind == 'OR':
                    power = list(wired)
                elif not power and kind in ('CONTACT', 'COIL', 'NOT'):
                    power = [pin for pin in wired if pin.startswith('in')]
                enable = self.expr('or', [inputs[pin] for pin in power if pin in inputs])
                result = None
                output_power = enable
                mode = 'conditional'
                if kind == 'POWER_RAIL': output_power = true
                elif kind == 'CONTACT':
                    operand = inputs.get('operand', self.expr('unknown', label='Missing contact operand'))
                    output_power = self.expr('and', [enable, operand])
                elif kind == 'OR': output_power = enable
                elif kind == 'NOT': output_power = self.expr('not', [enable])
                elif kind == 'COIL':
                    result = self.expr('not', [enable]) if 'operand' in negated else enable
                    mode = 'unconditional'
                    if element['gate'] in ('SCoil', 'RCoil'):
                        result = self.expr('constant', value=element['gate'] == 'SCoil')
                        mode = 'conditional'
                elif instruction.startswith('CMP '):
                    result = self.expr('compare', [inputs.get('<operand1>', self.expr('unknown', label='Operand1')),
                        inputs.get('<operand2>', self.expr('unknown', label='Operand2'))], operator=instruction[4:])
                    output_power = self.expr('and', [enable, result])
                elif instruction in ('TON', 'TOF', 'TONR'):
                    output_power = self.expr('timer', list(inputs.values()), label=f"{instruction} {element.get('instanceName') or eid}.Q", network=network['position'], elementId=eid,
                        instanceDbNumber=element.get('instanceDbNumber'), timerMemAddress=element.get('timerMemAddress'))
                elif instruction in ('P_TRIG', 'N_TRIG'):
                    output_power = self.expr('edge', list(inputs.values()), label=f'{instruction} N{network["position"]}.E{eid}')
                elif instruction in ('SR', 'RS'):
                    result = self.expr('unknown', list(inputs.values()), label=f'{instruction} latch N{network["position"]}.E{eid}')
                    output_power = result
                else:
                    operations = {'ADD': 'add', 'SUB': 'sub', 'MUL': 'mul', 'DIV': 'div', 'ABS': 'abs', 'FLOOR': 'floor'}
                    if instruction == 'MOVE': result = inputs.get('in', self.expr('unknown', label='Missing MOVE input'))
                    elif instruction in operations:
                        keys = ['in'] if instruction in ('ABS', 'FLOOR') else sorted([pin for pin in inputs if re.fullmatch(r'in\d+', pin)], key=lambda pin: int(pin[2:]))
                        if keys and all(pin in inputs for pin in keys): result = self.expr(operations[instruction], [inputs[pin] for pin in keys])
                    elif instruction in ('INC', 'DEC'):
                        result = self.expr('add' if instruction == 'INC' else 'sub', [inputs.get('operand', inputs.get('in/out', self.expr('unknown', label='Previous operand'))), self.expr('constant', value=1)])
                    elif instruction == 'CALCULATE':
                        keys = sorted(pin for pin in inputs if re.fullmatch(r'in\d+', pin))
                        result = self.expr('calculate', [inputs[pin] for pin in keys], equation=element.get('equation', ''),
                            inputNames=[pin.upper() for pin in keys], label=f'CALCULATE N{network["position"]}.E{eid}')
                    if instruction != 'MOVE':
                        # ENO can depend on runtime arithmetic/call errors. Do not silently assume success.
                        output_power = self.expr('and', [enable, self.expr('success', list(inputs.values()),
                            label=f'{instruction} N{network["position"]}.E{eid}.ENO', resultState=result,
                            type=element.get('templateValues', {}).get('DestType', element.get('templateValues', {}).get('SrcType', '')))])
                if 'out' in negated: output_power = self.expr('not', [output_power])
                output_pins = {pin.lower() for pin in element.get('powerOutputs', [])} | {'out', 'eno', 'q'}
                for pin in output_pins: outputs[(eid, pin)] = output_power
                pending = []
                for pin, ref in element.get('operandRefs', {}).items():
                    if not ref or not self.writes_operand(element, pin): continue
                    symbol = self.symbols.get(ref, {})
                    name = symbol.get('name', f'UNRESOLVED({ref})')
                    key = self.symbol_key(ref)
                    before = self.state.get(key)
                    if before is None: before = self.read_symbol(ref)
                    assigned = result
                    if assigned is None:
                        assigned = self.expr('call' if kind == 'CALL' else 'unknown', list(inputs.values()),
                            label=f'{instruction} N{network["position"]}.E{eid}.{pin}', pin=pin,
                            calleeBlockNumber=element.get('calleeBlockNumber'), calleeResolved=element.get('calleeResolved'),
                            inputs=inputs)
                    write_id = f'w{len(self.writes) + len(pending) + 1:04d}'
                    conditional = mode != 'unconditional'
                    # Numeric instructions update their outputs only while enabled and successful.
                    condition = enable
                    if kind == 'FUNCTION' and instruction in (*operations, 'INC', 'DEC', 'CALCULATE'):
                        condition = output_power
                    after_value = self.expr('if', [condition, assigned, before]) if conditional else assigned
                    after = self.expr('version', [after_value], variable=name, writeId=write_id)
                    write = {**event, 'id': write_id, 'variable': name, 'local': symbol.get('scope') == 'Local', 'pin': pin,
                        'conditional': conditional, 'conditionState': condition if conditional else true,
                        'assignedValueState': assigned, 'stateBefore': before, 'stateAfter': after,
                        'assignedExpression': self.pretty(assigned), 'enabledWhen': self.pretty(condition) if conditional else 'true',
                        'resolvedAssignedValue': self.resolved(assigned), 'resolvedValueAfter': self.resolved(after),
                        'inputBindings': {pin: {'state': value, 'expression': self.pretty(value), 'resolved': self.resolved(value)} for pin, value in inputs.items()},
                        'otherwise': 'Keep the previous value' if conditional else 'Ordinary coil writes FALSE when its input is FALSE',
                        'networkIssues': network.get('issues', [])}
                    pending.append((key, after, write))
                for key, after, write in pending:
                    self.state[key] = after
                    self.writes.append(write)
                    if write['local']: self.locals[write['variable']]['writes'].append(write)
                    outputs[(eid, write['pin'].lower())] = after
            # All assignments and reads above capture their state at this point, not a final-value substitution.
        for name, variable in self.locals.items():
            final = self.state[('local', name)]
            variable['finalState'] = final
            variable['finalResolvedValue'] = self.resolved(final)
        return self.locals

    def value_at(self, variable, network=None, element=None):
        """Return the reaching version immediately before a network/element, or at FC exit."""
        if variable not in self.locals:
            raise ValueError(f'Unknown local variable: {variable}')
        ordinal = -1
        if element is not None:
            target = next(item for item in self.block['networks'] if item['position'] == network)
            ordinal = target['executionOrder'].index(str(element))
        state = self.locals[variable]['initialState']
        for write in self.locals[variable]['writes']:
            if network is not None and (write['network'] > network or
                    (write['network'] == network and write['executionIndex'] >= ordinal)):
                break
            state = write['stateAfter']
        return {'variable': variable, 'beforeNetwork': network, 'beforeElement': element,
                'state': state, 'expression': self.pretty(state), 'resolved': self.resolved(state)}


def write_report(collector, source, folder):
    folder.mkdir(parents=True, exist_ok=True)
    block = collector.block
    local_writes = [write for write in collector.writes if write['local']]
    report = {'source': str(source.resolve()), 'blockName': block['name'], 'blockNumber': block['blockNumber'],
        'relationId': block['relationId'], 'assumptions': [
            'At block entry, Boolean locals start FALSE and numeric locals start 0, as requested. This is an analysis assumption, not inferred PLC initialization.',
            'Networks follow position; elements follow exported executionOrder. Every write has a separate version.',
            'Conditional writes retain the previous version when disabled. Ordinary coils write their Boolean input, including FALSE.',
            'Timer history, edge history, external signal values, called-block outputs, and runtime ENO failures are not guessed.',
            'Numeric expressions are mathematical expressions; PLC-specific overflow, rounding and conversion behavior are not simulated.',
            'Scalar MOVE is treated as a copy when enabled. Indirect access faults and overlapping memory aliases are not simulated.',
            'Analysis covers the exported block body. Writes through external aliases, pointer side effects and unexported called-block implementations are not inferred.'],
        'counts': {'locals': len(collector.locals), 'writeSites': len(local_writes),
            'withWrites': sum(bool(item['writes']) for item in collector.locals.values()),
            'withoutWrites': [name for name, item in collector.locals.items() if not item['writes']],
            'multipleWriteVariables': sum(len(item['writes']) > 1 for item in collector.locals.values())},
        'variables': list(collector.locals.values()), 'orderedWrites': local_writes,
        'supportingGlobalWrites': [write for write in collector.writes if not write['local']],
        'expressions': collector.expressions}
    (folder / 'fc44-local-writes.json').write_text(json.dumps(report, indent=2, ensure_ascii=False), encoding='utf-8')
    with (folder / 'fc44-local-writes.csv').open('w', newline='', encoding='utf-8-sig') as stream:
        fields = ['variable', 'writeId', 'network', 'element', 'instruction', 'valueWritten', 'enabledWhen', 'resolvedValueAfter']
        output = csv.DictWriter(stream, fieldnames=fields); output.writeheader()
        for name, item in collector.locals.items():
            if not item['writes']:
                output.writerow({'variable': name, 'valueWritten': 'No explicit write found; assumed initial value retained', 'resolvedValueAfter': json.dumps(item['assumedInitialValue'])})
            for write in item['writes']:
                output.writerow({'variable': name, 'writeId': write['id'], 'network': write['network'], 'element': write['elementId'],
                    'instruction': write['instruction'], 'valueWritten': write['assignedExpression'], 'enabledWhen': write['enabledWhen'],
                    'resolvedValueAfter': json.dumps(write['resolvedValueAfter'].get('value')) if write['resolvedValueAfter']['known'] else f"Conditional/runtime-dependent: {write['stateAfter']}"})
    lines = [f"# Local write history — {block['name']}", '', f"Exported block number: {block['blockNumber']}. Source: `{source.name}`.", '',
        f"{report['counts']['locals']} locals; {len(local_writes)} write sites; {report['counts']['multipleWriteVariables']} locals have multiple writes.", '',
        '## Reading the history', '', *['- ' + assumption for assumption in report['assumptions']], '',
        'Write IDs (`w...`) refer to the ordered version history. `EXPR[v...]`, timer/call/ENO references are defined in the JSON expression graph. Local reads in JSON retain the value version reaching each read.', '']
    escape = lambda text: str(text).replace('|', '&#124;').replace('\n', ' ')
    for name, item in collector.locals.items():
        lines += [f'## `{name}`', '', f"Assumed initial value: `{json.dumps(item['assumedInitialValue'])}`.", '']
        if not item['writes']:
            lines += ['No explicit write found. The assumed initial value is retained.', '']; continue
        lines += ['| Write | Network / element | Instruction | Value written | Enabled when | Value after |', '|---|---|---|---|---|---|']
        for write in item['writes']:
            after = json.dumps(write['resolvedValueAfter']['value']) if write['resolvedValueAfter']['known'] else f"{name}@{write['id']} (runtime-dependent)"
            row = [write['id'], f"{write['network']} / {write['elementId']}", write['instruction'], write['assignedExpression'], write['enabledWhen'], after]
            lines.append('| ' + ' | '.join(escape(value) for value in row) + ' |')
        lines.append('')
    (folder / 'fc44-local-writes.md').write_text('\n'.join(lines), encoding='utf-8')
    return report


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('source', type=Path)
    parser.add_argument('--block-name', default='FC44 - Storage Lv2')
    parser.add_argument('--output', type=Path, default=Path('reports/fc44-local-writes'))
    parser.add_argument('--readings', type=Path, help='Optional JSON of known signal names or memAddresses to values')
    parser.add_argument('--variable', help='Also resolve one local, including its # prefix')
    parser.add_argument('--before-network', type=int, help='Resolve immediately before this network (default: FC exit)')
    parser.add_argument('--before-element', help='Resolve before this element ID within --before-network')
    args = parser.parse_args()
    if args.before_element is not None and args.before_network is None:
        parser.error('--before-element requires --before-network')
    opener = gzip.open if args.source.suffix == '.gz' else open
    with opener(args.source, 'rt', encoding='utf-8') as stream: machine = json.load(stream)
    block = next(block for block in machine['programNodes'] if block['name'] == args.block_name)
    readings = json.loads(args.readings.read_text(encoding='utf-8')) if args.readings else None
    collector = Collector(block, readings); collector.collect()
    report = write_report(collector, args.source, args.output)
    print(json.dumps(report['counts'], indent=2))
    if args.variable:
        print(json.dumps(collector.value_at(args.variable, args.before_network, args.before_element), indent=2))
        return
    for name in ('#i_L', '#i_b', '#i_b2', '#i', '#LamellasNeeded', '#TP_FIX'):
        item = collector.locals.get(name)
        if item: print(name, len(item['writes']), item['finalResolvedValue'])


if __name__ == '__main__':
    main()
