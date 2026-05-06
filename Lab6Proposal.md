# Lab 6 Proposal: Language Server and Improved String Support for Amy

**Authors:** Nikita Karpachev (373884), Nahuel Della-Valle (374165), Adrian Mikhaiel (380437)

**Extensions chosen:**
- Section 5.2 — Language Server (2 points)
- Section 3.5 — Improved String Support (2 points)

**Total: 4 points.**

---

## 1. Extension A — Language Server (5.2)

We want to add an `amyc --lsp` mode that communicates over stdio using [LSP4J](https://github.com/eclipse/lsp4j), along with a small VSCode extension (vscode-languageclient) that starts the server for `.amy` files. The compiler already builds positioned tokens, a bound AST, and a typed tree during a normal run; right now all of that gets thrown away after printing diagnostics to the terminal. The LSP mode would expose it to the editor instead.

**Features, in order of priority:**

1. **Diagnostics** (`textDocument/publishDiagnostics`): on every file change, re-run the full pipeline (lexer, parser, name analysis, type checker) and send back errors as inline squiggles with precise source ranges.
2. **Go to definition** (`textDocument/definition`): uses the unique `Identifier` IDs that name analysis already produces.
3. **Find references** (`textDocument/references`): inverse of go-to-definition, built by indexing every use against its resolved `Identifier`.
4. **Hover** (`textDocument/hover`): shows the inferred type or function signature from the typed tree.
5. **Document symbols** (`textDocument/documentSymbol`): module outline in the editor sidebar.

**Implementation plan:**

- First, extend `Positioned` to carry an end position and make sure the parser, name analysis, and type checker all preserve it. This is the riskiest part and needs to go first.
- Add the `--lsp` mode: implement the LSP lifecycle handshake and in-memory document sync (`didOpen`, `didChange`, `didClose`).
- Refactor the error reporter so LSP mode can collect diagnostics as objects instead of printing them, then emit those on every `didChange`.
- Once positions are solid, the navigation features (definition, references, hover, symbols) are straightforward queries against the typed tree.

---

## 2. Extension B — Improved String Support (3.5)

Right now, Amy's `String` type can be printed and concatenated, and that's it. We'd like to add a handful of string functions to `Std`. They'll be declared as ordinary Amy functions, so no new AST nodes are needed:

- `Std.length(s: String): Int` — number of characters in `s`.
- `Std.substring(s: String, from: Int, to: Int): String` — characters from `from` (inclusive) to `to` (exclusive).
- `Std.replace(s: String, target: String, repl: String): String` — replaces all occurrences of `target` with `repl`.
- `Std.charAt(s: String, i: Int): Int` — Unicode code point at index `i` (sidesteps the need for a `Char` type).
- `Std.indexOf(s: String, target: String): Int` — first index of `target` in `s`, or `-1` if not found.

**Example:**

```scala
val greeting: String = "Hello, world!";
Std.printInt(Std.length(greeting));                      // 13
Std.printString(Std.substring(greeting, 7, 12));         // "world"
Std.printString(Std.replace(greeting, "world", "Amy"));  // "Hello, Amy!"
Std.printInt(Std.indexOf(greeting, "world"));            // 7
```

**Implementation plan:**

- Add the function signatures to the `Std` module so the type checker knows about them.
- Implement each in WebAssembly (`.wat`), reusing the existing heap-allocation primitive for the ones that return new strings (`substring`, `replace`).
- `substring` and `charAt` will call `error("index out of bounds")` on invalid indices rather than reading garbage memory.
- Add a test file in Amy covering each function, including edge cases like empty strings, full-length substrings, and `replace` with no match.
