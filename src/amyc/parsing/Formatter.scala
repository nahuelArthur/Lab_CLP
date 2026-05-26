package amyc.parsing

import amyc.utils._
import amyc.parsing.Tokens._
import scala.collection.mutable
import java.nio.file.{Files, Paths}
import java.nio.charset.StandardCharsets

// delete the comment and the whitespace tokens before the parsing step as it was before
object TokenFilter extends Pipeline[Iterator[Token], Iterator[Token]] {
  override def run(ctx: Context)(tokens: Iterator[Token]): Iterator[Token] =
    tokens.filter {
      case _: SpaceToken   => false
      case _: CommentToken => false
      case _               => true
    }
}

object Formatter extends Pipeline[Iterator[Token], Unit] {

  // returns true if a token should never have a space before it (e.g. add(x) and not add( x ))
  private def noSpaceBefore(t: Token): Boolean = t match {
    case DelimiterToken(v) => Set(")", "]", ",", ";", ".", ":").contains(v)
    case _ => false
  }

  // returns true if a token should never have a space after it (e.g. !b not ! b)
  private def noSpaceAfter(t: Token): Boolean = t match {
    case DelimiterToken(v) => Set("(", "[", ".").contains(v)
    case OperatorToken("!") => true
    case _ => false
  }

  // ( has no space before it when preceded by an identifier, type, ) or _
  // but there is a space when its something else like if (cond)
  private def isCallLike(t: Token): Boolean = t match {
    case IdentifierToken(_) | PrimTypeToken(_) | DelimiterToken(")") => true
    case KeywordToken("_") | KeywordToken("error") => true
    case _ => false
  }

