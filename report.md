# Developer Tooling for Amy: Formatter and Language Server

## Computer Language Processing Extension Lab Final Report

## Contact Information

- Nikita Karpachev
  - email: <nikita.karpachev@epfl.ch>
- Nahuel Della-Valle
  - email: <nahuel.dellavalle@epfl.ch>
- Adrian Mikhaiel
  - email: <adrian.mikhaiel@epfl.ch>

## Abstract

We extended our Amy compiler with two developer tools: a code formatter (`--format` / `--format-in-place`) and a Language Server Protocol implementation (`--lsp`) with a VSCode client. We decided to implement the formatter as a new pipeline stage that runs on the token stream received from the lexer (whitespace and comments included, both of which the original compiler threw away, which we changed) and pretty-prints it with a fixed style: two-space indentation, normalized spacing around operators and delimiters, blank lines between top-level definitions, preserved comments, and correct placement of `end` markers and braces in terms of indentation.

## Introduction

In the earlier labs we have built a complete compiler for Amy with all the required pipeline stages : a lexer that produces a clear token stream, an LL(1) parser returning an AST, a name analyser that resolves identifiers to unique symbols, a type checker that generates type constraints and verifies the correctness of the code in this aspect, and a WebAssembly code generator.

We picked two extensions from the Lab 6 extension ideas, Section 5.1 (Code Formatter, 1 point) and Section 5.2 (Language Server, 2 points). Both use some data that the compiler already builds. The formatter is a new pipeline stage that runs after the lexer and replaces `TokenFilter+Parser+...` with a pass that prints the tokens back out as formatted source. It fits into the existing Pipeline[A, B] setup and only needed small local changes to the rest of the compiler: whitespace and comment tokens preserved in the lexer, and a way to remove them before the parser stage to keep every remaining pipeline stage unchanged.

## Examples and Use of the Extension

### Formatter

You can run the formatter with `--format` to print the reformatted file to stdout, or `--format-in-place` to overwrite the file:

```
amyc --format examples/Ugly.amy
amyc --format-in-place examples/Ugly.amy
```

To test our formatter we wrote inputs with deliberately broken spacing, indentation, and structure. The clearest one is `examples/Ugly.amy`:

```scala
object    Ugly
def   double(  x:Int(32)  ):Int(32):=x  *   2 end double
def add(a:Int(32),b:Int(32)):Int(32):=
a+b
end add
def fact(i:Int(32)):Int(32):=
if(i<2)then 1 else val r:Int(32)=fact(i-1);i*r end if
end fact
Std.printString("result = "++Std.intToString(add(double(3),fact(4))))
end Ugly
```

After running `amyc --format examples/Ugly.amy`, we get:

```scala
object Ugly

  def double(x: Int(32)): Int(32) := x * 2
  end double

  def add(a: Int(32), b: Int(32)): Int(32) :=
    a + b
  end add

  def fact(i: Int(32)): Int(32) :=
    if (i < 2) then 1 else val r: Int(32) = fact(i - 1); i * r end if
  end fact

  Std.printString("result = " ++ Std.intToString(add(double(3), fact(4))))
end Ugly
```

We can notice a few things here :

- Spaces collapse around `*`, `+`, `-`, `++`, `<`, `=` and `:=`, and after every comma. Multiple consecutive whitespaces become a single one.
- The body of `object Ugly` is indented two spaces and every `def` gets a blank line in front of it.
- `end double` and the other end markers are popped back to the indent of their opening keyword, on their own line. Our formatter keeps a scope stack so the indent of `end` always matches the construct it closes.
- `if (i < 2)` gets a space between `if` and `(`, but the calls `fact(i - 1)`, `double(3)`, `Std.intToString(...)` do not. We will explain this difference later in the report.
- One thing that we decided to deliberately not do in our formatter is move things across lines. add's body stays on its own line, double's stays inline and the formatter just cleans up the spacing within each line.

Comments are kept as they were and re positioned onto their own line at the current indent. If the user writes `def foo(): Int(32) := 1 // returns 1`, the formatter moves the comment to the line below at the function body's indent.

### LSP
We provide a minimal LSP server that integrates with VS Code. It supports:

- diagnostics as you type (lexer/parser/type errors),
- hover to show the symbol type,
- go to definition and find references,
- document symbols for the outline view.

Example program used to demonstrate navigation and hover features:

```scala
object LspDemo
  abstract class List
  case class Nil() extends List
  case class Cons(h: Int(32), t: List) extends List

  def length(l: List): Int(32) :=
    l match {
      case Nil() => 0
      case Cons(_, t) => 1 + length(t)
    }
  end length

  def head(l: List): Int(32) :=
    l match {
      case Cons(h, _) => h
      case Nil() => error("head(Nil)")
    }
  end head

  def range(from: Int(32), to: Int(32)): List :=
    if (to < from) then Nil()
    else Cons(from, range(from + 1, to))
    end if
  end range

  val xs: List = range(1, 3);
  val n: Int(32) = length(xs);
  n
end LspDemo
```

