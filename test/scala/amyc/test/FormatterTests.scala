package amyc.test

import amyc.parsing._
import amyc.parsing.Tokens._
import amyc.utils._
import org.junit.Test
import org.junit.Assert._

import java.io.File
import java.nio.file.{Files, Path}

class FormatterTests extends TestUtils {

  private def format(tokens: Token*): String = {
    val ctx = Context(new Reporter, Nil)
    testWithRedirectedIO(Formatter.run(ctx)(tokens.iterator ++ Iterator(EOFToken())), "")
  }

  @Test def noLeadingSpaceAtFileStart(): Unit = {
    assertEquals("x", format(IdentifierToken("x")))
  }

  private def lexAndFormat(source: String): String = {
    val tmp = Files.createTempFile("fmt-test", ".amy")
    Files.writeString(tmp, source)
    val ctx = Context(new Reporter, List(tmp.toAbsolutePath.toString))
    val pipeline = AmyLexer.andThen(Formatter)
    val out = testWithRedirectedIO(pipeline.run(ctx)(ctx.files.map(new File(_))), "")
    Files.deleteIfExists(tmp)
    out
  }


  @Test def noSpaceBeforeCloseParen(): Unit = {
    val out = format(IdentifierToken("f"), DelimiterToken("("), IdentifierToken("x"), DelimiterToken(")"))
    assertEquals("f(x)", out)
  }

  @Test def noSpaceBeforeComma(): Unit = {
    val out = format(IdentifierToken("a"), DelimiterToken(","), IdentifierToken("b"))
    assertEquals("a, b", out)
  }

  @Test def noSpaceBeforeDotOrColonOrSemi(): Unit = {
    val out = format(
      IdentifierToken("a"), DelimiterToken("."), IdentifierToken("b"),
      DelimiterToken(":"), PrimTypeToken("Int"),
      DelimiterToken(";")
    )
    assertEquals("a.b: Int;", out)
  }

  @Test def noSpaceAfterOpenParenOrBracket(): Unit = {
    val out = format(DelimiterToken("("), IdentifierToken("x"), DelimiterToken(")"))
    assertEquals("(x)", out)
  }

  @Test def noSpaceAfterBangOperator(): Unit = {
    val out = format(OperatorToken("!"), IdentifierToken("b"))
    assertEquals("!b", out)
  }

  @Test def callLikeIdentifierTouchesOpenParen(): Unit = {
    val out = format(IdentifierToken("foo"), DelimiterToken("("), DelimiterToken(")"))
    assertEquals("foo()", out)
  }

  @Test def keywordIfHasSpaceBeforeOpenParen(): Unit = {
    val out = format(KeywordToken("if"), DelimiterToken("("), BoolLitToken(true), DelimiterToken(")"))
    assertEquals("if (true)", out)
  }

  @Test def operatorIsSurroundedBySpaces(): Unit = {
    val out = format(IntLitToken(1), OperatorToken("+"), IntLitToken(2))
    assertEquals("1 + 2", out)
  }

  @Test def stringLiteralIsRequoted(): Unit = {
    val out = format(StringLitToken("hi"))
    assertEquals("\"hi\"", out)
  }


  @Test def objectIndentsBody(): Unit = {
    val out = format(
      KeywordToken("object"), IdentifierToken("M"),
      SpaceToken("\n"),
      IdentifierToken("x")
    )
    assertEquals("object M\n  x", out)
  }

  @Test def braceOpensAndClosesIndent(): Unit = {
    val out = format(
      IdentifierToken("a"),
      KeywordToken("match"),
      DelimiterToken("{"),
      SpaceToken("\n"),
      IdentifierToken("x"),
      SpaceToken("\n"),
      DelimiterToken("}")
    )
    assertEquals("a match {\n  x\n}", out)
  }

  @Test def endPopsScopeWhenNotIfOrMatch(): Unit = {
    val out = format(
      KeywordToken("object"), IdentifierToken("M"),
      SpaceToken("\n"),
      IdentifierToken("x"),
      SpaceToken("\n"),
      KeywordToken("end"), IdentifierToken("M")
    )
    assertEquals("object M\n  x\nend M", out)
  }

  @Test def endIfDoesNotPopScope(): Unit = {
    val out = format(
      KeywordToken("object"), IdentifierToken("M"),
      SpaceToken("\n"),
      KeywordToken("end"), KeywordToken("if"),
      SpaceToken("\n"),
      IdentifierToken("y")
    )
    assertTrue(s"expected y indented under object, got: $out", out.endsWith("\n  y"))
  }


  @Test def commentForcedOnOwnLine(): Unit = {
    val out = format(IdentifierToken("x"), CommentToken("// hi"))
    assertEquals("x\n// hi", out)
  }

  @Test def multipleNewlinesCollapseInRunOfSpaceTokens(): Unit = {
    val out = format(
      IdentifierToken("a"),
      SpaceToken("\n"),
      SpaceToken("\n"),
      IdentifierToken("b")
    )
    assertTrue(s"unexpected output: '$out'", out.startsWith("a\n") && out.endsWith("b"))
    assertFalse("should not contain trailing space before newline", out.contains(" \n"))
  }

  @Test def defInsertsBlankLineBefore(): Unit = {
    val out = format(
      IdentifierToken("a"),
      SpaceToken("\n"),
      KeywordToken("def"), IdentifierToken("f")
    )
    assertTrue(s"expected blank line before def, got: '$out'", out.contains("a\n\ndef"))
  }

  @Test def caseClassGetsBlankLineCasePatternDoesNot(): Unit = {
    val caseClass = format(
      IdentifierToken("a"),
      SpaceToken("\n"),
      KeywordToken("case"), KeywordToken("class"), IdentifierToken("C")
    )
    assertTrue(s"case class needs blank line: '$caseClass'", caseClass.contains("a\n\ncase class"))

    val casePat = format(
      IdentifierToken("a"),
      SpaceToken("\n"),
      KeywordToken("case"), IdentifierToken("X"), DelimiterToken("=>"), IdentifierToken("y")
    )
    assertFalse(s"case pattern should not blank-line: '$casePat'", casePat.contains("\n\ncase"))
  }


  @Test def endToEndUglyFormatsAndIsIdempotent(): Unit = {
    val uglyPath = Path.of("examples/Ugly.amy")
    if (!Files.exists(uglyPath)) {
      return
    }
    val source = Files.readString(uglyPath)
    val once = lexAndFormat(source)

    assertTrue("output should be non-empty", once.nonEmpty)
    assertTrue("output should contain `object Ugly`", once.contains("object Ugly"))
    assertFalse("formatter should not leave trailing whitespace on a line", once.contains(" \n"))
    assertFalse("formatter should not produce 3+ consecutive newlines", once.contains("\n\n\n"))
    assertTrue("expected spaces around `+` in formatted Ugly", once.contains("a + b"))

    val twice = lexAndFormat(once)
    assertEquals("formatter should be idempotent on Ugly.amy", once, twice)
  }
}
