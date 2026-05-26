package amyc.parsing

import amyc.utils._
import java.io.File

import amyc.utils.Position

import com.ziplex.lexer.TokenValue
import com.ziplex.lexer.Sequence
import com.ziplex.lexer.seqFromList
import com.ziplex.lexer.emptySeq
import com.ziplex.lexer.TokenValueInjection
import com.ziplex.lexer.Rule
import com.ziplex.lexer.VerifiedRegex.Regex
import amyc.parsing.Tokens.ErrorToken
import scala.collection.mutable.ArrayBuffer


// The lexer for Amy.
object AmyLexer extends Pipeline[List[File], Iterator[Token]] {
  import amyc.utils.RegexUtils._
  import ZiplexTokens._

  /** Tiny reference to write a lexer with Ziplex.
   * ==============================
   * To write a lexer with Ziplex, you need to define a list of rules based on regular expressions.
   * 
   * To define a rule, one can use the `Rule` class with the following parameters:
   *  - `regex`: the regular expression to match
   *  - `tag`: a string tag to identify the rule which must be unique among all rules
   *  - `isSeparator`: a boolean indicating whether the matched token is a separator, we do not use it in Amy
   *  - `transformation`: a TokenValueInjection to convert between matched characters and token values
   *       the transformation object must implement two functions:
   *         - `toValue`: Sequence[Char] => TokenValue
   *         - `toCharacters`: TokenValue => Sequence[Char]
   *       with the property that for all l: Sequence[Char], toCharacters(toValue(l)) == l
   * 
   * To define regular expressions, we provide some combinators in the `RegexUtils` object, in ZiplexUtils.scala.
   *  - 'c'.r matches the character c exactly
   *  - "word".r matches the sequence of characters in the string exactly
   *  - `r1 | r2`      matches either expression `r1` or expression `r2`
   *  - `r1 ~ r2`      matches `r1` followed by `r2`
   *  - `anyOf("xy")`  matches any of the characters in the string, here 'x' or 'y'
   *                  (i.e., it is a shorthand of `.r` and `|` for single characters)
   *  - `.*` matches any number of repetitions of the preceding expression (including none at all)
   *  - `.+` matches any non-zero number of repetitions of the preceding expression
   *  - `opt(r)` matches `r` or nothing at all (i.e., a shorthand for `r | ε`)
   *  - `∅` matches the empty language
   *  - `ε` matches the empty string
   * 
   * The Utils objects also provide some predefined regexes and strings for common character classes, such as:
   *  - `AZString` and `AZ`: the string of all uppercase letters, and the corresponding regex
   *  - `azString` and `az`: the string of all lowercase letters, and the corresponding regex
   *  - `azAZ`: the regex matching any letter, uppercase or lowercase
   *  - `digitsString` and `digits`: the string of all digits, and the corresponding regex
   *  - `whiteSpacesString` and `whiteSpaces`: the string of common whitespace characters, and the corresponding regex
   *  - `specialCharsString` and `specialChars`: the string of common special characters, and the corresponding regex
   *  - `allString` and `all`: the string of all common characters, and the corresponding regex
   * 
   * For example, one can define a rule to match weights in kilograms as follows:

        case class WeightValue(text: stainless.collection.List[Char]) extends TokenValue
        case object WeightValueInjection:
            def toValue(v: Sequence[Char]): TokenValue = WeightValue(v.efficientList)
            def toCharacters(t: TokenValue): Sequence[Char] = t match
                case WeightValue(text) => seqFromList(text)
                case _ => emptySeq()
            val injection: TokenValueInjection[Char] = TokenValueInjection(toValue, toCharacters)
        end WeightValueInjection

        val weightRegex: Regex[Char] = digits.+ ~ "kg".r
        val weightRule: Rule[Char] = Rule(regex = weightRegex, 
                                          tag = "weight", 
                                          isSeparator = false, 
                                          transformation = WeightValueInjection.injection)
   * 
   * 
   * */

  
  // Keywords,
  def keywordRegex(): Regex[Char] = "abstract".r |
                                    "case".r |
                                    "class".r |
                                    "def".r |
                                    "else".r |
                                    "extends".r |
                                    "if".r |
                                    "then".r |
                                    "match".r |
                                    "object".r |
                                    "val".r |
                                    "error".r |
                                    "_".r |
                                    "end".r
  val keywordRule = Rule(regex = keywordRegex(), tag = "keyword", isSeparator = false, transformation = KeywordValueInjection.injection)

