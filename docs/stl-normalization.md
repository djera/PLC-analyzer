# Indexed STL operations

STL networks keep their original language and `stlText`, and export operations in
the existing `programNodes[].networks[].elements` map. Their `executionModel` is
`CONTROL_FLOW` and `stlNormalizationVersion` is `2`. `executionOrder` is stable source order, **not** an assertion that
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

## Additional observed instructions and call bindings

Version 2 also exports direct `OPN` as `OPEN_DB` with the exact DB symbol/number
and a write to call-scoped DB_REGISTER state. It preserves the DI register,
accumulators and status. Indirect DB selection remains unresolved. Compound
memory operands such as `L DBW [#address]` and `T DBB [#address]` use the bounded
resolver described below. Unsupported address/control-flow cases retain their
address operand, DB-register dependency and raw statement as unresolved operations;
they must never become scalar reads/writes of the address variable.

`FP`/`FN` export `STL_EDGE` with the original edge-memory symbol, input/output RLO
and atomic history-update semantics. No initial history is assumed. `INC` exports
an ADD restricted to ACCU1's low byte, modulo 256, preserving upper bytes and all
status bits. `JCB` snapshots the original RLO for its edges and BR before setting
RLO to one on both paths. `HW_ANY` load/transfer views are 16-bit raw values.

STL CALL elements export `callBindings` for available ParaExpression entries:
formal name/number, actual symbol reference/type, declared type, direction, source
UID and original expression JSON. Verified single-symbol expressions also populate
the existing operandRefs/pinTypes/pinDirections fields. Formal template types are
resolved from the exact call-site usage metadata where present. Composite,
duplicate or missing-symbol expressions remain unresolved; no parameter order or
name is guessed. An explicit Instance reference populates instanceSymbolRefId,
instanceName and instanceDbNumber where the existing symbol establishes them.
An absent instance is recorded as not specified, rather than invented. These
bindings alone do not establish callee effects: ordinary CALLs remain
unresolved/effectsUnknown. Verified system I/O instructions are handled below.

## Consistent external I/O effects

Verified Siemens `DPRD_DAT` and `DPWR_DAT` library identities, non-instance
declarations and exact LADDR/RECORD/RET_VAL signatures normalize to dedicated
function operations rather than an unresolved generic CALL. Name matching alone
does not establish a system instruction. Missing, duplicate, composite or
incorrect parameter bindings retain the unresolved call boundary.

`ioEffect` describes READ_CONSISTENT_IO or WRITE_CONSISTENT_IO, addressSymbolRefId,
recordSymbolRefId, statusSymbolRefId, recordDirection and recordMemberRefs. Member
references follow verified structured interface paths in the same scope and DB.
They also appear as typed record-member operand pins, allowing downstream member
reads to find DPRD_DAT and DPWR_DAT to find the assignments assembling its record.
No module address or PLC member identity is fabricated from LADDR's name.

The transfer-success condition is statusSymbolRefId `== 0`. For DPRD_DAT this
guards newly supplied RECORD data; it does not guard invocation or the RET_VAL
write itself. On a read failure no new record content is established. DPWR_DAT
reads RECORD and has an external output effect; it never assigns a new value to
the local record. Module identity/length and transfer success remain runtime
dependencies. CPU-specific surplus-record behavior is not simulated.

The effect and record/status symbols carry runtimeValuePolicy=CPU_CAPTURE_ONLY.
Record values and status initialize as unknown rather than assumed zeros, and
captured readings take precedence over inferred local memory. A captured zero
status does not invent record bytes or establish a captured transfer event.
Unknown accumulator/status/DB-register outputs are listed in unknownRegisterRefs
for conservative invalidation without an unspecified whole-memory clobber.
The exported effect is known while its runtime values remain unknown. The shared
linear renderer continues to defer complete STL/control-flow execution.

Sources: Siemens [DPRD_DAT](https://docs.tia.siemens.cloud/r/en-us/v21/extended-instructions-s7-1200-s7-1500-s7-1200-g2/distributed-i/o-s7-1200-s7-1500-s7-1200-g2/other-s7-1200-s7-1500-s7-1200-g2/dprd_dat-read-consistent-data-of-a-dp-standard-slave-s7-1200-s7-1500-s7-1200-g2)
and [DPWR_DAT](https://docs.tia.siemens.cloud/r/en-us/v20/extended-instructions-s7-1200-s7-1500/distributed-i/o-s7-1200-s7-1500/other-s7-1200-s7-1500/dpwr_dat-write-consistent-data-of-a-dp-standard-slave-s7-1200-s7-1500).

## Resolved indirect DB accesses

The address-only resolver starts with no known locals, accumulator values or DB
register. It follows explicit integer assignments, `+D`, `<=D`, `OPN`, `JC`/`JCN`/
`JU`, labels and block/network exits. Only verified DBB/DBW/DBD DWORD-pointer
forms are accepted. It interprets byte-aligned pointers as bit addresses, and
requires every branch decision and address to be known. CPU memory contents stay
opaque; loading a DB value records provenance, not an invented value. Unknown
control flow, unsupported effects, bad pointers or bounds abort the entire
network analysis without publishing a partially explored set. Limits are 20,000
execution steps and 4,096 memory accesses per network.

Resolved source elements become `STL_MEMORY_READ` / `STL_MEMORY_WRITE`, retaining
their original stable element IDs, source statements and control-flow edges.
Each `resolvedMemoryAccesses` entry records a unique execution occurrence ID,
execution step, direction, DB number, byte offset, bit width and display address.
Writes additionally retain sourceAccessId, sourceDbNumber, sourceByteOffset,
sourceWidthBits and valueBitOffset when the accumulator came from a DB read.
Transfers preserve low-bit truncation: WORD-to-BYTE copies the WORD's low byte,
which occupies the later byte in standard big-endian DB memory. Constants remain
explicit constants and are never labelled captured readings.

At address-book binding, memberRefs/sourceMemberRefs reference real readable
catalogue symbols overlapping the accessed/copied ranges. Their memAddress values
come from the existing catalogue; no member LIDs are synthesized from offsets.
Partial-field overlaps remain explicit ranges. The copied source refs account
for truncation, so WORD-to-BYTE follows the low byte rather than the high byte.
Optimized DBs and missing/ambiguous catalogue entries are not assigned speculative
physical bindings. Binding status distinguishes resolved ranges from readable
member bindings. Bound read/write pins feed the existing writer index/dependency
collection; consumers can use the per-occurrence mappings for exact target-range
backtracing. The linear LAD evaluator still defers CONTROL_FLOW execution.

FC95 Zoller_ext network 24 in the saved 10.10.11.10 dump resolves 264 WORD reads
and 264 BYTE writes across eleven 24-iteration loops. The source WORD offsets
are 406,408,...,452 in DB705..DB714 and DB703; the destination is DB702.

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
