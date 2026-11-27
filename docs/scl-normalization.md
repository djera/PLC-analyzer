# SCL operation export (version 1)

SCL networks now use the same `programNodes` / `networks` / `elements` contract as
STL. The parser lifts Siemens' structured `SCLSource`, rather than parsing the
display text. `sclNormalizationVersion: 1` identifies this first SCL implementation;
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

`IF`, `ELSIF`, `ELSE`, `CASE` scalar labels, `WHILE`, constant-limit/step `FOR`, and
loop `EXIT` have control-flow edges. Assignments inside branches retain guards;
an untaken branch does not assign zero. Loop back edges and exits are explicit.
`BLOCK_RETURN` and `NETWORK_EXIT` are distinct operations. Unknown statement shapes
are unresolved boundaries, never flattened into unconditional assignments.

Indexed structure access uses `STRUCT_READ` / `STRUCT_WRITE` with a
`structuredAccess` descriptor: an existing root symbol followed by ordered
`FIELD` and `INDEX` selectors. Index selectors reference typed expression symbols.
This preserves dependencies on the root and indices without inventing a scalar
memory address. A structure write exposes its root as `IN_OUT` and its assigned
value as `IN`. Consumers need to resolve these selectors, array bounds and layout;
the exporter does not claim a runtime element value.

Calls whose effects are not established remain `UNRESOLVED`. They retain the
callee name, any exact instance/callee reference, formal parameter bindings,
directions, expression JSON, and known operands. This includes timer, string,
system-time and block-copy calls in the current dump. Dynamic `FOR` limits/steps,
unsupported CASE ranges and other unsupported AST forms also remain unresolved.
Their original bodies remain in the source AST, and known possible writes are
exported as uncertain `IN_OUT` dependencies. Every unresolved operation is logged
with program, block, network, element, and reason.

Each operation retains source UIDs and source positions within its network.
`sclSourceJson` stores the original structured source once per network, so the
source can be recovered exactly, including unsupported syntax and comments.
`executionOrder` orders operations; `controlFlowEdges` determine actual execution.

The backend must follow that control flow when evaluating or backtracing. The
linear LAD evaluator deliberately does not evaluate these `CONTROL_FLOW`
networks. Cached traces do not initialize SCL locals to FALSE/0. CPU-captured
readings remain separate from this exported logic.

Re-read/recompile program definitions and rebuild downstream PLC indexes to get
these operations into existing saved data. This does not require changing the
PLC program.
