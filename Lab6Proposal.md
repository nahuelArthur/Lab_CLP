# Lab 6 Proposal: Language Server and Improved String Support for Amy

**Author:** Nikita Karpachev

**Extensions chosen:**
- Section 5.2 — Language Server (2 points)
- Section 3.5 — Improved String Support (2 points)

**Total: 4 points.**

---

## 1. Introduction

We have written Amy all semester in plain text editors with no feedback beyond terminal output. Every type error requires running `amyc`, reading a stack-trace-style message, and mentally mapping line/column numbers back to source. The compiler already computes everything an IDE needs — positioned tokens, a bound AST, a typed tree — but discards it after producing terminal diagnostics. The Language Server Protocol (LSP) is the standard way to expose this information to any modern editor (VSCode, Neovim, JetBrains, etc.).

Separately, Amy's `String` type is barely usable: it can be printed and concatenated, and that is essentially it. There is no way to take a substring, ask for a string's length, or replace a fragment. Any program that wants to manipulate text has to fall back to character-level tricks that the language does not really support either. This is a much smaller gap than the tooling one, but it makes Amy feel more like a calculator than a programming language.

These two extensions are complementary. The LSP work attacks the *tooling* side; improved strings attack the *standard library* side. They share almost no code paths, which makes them ideal to develop in parallel — a stall on one does not block the other. The LSP audit also stress-tests source-position handling — a quiet bug source — which is something I want to fix regardless.

---

## 2. Proposal

### 2.1 Extension A — Language Server (5.2)

A new `amyc --lsp` mode that speaks LSP over stdio via [LSP4J](https://github.com/eclipse/lsp4j), paired with a thin VSCode extension (~30 lines of TypeScript using `vscode-languageclient`) that launches it for `.amy` files.

**Features (in priority order):**

1. **Diagnostics** (`textDocument/publishDiagnostics`) — on every change, re-run lexer → parser → name analysis → type checker and report errors as inline squiggles with precise ranges. Covers lexer, parser, name analysis, and type errors uniformly.
2. **Go to definition** (`textDocument/definition`) — using the unique `Identifier` IDs already produced by name analysis.
3. **Find references** (`textDocument/references`) — inverse of go-to-definition, by indexing uses against resolved `Identifier`s.
4. **Hover** (`textDocument/hover`) — show inferred type and function signature from the typed tree.
5. **Document symbols** (`textDocument/documentSymbol`) — module outline view.

**Implementation phases:**

- **Phase 1 — Position audit.** Extend `Positioned` to carry an end position, thread it through the parser, and verify name analysis and type checking preserve positions on every node they construct or rewrite. This is the single largest risk and goes first.
- **Phase 2 — Scaffolding.** Add `--lsp` mode that starts an LSP4J server, implements the lifecycle handshake (`initialize`, `shutdown`) and document sync (`didOpen`, `didChange`, `didClose`), maintaining an in-memory URI → text map.
- **Phase 3 — Diagnostics.** Refactor the error reporter into a pluggable interface so LSP mode collects errors instead of printing them; emit `Diagnostic` objects on every `didChange`. A naive full re-run per keystroke is acceptable for course-sized programs.
- **Phase 4 — Navigation features.** With positions reliable, definition / references / hover / document symbols are short queries against the typed tree.

### 2.2 Extension B — Improved String Support (3.5)

Extend Amy's `Std` module with built-in string-manipulation functions. Concretely, I will add at least:

- `Std.length(s: String): Int` — number of characters in `s`.
- `Std.substring(s: String, from: Int, to: Int): String` — substring from `from` (inclusive) to `to` (exclusive).
- `Std.replace(s: String, target: String, repl: String): String` — replace all occurrences of `target` in `s` with `repl`.
- `Std.charAt(s: String, i: Int): Int` — the integer code point at index `i`. (Avoids needing a `Char` type while still allowing meaningful character-level work.)
- `Std.indexOf(s: String, target: String): Int` — first index of `target` in `s`, or `-1`.

**Example:**

```scala
val greeting: String = "Hello, world!";
Std.printInt(Std.length(greeting));               // 13
Std.printString(Std.substring(greeting, 7, 12));  // "world"
Std.printString(Std.replace(greeting, "world", "Amy")); // "Hello, Amy!"
Std.printInt(Std.indexOf(greeting, "world"));     // 7
```

**Implementation plan:**

- **Library declarations.** Add the new function signatures to the `Std` module so the type checker recognizes them. No new AST nodes are needed — these are ordinary functions.
- **Runtime implementations.** Each function is implemented in hand-written WebAssembly (`.wat`), operating on Amy's existing string representation (length-prefixed bytes in linear memory). For functions that return new strings (`substring`, `replace`), I will reuse the same heap-allocation primitive that the existing string-concatenation code uses.
- **Bounds checking.** `substring` and `charAt` will fail with `error("index out of bounds")` rather than read garbage memory.
- **Test programs.** Add an Amy test file exercising each new function, including edge cases (empty strings, full-length substrings, no-match `replace`).

**Optional stretch goal.** If time permits, add string interpolation as parser-level desugaring: `s"x = $x"` rewrites to `"x = " ++ x` (or appropriate conversion calls). This is purely a parser extension and does not require backend work.

### 2.3 How the Extensions Interact

The LSP feature handlers operate on the typed AST and symbol table. Since the new string functions are added as ordinary `Std` definitions, they automatically appear in hover (showing their signatures), in go-to-definition (jumping to their declarations in `Std`), and in find-references (listing every call site). Improving the standard library is in fact a good demonstration target for the LSP work, because it gives the editor more interesting things to introspect.

### 2.4 Success Criteria

A short demo video showing, in VSCode:

- A program using `Std.substring`, `Std.replace`, and `Std.length` running correctly.
- Type errors appearing inline as I type, with red squiggles on the offending range.
- Cmd-clicking `Std.substring` jumping to its declaration.
- Hovering over a use of `Std.length` showing its full signature.
- Right-click → "Find All References" on a user function listing every call site.

### 2.5 Risks and Out of Scope

The main LSP risk is position tracking, addressed in Phase 1. If the audit reveals invasive changes are needed, I will descope to line-level (rather than range-level) precision for some features. **Parser error recovery, incremental re-checking, code completion, and formatting** are out of scope.

For string support, the main risk is correctness and bounds-handling in hand-written `.wat`; I will mitigate this with thorough tests. **Adding a `Char` primitive type** and **full string interpolation** are out of scope (interpolation only as a stretch goal).
