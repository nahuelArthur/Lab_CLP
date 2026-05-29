package amyc.lsp

import amyc.analyzer.SymbolTable
import amyc.ast.Identifier
import amyc.ast.SymbolicTreeModule._
import amyc.utils.{Positioned, SourcePosition}
import org.eclipse.lsp4j.{DocumentSymbol, Position, Range, SymbolKind}
import scala.jdk.CollectionConverters.*

class SymbolIndex {

  // ── Types concrets Amy ────────────────────────────────────────────────────
  // On réutilise directement le trait Type de SymbolicTreeModule
  // (IntType, BooleanType, StringType, UnitType, ClassType)

  // ── Entrée d'index ────────────────────────────────────────────────────────
  /**
   * @param range     Portée LSP du site d'*utilisation* (hover, references)
   * @param symbol    Identifiant unique Amy
   * @param tpe       Type Amy résolu
   * @param definedAt Position source de la *déclaration* (go-to-definition)
   */
  case class IndexEntry(
    range    : Range,
    symbol   : Identifier,
    tpe      : Type,
    definedAt: SourcePosition          // toujours une vraie position
  )

  private case class BindingInfo(tpe: Type, definedAt: SourcePosition)

  // ── Stockage ──────────────────────────────────────────────────────────────
  private var entries: Map[String, List[IndexEntry]] = Map.empty
  private var docSymbols: Map[String, List[DocumentSymbol]] = Map.empty

  // ── API publique ──────────────────────────────────────────────────────────

  def rebuild(uri: String, symTable: SymbolTable, ast: Program): Unit = {
    entries = entries.updated(uri, collectProgram(ast, symTable))
    docSymbols = docSymbols.updated(uri, collectDocumentSymbols(ast))
  }

  def lookup(uri: String, pos: Position): Option[IndexEntry] =
    entries
      .getOrElse(uri, Nil)
      .filter(e => contains(e.range, pos))
      .sortBy(e => rangeSize(e.range))
      .headOption

  def references(uri: String, sym: Identifier): List[IndexEntry] =
    entries.getOrElse(uri, Nil).filter(_.symbol eq sym)

  def references(sym: Identifier): List[IndexEntry] =
    entries.valuesIterator.flatten.filter(_.symbol eq sym).toList

  def definitions(uri: String): List[IndexEntry] =
    entries.getOrElse(uri, Nil).filter { e =>
      val s = e.range.getStart
      // Garde seulement les entrées dont le site EST la définition
      e.definedAt.line - 1 == s.getLine &&
      e.definedAt.col  - 1 == s.getCharacter
    }

  def documentSymbols(uri: String): List[DocumentSymbol] =
    docSymbols.getOrElse(uri, Nil)

  // ── Traversée de l'AST ────────────────────────────────────────────────────

  private def collectProgram(p: Program, st: SymbolTable): List[IndexEntry] =
    {
      val globalDefs = collectGlobalDefinitions(p)
      p.modules.flatMap(collectModule(_, st, globalDefs))
    }


  private def collectDocumentSymbols(p: Program): List[DocumentSymbol] =
    p.modules.map { mod =>
      val modSymbol = new DocumentSymbol()
      modSymbol.setName(mod.name.toString)
      modSymbol.setKind(SymbolKind.Module)
      modSymbol.setRange(mod.toLSPRange)
      modSymbol.setSelectionRange(mod.toLSPRange)
      val children = mod.defs.map(documentSymbolForDef)
      modSymbol.setChildren(children.asJava)
      modSymbol
    }

  private def documentSymbolForDef(defn: ClassOrFunDef): DocumentSymbol = defn match {
    case fd: FunDef =>
      val sym = new DocumentSymbol()
      sym.setName(fd.name.toString)
      sym.setKind(SymbolKind.Function)
      sym.setRange(fd.toLSPRange)
      sym.setSelectionRange(fd.toLSPRange)
      val params = fd.params.map { p =>
        val ps = new DocumentSymbol()
        ps.setName(p.name.toString)
        ps.setKind(SymbolKind.Variable)
        ps.setRange(p.toLSPRange)
        ps.setSelectionRange(p.toLSPRange)
        ps
      }
      sym.setChildren(params.asJava)
      sym

    case cd: CaseClassDef =>
      val sym = new DocumentSymbol()
      sym.setName(cd.name.toString)
      sym.setKind(SymbolKind.Class)
      sym.setRange(cd.toLSPRange)
      sym.setSelectionRange(cd.toLSPRange)
      sym

    case ad: AbstractClassDef =>
      val sym = new DocumentSymbol()
      sym.setName(ad.name.toString)
      sym.setKind(SymbolKind.Class)
      sym.setRange(ad.toLSPRange)
      sym.setSelectionRange(ad.toLSPRange)
      sym
  }

