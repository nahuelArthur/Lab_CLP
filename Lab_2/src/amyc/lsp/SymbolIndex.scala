package amyc.lsp

import amyc.analyzer.SymbolTable
import amyc.ast.Identifier
import amyc.utils.SourcePosition

class SymbolIndex {
  type TypedProgram = Any
  type Type = Any

  // Arbre d'intervalles indexé par fichier : range → (symbole, type)
  private var entries: Map[String, List[IndexEntry]] = Map.empty

  case class IndexEntry(range: org.eclipse.lsp4j.Range,
                        symbol: Identifier,
                        tpe: Type,
                        definedAt: SourcePosition)

  def rebuild(uri: String, symTable: SymbolTable, ast: TypedProgram): Unit = {
    entries = entries.updated(uri, Nil)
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

