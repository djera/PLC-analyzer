# STL reference coverage

Checked 2026-11-27 against the current `StlNormalizer.java`.

Sources:

- [Siemens STEP 7 V21: STL mnemonic, S7-1500](https://docs.tia.siemens.cloud/r/en-us/v21/stl-s7-1500/stl-mnemonic-s7-1500)
- [Siemens S7-300/400 STL reference, April 2017](https://cache.industry.siemens.com/dl/files/814/109751814/att_933093/v1/STEP_7_-_Statement_List_for_S7-300_and_S7-400.pdf), including instruction overview appendix.
- [Siemens STEP 7 V21: STL, S7-1500](https://docs.tia.siemens.cloud/r/en-us/v21/stl-s7-1500), for named instructions available alongside accumulator mnemonics.

This is a source-code coverage review, not a claim of conformance or execution testing for every instruction. The observed-dump inventory remains in `stl-instruction-coverage.md`.

## Meaning of coverage

- **Exported**: a dedicated normalization path exists. The external backend still needs the documented accumulator, status, history and control-flow handlers.
- **Partial**: some operand forms or effects are missing or unverified.
- **Unresolved**: no semantic lowering exists; the fallback retains source provenance and known operands and marks effects uncertain.

The shared linear LAD evaluator does not execute these control-flow networks. No row below means full STL runtime support.

## S7-1500 accumulator mnemonic coverage

| Family | Exported or partial | Missing / unresolved |
| --- | --- | --- |
| Boolean logic | `A AN O ON X XN`, their nesting-open forms and `)` export stateful STL_BOOLEAN; first-check, OR precedence and stack handling require a backend handler | `NOT FN FP` |
| Boolean writes / status | Boolean `= S R`, `SET CLR SAVE` | Non-Boolean destinations need explicit operand validation; counter S/R must not be treated as Boolean writes |
| Comparisons | All six comparisons for each of INT, DINT and REAL | Status semantics require backend verification, including unordered REAL comparisons |
| Integer arithmetic | `+I -I *I /I +D -D *D` | `/D` explicitly unresolved; constant `+`, `INC DEC MOD` |
| REAL arithmetic | `+R -R *R /R EXP` | `ABS SQR SQRT LN SIN ASIN COS ACOS TAN ATAN` |
| Conversion / representation | `BTI ITB BTD ITD DTB DTR INVI INVD NEGI NEGD NEGR CAW CAD RND TRUNC RND+ RND-`, including typed views, rounding, width preservation and error contracts | Backend execution handlers still required |
| Ordinary load / transfer | Primitive 8/16/32-bit `L T`; compatible direct MOVE and arithmetic folds | Other widths/types; special registers and indirect addressing are not established by ordinary L/T support |
| Special load / transfer | None | `L STW`, `T STW`, `LAR1 LAR2 TAR1 TAR2 CAR`, including register-to-register and explicit-address forms |
| Basic jumps | `JU JC JCN`, labels, taken/fallthrough edges and predicate snapshots | `JCB JNB JBI JNBI JO JOS JZ JN JP JM JPZ JMZ JUO JL LOOP` |
| DB context | Existing symbolic references remain bound | `OPN OPNDI CDB`, `L DBLG`, `L DBNO`, `L DILG`, `L DINO`; current DB/DI context and indirect targets need modeling |
| Block control | `BE BEU` return; `CALL` retains identity and CallInfo but has unresolved effects | `BEC CC UC`; CALL parameter directions, instance binding and callee effects remain unresolved |
| Word logic | `AW OW XOW AD OD XOD`, accumulator/constant forms | Backend execution handlers still required |
| Shift / rotate | `SSI SSD SLW SRW SLD SRD RLD RRD RLDA RRDA`, accumulator count, constant count and carry modes | Backend execution handlers still required |
| Accumulator stack | `TAK` | `PUSH POP` |
| Address-register arithmetic | None | `+AR1 +AR2` |
| Display / null | `NOP` (source preserves its operand) | `BLD`; validate NOP operand forms rather than accepting arbitrary operands |
| S5 timers | `SP SD SF`, timer `R`, binary timer `L`; history remains required | `SE SS FR LC`; timer Q versus remaining-value views and restart behavior require operand-specific validation |
| S5 counters | None verified | `FR L LC R S CU CD` counter forms; shared opcode spelling is not proof of counter support |

## Classic S7-300/400 additions and differences

The classic reference also includes MCR control (`MCR(`, `)MCR`, `MCRA`, `MCRD`) and four-accumulator stack operations (`ENT`, `LEAVE`). These are unresolved. CPU-specific two/four-accumulator effects must be selected explicitly; the current arithmetic export describes the two-accumulator model.

German mnemonic aliases are a separate compatibility requirement. Current lowering expects international spellings; an exporter emitting German AWL mnemonics needs a verified alias layer, not a guess based on the display text.

## Named S7-1500 instructions

The V21 STL catalog also contains named timer, counter, move, variant, conversion, memory and runtime instructions. Examples include IEC timers/counters, block moves, serialization, PEEK/POKE, symbolic access and runtime/error operations. They are not covered merely because a LAD handler or a matching instruction name exists elsewhere in Analyzer. Their STL call representation, formal/actual parameter bindings, execution conditions, instance state and effects need dedicated verification. Until then they must remain unresolved calls/operations.

## Important findings

1. Coverage of the 32 observed opcodes is much narrower than coverage of the full reference.
2. Recognizing `L`, `T`, `S` or `R` is insufficient: timer, counter, status-register, DB-register and indirect operand forms have different semantics. Counter writes in particular need a guard against the current generic Boolean-write lowering.
3. Conversions and word/shift operations now have normalization paths. Status-based branches and conditional return/calls remain next; indirect addressing, DB context and call-instance effects require a larger state model.
4. Unresolved instructions are exported as unresolved entries/network issues and printed to stderr with block/network/source details. `$exit` now has a concrete state-preserving NETWORK_EXIT terminal.
5. Full coverage requires instruction/operand/status/branch tests and a control-flow evaluator, not only adding opcode names to a recognition list.