  // Primitive type names,
  def primitivTypeRegex(): Regex[Char] = 
    "Int".r |
    "String".r |
    "Boolean".r |
    "Unit".r

  val primitiveTypeRule = Rule(regex = primitivTypeRegex(), tag = "primitiveType", isSeparator = false, transformation = PrimitiveTypeValueInjection.injection)
    
  
  // Boolean literals,
  def booleanTypeRegex(): Regex[Char] = 
    "true".r |
    "false".r 

  val booleanLiteralRule = Rule(regex = booleanTypeRegex(), tag = "booleanType", isSeparator = false, transformation = BooleanLiteralValueInjection.injection)


  // Operators,
  def operatorTypeRegex(): Regex[Char] = 
    "++".r |
    "+".r |
    "-".r |
    "*".r |
    "/".r |
    "%".r |
    "==".r |
    "<".r |
    "<=".r |
    "&&".r |
    "||".r |
    "!".r

  val operatorRule = Rule(regex = operatorTypeRegex(), tag = "operatorType", isSeparator = false, transformation = OperatorValueInjection.injection)
  
  // Identifiers,
  def identifierTypeRegex() : Regex[Char] = {
    azAZ ~ (azAZ | digits | '_'.r).*
  }

  val identifierRule = Rule(regex = identifierTypeRegex(), tag = "identifierType", isSeparator = false, transformation = IdentifierValueInjection.injection)
  
  // Integer literal,
  def integerLiteralTypeRegex() : Regex[Char] = digits.+

  val integerLiteralRule = Rule(regex = integerLiteralTypeRegex(), tag = "integerLiteralType", isSeparator = false, transformation = IntegerValueInjection.injection)

  // String literal,
  def stringLiteralTypeRegex() : Regex[Char] = {
    val stringChar = anyOf(allString.filterNot(c => c == '"' || c == '\n'))
    '"'.r ~ stringChar.* ~ '"'.r
  }
  val stringLiteralRule = Rule(regex = stringLiteralTypeRegex(), tag ="stringLiteralType", isSeparator = false, transformation = StringLiteralValueInjection.injection)
  
  // Delimiters,
  def delimiterRegex(): Regex[Char] = 
    "(".r |
    ")".r |
    "{".r |
    "}".r |
    "[".r |
    "]".r | 
    ",".r |
    ";".r |
    ":=".r | 
    ":".r | 
    "=>".r | 
    "=".r | 
    ".".r

  val delimiterRule = Rule(regex = delimiterRegex(), tag = "delimiterType", isSeparator = false, transformation = DelimiterValueInjection.injection)

  // Whitespaces,
  def whitespaceRegex(): Regex[Char] = whiteSpaces.+

  val whitespaceRule = Rule(regex = whitespaceRegex(), tag = "whitespaceType", isSeparator = false, transformation = WhitespaceValueInjection.injection)

  // Single-line comments,
  def singleCommentRegex() : Regex[Char] = {
    val notNewline = anyOf(allString.filterNot(_ == '\n'))
    "//".r ~ notNewline.*
  }

  val singleCommentRule = Rule(regex = singleCommentRegex(), tag = "singleCommentType", isSeparator = false, transformation = CommentValueInjection.injection)
 
  // Multi-line comments,
  // NOTE: Amy does not support nested multi-line comments (e.g. `/* foo /* bar */ */`).
  //       Make sure that unclosed multi-line comments result in an ErrorToken.

  val notStar = anyOf(allString.filterNot(_ == '*'))
  val notSlashOrStar = anyOf(allString.filterNot(c => c == '/' || c == '*'))
  val stars = '*'.r ~ '*'.r.*   
  val body = (notStar | (stars ~ notSlashOrStar)).*


  // Regex for closed comment 
  def closeMultiCommentRegex() : Regex[Char] = { "/*".r ~ body ~ stars ~ "/".r }

  val closedMultiCommentRule = Rule(regex = closeMultiCommentRegex(), tag = "closeMultiCommentType", isSeparator = false, transformation = CommentValueInjection.injection)


