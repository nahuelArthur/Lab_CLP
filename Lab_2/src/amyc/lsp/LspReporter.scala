package amyc.lsp

import amyc.utils.{AmycFatalError, NoPosition, Position, Reporter}
import scala.collection.mutable

class LspReporter extends Reporter {
  private val collected = mutable.ListBuffer[AmyError]()

  def errors: List[AmyError] = collected.toList

  override def info(msg: Any, pos: Position = NoPosition): Unit = ()

  override def warning(msg: Any, pos: Position = NoPosition): Unit = ()

  override def error(msg: Any, pos: Position = NoPosition): Unit = {
    collected += AmyError(msg.toString, pos)
  }

  override def fatal(msg: Any, pos: Position = NoPosition): Nothing = {
    collected += AmyError(msg.toString, pos)
    throw AmycFatalError(s"$pos: $msg")
  }

  override def terminateIfErrors(): Unit = ()
}
