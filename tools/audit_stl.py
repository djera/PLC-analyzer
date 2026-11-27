"""Inventory and normalize every STL network in one or more raw program dumps.

Requires mvn compile and the SignalApiTest helper compiled by signals.test.cjs.
No PLC connection is opened. The report contains counts and source locations only.
"""
import argparse
import collections
import json
import os
from pathlib import Path
import re
import subprocess


def blocks(path):
    header = None
    lines = []
    with path.open(encoding="utf-8") as stream:
        for line in stream:
            match = re.search(r"(OB|FC|FB|BLOCK): (\d+) \((.*)\) SOURCE JSON BEGIN", line)
            if match:
                header = match.groups()
                lines = []
            elif header and "SOURCE JSON END" in line:
                source = "".join(lines)
                decoder = json.JSONDecoder()
                documents = []
                offset = 0
                while offset < len(source):
                    while offset < len(source) and source[offset].isspace():
                        offset += 1
                    if offset == len(source):
                        break
                    document, offset = decoder.raw_decode(source, offset)
                    documents.append(document)
                yield header, documents
                header = None
            elif header:
                lines.append(line)


def networks(documents):
    for document in documents:
        network = document.get("Network", []) if isinstance(document, dict) else []
        for item in network if isinstance(network, list) else [network]:
            if isinstance(item, dict) and item.get("@Lang") == "STL":
                yield item


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("dumps", nargs="+", type=Path)
    parser.add_argument("--java", default="java")
    parser.add_argument("--report", type=Path, default=Path("reports/stl-instruction-coverage.md"))
    args = parser.parse_args()
    classpath = "target/classes" + os.pathsep + Path("target/signal-tests/classpath.txt").read_text().strip()
    counts = collections.Counter()
    lifted = collections.defaultdict(collections.Counter)
    unresolved = []
    block_count = network_count = 0
    for dump in args.dumps:
        for (kind, number, name), documents in blocks(dump):
            raw_networks = list(networks(documents))
            if not raw_networks:
                continue
            block_count += 1
            network_count += len(raw_networks)
            for network in raw_networks:
                statements = network.get("Statements", {}).get("Statement", [])
                for statement in statements if isinstance(statements, list) else [statements]:
                    token = statement.get("Token", {})
                    if isinstance(token, list):
                        token = token[0] if token else {}
                    opcode = token.get("@DispName") or ("KW:" + token["@Kw"] if token.get("@Kw") else None)
                    if opcode:
                        counts[opcode] += 1
            request = {"documents": documents, "name": name, "blockNumber": int(number), "relationId": 0}
            process = subprocess.run(
                [args.java, "-Dfile.encoding=UTF-8", "-Dstdout.encoding=UTF-8", "-Dstderr.encoding=UTF-8",
                 "-cp", classpath, "SignalApiTest", "stl-normalize"],
                input=json.dumps(request), text=True, encoding="utf-8", capture_output=True, check=True,
            )
            program = json.loads(process.stdout)
            for network in program["networks"]:
                if network["language"] != "STL":
                    continue
                for element in network["elements"].values():
                    for source in element.get("sourceStatements", []):
                        opcode = source["opcode"]
                        if opcode:
                            lifted[opcode][element["resolutionStatus"]] += 1
                    if element.get("resolutionStatus") == "unresolved":
                        unresolved.append((dump.name, f"{kind}{number}", network["position"], element["id"], element["unresolvedReason"]))
    for opcode, count in counts.items():
        assert sum(lifted[opcode].values()) == count, (opcode, count, dict(lifted[opcode]))
    lines = ["# STL instruction coverage", "", f"Audited {network_count} STL networks in {block_count} block exports.",
             "", "This is normalization coverage of the supplied dumps, not complete Siemens STL execution support.",
             "Calls with unverified effects and unsupported operands remain explicit unresolved operations.",
             "STL accumulator/status operations and control-flow edges require backend support; no output values are inferred by this audit.",
             "", "| Source opcode | Occurrences | Normalized | Unresolved |", "|---|---:|---:|---:|"]
    for opcode, count in sorted(counts.items()):
        lines.append(f"| `{opcode}` | {count} | {lifted[opcode]['normalized']} | {lifted[opcode]['unresolved']} |")
    lines += ["", "## Explicit unresolved operations", ""]
    for dump, block, network, element, reason in unresolved:
        lines.append(f"- `{dump}` / {block}, network {network}, `{element}`: {reason}")
    if not unresolved:
        lines.append("None in these dumps.")
    args.report.parent.mkdir(parents=True, exist_ok=True)
    args.report.write_text("\n".join(lines) + "\n", encoding="utf-8")
    print(f"{network_count} networks; {len(counts)} opcodes; {sum(counts.values())} source instructions; {len(unresolved)} unresolved operations. Report: {args.report}")


if __name__ == "__main__":
    main()