  // Regex for open comment
  def openMultiCommentRegex() : Regex[Char] = { "/*".r ~ (notStar | ('*'.r ~ notSlashOrStar)).* }

  val openMultiCommentRule = Rule(regex = openMultiCommentRegex(), tag = "openMultiCommentType", isSeparator = false, transformation = CommentValueInjection.injection)
  


  val rules = stainless.collection.List(
      keywordRule,
      primitiveTypeRule,
      booleanLiteralRule,
      operatorRule,
      identifierRule,
      integerLiteralRule,
      stringLiteralRule,
      delimiterRule,
      whitespaceRule,
      singleCommentRule,
      closedMultiCommentRule,
      openMultiCommentRule
  )
  /**
    * Converts a Ziplex token to an Amy token, filtering out whitespace and comments.
    * When the Ziplex token cannot be converted, returns an ErrorToken with the appropriate message.
    * 
    *
    * @param pt
    * @return
    */
  def toAmyToken(pt: (Position, com.ziplex.lexer.Token[Char])): Option[Token] =
    val (pos, token) = pt

    val endPos: Position = pos match {
      case sp: SourcePosition =>
        sp.advanceBy(token.originalCharacters.mkString(""))
      case _ =>
        pos
    }


    token.rule match
        case _ if token.rule == keywordRule => 
            token.value match
                case KeywordValue(value) => 
                    Some(
                        Tokens
                            .KeywordToken(value.mkString(""))
                            .setPosWithEnd(pos, endPos)
                        )
        case _ if token.rule == primitiveTypeRule =>
            token.value match
                case PrimitiveTypeValue(value) => 
                    Some(
                        Tokens
                            .PrimTypeToken(value.mkString(""))
                            .setPosWithEnd(pos, endPos)
                        )
        case _ if token.rule == booleanLiteralRule =>
            token.value match
                case BooleanLiteralValue.True  => 
                    Some(
                        Tokens
                            .BoolLitToken(true)
                            .setPosWithEnd(pos, endPos)
                        )
                case BooleanLiteralValue.False => Some(
                        Tokens
                            .BoolLitToken(false)
                            .setPosWithEnd(pos, endPos)
                        )
        case _ if token.rule == operatorRule =>
            token.value match
                case OperatorValue(name) => 
                    Some(
                        Tokens
                            .OperatorToken(name.mkString(""))
                            .setPosWithEnd(pos, endPos)
                        )
        case _ if token.rule == identifierRule =>
            token.value match
                case IdentifierValue(name) =>
                    Some(
              Tokens
                .IdentifierToken(name.mkString(""))
                .setPosWithEnd(pos, endPos)
            )
        case _ if token.rule == integerLiteralRule =>
            token.value match 
                case IntegerValue(text) => 
                    val big : BigInt = BigInt(text.mkString(""))

                    // Check if the integer value fit in a Int(32)
                    if (big < Int.MinValue || big > Int.MaxValue) {
                        Some(
                            Tokens
                            .ErrorToken(
                                "Integer value cannot be represented with an Int32"
                            )
                            .setPosWithEnd(pos, endPos)
                        )
                    }
                    else {
                        Some(
                            Tokens
                            .IntLitToken(big.toInt)
                            .setPosWithEnd(pos, endPos)
                        )
                    }
                
        case _ if token.rule == stringLiteralRule =>
            token.value match
                case StringLiteralValue(value) => 
                    // remove surrounding quotes
                    val str = value.tail.init.mkString("")
                    Some(
                        Tokens
                            .StringLitToken(str)
                            .setPosWithEnd(pos, endPos)
                        )
        case _ if token.rule == delimiterRule =>
            token.value match
                case DelimiterValue(value) => 
                    Some(
                        Tokens
                            .DelimiterToken(value.mkString(""))
                            .setPosWithEnd(pos, endPos)
                    )


        // preserve whitespace and comments for now for the formatter
        case _ if token.rule == whitespaceRule =>
            token.value match
                case WhitespaceValue(value) => 
                    Some(
                        Tokens
                            .SpaceToken(value.mkString(""))
                            .setPosWithEnd(pos, endPos)
                    )
        case _ if token.rule == singleCommentRule =>
            token.value match
                case CommentValue(value) => 
                    Some(
                        Tokens
                            .CommentToken(value.mkString(""))
                            .setPosWithEnd(pos, endPos)
                    )
        case _ if token.rule == closedMultiCommentRule =>
            token.value match
                case CommentValue(value) => 
                    Some(
                    Tokens
                        .CommentToken(value.mkString(""))
                        .setPosWithEnd(pos, endPos)
                    )

