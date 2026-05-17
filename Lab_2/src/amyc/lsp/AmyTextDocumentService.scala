package amyc.lsp
import org.eclipse.lsp4j.*
import org.eclipse.lsp4j.jsonrpc.messages.Either
import org.eclipse.lsp4j.services.*
import org.eclipse.lsp4j.DidOpenTextDocumentParams
import org.eclipse.lsp4j.DidChangeTextDocumentParams
import java.io.File
import java.net.URI
import org.eclipse.lsp4j.DefinitionParams
import org.eclipse.lsp4j.PublishDiagnosticsParams
import org.eclipse.lsp4j.services.LanguageClient
import java.util.concurrent.CompletableFuture
import scala.jdk.CollectionConverters.*
import java.util.{List => JList}

//AmyCompiler, AmyError dont exist yet
class AmyTextDocumentService(client: LanguageClient, index: SymbolIndex)
    extends TextDocumentService {

  override def didOpen(params: DidOpenTextDocumentParams): Unit =
    compile(params.getTextDocument.getUri, params.getTextDocument.getText)

  override def didChange(params: DidChangeTextDocumentParams): Unit =
    compile(params.getTextDocument.getUri,
            params.getContentChanges.get(0).getText)

  private def compile(uri: String, source: String): Unit = {
    val file = new File(new URI(uri))
    // Relance lexer → parser → type checker
    val result = AmyCompiler.pipeline(file, source)
    // Met à jour l'index avec le nouvel AST typé
    index.rebuild(uri, result.symbolTable, result.typedAst)
    // Publie les erreurs comme diagnostics LSP
    publishDiagnostics(uri, result.errors)
  }

  private def publishDiagnostics(uri: String, errors: List[AmyError]): Unit = {
    val diags = errors.map { err =>
      val d = new Diagnostic()
      d.setRange(toLspRange(err.position))
      d.setMessage(err.message)
      d.setSeverity(DiagnosticSeverity.Error)
      d
    }.asJava
    client.publishDiagnostics(new PublishDiagnosticsParams(uri, diags))
  }

  private def toLspRange(pos: amyc.utils.Position): Range = pos match {
    case sp: amyc.utils.SourcePosition =>
      val start = sp.toLSPStart
      val end = new Position(start.getLine, start.getCharacter + 1)
      new Range(start, end)
    case _ =>
      val z = new Position(0, 0)
      new Range(z, z)
  }



  override def hover(params: HoverParams): CompletableFuture[Hover] =
  CompletableFuture.supplyAsync { () =>
    index.lookup(params.getTextDocument.getUri, params.getPosition) match {
      case Some(entry) =>
        val content = new MarkupContent("markdown", s"**${entry.symbol}** : `${entry.tpe}`")
        new Hover(content, entry.range)
      case None => null
    }
  }

  override def definition(params: DefinitionParams)
      : CompletableFuture[Either[JList[? <: Location], JList[? <: LocationLink]]] =
    CompletableFuture.supplyAsync { () =>
      index.lookup(params.getTextDocument.getUri, params.getPosition) match {
        case Some(entry) =>
          val loc = new Location(
            entry.definedAt.file.toURI.toString,
            entry.definedAt.toLSPRange(entry.definedAt.copy(col = entry.definedAt.col + 1))
          )
          Either.forLeft(JList.of(loc))
        case None => Either.forLeft(JList.of())
      }
    }

  override def didClose(params: DidCloseTextDocumentParams): Unit = ()

  override def didSave(params: DidSaveTextDocumentParams): Unit = ()
}



