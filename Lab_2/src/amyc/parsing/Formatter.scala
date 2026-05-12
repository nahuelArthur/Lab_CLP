package amyc.parsing

import amyc.utils._
import amyc.parsing.Tokens._

// delete the comment and the whitespace tokens before the parsing step as it was before
object TokenFilter extends Pipeline[Iterator[Token], Iterator[Token]] {
  override def run(ctx: Context)(tokens: Iterator[Token]): Iterator[Token] =
    tokens.filter {
      case _: SpaceToken   => false
      case _: CommentToken => false
      case _               => true
    }
}

// first version of the formatter (skeleton), input = output
object Formatter extends Pipeline[Iterator[Token], Unit] {
  override def run(ctx: Context)(tokens: Iterator[Token]): Unit = {
    val sb = new StringBuilder
    tokens.foreach {
      case SpaceToken(value)   => sb.append(value)
      case CommentToken(text)  => sb.append(text)
      case EOFToken()          => ()
      case KeywordToken(v)     => sb.append(v)
      case PrimTypeToken(v)    => sb.append(v)
      case IdentifierToken(n)  => sb.append(n)
      case IntLitToken(v)      => sb.append(v.toString)
      case StringLitToken(v)   => sb.append("\""); sb.append(v); sb.append("\"")
      case BoolLitToken(v)     => sb.append(v.toString)
      case DelimiterToken(v)   => sb.append(v)
      case OperatorToken(n)    => sb.append(n)
      case ErrorToken(c)       => sb.append(c)
    }
    print(sb.toString)
  }
}