        // Check if the multi-line comments are closed
        case _ if token.rule == openMultiCommentRule =>
            token.value match
                case CommentValue(_) =>
                    Some(
                        Tokens
                            .ErrorToken("Unclosed comments")
                            .setPosWithEnd(pos, endPos)
                        )


        case _ =>
            None
    end match
  end toAmyToken

  override def run(ctx: amyc.utils.Context)(files: List[File]): Iterator[Token] = {
    import amyc.utils.ZipLexUtils.foreach

    var resTokens: ArrayBuffer[Token] = ArrayBuffer.empty
    val rules = AmyLexer.rules
    assert(ZipLexUtils.checkRulesValidity(rules))

    for file <- files do
      val source = scala.io.Source.fromFile(file)
      val input = try source.mkString.toStainless finally source.close()

      val (tokens, suffix) = ZipLexUtils.lex(rules, input)
      var (withPositions, nextPos) = ZipLexUtils.addPositions(tokens, file)
      val currentFileTokens = ArrayBuffer.empty[Token]
      withPositions.foreach(t => {
        AmyLexer.toAmyToken(t) match {
          case Some(token) => 
            currentFileTokens.append(token)
          case None => ()
        }
      })
            if !suffix.isEmpty then
                val errorPos = SourcePosition(file, nextPos.line, (input.size - suffix.size + 1).toInt)
                val errorEnd = ZipLexUtils.nextPosition(nextPos, suffix)
                currentFileTokens.append(
                    ErrorToken(s"Unrecognized token starting with: '${suffix.efficientList.mkString("").take(10)}'")
                        .setPosWithEnd(errorPos, errorEnd)
                )
                nextPos = errorEnd
            end if
            currentFileTokens.append(Tokens.EOFToken().setPosWithEnd(nextPos, nextPos))
    
      resTokens ++= (currentFileTokens.map {
        case token@ErrorToken(msg) =>
            ctx.reporter.fatal("Unknown token at " + token.position + ": " + msg)
        case token => token
      })
    end for
    resTokens.toIterator
  }
}

/** Extracts all tokens from input and displays them */
object DisplayTokens extends Pipeline[Iterator[Token], Unit] {
  override def run(ctx: Context)(tokens: Iterator[Token]): Unit = {
    tokens.foreach(println(_))
  }
}


object ZiplexTokens {
  import stainless.collection.List

  case class IntegerValue(text: List[Char]) extends TokenValue
  case class IdentifierValue(value: List[Char]) extends TokenValue
  case class KeywordValue(value: List[Char]) extends TokenValue
  case class PrimitiveTypeValue(value: List[Char]) extends TokenValue
  enum BooleanLiteralValue extends TokenValue:
      case True
      case False
      case Broken(value: List[Char])
  case class OperatorValue(value: List[Char]) extends TokenValue
  case class StringLiteralValue(value: List[Char]) extends TokenValue
  case class DelimiterValue(value: List[Char]) extends TokenValue
  case class WhitespaceValue(value: List[Char]) extends TokenValue
  case class CommentValue(value: List[Char]) extends TokenValue

  case object IntegerValueInjection:
      def toValue(v: Sequence[Char]): TokenValue = 
          val list = v.efficientList
          IntegerValue(list)
      def toCharacters(t: TokenValue): Sequence[Char] = t match
              case IntegerValue(text) => seqFromList(text)
              case _ => emptySeq()
      
      val injection: TokenValueInjection[Char] = TokenValueInjection(toValue, toCharacters)
  end IntegerValueInjection

  case object IdentifierValueInjection:
      def toValue(v: Sequence[Char]): TokenValue = IdentifierValue(v.efficientList)
      def toCharacters(t: TokenValue): Sequence[Char] = t match
          case IdentifierValue(value) => seqFromList(value)
          case _ => emptySeq()
      
