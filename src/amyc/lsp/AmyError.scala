package amyc.lsp

import amyc.utils.Position
import org.eclipse.lsp4j.DiagnosticSeverity

case class AmyError(message: String, position: Position, severity: DiagnosticSeverity)
