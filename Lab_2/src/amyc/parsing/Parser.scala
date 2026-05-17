package amyc
package parsing

import scala.language.implicitConversions

import amyc.ast.NominalTreeModule._
import amyc.utils._
import Tokens._
import TokenKinds._

import scallion._
import java.util.function.UnaryOperator

// The parser for Amy
object Parser extends Pipeline[Iterator[Token], Program]
                 with Parsers {

  type Token = amyc.parsing.Token
  type Kind = amyc.parsing.TokenKind

  import Implicits._

  override def getKind(token: Token): TokenKind = TokenKind.of(token)

  val eof: Syntax[Token] = elem(EOFKind)
  def op(string: String): Syntax[Token] = elem(OperatorKind(string))
  def kw(string: String): Syntax[Token] = elem(KeywordKind(string))

  implicit def delimiter(string: String): Syntax[Token] = elem(DelimiterKind(string))

  // An entire program (the starting rule for any Amy file).
  lazy val program: Syntax[Program] = many1(many1(module) ~<~ eof).map { ms =>
    val modules = ms.flatten.toList
    Program(modules).setPosWithEnd(modules.head.position, modules.last.endPosition)
  }

    // A module (i.e., a collection of definitions and an initializer expression)
    lazy val module: Syntax[ModuleDef] =
      (kw("object") ~ identifierToken ~ many(definition) ~ opt(expr) ~ kw("end") ~ identifierToken).map {
        case obj ~ idTok ~ defs ~ body ~ _ ~ id1Tok =>
          val id = idTok.name
          val id1 = id1Tok.name
          if id == id1 then
            ModuleDef(id, defs.toList, body).setPosWithEnd(obj.position, id1Tok.endPosition)
          else
            throw new AmycFatalError("Begin and end module names do not match: " + id + " and " + id1)
      }

  // An identifier.
  val identifier: Syntax[String] = accept(IdentifierKind) {
    case IdentifierToken(name) => name
  }

  // An identifier token (keeps position information).
  val identifierToken: Syntax[IdentifierToken] = accept(IdentifierKind) {
    case id @ IdentifierToken(_) => id
  }

  // An identifier along with its position.
  val identifierPos: Syntax[(String, Position)] = accept(IdentifierKind) {
    case id@IdentifierToken(name) => (name, id.position)
  }

  // A definition within a module.
  lazy val definition: Syntax[ClassOrFunDef] = 
    functionDefinition | abstractClassDefinition | caseClassDefinition


  // GOOD
  // FunDef ::= def Id ( Params ) : Type :=  Expr end Id
  lazy val functionDefinition: Syntax[ClassOrFunDef] =
    (kw("def") ~ identifierToken ~ "(" ~ parameters ~ ")" ~ ":" ~ typeTree ~ ":=" ~ expr ~ kw("end") ~ identifierToken).map {
      case kw ~ funcNameTok ~ _ ~ funcParameters ~ _ ~ _ ~ returnType ~ _ ~ funcBody ~ _ ~ identAfterEndTok =>
        val funcName = funcNameTok.name
        val identAfterEnd = identAfterEndTok.name
        if (funcName == identAfterEnd) then
          FunDef(funcName, funcParameters, returnType, funcBody)
            .setPosWithEnd(kw.position, identAfterEndTok.endPosition)
        else
          throw new AmycFatalError("Begin and end func names do not match: " + funcName + " and " + identAfterEnd)
    }

  // AbstractClassDef ::= abstract class Id
  lazy val abstractClassDefinition: Syntax[ClassOrFunDef] =
    (kw("abstract") ~ kw("class") ~ identifierToken).map {
      case kw ~ _ ~ idTok =>
        AbstractClassDef(idTok.name).setPosWithEnd(kw.position, idTok.endPosition)
    }

  // CaseClassDef ::= case class Id ( Params ) extends Id
  lazy val caseClassDefinition: Syntax[ClassOrFunDef] =
    (kw("case") ~ kw("class") ~ identifierToken ~ "(" ~ parameters ~ ")" ~ kw("extends") ~ identifierToken).map {
      case kw ~ _ ~ idTok ~ _ ~ parameters ~ _ ~ _ ~ parentTok =>
        CaseClassDef(idTok.name, parameters.map(_.tt).toList, parentTok.name)
          .setPosWithEnd(kw.position, parentTok.endPosition)
    }

  // A list of parameter definitions.
  lazy val parameters: Syntax[List[ParamDef]] = repsep(parameter, ",").map(_.toList)

  // A parameter definition, i.e., an identifier along with the expected type.
  lazy val parameter: Syntax[ParamDef] =
    (identifierToken ~ ":" ~ typeTree).map {
      case idTok ~ _ ~ typeTree =>
        ParamDef(idTok.name, typeTree).setPosWithEnd(idTok.position, typeTree.endPosition)
    }

  // A type expression.
  lazy val typeTree: Syntax[TypeTree] = primitiveType | identifierType

  // A built-in type (such as `Int`).
  val primitiveType: Syntax[TypeTree] = (accept(PrimTypeKind) {
    case tk @ PrimTypeToken(name) =>
      TypeTree(name match {
        case "Unit" => UnitType
        case "Boolean" => BooleanType
        case "Int" => IntType
        case "String" => StringType
        case _ => throw new AmycFatalError("Unexpected primitive type name: " + name)
      }).setPosWithEnd(tk.position, tk.endPosition)
  } ~ opt("(" ~ literal ~ ")")).map {
    case (prim @ TypeTree(IntType)) ~ Some(_ ~ IntLiteral(32) ~ rpar) =>
      prim.setPosWithEnd(prim.position, rpar.endPosition)
    case TypeTree(IntType) ~ Some(_ ~ IntLiteral(width) ~ _) =>
      throw new AmycFatalError("Int type can only be used with a width of 32 bits, found : " + width)
    case TypeTree(IntType) ~ Some(_ ~ _ ~ _) =>
      throw new AmycFatalError("Int type should have an integer width (only 32 bits is supported)")
    case TypeTree(IntType) ~ None =>
      throw new AmycFatalError("Int type should have a specific width (only 32 bits is supported)")
    case prim ~ Some(_ ~ _ ~ _) =>
      throw new AmycFatalError("Only Int type can have a specific width")
    case prim ~ None => prim
  }

  // A user-defined type (such as `List`).
  // TODO : ajouter setPos mais jsp vrmt comment
  lazy val identifierType: Syntax[TypeTree] =
    // `[ Id . ]? Id`
    (identifierToken ~ opt("." ~ identifierToken)).map {
      case moduleTok ~ Some(_ ~ classTok) =>
        TypeTree(ClassType(QualifiedName(Some(moduleTok.name), classTok.name)))
          .setPosWithEnd(moduleTok.position, classTok.endPosition)

      case nameTok ~ None =>
        TypeTree(ClassType(QualifiedName(None, nameTok.name)))
          .setPosWithEnd(nameTok.position, nameTok.endPosition)
    }

  // An expression.
  lazy val expr: Syntax[Expr] = recursive {
    letExpr | nonLetExpr
  }

  
  // val n : T1 = e1 ; e2 : T2
  lazy val letExpr: Syntax[Expr] =
    (kw("val") ~ identifierToken ~ ":" ~ typeTree ~ "=" ~ matchableExpr ~ ";" ~ expr).map {
      case kw ~ idTok ~ _ ~ tp ~ _ ~ value ~ _ ~ body =>
        val param = ParamDef(idTok.name, tp).setPosWithEnd(idTok.position, tp.endPosition)
        Let(param, value, body).setPosWithEnd(kw.position, body.endPosition)
    }

  // not a let/val binding
  lazy val nonLetExpr: Syntax[Expr] =
    (matchableExpr ~ opt(";" ~ expr)).map {
      case e ~ None => e
      case e ~ Some(_ ~ e2) => Sequence(e, e2).setPosWithEnd(e.position, e2.endPosition)
    }


  // expr match { case p1 => e1  case p2 => e2 }
  // or expr match { ... } match { ... } match { ... }
  lazy val matchableExpr: Syntax[Expr] =
    // parse zero or more match {...} blocks and at least one case block for each of them
    (matchScrutinee ~ many(kw("match") ~ "{" ~ many1(matchCase) ~ "}")).map {
      case base ~ matchCases =>
        // how it basically works :
        // For:  a match { c1 } match { c2 }
        // Step 0: acc = a
        // Step 1: acc = Match(a,  [c1])
        // Step 2: acc = Match(Match(a, [c1]), [c2])
        matchCases.foldLeft(base) {
          case (scrut, _ ~ _ ~ cases ~ _) =>
            val endPos = cases.last.endPosition
            Match(scrut, cases.toList).setPosWithEnd(scrut.position, endPos)
        }
    }

  // defines what can appear before a match -> either and if then else or a binary expr
  // respects the LL1 order -> if then else before binary expr
  lazy val matchScrutinee: Syntax[Expr] = iteExpr | binOps

  // if ( cond ) then thenn else elze end if
  lazy val iteExpr: Syntax[Expr] =
    (kw("if") ~ "(" ~ expr ~ ")" ~ kw("then") ~ expr ~ kw("else") ~ expr ~ kw("end") ~ kw("if")).map {
      case kw ~ _ ~ cond ~ _ ~ _ ~ thenn ~ _ ~ elze ~ _ ~ endIf =>
        Ite(cond, thenn, elze).setPosWithEnd(kw.position, endIf.endPosition)
    }

  lazy val binOps = operators(simpleExpr)(
    // from the highest to lowest precedence (e.g. % binds tighter than +)
    op("*") | op("/") | op("%") `is` LeftAssociative,
    op("+") | op("-") | op("++") `is` LeftAssociative,
    op("<") | op("<=") `is` LeftAssociative,
    op("==") `is` LeftAssociative,
    op("&&") `is` LeftAssociative,
    op("||") `is` LeftAssociative
  ) {
    case (lhs, OperatorToken("*"),  rhs) => Times(lhs, rhs).setPosWithEnd(lhs.position, rhs.endPosition)
    case (lhs, OperatorToken("/"),  rhs) => Div(lhs, rhs).setPosWithEnd(lhs.position, rhs.endPosition)
    case (lhs, OperatorToken("%"),  rhs) => Mod(lhs, rhs).setPosWithEnd(lhs.position, rhs.endPosition)
    case (lhs, OperatorToken("+"),  rhs) => Plus(lhs, rhs).setPosWithEnd(lhs.position, rhs.endPosition)
    case (lhs, OperatorToken("-"),  rhs) => Minus(lhs, rhs).setPosWithEnd(lhs.position, rhs.endPosition)
    case (lhs, OperatorToken("++"), rhs) => Concat(lhs, rhs).setPosWithEnd(lhs.position, rhs.endPosition)
    case (lhs, OperatorToken("<"),  rhs) => LessThan(lhs, rhs).setPosWithEnd(lhs.position, rhs.endPosition)
    case (lhs, OperatorToken("<="), rhs) => LessEquals(lhs, rhs).setPosWithEnd(lhs.position, rhs.endPosition)
    case (lhs, OperatorToken("=="), rhs) => Equals(lhs, rhs).setPosWithEnd(lhs.position, rhs.endPosition)
    case (lhs, OperatorToken("&&"), rhs) => And(lhs, rhs).setPosWithEnd(lhs.position, rhs.endPosition)
    case (lhs, OperatorToken("||"), rhs) => Or(lhs, rhs).setPosWithEnd(lhs.position, rhs.endPosition)
    case _ => throw new AmycFatalError("Unknown binary operator")
  }


  // A literal expression.
  lazy val literal: Syntax[Literal[?]] =
    accept(LiteralKind) {
      case tk @ IntLitToken(value) => IntLiteral(value).setPosWithEnd(tk.position, tk.endPosition)
      case tk @ BoolLitToken(value) => BooleanLiteral(value).setPosWithEnd(tk.position, tk.endPosition)
      case tk @ StringLitToken(value) => StringLiteral(value).setPosWithEnd(tk.position, tk.endPosition)
    }

  lazy val matchCase: Syntax[MatchCase] =
    (kw("case") ~ pattern ~ "=>" ~ expr).map {
      case kw ~ pat ~ _ ~ body =>
        MatchCase(pat, body).setPosWithEnd(kw.position, body.endPosition)
    }

  // A pattern as part of a match case.
  lazy val pattern: Syntax[Pattern] = recursive {
    literalPattern | unitPattern | wildcardPattern | identOrConstructorPattern
  }

  // A literal pattern (int, bool, or string literal)
  lazy val literalPattern: Syntax[Pattern] =
    literal.map { lit =>
      LiteralPattern(lit).setPosWithEnd(lit.position, lit.endPosition)
    }

  // () as a unit literal pattern
  lazy val unitPattern: Syntax[Pattern] =
    ("(" ~ ")").map { case lpar ~ rpar =>
      val lit = UnitLiteral().setPosWithEnd(lpar.position, rpar.endPosition)
      LiteralPattern(lit).setPosWithEnd(lit.position, lit.endPosition)
    }

  // _ keyword 
  lazy val wildcardPattern: Syntax[Pattern] =
    kw("_").map { kwTok =>
      WildcardPattern().setPosWithEnd(kwTok.position, kwTok.endPosition)
    }

  // handles any pattern starting with an identifier e.g. x, List, List.Cons ...
  lazy val identOrConstructorPattern: Syntax[Pattern] =
    (identifierToken ~ opt("." ~ identifierToken) ~ opt("(" ~ repsep(pattern, ",") ~ ")")).map {
      // e.g. List.Cons(...)
      case nameTok ~ Some(_ ~ qualTok) ~ Some(_ ~ args ~ rpar) =>
        CaseClassPattern(QualifiedName(Some(nameTok.name), qualTok.name), args.toList)
          .setPosWithEnd(nameTok.position, rpar.endPosition)
      // e.g. List.Cons -> returns an error bcs it lacks parenthesis and args
      case _ ~ Some(_) ~ None =>
        throw new AmycFatalError("Expected argument list after qualified constructor name")
      // module not specified -> e.g. Cons(...)
      case nameTok ~ None ~ Some(_ ~ args ~ rpar) =>
        CaseClassPattern(QualifiedName(None, nameTok.name), args.toList)
          .setPosWithEnd(nameTok.position, rpar.endPosition)
      // just an identifier e.g. x
      case nameTok ~ None ~ None =>
        IdPattern(nameTok.name).setPosWithEnd(nameTok.position, nameTok.endPosition)
    }
  
  lazy val parenThing: Syntax[Expr] =
    (delimiter("(") ~ (
      delimiter(")").map { rpar => Left(rpar) } |
      (expr ~ delimiter(")")).map { case e ~ rpar => Right((e, rpar)) }
    )).map {
      case lpar ~ res =>
        res match
          case Left(rpar) =>
            UnitLiteral().setPosWithEnd(lpar.position, rpar.endPosition)
          case Right((e, rpar)) =>
            e.setPosWithEnd(lpar.position, rpar.endPosition)
    }

  lazy val errorExpr: Syntax[Expr] =
    (kw("error") ~ "(" ~ expr ~ ")").map {
      case kw ~ _ ~ msg ~ rpar =>
        Error(msg).setPosWithEnd(kw.position, rpar.endPosition)
    }

  lazy val atomExpr: Syntax[Expr] =
    literal.up[Expr] |
    variableOrCall |
    errorExpr |
    parenThing

  lazy val simpleExpr: Syntax[Expr] = recursive {
    (op("-") ~ atomExpr).map { case tk ~ e => Neg(e).setPosWithEnd(tk.position, e.endPosition) } |
    (op("!") ~ atomExpr).map { case tk ~ e => Not(e).setPosWithEnd(tk.position, e.endPosition) } |
    atomExpr
  }

  lazy val variableOrCall: Syntax[Expr] =
    // LL(1) version: factor the Identifier prefix, then decide based on next token.
    // Supports: x, f(...), M.f(...). Rejects: x.y (without an argument list).
    (identifierToken ~ opt("." ~ identifierToken) ~ opt("(" ~ repsep(expr, ",") ~ ")")).map {
      case firstTok ~ maybeDotName ~ maybeArgs =>
        val qname = maybeDotName match
          case Some(_ ~ nameTok) => QualifiedName(Some(firstTok.name), nameTok.name)
          case None              => QualifiedName(None, firstTok.name)

        maybeArgs match
          case Some(_ ~ args ~ rpar) =>
            Call(qname, args.toList).setPosWithEnd(firstTok.position, rpar.endPosition)
          case None =>
            qname.module match
              case Some(mod) =>
                throw new AmycFatalError(s"Qualified name '${mod}.${qname.name}' must be called with an argument list")
              case None =>
                Variable(firstTok.name).setPosWithEnd(firstTok.position, firstTok.endPosition)
    }
    
  // Ensures the grammar is in LL(1)
  lazy val checkLL1: Boolean = {
    if (program.isLL1) {
      true
    } else {
      // Set `showTrails` to true to make Scallion generate some counterexamples for you.
      // Depending on your grammar, this may be very slow.
      val showTrails = false
      debug(program, showTrails)
      false
    }
  }

  override def run(ctx: Context)(tokens: Iterator[Token]): Program = {
    import ctx.reporter._
    if (!checkLL1) {
      ctx.reporter.fatal("Program grammar is not LL1!")
    }

    val parser = Parser(program)

    try {
      parser(tokens) match {
        case Parsed(result, rest) => result
        case UnexpectedEnd(rest) => fatal("Unexpected end of input.")
        case UnexpectedToken(token, rest) => fatal("Unexpected token: " + token + ", possible kinds: " + rest.first.map(_.toString).mkString(", "))
      }
    } catch {
      case e: AmycFatalError =>
        ctx.reporter.fatal(e.msg)
        sys.exit(1)
    }
  }
}