package heddle

/** A synchronous circuit that takes an `I` and gives an `O` on every clock cycle.
  *
  * A circuit is a pure Scala function from a state and an input to the next state and an output. The same
  * function is used twice: called directly, it simulates the circuit; read by the compiler, it becomes the
  * [[netlist]] on which everything else works.
  *
  * {{{
  * val counter = Circuit.fold(U[4](0)): (count, tick: Boolean) =>
  *   if tick then (count + 1).wrap else count
  * }}}
  */
sealed abstract class Circuit[I,O](
  val name: String,
  private[heddle] val inputWire: Wire[I],
  private[heddle] val outputWire: Wire[O]
)
