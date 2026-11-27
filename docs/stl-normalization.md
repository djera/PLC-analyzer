# Indexed STL operations

STL networks keep their original language and `stlText`, and export operations in
the existing `programNodes[].networks[].elements` map. Their `executionModel` is
`CONTROL_FLOW` and `stlNormalizationVersion` is `1`. `executionOrder` is stable source order, **not** an assertion that
every element executes. Follow `controlFlowEdges` to determine actual execution.

Each operation includes typed `operandRefs`, its source statement UIDs, 1-based
exported statement positions/text, block relation/number and network identity.
Existing symbols, addresses, interface paths and instance bindings are preserved.
No CPU read or assumed local initialization participates in normalization.

## Common operations

A single-entry, contiguous `L Raw; L Previous; -R; T Difference` sequence with
compatible REAL symbols exports one `SUB` with `IN1=Raw`, `IN2=Previous`,
`OUT=Difference`. All four statements remain in `sourceStatements`. Compatible
`L Source; T Destination` sequences export a `MOVE`. Jumps into the middle of a
sequence prevent folding. Auxiliary accumulator/status effects are retained in
`semantics` and `$`-prefixed pins because later instructions can still use them.

Arithmetic operands are accumulator 2 then accumulator 1. REAL operations use
IEEE-754 binary32. INT arithmetic wraps its low word, and does not numerically
convert integer bits to REAL when a subsequent instruction is `>R`. Multiplication
of two INTs produces a full 32-bit result; INT division packs remainder and quotient
into the high and low words. Do not apply a generic overflow-rejecting arithmetic
implementation to these accumulator operations without honoring their semantics.

## Execution and control flow

Edges use `fromElementId`, `toElementId` and an optional condition consisting of
`symbolRef` and `requiredValue`. Special nodes are `$entry`, `$exit` (continue to
the next network), `$return` (return from this block call), and `$unknown` (an
unresolved control-flow destination). Back edges are retained; an evaluator must
bound loops. A missing/ambiguous jump target is explicit uncertainty.

`JC` and `JCN` export `BRANCH` operations. Their taken and fallthrough edges test
a branch-predicate snapshot of RLO before any jump/status effects are applied. The branch operation writes this Boolean snapshot to OUT; subsequent status changes cannot change the selected edge. `JU` exports an unconditional
`JUMP`. `S` and `R` writes also carry an `executionCondition`; a false condition
retains the destination rather than assigning zero. An unknown condition must
remain unknown or be evaluated by considering both feasible paths.

## Additional stateful operations

Accumulators, RLO, BR and status/nesting state are synthetic symbols with scope
`STL_STATE`, scoped to a **block call**, with no PLC `memAddress` and no established
initial value. They are shared between the block's networks and must not be shared
between separate FC calls or FB instances. `semantics` describes effects needed
in addition to ordinary typed data-flow evaluation:

- `STL_LOAD` atomically copies old ACCU1 to ACCU2, then loads the source bits into
  ACCU1. Byte/word loads are zero-extended to 32 bits.
- Accumulator pins on arithmetic/comparison/transfer operations are typed **views
  of stored bits**, not implicit numeric conversions. A typed `MOVE` from ACCU1
  transfers the destination-width bits.
- `STL_BOOLEAN` retains its exact opcode. It requires Siemens first-check, OR
  precedence and nesting-stack handling for A/AN/O/ON/X/XN and parenthesized groups.
  It must not be flattened to an unconditional Boolean AND/OR.
- `SWAP` exchanges ACCU1/ACCU2 atomically. `EXP` operates on the REAL view of ACCU1.
- `SAVE` writes RLO to BR. S5 timer operations retain their timer identity,
  start/preset/status operands and history requirement; they are not IEC_TIMERs.
- `RETURN` ends the current block call.

These operations require corresponding backend handlers. The linear LAD evaluator
deliberately does not simulate a CONTROL_FLOW network. Its snapshot reports
`evaluationStatus=requires_control_flow_evaluation`. Machine-data `localTrace`
also leaves values empty for mixed/STL blocks rather than exporting assumed zeros
as established results. Captured readings remain separate from indexed logic.

## Unresolved operations and coverage

Normalization version 2 adds all 17 classic conversion/representation mnemonics,
the six word/double-word logic mnemonics, and the ten shift/rotate mnemonics.
Conversions export `CONV`, `INV`, `NEG` or `SWAP_BYTES` with typed accumulator
views, the original opcode and conversion mode. Rounding modes, BCD sign/digit
layout, invalid conversion behavior and preserved accumulator halves are explicit.
Word logic exports typed `AND`/`OR`/`XOR`. Shifts export `SHL`/`SHR`/`ROL`/`ROR`
with logical, arithmetic or carry mode, count source, width and status effects.
An absent count reads ACCU2's low byte; a literal count is a constant symbol,
never a captured value. Invalid/nonconstant count forms remain unresolved.
These are exported execution contracts for the backend, not a new local STL VM.

`network.elements["$exit"]` is now an explicit synthetic `NETWORK_EXIT` terminal.
It has no operand writes or outgoing edge and is excluded from source execution
order. Reaching it continues to the next network, preserving call-scoped state.
An empty network connects `$entry` directly to `$exit`. An explicit `$exit` token
also ends the network rather than falling through to a following source operation.
Block returns still target `$return`.

Unresolved STL operations also print one stderr diagnostic during normalization,
including program name, block number, network position/reference, element ID,
source opcode/text and reason. This includes recognized but unresolved calls;
synthetic exit terminals do not produce warnings. Search logs for
`UNRESOLVED STL instruction`.

Unknown instructions and unsupported operand representations export an explicit
`UNRESOLVED` operation, known operand references, source provenance and unknown
effects. Unverified calls retain their `CALL` identity and raw CallInfo reference,
with `resolutionStatus=unresolved` until exact parameters/instance effects are
established. No return value or call-side write is fabricated.

An uncertainty barrier invalidates affected accumulator/status state and may affect
call-visible memory. Following operations and verified connections remain indexed;
their inputs cannot be treated as established merely because translation continued.
`logicImplemented` does not claim an STL runtime implementation.

`stlInstructionSupport` summarizes normalization coverage per network. Coverage of
an observed dump is not a claim of complete Siemens STL support. Run the read-only
inventory tool after compiling the core and SignalApiTest helper:

```text
python tools/audit_stl.py --java <path-to-java> <raw-program-dump.txt>
```

The tool checks that every exported source opcode is accounted for and writes
`reports/stl-instruction-coverage.md`, including every unresolved operation.