  private def collectGlobalDefinitions(p: Program): Map[Identifier, SourcePosition] =
    p.modules.flatMap { mod =>
      mod.defs.collect {
        case fd: FunDef       => fd.name -> sourcePositionOf(fd)
        case cd: CaseClassDef => cd.name -> sourcePositionOf(cd)
        case ad: AbstractClassDef => ad.name -> sourcePositionOf(ad)
      }
    }.toMap

  private def collectModule(mod: ModuleDef,
                            st: SymbolTable,
                            globalDefs: Map[Identifier, SourcePosition]): List[IndexEntry] =
    mod.defs.flatMap {
      case fd: FunDef          => collectFunDef(fd, st, globalDefs)
      case cd: CaseClassDef    => collectCaseClassDef(cd, st, globalDefs)
      case _: AbstractClassDef => Nil   // pas de corps à indexer
    } ++ mod.optExpr.toList.flatMap(collectExpr(_, st, globalDefs, localBindings = Map.empty))

  // ── Définitions de fonctions ──────────────────────────────────────────────

  private def collectFunDef(fd: FunDef,
                            st: SymbolTable,
                            globalDefs: Map[Identifier, SourcePosition]): List[IndexEntry] = {
    // 1. L'identifiant de la fonction elle-même
    val funEntry = st.getFunction(fd.name).map { sig =>
      entryFromPositioned(fd, fd.name, sig.retType, sourcePositionOf(fd))
    }
    // 2. Les paramètres (types connus via FunSig.argTypes)
    val paramSig = st.getFunction(fd.name)
    val paramEntries = fd.params.zip(paramSig.map(_.argTypes).getOrElse(Nil)).map {
      case (p, tpe) => entryFromPositioned(p, p.name, tpe, sourcePositionOf(p))
    }
    val paramTypeEntries = fd.params.flatMap(p => collectTypeTree(p.tt, globalDefs))
    val retTypeEntries = collectTypeTree(fd.retType, globalDefs)
    // 3. Table de bindings locaux : nom du param → type + position de définition.
    val localBindings: Map[Identifier, BindingInfo] =
      fd.params.zip(paramSig.map(_.argTypes).getOrElse(Nil))
               .map { case (p, t) => p.name -> BindingInfo(t, sourcePositionOf(p)) }.toMap

    funEntry.toList ++ paramEntries ++ paramTypeEntries ++ retTypeEntries ++
      collectExpr(fd.body, st, globalDefs, localBindings)
  }

  // ── Définitions de case class ─────────────────────────────────────────────

  private def collectCaseClassDef(cd: CaseClassDef,
                                  st: SymbolTable,
                                  globalDefs: Map[Identifier, SourcePosition]): List[IndexEntry] =
    st.getConstructor(cd.name).toList.map { sig =>
      entryFromPositioned(cd, cd.name, sig.retType, sourcePositionOf(cd))
    } ++ cd.fields.flatMap(collectTypeTree(_, globalDefs))

  // ── Expressions ───────────────────────────────────────────────────────────

