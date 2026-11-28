"""Audit saved SCL exports without contacting a PLC or fetching machine data."""
import argparse
import collections
import json
import os
from pathlib import Path
import subprocess

from audit_stl import blocks


def check_export(program, network):
    """Check execution integrity after resolveCalls, not just opcode recognition."""
    failures = []
    elements = network['elements']
    symbols = program['symbols']
    structural = {'NETWORK_EXIT', 'BLOCK_RETURN', 'LOOP_HEADER', 'LOOP_END', 'LOOP_EXIT', 'MERGE', 'NOP'}
    for element in elements.values():
        instruction = element.get('instruction')
        operands = element.get('operandRefs', {})
        if instruction and instruction not in structural and instruction != 'UNRESOLVED' and not operands:
            failures.append({'element': element['id'], 'reason': 'Normalized data operation has no operand bindings'})
        for pin, reference in operands.items():
            if reference not in symbols:
                failures.append({'element': element['id'], 'reason': f'Unknown operand reference {pin}: {reference}'})
        condition = element.get('executionCondition')
        if condition and condition.get('symbolRef') not in symbols:
            failures.append({'element': element['id'], 'reason': 'Unknown execution-condition reference'})
    order = network.get('executionOrder', [])
    if len(order) != len(set(order)) or set(order) - {'$power'} != set(elements) - {'$power'}:
        failures.append({'reason': 'Execution order must list every normalized element exactly once'})
    if not any(element.get('instruction') == 'NETWORK_EXIT' for element in elements.values()):
        failures.append({'reason': 'Missing NETWORK_EXIT'})
    for edge in network.get('controlFlowEdges', []):
        if edge.get('fromElementId') not in elements or edge.get('toElementId') not in elements:
            failures.append({'reason': 'Control-flow edge has an unknown endpoint', 'edge': edge})
        condition = edge.get('condition')
        if condition and condition.get('symbolRef') not in symbols:
            failures.append({'reason': 'Control-flow condition has an unknown symbol', 'edge': edge})
    for issue in network.get('issues', []):
        if issue.startswith('Execution order incomplete:'):
            failures.append({'reason': issue})
    return failures


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('dumps', nargs='+', type=Path)
    parser.add_argument('--java', default='java')
    parser.add_argument('--report', type=Path, default=Path('reports/scl-coverage.json'))
    args = parser.parse_args()
    classpath = 'target/classes' + os.pathsep + Path('target/signal-tests/classpath.txt').read_text().strip()
    operations, unresolved = collections.Counter(), collections.Counter()
    locations, network_count = [], 0
    integrity_failures = []
    operand_bindings = 0
    for dump in args.dumps:
        for (kind, number, name), documents in blocks(dump):
            raw_networks = []
            for document in documents:
                networks = document.get('Network', []) if isinstance(document, dict) else []
                raw_networks.extend(networks if isinstance(networks, list) else [networks])
            if not any(network.get('@Lang') == 'SCL' for network in raw_networks):
                continue
            request = {'documents': documents, 'name': name, 'blockNumber': int(number), 'relationId': 0}
            result = subprocess.run(
                [args.java, '-Dfile.encoding=UTF-8', '-Dstdout.encoding=UTF-8', '-Dstderr.encoding=UTF-8',
                 '-cp', classpath, 'SignalApiTest', 'stl-normalize'],
                input=json.dumps(request), text=True, encoding='utf-8', capture_output=True, check=True)
            program = json.loads(result.stdout)
            for network in program['networks']:
                if network['language'] != 'SCL':
                    continue
                network_count += 1
                operand_bindings += sum(len(element.get('operandRefs', {})) for element in network['elements'].values())
                for failure in check_export(program, network):
                    integrity_failures.append({'block': kind + number, 'name': name,
                                               'network': network['position'], **failure})
                for element in network['elements'].values():
                    if element.get('instruction'):
                        operations[element['instruction']] += 1
                    if element.get('effectsUnknown'):
                        reason = element['unresolvedReason']
                        unresolved[reason] += 1
                        locations.append({'block': kind + number, 'name': name,
                                          'network': network['position'], 'id': element['id'], 'reason': reason})
    report = {'networks': network_count, 'operations': operations, 'unresolved': unresolved, 'locations': locations,
              'exportIntegrity': {'operandBindings': operand_bindings, 'failures': integrity_failures}}
    args.report.parent.mkdir(parents=True, exist_ok=True)
    args.report.write_text(json.dumps(report, indent=2) + '\n', encoding='utf-8')
    print(json.dumps({key: value for key, value in report.items() if key != 'locations'}, indent=2))
    if integrity_failures:
        raise SystemExit(1)


if __name__ == '__main__':
    main()
