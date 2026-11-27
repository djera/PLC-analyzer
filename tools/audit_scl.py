"""Audit saved SCL exports without contacting a PLC or fetching machine data."""
import argparse
import collections
import json
import os
from pathlib import Path
import subprocess

from audit_stl import blocks


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('dumps', nargs='+', type=Path)
    parser.add_argument('--java', default='java')
    parser.add_argument('--report', type=Path, default=Path('reports/scl-coverage.json'))
    args = parser.parse_args()
    classpath = 'target/classes' + os.pathsep + Path('target/signal-tests/classpath.txt').read_text().strip()
    operations, unresolved = collections.Counter(), collections.Counter()
    locations, network_count = [], 0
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
            for network in json.loads(result.stdout)['networks']:
                if network['language'] != 'SCL':
                    continue
                network_count += 1
                for element in network['elements'].values():
                    if element.get('instruction'):
                        operations[element['instruction']] += 1
                    if element.get('effectsUnknown'):
                        reason = element['unresolvedReason']
                        unresolved[reason] += 1
                        locations.append({'block': kind + number, 'name': name,
                                          'network': network['position'], 'id': element['id'], 'reason': reason})
    report = {'networks': network_count, 'operations': operations, 'unresolved': unresolved, 'locations': locations}
    args.report.parent.mkdir(parents=True, exist_ok=True)
    args.report.write_text(json.dumps(report, indent=2) + '\n', encoding='utf-8')
    print(json.dumps({key: value for key, value in report.items() if key != 'locations'}, indent=2))


if __name__ == '__main__':
    main()
