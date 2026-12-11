# SCL operation export (version 4)

SCL networks now use the same `programNodes` / `networks` / `elements` contract as
STL. The parser lifts Siemens' structured `SCLSource`, rather than parsing the
display text. `sclNormalizationVersion: 4` identifies the current SCL operation contract;
it does not change the existing STL normalization version.

For `#Difference := #RawValue - #LastFV`, a typed `SUB` writes a call-scoped
expression result and a `MOVE` assigns that result to the existing `#Difference`
symbol. Existing symbols, interface paths and address-book bindings are retained.
Synthetic expression results have `scope: SCL_STATE` and no PLC address or assumed
initial value.

Supported operations include scalar assignments, `+=`/`-=` AST forms, arithmetic,
Boolean/word logic, comparisons using the existing `CMP` instructions, numeric
conversion instructions, and shifts/rotates. Exported input/output pin types are
the source types; consumers must honor SCL operation/result types and conversions.
`MIN`, `MAX`, `FLOOR`, and `LIMIT` export their inputs and result. `LOWER_BOUND`
and `UPPER_BOUND` retain the array view and one-based dimension as dependencies.

`IF`, `ELSIF`, `ELSE`, `CASE` scalar labels and inclusive ranges, `WHILE`, dynamic `FOR`, and
loop `EXIT` have control-flow edges. Assignments inside branches retain guards;
an untaken branch does not assign zero. Loop back edges and exits are explicit.
`BLOCK_RETURN` and `NETWORK_EXIT` are distinct operations. Unknown statement shapes
are unresolved boundaries, never flattened into unconditional assignments.
Regions retain the source UIDs of their enclosing groups on each emitted statement.

CASE labels accept both direct `Expression` operands and the CPU-exported
`CaseRange.CaseSRange.Expression` wrapper. Inclusive ranges lower to `CMP >=`
and `CMP <=` against the captured selector, then `AND` their Boolean results.
Each lowered operation retains the outer CaseRange source UID; the original
wrapper and bound-expression UIDs remain in `sclSourceJson`. Scalar/range
alternatives in one arm are combined with `OR`. Branch true/false edges and
guards keep later arms and ELSE mutually exclusive. Malformed ranges remain
unresolved but retain the selector dependency. The FB27 network 12 fixture
covers `#Act_Step` ranges 10–21 and 30–50, their assignments and ELSE fallback.

Indexed structure access uses `STRUCT_READ` / `STRUCT_WRITE` with a
`structuredAccess` descriptor: an existing root symbol followed by ordered
`FIELD` and `INDEX` selectors. Index selectors reference typed expression symbols.
This preserves dependencies on the root and indices without inventing a scalar
memory address. A structure write exposes its root as `IN_OUT` and its assigned
value as `IN`. Consumers need to resolve these selectors, array bounds and layout;
the exporter does not claim a runtime element value.

Calls whose effects are not established remain `UNRESOLVED`. They retain the
callee name, any exact instance/callee reference, formal parameter bindings,
directions, expression JSON, and known operands. Other timer and system-time
instructions outside the implemented set remain unresolved. `R_TRIG` with a
compiler-bound instance exports `CLK`, the bound `Q` outputs and the instance as
`IN_OUT`. Its rising-edge result depends on the instance's prior clock state.
Unrecognized CASE label shapes and other unsupported AST forms remain unresolved.
Their original bodies remain in the source AST, and known possible writes are
exported as uncertain `IN_OUT` dependencies. Every unresolved operation is logged
with program, block, network, element, and reason.

Each operation retains source UIDs and source positions within its network.
`sclSourceJson` stores the original structured source once per network, so the
source can be recovered exactly, including unsupported syntax and comments.
`executionOrder` orders operations; `controlFlowEdges` determine actual execution.

