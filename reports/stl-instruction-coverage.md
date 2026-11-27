# STL instruction coverage

Audited 7 STL networks in 5 block exports.

This is normalization coverage of the supplied dumps, not complete Siemens STL execution support.
Calls with unverified effects and unsupported operands remain explicit unresolved operations.
STL accumulator/status operations and control-flow edges require backend support; no output values are inferred by this audit.

| Source opcode | Occurrences | Normalized | Unresolved |
|---|---:|---:|---:|
| `)` | 12 | 12 | 0 |
| `*I` | 1 | 1 | 0 |
| `*R` | 3 | 3 | 0 |
| `+R` | 1 | 1 | 0 |
| `-I` | 1 | 1 | 0 |
| `-R` | 2 | 2 | 0 |
| `/R` | 1 | 1 | 0 |
| `=` | 12 | 12 | 0 |
| `==R` | 1 | 1 | 0 |
| `>I` | 1 | 1 | 0 |
| `>R` | 3 | 3 | 0 |
| `A` | 63 | 63 | 0 |
| `AN` | 24 | 24 | 0 |
| `BE` | 1 | 1 | 0 |
| `CALL` | 16 | 0 | 16 |
| `CLR` | 2 | 2 | 0 |
| `EXP` | 1 | 1 | 0 |
| `JC` | 4 | 4 | 0 |
| `JCN` | 1 | 1 | 0 |
| `JU` | 1 | 1 | 0 |
| `L` | 34 | 34 | 0 |
| `NOP` | 2 | 2 | 0 |
| `O` | 12 | 12 | 0 |
| `O(` | 12 | 12 | 0 |
| `R` | 2 | 2 | 0 |
| `S` | 2 | 2 | 0 |
| `SAVE` | 2 | 2 | 0 |
| `SD` | 12 | 12 | 0 |
| `SET` | 6 | 6 | 0 |
| `SF` | 1 | 1 | 0 |
| `T` | 6 | 6 | 0 |
| `TAK` | 2 | 2 | 0 |

## Explicit unresolved operations

- `program-10.10.12.10-2026-11-27_10-49-34-910-8484261391308622667.txt` / OB1, network 1, `stl:75`: Call effects require the callee and exact parameter/instance binding
- `program-10.10.12.10-2026-11-27_10-49-34-910-8484261391308622667.txt` / OB1, network 1, `stl:24`: Call effects require the callee and exact parameter/instance binding
- `program-10.10.12.10-2026-11-27_10-49-34-910-8484261391308622667.txt` / OB1, network 1, `stl:28`: Call effects require the callee and exact parameter/instance binding
- `program-10.10.12.10-2026-11-27_10-49-34-910-8484261391308622667.txt` / OB1, network 1, `stl:27`: Call effects require the callee and exact parameter/instance binding
- `program-10.10.12.10-2026-11-27_10-49-34-910-8484261391308622667.txt` / OB1, network 1, `stl:49`: Call effects require the callee and exact parameter/instance binding
- `program-10.10.12.10-2026-11-27_10-49-34-910-8484261391308622667.txt` / OB1, network 1, `stl:21`: Call effects require the callee and exact parameter/instance binding
- `program-10.10.12.10-2026-11-27_10-49-34-910-8484261391308622667.txt` / OB1, network 1, `stl:34`: Call effects require the callee and exact parameter/instance binding
- `program-10.10.12.10-2026-11-27_10-49-34-910-8484261391308622667.txt` / OB1, network 1, `stl:22`: Call effects require the callee and exact parameter/instance binding
- `program-10.10.12.10-2026-11-27_10-49-34-910-8484261391308622667.txt` / OB1, network 1, `stl:39`: Call effects require the callee and exact parameter/instance binding
- `program-10.10.12.10-2026-11-27_10-49-34-910-8484261391308622667.txt` / OB1, network 1, `stl:46`: Call effects require the callee and exact parameter/instance binding
- `program-10.10.12.10-2026-11-27_10-49-34-910-8484261391308622667.txt` / OB1, network 1, `stl:50`: Call effects require the callee and exact parameter/instance binding
- `program-10.10.12.10-2026-11-27_10-49-34-910-8484261391308622667.txt` / OB1, network 1, `stl:54`: Call effects require the callee and exact parameter/instance binding
- `program-10.10.12.10-2026-11-27_10-49-34-910-8484261391308622667.txt` / OB1, network 1, `stl:58`: Call effects require the callee and exact parameter/instance binding
- `program-10.10.12.10-2026-11-27_10-49-34-910-8484261391308622667.txt` / OB1, network 1, `stl:62`: Call effects require the callee and exact parameter/instance binding
- `program-10.10.12.10-2026-11-27_10-49-34-910-8484261391308622667.txt` / OB1, network 1, `stl:66`: Call effects require the callee and exact parameter/instance binding
- `program-10.10.12.10-2026-11-27_10-49-34-910-8484261391308622667.txt` / OB1, network 1, `stl:70`: Call effects require the callee and exact parameter/instance binding
