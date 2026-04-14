package amyc
package analyzer

import amyc.utils._
import amyc.ast.SymbolicTreeModule._
import amyc.ast.Identifier
import amyc.parsing.Parser.matchCase

// The type checker for Amy
// Takes a symbolic program and rejects it if it does not follow the Amy typing rules.
object TypeChecker extends Pipeline[(Program, SymbolTable), (Program, SymbolTable)] {

  def run(ctx: Context)(v: (Program, SymbolTable)): (Program, SymbolTable) = {
    import ctx.reporter._

    val (program, table) = v

    case class Constraint(found: Type, expected: Type, pos: Position)

    // Represents a type variable.
    // It extends Type, but it is meant only for internal type checker use,
    //  since no Amy value can have such type.
    case class TypeVariable private (id: Int) extends Type
    object TypeVariable {
      private val c = new UniqueCounter[Unit]
      def fresh(): TypeVariable = TypeVariable(c.next(()))
    }

    // Generates typing constraints for an expression `e` with a given expected type.
    // The environment `env` contains all currently available bindings (you will have to
    //  extend these, e.g., to account for local variables).
    // Returns a list of constraints among types. These will later be solved via unification.
    def genConstraints(e: Expr, expected: Type)(implicit env: Map[Identifier, Type]): List[Constraint] = {
      
      // This helper returns a list of a single constraint recording the type
      //  that we found (or generated) for the current expression `e`
      def topLevelConstraint(found: Type): List[Constraint] =
        List(Constraint(found, expected, e.position))


      /**
       * Generates typing constraints for a binary expression. Both operands are constrained to share the same type,
       * which must match the expected operand type `leftRightType`. Includes constraints from sub-expressions and the global context.
       */
      def helperSimpleExp(lhs: Expr, rhs: Expr, globalExprType: Type, leftRightType: Type): List[Constraint] =
        val st = TypeVariable.fresh()
        val constLeft = genConstraints(lhs, st)
        val constRight = genConstraints(rhs, st)
        
        topLevelConstraint(globalExprType) ++ List(Constraint(st, leftRightType, lhs.position)) ++ constLeft ++ constRight
      
      e match {
        case IntLiteral(_) =>
          topLevelConstraint(IntType)

        case BooleanLiteral(_) => 
          topLevelConstraint(BooleanType)
        
        case UnitLiteral() => 
          topLevelConstraint(UnitType)
        
        case StringLiteral(_) => 
          topLevelConstraint(StringType)
          
        case Variable(name) => 
          topLevelConstraint(env.apply(name))

        case Plus(lhs, rhs) => 
          helperSimpleExp(lhs, rhs, IntType, IntType)

        case Minus(lhs, rhs) =>
          helperSimpleExp(lhs, rhs, IntType, IntType)

        case Times(lhs, rhs) => 
          helperSimpleExp(lhs, rhs, IntType, IntType)

        case Div(lhs, rhs) => 
          helperSimpleExp(lhs, rhs, IntType, IntType)

        case Mod(lhs, rhs) => 
          helperSimpleExp(lhs, rhs, IntType, IntType)

        case And(lhs, rhs) => 
          helperSimpleExp(lhs, rhs, BooleanType, BooleanType)

        case Or(lhs, rhs) => 
          helperSimpleExp(lhs, rhs, BooleanType, BooleanType)

        case LessThan(lhs, rhs) => 
          helperSimpleExp(lhs, rhs, BooleanType, IntType)
        
        case LessEquals(lhs, rhs) => 
          helperSimpleExp(lhs, rhs, BooleanType, IntType)

        case Equals(lhs, rhs) =>
          val st = TypeVariable.fresh()
          val const1 = genConstraints(lhs, st)
          val const2 = genConstraints(rhs, st)
          
          topLevelConstraint(BooleanType) ++ const1 ++ const2
          
        case Concat(lhs, rhs) =>
          helperSimpleExp(lhs, rhs, StringType, StringType)

        case Not(e) => 
          val st = TypeVariable.fresh()
          val constExpr = genConstraints(e, st)

          topLevelConstraint(BooleanType) 
            ++ List(Constraint(st, BooleanType, e.position)) 
            ++ constExpr


        case Neg(e) =>
          val st = TypeVariable.fresh()
          val constExpr = genConstraints(e, st)

          topLevelConstraint(IntType) ++ List(Constraint(st, IntType, e.position)) ++ constExpr

        
        case Call(qname, args) => 
          // can be either a function or a constructor call
          val (argTypes, retType) = table.getFunction(qname) match
            // case known function                                          
            case Some(funcSig) => (funcSig.argTypes, funcSig.retType)
            // case unknown function (probably constructor)                                 
            case None => table.getConstructor(qname) match
              // case constructor                                                  
              case Some(constrSig) => (constrSig.argTypes, constrSig.retType)    
              // case unknown call                           
              case None => fatal(s"Unknown function or constructor: $qname", e.position)
                                                                                                          
          var argConstraints: List[Constraint] = Nil                                                        
          for i <- args.indices do
            argConstraints = argConstraints ++ genConstraints(args(i), argTypes(i))                         
                        
          topLevelConstraint(retType) ++ argConstraints


        case Let(df, value, body) => 
          val stVariable = TypeVariable.fresh()
          val valueConstraints = genConstraints(value, stVariable)
          val newEnv = env + (df.name -> stVariable)

          val bodyConstraints = genConstraints(body, expected)(using newEnv)

          List(Constraint(stVariable, df.tt.tpe, df.position)) 
            ++ valueConstraints 
            ++ bodyConstraints

          
        
        case Ite(cond, thenn, elze) =>
          val stCond = TypeVariable.fresh()
          val stResulst = TypeVariable.fresh()

          val constCond = genConstraints(cond, stCond)
          val constThenn = genConstraints(thenn, stResulst)
          val constElze = genConstraints(elze, stResulst)

          topLevelConstraint(stResulst) 
            ++ List(Constraint(stCond, BooleanType, cond.position)) 
            ++ constCond ++ constThenn ++ constElze


        case Sequence(e1, e2) => 
          val stExpr1 = TypeVariable.fresh()
          val stExpr2 = TypeVariable.fresh()
          val const1 = genConstraints(e1 , stExpr1)
          val const2 = genConstraints(e2, stExpr2)

          topLevelConstraint(stExpr2) ++ const1 ++ const2


        case Error(msg) => 
          val stError = TypeVariable.fresh()
          val stMsg = TypeVariable.fresh()
          val constMsg = genConstraints(msg, stMsg)

          topLevelConstraint(stError) 
            ++ List(Constraint(stMsg, StringType, msg.position)) 
            ++ constMsg


        case Match(scrut, cases) =>
          // Returns additional constraints from within the pattern with all bindings
          // from identifiers to types for names bound in the pattern.
          // (This is analogous to `transformPattern` in NameAnalyzer.)
          def patternBindings(pat: Pattern, expected: Type): (List[Constraint], Map[Identifier, Type]) = {
            pat match
              // _
              case WildcardPattern() =>
                (Nil, Map.empty)
              // x
              case IdPattern(name) => 
                val t = TypeVariable.fresh()
                (List(Constraint(expected, t, pat.position)), Map(name -> t))
              // 42, true, "abc"
              case LiteralPattern(lit) =>
                var litType : Type = UnitType
                lit match
                  case IntLiteral(value) => 
                    litType = IntType
                  case BooleanLiteral(value) => 
                    litType = BooleanType
                  case StringLiteral(value) =>
                    litType = StringType
                  case UnitLiteral() =>
                    litType = UnitType
                 
                (List(Constraint(expected, litType, pat.position)), Map.empty)

              // C(arg1, arg2)
              case CaseClassPattern(constr, args) =>
                val sig = table.getConstructor(constr).getOrElse{                                                 
                  fatal(s"Unknown constructor: $constr", pat.position)                                            
                }   

                // Contain all constraints with the initial one that the scrutinee must have the constructor's parent type
                var allConstraints: List[Constraint] = List(Constraint(expected, sig.retType, pat.position))
                var allBindings: Map[Identifier, Type] = Map.empty                                                
                                                                                                      
                for i <- args.indices do
                  val (patCons, patBindings) = patternBindings(args(i), sig.argTypes(i))                          
                  allConstraints = allConstraints ++ patCons                                                      
                  allBindings = allBindings ++ patBindings
                                                                                                                  
                (allConstraints, allBindings)              
          }

          def handleCase(cse: MatchCase, scrutExpected: Type): List[Constraint] = {
            val (patConstraints, moreEnv) = patternBindings(cse.pat, scrutExpected)
            val newEnv = env ++ moreEnv

            val bodyConstraints = genConstraints(cse.expr, expected)(using newEnv)

            patConstraints ++ bodyConstraints
          }

          val st = TypeVariable.fresh()
          genConstraints(scrut, st) ++
          cases.flatMap(cse => handleCase(cse, st))
        
      }
    }

    // Given a list of constraints `constraints`, replace every occurence of type variable
    //  with id `from` by type `to`.
    def subst_*(constraints: List[Constraint], from: Int, to: Type): List[Constraint] = {
      constraints map { case Constraint(found, expected, pos) =>
        Constraint(subst(found, from, to), subst(expected, from, to), pos)
      }
    }

    // Do a single substitution.
    def subst(tpe: Type, from: Int, to: Type): Type = {
      tpe match {
        case TypeVariable(`from`) => to
        case other => other
      }
    }

    // Solve the given set of typing constraints and report errors
    //  using `ctx.reporter.error` if they are not satisfiable.
    // We consider a set of constraints to be satisfiable exactly if they unify.
    def solveConstraints(constraints: List[Constraint]): Unit = {
      constraints match {
        case Nil => ()
        case Constraint(found, expected, pos) :: more =>
          // If "constraint" already respected 
          if (found == expected) 
            solveConstraints(more)

          else (found, expected) match 
            // Case (unknown Type, basic Type), e.g (typeVariable, Int). Or (unknown Type, Unknown Type)
            case (TypeVariable(id), tpe) =>
              // Update the rest of the list according to the current constraint
              val newConstraints = subst_*(more, id, tpe)
              solveConstraints(newConstraints)

            // Case (basic Type, unknown Type), e.g (Int, typeVariable)
            case (basicType, TypeVariable(id)) =>
              // Update the rest of the list according to the current constraint
              val newConstraints = subst_*(more, id, basicType)
              solveConstraints(newConstraints)

            // (basicType1, basicType2) and basicType1 != basicType2
            case _ =>
              ctx.reporter.error(s"Cannot unify $found with $expected", pos)
          
      }
    }

    // Putting it all together to type-check each module's functions and main expression.
    program.modules.foreach { mod =>
      mod.defs.collect { case FunDef(_, params, retType, body) =>
        val env = params.map{ case ParamDef(name, tt) => name -> tt.tpe }.toMap
        solveConstraints(genConstraints(body, retType.tpe)(env))
      }

      val tv = TypeVariable.fresh()
      mod.optExpr.foreach(e => solveConstraints(genConstraints(e, tv)(Map())))
    }

    v

  }
}