      val injection: TokenValueInjection[Char] = TokenValueInjection(toValue, toCharacters)
  end IdentifierValueInjection

  // forall v: Sequence[Char], toCharacters(toValue(l)) == l
  case object KeywordValueInjection:
      def toValue(c: Sequence[Char]): TokenValue = KeywordValue(c.efficientList)
      def toCharacters(t: TokenValue): Sequence[Char] = t match
          case KeywordValue(value) => seqFromList(value)
          case _ => emptySeq()
      val injection: TokenValueInjection[Char] = TokenValueInjection(toValue, toCharacters)
  end KeywordValueInjection

  case object PrimitiveTypeValueInjection:
      def toValue(v: Sequence[Char]): TokenValue = PrimitiveTypeValue(v.efficientList)
      def toCharacters(t: TokenValue): Sequence[Char] = t match
          case PrimitiveTypeValue(value) => seqFromList(value)
          case _ => emptySeq()

      val injection: TokenValueInjection[Char] = TokenValueInjection(toValue, toCharacters)
  end PrimitiveTypeValueInjection

  lazy val stringTrue: List[Char] = List('t', 'r', 'u', 'e')    
  lazy val stringFalse: List[Char] = List('f', 'a', 'l', 's', 'e')
  lazy val stringTrueConc: Sequence[Char] = seqFromList(stringTrue)
  lazy val stringFalseConc: Sequence[Char] = seqFromList(stringFalse)
  case object BooleanLiteralValueInjection:
      def toValue(v: Sequence[Char]): TokenValue = v.efficientList match
          case l if l == stringTrue => BooleanLiteralValue.True
          case l if l == stringFalse => BooleanLiteralValue.False
          case l => BooleanLiteralValue.Broken(l)
      def toCharacters(t: TokenValue): Sequence[Char] = t match
          case BooleanLiteralValue.True => seqFromList(stringTrue)
          case BooleanLiteralValue.False => seqFromList(stringFalse)
          case BooleanLiteralValue.Broken(value) => seqFromList(value)
          case _ => emptySeq()
      val injection: TokenValueInjection[Char] = TokenValueInjection(toValue, toCharacters)
  end BooleanLiteralValueInjection

  case object OperatorValueInjection:
      def toValue(v: Sequence[Char]): TokenValue = OperatorValue(v.efficientList)
      def toCharacters(t: TokenValue): Sequence[Char] = t match
          case OperatorValue(value) => seqFromList(value)
          case _ => emptySeq()
      val injection: TokenValueInjection[Char] = TokenValueInjection(toValue, toCharacters)
  end OperatorValueInjection

  case object StringLiteralValueInjection:
      def toValue(v: Sequence[Char]): TokenValue = StringLiteralValue(v.efficientList)
      def toCharacters(t: TokenValue): Sequence[Char] =
          t match
              case StringLiteralValue(value) => seqFromList(value)
              case _ => emptySeq()

      val injection: TokenValueInjection[Char] = TokenValueInjection(toValue, toCharacters)
  end StringLiteralValueInjection

  case object DelimiterValueInjection:
      def toValue(v: Sequence[Char]): TokenValue = DelimiterValue(v.efficientList)
      def toCharacters(t: TokenValue): Sequence[Char] = t match
          case DelimiterValue(value) => seqFromList(value)
          case _ => emptySeq()
      
      val injection: TokenValueInjection[Char] = TokenValueInjection(toValue, toCharacters)
  end DelimiterValueInjection

  case object WhitespaceValueInjection:
      def toValue(v: Sequence[Char]): TokenValue = WhitespaceValue(v.efficientList)
      def toCharacters(t: TokenValue): Sequence[Char] = 
          t match
              case WhitespaceValue(value) => seqFromList(value)
              case _ => emptySeq()
      val injection: TokenValueInjection[Char] = TokenValueInjection(toValue, toCharacters)
  end WhitespaceValueInjection

  case object CommentValueInjection:
      def toValue(v: Sequence[Char]): TokenValue = CommentValue(v.efficientList)
      def toCharacters(t: TokenValue): Sequence[Char] = 
          t match
              case CommentValue(value) => seqFromList(value)
              case _ => emptySeq()
      val injection: TokenValueInjection[Char] = TokenValueInjection(toValue, toCharacters)
  end CommentValueInjection
}