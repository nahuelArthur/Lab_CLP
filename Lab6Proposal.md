# Lab 6 Proposal: Developer Tooling for Amy

**Authors:** Nikita Karpachev, Nahuel Della-Valle, Adrian Mikhaiel

**Extensions chosen:**
- Section 5.2 — Language Server (2 points)
- Section 5.1 — Code Formatter (1 point)

**Total: 3 points.**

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

## 2. Extension B — Code Formatter (5.1)

We want to add an `amyc --format` mode that pretty-prints Amy source files according to a consistent style. The formatter is a natural complement to the language server: once implemented, it will also be exposed as a `textDocument/formatting` endpoint in LSP mode, so users get on-save formatting directly in VSCode.

**Features:**

- **`--format` mode**: re-formats a `.amy` file and writes the result to stdout (or in-place with a flag), applying consistent indentation, spacing around operators, and line breaks.
- **Comment preservation**: comments are currently discarded by the lexer; the formatter will operate at the token level so that comments are retained in their original positions.
- **LSP integration** (`textDocument/formatting`): the language server will call the formatter on demand and return the edits to the editor, enabling on-save formatting in VSCode.

**Style rules (subset):**

- 2-space indentation for function bodies and match cases.
- Single space around binary operators and after commas.
- `end` markers on their own line, aligned with their opening keyword.
- Blank line between top-level definitions.

**Implementation plan:**

- Modify the lexer to emit comment tokens (currently stripped) so they can be threaded through and re-emitted by the formatter.
- Implement the formatter as a pretty-printer over the token stream, applying the style rules above.
- Add the `--format` flag to `Main` that runs the lexer and feeds the token stream to the formatter.
- Wire the formatter into the language server as a `textDocument/formatting` handler, converting the reformatted text into LSP `TextEdit` objects.