  /**
   * @param localTypes  Map des variables locales (Let / IdPattern) → type
   *                    Pas dans la SymbolTable, on les propage manuellement.
   */
  private def collectExpr(expr: Expr,
                           st: SymbolTable,
                           globalDefs: Map[Identifier, SourcePosition],
                           localBindings: Map[Identifier, BindingInfo]): List[IndexEntry] = expr match {

    // Variable locale
    case v: Variable =>
      localBindings.get(v.name).toList.map { binding =>
        entryFromPositioned(v, v.name, binding.tpe, binding.definedAt)
      }

    // Liaison locale : on connaît le type via l'expression de valeur
    case Let(df, value, body) =>
      val valueEntries = collectExpr(value, st, globalDefs, localBindings)
      // Type inféré = type de value ; on l'approxime via la SymbolTable
      // ou on le lit sur le TypeTree si disponible
      val tpe = inferExprType(value, st, bindingTypes(localBindings))
      val binding = BindingInfo(tpe, sourcePositionOf(df))
      val dfEntry = entryFromPositioned(df, df.name, tpe, binding.definedAt)
      val typeEntries = collectTypeTree(df.tt, globalDefs)
      val extended = localBindings + (df.name -> binding)
      dfEntry :: typeEntries ++ valueEntries ++ collectExpr(body, st, globalDefs, extended)

    // Appel de fonction
    case c @ Call(sym, args) =>
      val callEntry = st.getFunction(sym).map { sig =>
        entryFromPositioned(c, sym, sig.retType, globalDefs.getOrElse(sym, sourcePositionOf(c)))
      } orElse st.getConstructor(sym).map { sig =>
        entryFromPositioned(c, sym, sig.retType, globalDefs.getOrElse(sym, sourcePositionOf(c)))
      }
      callEntry.toList ++ args.flatMap(collectExpr(_, st, globalDefs, localBindings))

    // Séquence
    case Sequence(e1, e2) =>
      collectExpr(e1, st, globalDefs, localBindings) ++ collectExpr(e2, st, globalDefs, localBindings)

    // If-then-else
    case Ite(cond, thn, els) =>
      collectExpr(cond, st, globalDefs, localBindings) ++
      collectExpr(thn,  st, globalDefs, localBindings) ++
      collectExpr(els,  st, globalDefs, localBindings)

    // Pattern matching
    case Match(scrut, cases) =>
      collectExpr(scrut, st, globalDefs, localBindings) ++
      cases.flatMap { mc =>
        val (patEntries, extended) = collectPattern(mc.pat, st, globalDefs, localBindings)
        patEntries ++ collectExpr(mc.expr, st, globalDefs, extended)
      }

    case Error(msg) => collectExpr(msg, st, globalDefs, localBindings)

    // Opérateurs binaires
    case Plus(l, r)        => both(l, r, st, globalDefs, localBindings)
    case Minus(l, r)       => both(l, r, st, globalDefs, localBindings)
    case Times(l, r)       => both(l, r, st, globalDefs, localBindings)
    case Div(l, r)         => both(l, r, st, globalDefs, localBindings)
    case Mod(l, r)         => both(l, r, st, globalDefs, localBindings)
    case LessThan(l, r)    => both(l, r, st, globalDefs, localBindings)
    case LessEquals(l, r)  => both(l, r, st, globalDefs, localBindings)
    case And(l, r)         => both(l, r, st, globalDefs, localBindings)
    case Or(l, r)          => both(l, r, st, globalDefs, localBindings)
    case Equals(l, r)      => both(l, r, st, globalDefs, localBindings)
    case Concat(l, r)      => both(l, r, st, globalDefs, localBindings)

    // Opérateurs unaires
    case Not(e)            => collectExpr(e, st, globalDefs, localBindings)
    case Neg(e)            => collectExpr(e, st, globalDefs, localBindings)

    // Littéraux — rien à indexer
    case _: Literal[_]     => Nil
  }

  // ── Patterns ──────────────────────────────────────────────────────────────

  /**
   * Retourne (entrées indexées, localTypes étendu avec les liants du pattern).
   */
  private def collectPattern(pat: Pattern,
                              st: SymbolTable,
                  globalDefs: Map[Identifier, SourcePosition],
                  localBindings: Map[Identifier, BindingInfo])
      : (List[IndexEntry], Map[Identifier, BindingInfo]) = pat match {

    case IdPattern(name) =>
      // Type inconnu statiquement ici (dépend du scrutinee) — on met UnitType
      // comme placeholder ; le type checker le connaît mais ne l'expose pas
      // directement dans l'AST. Amélioration possible : annoter les patterns.
      val binding = BindingInfo(UnitType, sourcePositionOf(pat))
      val entry = entryFromPositioned(pat, name, UnitType, binding.definedAt)
      (List(entry), localBindings + (name -> binding))

    case CaseClassPattern(constr, args) =>
      val constrEntry = st.getConstructor(constr).map { sig =>
        entryFromPositioned(pat, constr, sig.retType, globalDefs.getOrElse(constr, sourcePositionOf(pat)))
      }.toList
      // Propagation des types des champs dans les sous-patterns
      val fieldTypes = st.getConstructor(constr)
            .map(_.argTypes)
            .getOrElse(List.fill(args.length)(UnitType))
      val (subEntries, extended) =
        args.zip(fieldTypes).foldLeft((List.empty[IndexEntry], localBindings)) {
          case ((acc, lt), (subPat, _)) =>
            val (es, lt2) = collectPattern(subPat, st, globalDefs, lt)
            (acc ++ es, lt2)
        }
      (constrEntry ++ subEntries, extended)

    case LiteralPattern(_) | WildcardPattern() =>
      (Nil, localBindings)
  }

