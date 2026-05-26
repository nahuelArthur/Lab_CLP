package amyc.lsp

import amyc.analyzer.{NameAnalyzer, SymbolTable, TypeChecker}
import amyc.parsing.{AmyLexer, Parser, TokenFilter}
import amyc.parsing.Tokens.ErrorToken
import amyc.utils.{Context, NoPosition, SourcePosition, ZipLexUtils}
import amyc.ast.SymbolicTreeModule._
import amyc.utils.ZipLexUtils.*
import amyc.utils.RegexUtils.*
import java.io.File
import scala.collection.mutable.ArrayBuffer

case class AmyCompileResult(
  symbolTable: SymbolTable,
  typedAst: Program,
  errors: List[AmyError]
)

object AmyCompiler {
  def pipeline(file: File, source: String): AmyCompileResult = {
    val reporter = new LspReporter
    val ctx = Context(reporter, Nil)

    try {
      val tokens = lexFromString(ctx, file, source)
      if (reporter.errors.nonEmpty) {
        return AmyCompileResult(new SymbolTable, Program(Nil), reporter.errors)
      }

      val filtered = TokenFilter.run(ctx)(tokens)
      val nominal = Parser.run(ctx)(filtered)
      val (symbolic, table) = NameAnalyzer.run(ctx)(nominal)
      val (typed, typedTable) = TypeChecker.run(ctx)((symbolic, table))

      AmyCompileResult(typedTable, typed, reporter.errors)
    } catch {
      case _: Exception =>
        AmyCompileResult(new SymbolTable, Program(Nil), reporter.errors)
    }
  }

  private def lexFromString(ctx: Context, file: File, source: String): Iterator[amyc.parsing.Token] = {
    val rules = AmyLexer.rules
    val input = source.toStainless
    val (tokens, suffix) = ZipLexUtils.lex(rules, input)
    var (withPositions, nextPos) = ZipLexUtils.addPositions(tokens, file)
    val currentFileTokens = ArrayBuffer.empty[amyc.parsing.Token]

    withPositions.foreach { t =>
      AmyLexer.toAmyToken(t) match {
        case Some(token) =>
          currentFileTokens.append(token)
        case None => ()
      }
    }

    if (!suffix.isEmpty) {
      val errorPos = SourcePosition(file, nextPos.line, (input.size - suffix.size + 1).toInt)
      val errorEnd = ZipLexUtils.nextPosition(nextPos, suffix)
      currentFileTokens.append(
        ErrorToken(s"Unrecognized token starting with: '${suffix.efficientList.mkString("").take(10)}'")
          .setPosWithEnd(errorPos, errorEnd)
      )
      nextPos = errorEnd
    }

    currentFileTokens.append(amyc.parsing.Tokens.EOFToken().setPosWithEnd(nextPos, nextPos))

    currentFileTokens.foreach {
      case token @ ErrorToken(msg) =>
        ctx.reporter.error("Unknown token at " + token.position + ": " + msg, token.position)
      case _ => ()
    }

    currentFileTokens.toIterator
  }
}
