package amyc
package parsing

import scala.language.implicitConversions

import amyc.ast.NominalTreeModule._
import amyc.utils._
import Tokens._
import TokenKinds._

import scallion._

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
    (opt(identifier ~ ".") ~ identifier).map {
      // module name can be something like Std.String
        case Some(moduleName ~ _) ~ className =>
          val qualifiedName = QualifiedName(Some(moduleName), className)
          TypeTree(ClassType(qualifiedName))

        // Only the class name like List 
        case None ~ className =>
          val qualifiedName = QualifiedName(None, className)
          TypeTree(ClassType(qualifiedName))
    }

  // An expression.
  // HINT: You can use `operators` to take care of associativity and precedence
  lazy val expr: Syntax[Expr] = recursive { 
      val binOps = operators(simpleExpr)(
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

      // handle the ";" case 
      (binOps ~ opt(op(";") ~ expr)).map {
        // the case where there is only one expression (e.g. "1 + 2")
        case e ~ None          => e
        // the case where there are two expressions separated by a ";" (e.g. "1 + 2 ; 3 * 4")
        case e1 ~ Some(_ ~ e2) => Sequence(e1, e2).setPos(e1)
      }
  }

  // A literal expression.
  lazy val literal: Syntax[Literal[?]] =
    accept(LiteralKind) {
      case IntLitToken(value)    => IntLiteral(value)
      case BoolLitToken(value)   => BooleanLiteral(value)
      case StringLitToken(value) => StringLiteral(value)
    } 

  // A pattern as part of a mach case.
  lazy val pattern: Syntax[Pattern] = recursive { 
    literalPattern | wildPattern | 
    (identifier ~ opt("(" ~ repsep(pattern, ",") ~ ")")).map {
      case name ~ Some(_ ~ args ~ _) => CaseClassPattern(QualifiedName(None, name), args.toList)
      case name ~ None               => IdPattern(name)
    } | identifier.map(IdPattern.apply)
  }


  lazy val literalPattern: Syntax[Pattern] = 
    literal.map(LiteralPattern(_))

  lazy val wildPattern: Syntax[Pattern] = 
    accept(IdentifierKind) {
      case IdentifierToken("_") => WildcardPattern()
    }

  // HINT: It is useful to have a restricted set of expressions that don't include any more operators on the outer level.
  lazy val simpleExpr: Syntax[Expr] = 
    literal.up[Expr] | variableOrCall | 
    (delimiter("(") ~ expr ~ delimiter(")")).map {
      case _ ~ e ~ _ => e
    }

  lazy val variableOrCall: Syntax[Expr] =
    (identifier ~ opt("(" ~ repsep(expr, ",") ~ ")")).map {
      case name ~ Some(_ ~ args ~ _) => Call(QualifiedName(None, name), args.toList)
      case name ~ None               => Variable(name)
    }


  // TODO: Other definitions.
  //       Feel free to decompose the rules in whatever way convenient.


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