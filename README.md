# Amy Formatter

A pretty-printer for the Amy language, implemented as an additional pipeline
stage on top of the existing Amy lexer. Given a `.amy` source
file, the formatter re-emits it with consistent spacing, indentation, and
line breaks.

## Files added / modified

### Added
- `src/amyc/parsing/Formatter.scala` — the formatter itself. Contains two
  `Pipeline` objects:
  - `TokenFilter` — drops `SpaceToken` and `CommentToken` from the lexer
    output (used by the normal compilation pipeline, kept here so the lexer
    can preserve those tokens for the formatter without changing downstream
    phases).
  - `Formatter` — consumes the full token stream (including spaces and
    comments) and writes the formatted source either to stdout or back to
    the input file.
- `test/scala/amyc/test/FormatterTests.scala` — JUnit tests covering the
  spacing/indentation rules.
- `examples/Ugly.amy` — a deliberately badly-formatted Amy program used as
  an end-to-end test fixture.

### Modified
- `src/amyc/Main.scala` — added two new CLI flags:
  - `--format` runs the lexer + formatter and prints the result to stdout.
  - `--format-in-place` runs the formatter and overwrites the input file.
  When either flag is set, the pipeline is `AmyLexer andThen Formatter`
  (the normal parsing pipeline is bypassed).
- `src/amyc/utils/Context.scala` — added the `format` and `formatInPlace`
  flags read by `Main`.
- `src/amyc/parsing/Lexer.scala` / `Tokens.scala` — kept `SpaceToken` and
  `CommentToken` in the token stream so the formatter can use them.
  Downstream phases continue to work because `TokenFilter` strips them.

## How to run

From the repo root:

```bash
# Print the formatted version of a file to stdout
sbt "run --format examples/Ugly.amy"

# Overwrite the file in place
sbt "run --format-in-place examples/Ugly.amy"
```

`--help` lists both flags.

## How to test

All formatter tests live in `FormatterTests.scala` and can be run with:

```bash
sbt "testOnly amyc.test.FormatterTests"
```

The formatter tests cover:
- Spacing rules around delimiters (`(`, `)`, `,`, `.`, `:`, `;`, `[`, `]`).
- The "call-like" rule: `f(x)` has no space before `(`, but `if (cond)` does.
- Operators are surrounded by spaces, except `!` which has no space after.
- String literals are re-quoted.
- `object`, `def`, `case class`, `case <pat> =>`, `{ ... }`, and `end`
  produce the correct indentation and blank lines.
- Comments are always emitted on their own line.
- Multiple blank lines collapse to at most one.
- End-to-end: `examples/Ugly.amy` formats successfully and the formatter is
  idempotent (`format(format(x)) == format(x)`).

## Original tests

None of the original lab tests (lexer, parser, name analyzer, type checker,
codegen, execution) were modified or are expected to fail because of the
formatter. The formatter is a separate pipeline branch selected by
`--format` / `--format-in-place`; the default compilation pipeline still
goes through `TokenFilter` and produces the same token stream as before.