This example exercises the LSP features as follows:

- In the problems section of VSCode we can see that there are no errors.
- Hover on `length`, `range`, or `xs` shows the resolved type from the type checker.
- Go-to-definition jumps from calls like `length(xs)` to the corresponding `def length`.
- Find references lists all uses of `Cons` or `List` across the file.

To use it, start the compiler in LSP mode and connect the VS Code client. The client is a tiny extension that launches the server and registers the `amy` language. The launch flow is:

1. Build `amyc` and make sure the binary is available. Either add it to your PATH or set the absolute path in the extension (we used `vscode-amy-lsp/extension.js` for that).
2. In `vscode-amy-lsp`, run `npm install` once.
3. Open that folder in VS Code and press `F5` to launch the Extension Development Host.
4. Open any `.amy` file in the dev host; the extension starts `amyc --lsp` and the LSP features become available. The functionalities will be seen either visually either in the "Problems" sector in VSCode. 

Once enabled, errors appear inline and navigation features work on any file opened in the editor.

## Implementation

### Background

#### Formater

After reading a bit of documentation we understood that code formatters often split into two camps. *AST-based* formatters like `gofmt` or `prettier`, they would parse the source, throw it away, and re-print the AST from zero. They give you uniform output but lose comments and any structural choices the could have user made (where to break lines, how to align cases). Then we have *Token-stream* formatters that appear pipeline stage before the parser: they directly consume the lexer's output as input, whitespace and comments and all, and rewrite spacing and indentation while leaving the high-level structure of the file alone.

We decided to go with the token-stream approach for three main reasons. The Amy parser deliberately drops `SpaceToken` and `CommentToken`, so an AST-based formatter would lose every comment in the file unless we made them go through the AST, which is complicated to handle and can lead to many errors. Also we thought that most of the people would want to format while they're mid-edit, and a token-stream formatter still works on syntactically incorrect files, because the lexer succeeds even when the parser would fail. Finally, the rules we wanted to enforce (spacing, indentation, blank lines between top-level defs) are *local*, what we mean by this is that each one depends on a small window around the current token, so a linear pass over the token vector is a natural fit.

#### LSP

The LSP server is implemented with lsp4j and follows the standard LanguageServer/TextDocumentService split. We decided to implement a simple model where every file change triggers a full recompile of the file (full text sync). The server capabilities we expose are: hover, definition, references, and document symbols.

On each open or change event, we run a small pipeline that reuses our existing compiler pieces: lexing, token filtering, parsing, name analysis, and type checking. Instead of using the normal reporter, we attach a dedicated reporter that collects errors and turns them into LSP diagnostics. This lets us surface the same error messages as the CLI but in editor-friendly form.

For semantic features (hover/definition/references/outline), we maintain a lightweight symbol index built from the typed AST and the symbol table. Each occurrence is stored with its LSP range, resolved type, and declaration location. Hover simply looks up the entry under the cursor and formats symbol : type. Go-to-definition and references reuse the same index, and the outline view is produced by extracting modules, functions, case classes, and parameters into document symbols.

### Implementation details

#### Formater implementation

The formatter is implemented in `src/amyc/parsing/Formatter.scala` and is wired into `Main.scala` as `AmyLexer.andThen(Formatter)`. The non-formatter path uses `AmyLexer.andThen(TokenFilter).andThen(Parser).andThen(...)`, where `TokenFilter` (that we also added) drops `SpaceToken` and `CommentToken` before the parser gets them. We thought that splitting it this way was the best way to leave the existing parser alone without having to make sure that it skips new token kinds like `SpaceToken` and `CommentToken`. The lexer changed a bit (emit comments and whitespace), but the parser's input didn't.

A more in depth explanation of our implementation :

**1. Whitespace and comments in the lexer.** The original lexer dropped whitespace and comments after matching them. We kept the `whitespaceRule` and `singleCommentRule` / `closedMultiCommentRule` paths, but instead of returning `None` they now emit `SpaceToken(value)` and `CommentToken(text)` with full positions (`Lexer.scala:329–352`). These look like two trivial edits in the lexer, but the rest of the pipeline would see tokens it never had to. Rather than teach the parser and every later stage to skip them, we filter once with TokenFilter before the parser runs.

