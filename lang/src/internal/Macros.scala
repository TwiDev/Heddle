package heddle

object Macros:
  inline def lift(inline function: Any): Lifted = ${ LiftMacro.lift('function) }

  inline def name: String = ${ LiftMacro.enclosingName }

  inline def source(inline expression: Any): String = ${ sourceImpl('expression) }

  inline def place(inline expression: Any): Place = ${ placeImpl('expression) }

  private def sourceImpl(expression: Expr[Any])(using Quotes): Expr[String] =
    import quotes.reflect.*
    val lines = expression.asTerm.underlyingArgument.pos.sourceCode.fold(Vector.empty)(_.linesIterator.toVector)
    if lines.size == 1 then Expr(lines.head) else LiftMacro.enclosingName

  private def placeImpl(expression: Expr[Any])(using Quotes): Expr[Place] =
    import quotes.reflect.*
    val position = expression.asTerm.underlyingArgument.pos
    '{ Place(${ Expr(position.sourceFile.name) }, ${ Expr(position.startLine + 1) }) }
