# STL instruction coverage

Audited 28 STL networks in 10 block exports.

This is normalization coverage of the supplied dumps, not complete Siemens STL execution support.
Calls with unverified effects and unsupported operands remain explicit unresolved operations.
STL accumulator/status operations and control-flow edges require backend support; no output values are inferred by this audit.

| Source opcode | Occurrences | Normalized | Unresolved |
|---|---:|---:|---:|
| `)` | 22 | 22 | 0 |
| `*I` | 1 | 1 | 0 |
| `*R` | 4 | 4 | 0 |
| `+D` | 22 | 22 | 0 |
| `+I` | 65 | 65 | 0 |
| `+R` | 1 | 1 | 0 |
| `-I` | 1 | 1 | 0 |
| `-R` | 2 | 2 | 0 |
| `/I` | 5 | 5 | 0 |
| `/R` | 46 | 46 | 0 |
| `<=D` | 11 | 11 | 0 |
| `<=I` | 4 | 4 | 0 |
| `<>D` | 20 | 20 | 0 |
| `<>I` | 1 | 1 | 0 |
| `=` | 13 | 13 | 0 |
| `==I` | 5 | 5 | 0 |
| `==R` | 1 | 1 | 0 |
| `>I` | 1 | 1 | 0 |
| `>R` | 3 | 3 | 0 |
| `A` | 126 | 126 | 0 |
| `AN` | 55 | 55 | 0 |
| `BE` | 1 | 1 | 0 |
| `CALL` | 2 | 0 | 2 |
| `CLR` | 2 | 2 | 0 |
| `DTR` | 45 | 45 | 0 |
| `EXP` | 1 | 1 | 0 |
| `FP` | 6 | 6 | 0 |
| `INC` | 2 | 2 | 0 |
| `ITD` | 3 | 3 | 0 |
| `JC` | 35 | 35 | 0 |
| `JCB` | 3 | 3 | 0 |
| `JCN` | 10 | 10 | 0 |
| `JU` | 1 | 1 | 0 |
| `L` | 428 | 428 | 0 |
| `NOP` | 41 | 41 | 0 |
| `O` | 12 | 12 | 0 |
| `O(` | 22 | 22 | 0 |
| `OPN` | 22 | 22 | 0 |
| `OW` | 1 | 1 | 0 |
| `R` | 13 | 13 | 0 |
| `RND` | 1 | 1 | 0 |
| `RND-` | 40 | 40 | 0 |
| `S` | 23 | 23 | 0 |
| `SAVE` | 2 | 2 | 0 |
| `SD` | 12 | 12 | 0 |
| `SET` | 6 | 6 | 0 |
| `SF` | 1 | 1 | 0 |
| `T` | 196 | 196 | 0 |
| `TAK` | 2 | 2 | 0 |

## Explicit unresolved operations

- `program-10.10.11.10-2026-11-27_11-32-52-931-11065335703680147530.txt` / FC41, network 1, `stl:27`: Call effects are not evaluated; available parameter and instance bindings are retained
- `program-10.10.11.10-2026-11-27_11-32-52-931-11065335703680147530.txt` / FC41, network 25, `stl:195`: Call effects are not evaluated; available parameter and instance bindings are retained