`resolveCalls()` preserves normalized SCL/STL operand bindings, statement order
and control-flow edges. It must not reconstruct these networks from LAD wires.
Earlier version-4 exports produced before this fix can still have erased
bindings: the version number alone is not sufficient to validate saved data.
Regenerate those exports from the raw program source using the corrected core.
`tools/audit_scl.py` now checks post-resolution operand references, complete
statement order and control-flow endpoints, reporting `exportIntegrity` and
failing on integrity errors as well as reporting unsupported operations.

The backend must follow that control flow when evaluating or backtracing. The
linear LAD evaluator deliberately does not evaluate these `CONTROL_FLOW`
networks. Cached traces do not initialize SCL locals to FALSE/0. CPU-captured
readings remain separate from this exported logic.

Re-read/recompile program definitions and rebuild downstream PLC indexes to get
these operations into existing saved data. This does not require changing the
PLC program.


## Version 2 builtin effects

The latest 10.10.13.10 raw dump now normalizes without unresolved SCL operations.
The coverage audit is in `reports/scl-10.10.13.10-coverage.json`; this is coverage
of that dump, not a claim to support every Siemens instruction.

`MOVE_BLK_VARIANT` exports a `blockCopyEffect` with source, destination, element
count, both range indexes, and the `INT` status result. Indexes are zero-based
relative to the supplied array/element views, independent of declared lower
bounds. The destination formal remains OUTPUT. `$DEST_BEFORE` preserves the
prior destination dependency for unaffected elements and validation failure.
Only the destination effect is conditional on `RET_VAL == 0`; invocation and
status production are not guarded by their own future result. The consumer must
check compatible element types, source/destination ranges, writable destination
and count. No successful status or copied element value is assumed. An aliased
source/destination remains one operation: overlapping copies must not be expanded
using an invented read/write order.

By-reference `SRC` / `DEST` and `CountOfElements(IN)` actuals are not lowered into
loaded temporary values. `parameterAccesses` maps formal names to their typed
root/field/index views. Selector expressions are present as typed input pins
(e.g. `DEST$INDEX1`), and actual types and formal directions remain in
`callBindings`. Formal types on the operation describe the required implicit
conversion, separately from actual expression types.

`COUNT_OF_ELEMENTS` returns `UDINT` from established array shape: the product of
the extents of all dimensions, including the documented fill-element behavior
for Variant ARRAY OF BOOL. It does not inspect element contents. Unknown shape
is unknown, not zero. An established non-array variant produces zero and an
unsuccessful status according to the instruction contract.

`ABS_REAL` lowers to typed `ABS`. `INT_TO_STRING` and `STRING_TO_DINT` lower to
`CONVERT` with source/destination types and conversion metadata. Integer string
formatting includes the sign. String-to-integer conversion must follow Siemens
numeric-prefix and range rules; it must not use a generic unchecked parse or
replace invalid input with an assumed zero. `LEFT`, `DELETE`, `LEN`, and `CONCAT`
retain their formal arguments and string semantics. DELETE's position is
one-based. Consumers must honor declared string capacities and truncation/error
status; a missing capacity is not an assumed 254 characters.

Dynamic `FOR` initializes the run tag, captures the limit and step at entry,
and then enters a header/condition/body/increment/back-edge graph. The default
step is +1. Constant positive/negative steps use the ordinary inclusive CMP
operation; dynamic steps use `FOR_CONDITION` (positive: counter <= limit,
negative: counter >= limit). Limit/step expressions and function calls are outside
the back edge, so body assignments cannot change the captured controls. `EXIT`
bypasses the increment and targets the loop end. Zero steps remain explicitly
invalid/unestablished; a consumer must not turn a dynamic zero step into an
invented false condition. Run-tag overflow and termination must be checked by the
control-flow evaluator. No loops are unrolled or executed during export.

Version 2 still requires a control-flow consumer to compute results from known
inputs. The LAD evaluator remains conservative, and exported operations do not
constitute CPU-captured readings.

### Siemens references

