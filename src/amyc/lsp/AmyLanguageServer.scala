package amyc.lsp
import org.eclipse.lsp4j.*
import org.eclipse.lsp4j.services.*
import java.util.concurrent.CompletableFuture

class AmyLanguageServer extends LanguageServer with LanguageClientAware {
  private var client: LanguageClient = _
  private val index  = new SymbolIndex()
  private val textDocumentService = new AmyTextDocumentService(null, index)

  override def connect(client: LanguageClient): Unit = {
    this.client = client
    textDocumentService.setClient(client)
  }

  override def getTextDocumentService = textDocumentService
  override def getWorkspaceService    = new AmyWorkspaceService() //Doesn't exist yet 

  override def initialize(params: InitializeParams): CompletableFuture[InitializeResult] = {
    val caps = new ServerCapabilities()
    caps.setTextDocumentSync(TextDocumentSyncKind.Full)
    caps.setHoverProvider(true)
    caps.setDefinitionProvider(true)
    caps.setReferencesProvider(true)
    caps.setDocumentSymbolProvider(true)
    CompletableFuture.completedFuture(new InitializeResult(caps))
  }

  override def shutdown() = CompletableFuture.completedFuture(null)
  override def exit()     = ()

  override def setTrace(params: SetTraceParams): Unit = ()
}