  override def run(ctx: Context)(tokens: Iterator[Token]): Unit = {
    // convert to vector so we can have access to the previous token (toks(i-1))
    // needed to make spacing decisions 
    val toks = tokens.toVector
    val sb = new StringBuilder

    // track how many levels of indent are we currently deep in 
    var indent = 0

    // we'll use this as a stack to track what block kinds we're in (e.g. object, def, brace)
    val scopes = mutable.ArrayBuffer[String]()

    def pushScope(kind: String): Unit = {
      scopes += kind
      indent += 1
    }
    def popScope(): Unit = {
      if (scopes.nonEmpty) {
        scopes.remove(scopes.size - 1)
        indent -= 1
      }
    }

    // returns true if the buffer ends with a '\n' followed only by spaces
    // -> after skipping spaces, return true if we landed on a \n (and the buffer wasn't empty
    def endsOnFreshLine: Boolean = {
      // an empty buffer counts as a fresh line: nothing to put a space before
      if (sb.isEmpty) return true
      var k = sb.length - 1
      while (k >= 0 && sb.charAt(k) == ' ') k -= 1
      k >= 0 && sb.charAt(k) == '\n'
    }

    // writes a single newline then indent for the next block
    def writeNewline(): Unit = {
      // strip any trailing spaces (e.g. from an operator's auto-trail) so
      // we don't leave " \n" sequences in the output
      while (sb.length > 0 && sb.charAt(sb.length - 1) == ' ') sb.deleteCharAt(sb.length - 1)
      sb.append('\n')
      sb.append("  " * indent)
    }

    // ensures the buffer ends with a blank line followed by the correct
    // indent, so the next token starts on a line with an empty line above it.
    def ensureBlankLine(): Unit = {
      if (sb.isEmpty) return
      // delete the possible trailing white spaces coming from the previous indent
      while (sb.length > 0 && sb.charAt(sb.length - 1) == ' ') sb.deleteCharAt(sb.length - 1)
      // count trailing newlines -> we need exactly 2
      var nls = 0
      var k = sb.length - 1
      while (k >= 0 && sb.charAt(k) == '\n') { nls += 1; k -= 1 }
      while (nls < 2) { sb.append('\n'); nls += 1 }
      sb.append("  " * indent)
    }

    // iterate over every token
    for (i <- toks.indices) {
      val tok = toks(i)
      val prev = if (i > 0) Some(toks(i - 1)) else None

      tok match {
        case EOFToken() => ()

        case SpaceToken(v) =>
          // make sure to not have mutliple new lines like /n/n -> collapse them to exactly /n
          if (v.contains('\n')) writeNewline()
          // make sure that the file doesnt already end with a white space before emitting
          // so we prevent double-spacing
          else if (!sb.endsWith(" ") && !endsOnFreshLine) sb.append(' ')

        case CommentToken(text) =>
          // comments should be added on their own line, so we add a newline token before
          // the actual comment tokens
          if (!endsOnFreshLine) writeNewline()
          sb.append(text)

        case KeywordToken("end") =>
          var j = i + 1
          // we skip every white space and comment token after the end bcs its structure 
          // is end if so if we take only the next token we'll hit the white space and not the if 
          while (j < toks.length && (toks(j).isInstanceOf[SpaceToken] || toks(j).isInstanceOf[CommentToken])) {
            j += 1
          }
          val next = if (j < toks.length) Some(toks(j)) else None
          // decide whether this `end` closes a scope we actually pushed (we dont push if or match)
          val skipsPop = next match {
            case Some(KeywordToken("if")) | Some(KeywordToken("match")) => true
            case _ => false
          }
          // if this end actually corresponds to a scope we pushed, pop it so the indent decrements
          if (!skipsPop) popScope()
  
          if (endsOnFreshLine) {
            // make sure the indent is correct if we're on a new line 
            while (sb.length > 0 && sb.charAt(sb.length - 1) == ' ') sb.deleteCharAt(sb.length - 1)
            sb.append("  " * indent)
          } else {
            writeNewline()
          }
          sb.append("end")

        case KeywordToken("object") =>
          // emit the keyword then open a scope so everything that comes after will use indent=1
          sb.append("object")
          pushScope("object")

        case DelimiterToken("{") =>
          // `{` opens a match block, emit it and then push the scope 
          // so everything after the brace gets indented deeper
          if (!sb.endsWith(" ") && !endsOnFreshLine) sb.append(' ')
          sb.append("{")
          pushScope("brace")

        case DelimiterToken("}") =>
          // same logic as for the end token 
          popScope()
          if (endsOnFreshLine) {
            while (sb.length > 0 && sb.charAt(sb.length - 1) == ' ') sb.deleteCharAt(sb.length - 1)
            sb.append("  " * indent)
          } else {
            writeNewline()
          }
          sb.append("}")

        case KeywordToken("case") =>
          // two possibilities for the case token 
          // -> case class or case pattern =>
          var jc = i + 1
          while (jc < toks.length && (toks(jc).isInstanceOf[SpaceToken] || toks(jc).isInstanceOf[CommentToken])) jc += 1
          val isCaseClass = jc < toks.length && toks(jc) == KeywordToken("class")
          if (isCaseClass) {
            ensureBlankLine()
          } else {
            // match: just start on its own line at the current indent
            if (!endsOnFreshLine) writeNewline()
          }
          sb.append("case")

        case KeywordToken("abstract") =>
          // top-level def (always followed by class)
          // single line def so no need to open a scope 
          ensureBlankLine()
          sb.append("abstract")

        case KeywordToken("def") =>
          ensureBlankLine()
          sb.append("def")
          // open a scope for the func body
          pushScope("def")

        case _ =>
          val text = tok match {
            case KeywordToken(v) => v
            case PrimTypeToken(v) => v
            case IdentifierToken(n) => n
            case IntLitToken(v) => v.toString
            // StringLitToken strips the quotes when storing the value so we need to add them back
            case StringLitToken(v) => "\"" + v + "\""
            case BoolLitToken(v) => v.toString
            case DelimiterToken(v) => v
            case OperatorToken(n) => n
            case ErrorToken(c) => c
            case _ => ""
          }

          // decide if a space is needed before this token -> all 3 conditions must be satisfied
          val needSpace = !sb.endsWith(" ") && !endsOnFreshLine && {
            tok match {
              case DelimiterToken("(") =>
                // space before ( unless it follows a call token (e.g. add())
                !prev.exists(isCallLike)
              case _ =>
                !noSpaceBefore(tok) && !prev.exists(noSpaceAfter)
            }
          }

          if (needSpace) sb.append(' ')
          sb.append(text)

          // we need a space after writing +, -, etc — but not for tokens
          // that have an explicit no-space-after rule (e.g. `!`)
          tok match {
            case _ if noSpaceAfter(tok) => ()
            case OperatorToken(_) | DelimiterToken(",") => sb.append(' ')
            case _ => ()
          }
      }
    }

    // either overwrite the input file (--format-in-place) or print to stdout
    if (ctx.formatInPlace && ctx.files.nonEmpty) {
      Files.write(Paths.get(ctx.files.head), sb.toString.getBytes(StandardCharsets.UTF_8))
    } else {
      print(sb.toString)
    }
  }
}