- [MOVE_BLK_VARIANT](https://docs.tia.siemens.cloud/r/en-us/v21/graph-s7-1500/graph-actions-s7-1500/move-operations-s7-1500/move_blk_variant-move-block-s7-1500)
- [CountOfElements](https://docs.tia.siemens.cloud/r/en-us/v20/fbd-s7-1200-s7-1500/move-operations-s7-1200-s7-1500/variant-s7-1200-s7-1500/countofelements-get-number-of-array-elements-s7-1200-s7-1500)
- [FOR](https://docs.tia.siemens.cloud/r/en-us/v21/scl-s7-1200-s7-1500-s7-1200-g2/program-control-operations-s7-1200-s7-1500-s7-1200-g2/for-run-in-counting-loop-s7-1200-s7-1500-s7-1200-g2)
- [INT conversion](https://docs.tia.siemens.cloud/r/en-us/v20/data-types/data-type-conversion-for-s7-1500-s7-1500/explicit-conversions-s7-1500/integers-s7-1500/explicit-conversion-of-int-s7-1500)
- [STRING conversion](https://docs.tia.siemens.cloud/r/en-us/v20/data-types/data-type-conversion-for-s7-1500-s7-1500/explicit-conversions-s7-1500/string-s7-1500/explicit-conversion-of-string-s7-1500)
- [DELETE](https://docs.tia.siemens.cloud/r/en-us/v20/extended-instructions-s7-1200-s7-1500/string-char-s7-1200-s7-1500/delete-delete-characters-in-a-character-string-s7-1200-s7-1500)


## Version 3 indirect memory effects

`PEEK`, `PEEK_DWORD`, `POKE_BOOL`, and `POKE` now normalize as dedicated operations.
The same contract also accepts `PEEK_WORD` and `PEEK_BOOL`. The latest saved
10.10.14.10 dump has 62 such operations in FB101 `TSA`, network 1, and now has zero
unresolved SCL operations across all 17 SCL networks. See
`reports/scl-10.10.14.10-coverage.json` for counts.

Each operation has an `indirectMemoryEffect` containing its direction, typed
area/DB/byte-offset references, optional bit-offset reference, transfer type and
width, and its read result or write value reference. Address expressions and
execution guards retain their normal operation dependencies. Parameter spelling
is preserved; validation matches formals case-insensitively and rejects duplicate
spellings. Generic transfer width comes from the compiled `value_type` template
or an established bit-string type, never from the numeric value's magnitude.

Area `0x01` means peripheral input and `0x02` peripheral output. These are distinct
from the process-image areas `0x81` and `0x82`. `0x83` means marker memory and
`0x84` standard DB memory. The consumer must validate the direction/area pairing,
require DBNUMBER zero outside the DB area, and reject optimized DB physical
access. BYTEOFFSET uses its low 16 bits. Exact S7CommPlus member IDs, LIDs and
readable `memAddress` identifiers are not fabricated from physical offsets.

A PEEK result is a raw bit-string read, not a numeric reinterpretation using the
catalog type at the address. A POKE writes the selected span; POKE_BOOL affects
one bit and preserves the other bits. Neither write instruction has a function
return value. If an exact scalar ENO output is supplied, its result conditions
the memory effect, not the invocation that produces ENO. Access failures and
unknown addresses/contents stay uncertain, never an assumed zero read or a proven
successful write. The operations are exported, not executed against the PLC.
A control-flow consumer still needs the established caller bindings/memory or CPU
readings to resolve `#IO_Addr_RD` and the actual values.

Siemens references:

- [PEEK and POKE](https://docs.tia.siemens.cloud/r/simatic_s7_1200_manual_collection_enus_20/basic-instructions/move-operations/read/write-memory-instructions/peek-and-poke-scl-only)
- [PEEK parameter and width rules](https://docs.tia.siemens.cloud/r/en-us/v21/scl-s7-1200-s7-1500-s7-1200-g2/move-operations-s7-1200-s7-1500-s7-1200-g2/read/write-access-s7-1200-s7-1500-s7-1200-g2/peek-read-memory-address-s7-1200-s7-1500-s7-1200-g2)
- [POKE parameter rules](https://docs.tia.siemens.cloud/r/en-us/v20/scl-s7-1200-s7-1500/move-operations-s7-1200-s7-1500/read/write-access-s7-1200-s7-1500/poke-write-memory-address-s7-1200-s7-1500?contentId=cudWiW30ajZjiu4aHx5P5Q)


## Version 4 clock, timer and remainder operations

The remaining ten operations in the fresh 10.10.11.10 / 10.10.12.10 dumps are now
normalized: WR_SYS_T (2), RD_SYS_T (2), TON (3), T_DIFF (2), and MOD (1).

`WR_SYS_T` / `RD_SYS_T` retain their typed DT (`Date_And_Time`), DTL or LDT actual
and INT function status. `clockEffect` identifies the PLC's `CPU_SYSTEM_TIME_UTC`
resource, direction, data reference and status reference. Only a successful
status (`RET_VAL == 0`) establishes the clock effect; this status is not a guard
preventing the call from running. Timestamp output views retain `parameterAccesses`
when applicable. Clock/status values require established CPU evidence. Exporting
WR_SYS_T never sets a PLC clock, and RD_SYS_T never substitutes analyzer host time.
The status symbol is CPU-capture-only; the actual timestamp variable keeps its
own policy so later verified assignments are not suppressed.

`T_DIFF` retains IN1/IN2 order and the timestamp format. It returns signed TIME
(milliseconds), subtracting IN2 from IN1 using timestamp semantics rather than
subtracting encoded date bytes or treating dates as ordinary integers. Missing
inputs remain unknown; invalid dates and intervals outside TIME's range require
the source CPU's error/limiting behavior rather than silent arithmetic wrap.

`TON` is accepted only as an explicitly bound InstructionInstance with an exact
IEC_TIMER / TON_TIME root and valid IN/PT directions and types. It is void.
`timerEffect` records the instance, IN, PT, and declared Q/ET outputs. Existing
implicit `#instance.Q` / `#instance.ET` members are linked by exact interface path
and scope and exported as output operands; unrelated instances are not merged.
`$INSTANCE` is IN_OUT, preserving persistent-state dependence. Existing instance
and packed-read binding fields remain available to caller-context resolution.
This lets backtracing a local timer contact reach the TON and its start inputs.
Q/ET still require CPU readings or established timer history; there is no initial
zero, host elapsed-time simulation or Q=IN substitution in SCL normalization.

The exported `ExprTermO` AST form now maps to typed `MOD`, preserving dividend
and divisor references. Its integer remainder follows truncating division
(`IN1 - trunc(IN1 / IN2) * IN2`); a nonzero remainder has the dividend's sign.
Division by zero is an error/unestablished result, not an assumed zero.

These operations remain CONTROL_FLOW exports, separate from runtime readings.
Consumers must interpret the new effects and stateful operations to evaluate them.

References:

- [RD_SYS_T](https://docs.tia.siemens.cloud/r/en-us/v20/extended-instructions-s7-1200-s7-1500/date-and-time-of-day-s7-1200-s7-1500/time-of-day-functions-s7-1200-s7-1500/rd_sys_t-read-time-of-day-s7-1200-s7-1500)
- [WR_SYS_T](https://docs.tia.siemens.cloud/r/en-us/v20/extended-instructions-s7-1200-s7-1500/date-and-time-of-day-s7-1200-s7-1500/time-of-day-functions-s7-1200-s7-1500/wr_sys_t-set-time-of-day-s7-1200-s7-1500?contentId=qnANx3CE7OFAIUqJxbFwqw)
- [T_DIFF](https://docs.tia.siemens.cloud/r/en-us/v20/extended-instructions-s7-1200-s7-1500/date-and-time-of-day-s7-1200-s7-1500/t_diff-time-difference-s7-1200-s7-1500)
- [TON](https://docs.tia.siemens.cloud/r/en-us/v20/scl-s7-1200-s7-1500/timer-operations-s7-1200-s7-1500/ton-generate-on-delay-s7-1200-s7-1500)
