package amyc.lsp

import amyc.ast.Identifier

class SymbolIndex {
  // Arbre d'intervalles indexé par fichier : range → (symbole, type)
  private var entries: Map[String, List[IndexEntry]] = Map.empty

  case class IndexEntry(range: org.eclipse.lsp4j.Range,
                        symbol: Identifier,
                        tpe: Type,
                        definedAt: SourcePosition)

  def rebuild(uri: String, symTable: SymbolTable, ast: TypedProgram): Unit = {
    val collected = mutable.ListBuffer[IndexEntry]()
    // Parcourt l'AST typé et enregistre chaque nœud Positioned
    ast.visit { node =>
      node match {
        case v: TypedVariable =>
          collected += IndexEntry(v.toLSPRange, v.name, v.tpe, v.definedAt)
        case c: TypedCall =>
          collected += IndexEntry(c.toLSPRange, c.fun, c.tpe, c.funDefinedAt)
        case _ => ()
      }
    }
    entries = entries.updated(uri, collected.toList)
  }

  def lookup(uri: String, pos: org.eclipse.lsp4j.Position): Option[IndexEntry] =
    entries.getOrElse(uri, Nil).find(e => contains(e.range, pos))

  private def contains(range: org.eclipse.lsp4j.Range,
                        pos: org.eclipse.lsp4j.Position): Boolean = {
    val line = pos.getLine
    val char = pos.getCharacter
    val s    = range.getStart
    val e    = range.getEnd
    (line > s.getLine || (line == s.getLine && char >= s.getCharacter)) &&
    (line < e.getLine || (line == e.getLine && char <  e.getCharacter))
  }
}

