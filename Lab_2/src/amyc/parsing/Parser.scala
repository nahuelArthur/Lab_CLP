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
  lazy val program: Syntax[Program] = many1(many1(module) ~<~ eof).map(ms => Program(ms.flatten.toList).setPos(ms.head.head))

  // A module (i.e., a collection of definitions and an initializer expression)
  lazy val module: Syntax[ModuleDef] = (kw("object") ~ identifier ~ many(definition) ~ opt(expr) ~ kw("end") ~ identifier).map {
    case obj ~ id ~ defs ~ body ~ _ ~ id1 => 
      if id == id1 then 
        ModuleDef(id, defs.toList, body).setPos(obj)
      else 
        throw new AmycFatalError("Begin and end module names do not match: " + id + " and " + id1)
  }

  // An identifier.
  val identifier: Syntax[String] = accept(IdentifierKind) {
    case IdentifierToken(name) => name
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
    (kw("def") ~ identifier ~ "(" ~ parameters ~ ")" ~ ":" ~ typeTree ~ ":=" ~ expr ~ kw("end") ~ identifier).map {
      case kw ~ funcName ~ _ ~ funcParameters ~ _ ~ _ ~ returnType ~ _ ~ funcBody ~ _ ~ identAfterEnd =>
         if (funcName == identAfterEnd) then
            FunDef(funcName, funcParameters, returnType, funcBody).setPos(kw)
         else 
            throw new AmycFatalError("Begin and end func names do not match: " + funcName + " and " + identAfterEnd)
    }

  // AbstractClassDef ::= abstract class Id
  lazy val abstractClassDefinition: Syntax[ClassOrFunDef] = 
    (kw("abstract") ~ kw("class") ~ identifier).map {
      case kw ~ _ ~ id => 
        AbstractClassDef(id).setPos(kw)
    }

  // CaseClassDef ::= case class Id ( Params ) extends Id
  lazy val caseClassDefinition: Syntax[ClassOrFunDef] = 
    (kw("case") ~ kw("class") ~ identifier ~ "(" ~ parameters ~ ")" ~ kw("extends") ~ identifier).map {
      case kw ~ _ ~ id ~_ ~ parameters ~ _ ~ _ ~ parent => 
        CaseClassDef(id, parameters.map(_.tt).toList, parent).setPos(kw)
    }

  // A list of parameter definitions.
  lazy val parameters: Syntax[List[ParamDef]] = repsep(parameter, ",").map(_.toList)

  // A parameter definition, i.e., an identifier along with the expected type.
  lazy val parameter: Syntax[ParamDef] = 
   (identifier ~ ":" ~ typeTree).map {
      case identifier ~ _ ~ typeTree => ParamDef(identifier, typeTree).setPos(typeTree)
    }

  // A type expression.
  lazy val typeTree: Syntax[TypeTree] = primitiveType | identifierType

  // A built-in type (such as `Int`).
  val primitiveType: Syntax[TypeTree] = (accept(PrimTypeKind) {
    case tk@PrimTypeToken(name) => TypeTree(name match {
      case "Unit" => UnitType
      case "Boolean" => BooleanType
      case "Int" => IntType
      case "String" => StringType
      case _ => throw new AmycFatalError("Unexpected primitive type name: " + name)
    }).setPos(tk)
  } ~ opt("(" ~ literal ~ ")")).map { 
    case (prim@TypeTree(IntType)) ~ Some(_ ~ IntLiteral(32) ~ _) => prim
    case TypeTree(IntType) ~ Some(_ ~ IntLiteral(width) ~ _) => 
      throw new AmycFatalError("Int type can only be used with a width of 32 bits, found : " + width)
    case TypeTree(IntType) ~ Some(_ ~ lit ~ _) =>
      throw new AmycFatalError("Int type should have an integer width (only 32 bits is supported)")
    case TypeTree(IntType) ~ None => 
      throw new AmycFatalError("Int type should have a specific width (only 32 bits is supported)")
    case prim ~ Some(_) => 
      throw new AmycFatalError("Only Int type can have a specific width")
    case prim ~ None => prim
  }

  // A user-defined type (such as `List`).
  // TODO : ajouter setPos mais jsp vrmt comment
  lazy val identifierType: Syntax[TypeTree] = 
    // `[ Id . ]? Id`
    (identifier ~ opt("." ~ identifier)).map {
      // module name can be something like Std.String
        case moduleName ~ Some(_ ~ className) =>
          TypeTree(ClassType(QualifiedName(Some(moduleName), className)))

        // Only the class name like List 
        case name ~ None =>
          TypeTree(ClassType(QualifiedName(None, name)))
    }

  // An expression.
  lazy val expr: Syntax[Expr] = recursive {
    letExpr | nonLetExpr
  }

  lazy val errorExpr: Syntax[Expr] =
    (kw("error") ~ "(" ~ expr ~ ")").map {
      case kw ~ _ ~ msg ~ _ => Error(msg).setPos(kw)
    }

  lazy val negExpr: Syntax[Expr] =
    (op("-") ~ expr).map {
      case neg ~ expr => Neg(expr).setPos(neg) 
    }

  // val n : T1 = e1 ; e2 : T2
  lazy val letExpr: Syntax[Expr] =
    (kw("val") ~ identifier ~ ":" ~ typeTree ~ "=" ~ matchableExpr ~ ";" ~ expr).map {
      case kw ~ id ~ _ ~ tp ~ _ ~ value ~ _ ~ body =>
        Let(ParamDef(id, tp).setPos(kw), value, body).setPos(kw)
    }

  // not a let/val binding
  lazy val nonLetExpr: Syntax[Expr] =
    (matchableExpr ~ opt(";" ~ expr)).map {
      case e ~ None => e
      case e ~ Some(_ ~ e2) => Sequence(e, e2).setPos(e)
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
          case (scrut, _ ~ _ ~ cases ~ _) => Match(scrut, cases.toList).setPos(scrut)
        }
    }

  // defines what can appear before a match -> either and if then else or a binary expr
  // respects the LL1 order -> if then else before binary expr
  lazy val matchScrutinee: Syntax[Expr] = iteExpr | binOps

  // if ( cond ) then thenn else elze end if
  lazy val iteExpr: Syntax[Expr] =
    (kw("if") ~ "(" ~ expr ~ ")" ~ kw("then") ~ expr ~ kw("else") ~ expr ~ kw("end") ~ kw("if")).map {
      case kw ~ _ ~ cond ~ _ ~ _ ~ thenn ~ _ ~ elze ~ _ ~ _ =>
        Ite(cond, thenn, elze).setPos(kw)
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
    case (lhs, OperatorToken("*"),  rhs) => Times(lhs, rhs).setPos(lhs)
    case (lhs, OperatorToken("/"),  rhs) => Div(lhs, rhs).setPos(lhs)
    case (lhs, OperatorToken("%"),  rhs) => Mod(lhs, rhs).setPos(lhs)
    case (lhs, OperatorToken("+"),  rhs) => Plus(lhs, rhs).setPos(lhs)
    case (lhs, OperatorToken("-"),  rhs) => Minus(lhs, rhs).setPos(lhs)
    case (lhs, OperatorToken("++"), rhs) => Concat(lhs, rhs).setPos(lhs)
    case (lhs, OperatorToken("<"),  rhs) => LessThan(lhs, rhs).setPos(lhs)
    case (lhs, OperatorToken("<="), rhs) => LessEquals(lhs, rhs).setPos(lhs)
    case (lhs, OperatorToken("=="), rhs) => Equals(lhs, rhs).setPos(lhs)
    case (lhs, OperatorToken("&&"), rhs) => And(lhs, rhs).setPos(lhs)
    case (lhs, OperatorToken("||"), rhs) => Or(lhs, rhs).setPos(lhs)
    case _ => throw new AmycFatalError("Unknown binary operator")
  }


  // A literal expression.
  lazy val literal: Syntax[Literal[?]] =
    accept(LiteralKind) {
      case IntLitToken(value)    => IntLiteral(value)
      case BoolLitToken(value)   => BooleanLiteral(value)
      case StringLitToken(value) => StringLiteral(value)
    } 

  lazy val matchCase: Syntax[MatchCase] =
    (kw("case") ~ pattern ~ "=>" ~ expr).map {
      case kw ~ pat ~ _ ~ body => MatchCase(pat, body).setPos(kw)
    }

  // A pattern as part of a match case.
  lazy val pattern: Syntax[Pattern] = recursive {
    literalPattern | unitPattern | wildcardPattern | identOrConstructorPattern
  }

  // A literal pattern (int, bool, or string literal)
  lazy val literalPattern: Syntax[Pattern] =
    literal.map(lit => LiteralPattern(lit))

  // () as a unit literal pattern
  lazy val unitPattern: Syntax[Pattern] =
    ("(" ~ ")").map { case _ ~ _ => LiteralPattern(UnitLiteral()) }

  // _ keyword 
  lazy val wildcardPattern: Syntax[Pattern] =
    kw("_").map(_ => WildcardPattern())

  // handles any pattern starting with an identifier e.g. x, List, List.Cons ...
  lazy val identOrConstructorPattern: Syntax[Pattern] =
    (identifier ~ opt("." ~ identifier) ~ opt("(" ~ repsep(pattern, ",") ~ ")")).map {
      // e.g. List.Cons(...)
      case name ~ Some(_ ~ qualName) ~ Some(_ ~ args ~ _) =>
        CaseClassPattern(QualifiedName(Some(name), qualName), args.toList)
      // e.g. List.Cons -> returns an error bcs it lacks parenthesis and args
      case _ ~ Some(_) ~ None =>
        throw new AmycFatalError("Expected argument list after qualified constructor name")
      // module not specified -> e.g. Cons(...)
      case name ~ None ~ Some(_ ~ args ~ _) =>
        CaseClassPattern(QualifiedName(None, name), args.toList)
      // just an identifier e.g. x
      case name ~ None ~ None =>
        IdPattern(name)
    }
  
  lazy val parenThing: Syntax[Expr] =
  (delimiter("(") ~ (
     delimiter(")").map(_ => UnitLiteral()) |
     (expr ~ delimiter(")")).map { case e ~ _ => e }
  )).map { case lpar ~ e => e.setPos(lpar) }

  lazy val atomExpr: Syntax[Expr] =
    literal.up[Expr] |
    variableOrCall |
    errorExpr |
    parenThing

  lazy val simpleExpr: Syntax[Expr] = recursive {
    (op("-") ~ atomExpr).map { case tk ~ e => Neg(e).setPos(tk) } |
    (op("!") ~ atomExpr).map { case tk ~ e => Not(e).setPos(tk) } |
    atomExpr
  }

  lazy val variableOrCall: Syntax[Expr] =
    // LL(1) version: factor the Identifier prefix, then decide based on next token.
    // Supports: x, f(...), M.f(...). Rejects: x.y (without an argument list).
    (identifier ~ opt("." ~ identifier) ~ opt("(" ~ repsep(expr, ",") ~ ")")).map {
      case first ~ maybeDotName ~ maybeArgs =>
        val qname = maybeDotName match
          case Some(_ ~ name) => QualifiedName(Some(first), name)
          case None           => QualifiedName(None, first)

        maybeArgs match
          case Some(_ ~ args ~ _) => Call(qname, args.toList)
          case None =>
            qname.module match
              case Some(mod) =>
                throw new AmycFatalError(s"Qualified name '${mod}.${qname.name}' must be called with an argument list")
              case None =>
                Variable(first)
    }

  // lazy val variableOrCall: Syntax[Expr] =
  //   (identifier ~ opt("(" ~ repsep(expr, ",") ~ ")")).map {
  //     case name ~ Some(_ ~ args ~ _) => Call(QualifiedName(None, name), args.toList)
  //     case name ~ None               => Variable(name)
  //   }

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