**2. The scope stack and indent tracking.** The formatter walks the token vector linearly and keeps an `indent` counter plus a `scopes` stack of strings (`"object"`, `"def"`, `"brace"`). The non-trivial part here is that `end` in Amy closes several different constructs: `end object`, `end def`, `end if`, `end match`. The first two correspond to scopes the formatter actually pushed, because we indent their bodies. The other two don't, because `if` and `match` expressions stay on the line the user put them on and don't add a deeper indent. So when we see `end`, we look ahead past whitespace and comments to check the keyword that follows, and only pop the scope if it's `object` or `def` (`Formatter.scala:119–142`). If we get this wrong by one push or pop, the indent of the entire rest of the file becomes wrong, which is why this lookahead is the most important and also the most non-trivial part in our formatter.

**3. Space-before and space-after rules.** Each token has a `noSpaceBefore` and `noSpaceAfter` predicate (`Formatter.scala:22–32`). Closing delimiters, commas, semicolons, dots and colons don't need a leading space. Opening delimiters, dots and the `!` operator don't need a trailing space. Operators and commas also need a trailing space, which the next token will remove if it has `noSpaceBefore`. The whole thing runs in one pass because we can answer "did I already emit a space?" in O(1) by checking the output buffer directly with `endsOnFreshLine` and `sb.endsWith(" ")`.

**4. Call-vs-keyword `(`.** The hardest choice our formatter has to make is whether `(` should be preceded by a space. `f(x)` doesn't have to, but `if (cond)` has to. To answer this, we decided to create `isCallLike` (`Formatter.scala:36–40`): a `(` is call like if the previous non-whitespace token is an identifier, a primitive type, a closing token, `_`, or `error`. Everything else gets a space.

**5. Blank lines between top-level definitions.** `ensureBlankLine()` has to iterate back (that is one of the reason we had to transform the iterator we get as an input from the lexer to a vector) over the buffer's trailing whitespace, counts existing newlines, and collapses everything up to exactly two before re-emitting the indent prefix. We call it for `def`, `abstract`, and `case class` (but not pattern-matching `case`). That's what guarantees every top-level definition is preceded by exactly one blank line.

**6. Output mode.** `--format` writes to stdout; `--format-in-place` calls `Files.write` on `ctx.files.head` (`Formatter.scala:233–237`) : that would overwrite the formatted file.

The thing we underestimated a bit was edge cases around comments. End-of-line comments (`x + 1 // why`) and comments between tokens that should be glued (`add (/* arg */ x)`) both work, but it took a few iterations. What we finally did is that we decided that comments would always start on a fresh line at the current indent. This is probably the simplest rule that keeps the comment intact without breaking the tokens around it.

#### LSP implementation

Concerning the LSP implementation, the server rebuilds an in-memory index for the edited document on every change (full-text sync). The compile step produces three outputs: a typed AST, a symbol table, and a list of errors. The first two feed the index, while the errors are immediately converted into diagnostics and published to the client. This means diagnostics are consistent with the same snapshot used for navigation features.

The symbol index stores two kinds of information:

- occurrence entries: each identifier occurrence (variables, function calls, constructors, and type references) gets its source range, resolved type, and a pointer to the declaration position.
- document symbols: a hierarchical outline of modules, classes, functions, and parameters for the VS Code Outline view.

All navigation features are then derived from this data structure. Hover looks up the smallest occurrence range that contains the cursor and shows the associated type. Go-to-definition jumps to the declaration location stored in the occurrence entry. Find references scans indexed occurrences of the same resolved identifier across the documents that have been opened/compiled in the current session. Document symbols are returned as a tree so the Outline view can display nested items.

We also keep the design intentionally small: the workspace service is a stub, and we do not implement incremental parsing or partial diagnostics yet. That keeps the system robust and easy to debug for the lab.

## Possible Extensions

The formatter doesn't touch line breaks. It just normalizes spacing and indentation around whatever structure the user wrote and that's it. For possible extensions, we could implement some feature that would automatically wrap long signatures, argument lists, and chained calls under a width budget, we call this Wadler-style. We'd need an AST and proper error recovery, since people would probably want to format files that don't parse yet.

A concrete instance is multi-line `if`/`else`, where `then` and `else` would be aligned under `if` with each branch indented one level deeper.

Other directions: a `--check` mode that returns a clear error message if the file isn't already formatted, maybe a per-project style configuration (indent width, max line length) and integration with the LSP so that formatting can be called with `textDocument/formatting` and `rangeFormatting` instead of a separate CLI invocation.

For the LSP itself, some concrete extensions would be:

- Workspace-wide indexing (preload all project files) to make references and definitions work without opening each file.
- Incremental parsing and diagnostics to avoid full recompiles on every keystroke.
- Formatting-on-save and range formatting by reusing the formatter pipeline behind `textDocument/formatting`.
- Additional language features such as rename symbol, code actions for common fixes, and semantic tokens for syntax highlighting.

## References
- P. Wadler. *A prettier printer.* In *The Fun of Programming*, Palgrave Macmillan, 2003.