  // ── Inférence de type approximative ───────────────────────────────────────
  // Utilisée uniquement pour annoter les liaisons Let.
  // Retourne le type de retour si l'expression est un Call connu,
  // sinon le type primitif littéral, sinon UnitType comme fallback.

  private def inferExprType(expr: Expr,
                             st: SymbolTable,
                             localTypes: Map[Identifier, Type]): Type = expr match {
    case _: IntLiteral                => IntType
    case _: BooleanLiteral            => BooleanType
    case _: StringLiteral             => StringType
    case _: UnitLiteral               => UnitType
    case Variable(n)                  => localTypes.getOrElse(n, UnitType)
    case Call(sym, _)                 =>
      st.getFunction(sym).map(_.retType)
        .orElse(st.getConstructor(sym).map(_.retType))
        .getOrElse(UnitType)
    case Plus(_,_) | Minus(_,_) | Times(_,_) | Div(_,_) | Mod(_,_) => IntType
    case And(_,_)  | Or(_,_)   | Not(_)
       | LessThan(_,_) | LessEquals(_,_) | Equals(_,_)              => BooleanType
    case Concat(_,_)                  => StringType
    case Ite(_, thn, _)               => inferExprType(thn, st, localTypes)
    case Let(_, _, body)              => inferExprType(body, st, localTypes)
    case Sequence(_, e2)              => inferExprType(e2, st, localTypes)
    case _                            => UnitType
  }

  // ── Helpers ───────────────────────────────────────────────────────────────

  private def sourcePositionOf(node: Positioned): SourcePosition = node.position match {
    case sp: SourcePosition => sp
    case _                  => SourcePosition(null, 0, 0)
  }

  private def bindingTypes(bindings: Map[Identifier, BindingInfo]): Map[Identifier, Type] =
    bindings.iterator.map { case (id, binding) => id -> binding.tpe }.toMap

  private def isDefinitionEntry(entry: IndexEntry): Boolean = {
    val start = entry.range.getStart
    entry.definedAt.line - 1 == start.getLine && entry.definedAt.col - 1 == start.getCharacter
  }

  /** Crée une IndexEntry à partir d'un nœud Positioned.
   *  `definedAt` pointe vers la vraie déclaration associée à cette occurrence. */
  private def entryFromPositioned(node: amyc.utils.Positioned,
                                   sym: Identifier,
                                   tpe: Type,
                                   definedAt: SourcePosition): IndexEntry =
    IndexEntry(node.toLSPRange, sym, tpe, definedAt)

  private def collectTypeTree(tt: TypeTree,
                              globalDefs: Map[Identifier, SourcePosition]): List[IndexEntry] =
    tt.tpe match {
      case ClassType(sym) =>
        List(entryFromPositioned(tt, sym, tt.tpe, globalDefs.getOrElse(sym, sourcePositionOf(tt))))
      case _ => Nil
    }

  private def both(l: Expr, r: Expr,
                   st: SymbolTable,
                   globalDefs: Map[Identifier, SourcePosition],
                   localBindings: Map[Identifier, BindingInfo]): List[IndexEntry] =
    collectExpr(l, st, globalDefs, localBindings) ++ collectExpr(r, st, globalDefs, localBindings)

  // ── Containment LSP (inchangé) ────────────────────────────────────────────

  private def contains(range: Range, pos: Position): Boolean = {
    val line = pos.getLine
    val char = pos.getCharacter
    val s    = range.getStart
    val e    = range.getEnd
    (line > s.getLine || (line == s.getLine && char >= s.getCharacter)) &&
    (line < e.getLine  || (line == e.getLine  && char <  e.getCharacter))
  }

  private def rangeSize(range: Range): Int = {
    val start = range.getStart
    val end = range.getEnd
    val lineDelta = end.getLine - start.getLine
    val charDelta = end.getCharacter - start.getCharacter
    lineDelta * 100000 + charDelta
  }
}