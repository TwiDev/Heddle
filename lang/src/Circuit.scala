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
) extends Observed[I,O]:
  /** Circuit state from one cycle to the next. */
  type State

  /** Number of cycles between an input and the output it produces **/
  type Latency <: Int

  def initial: State
  def step(state: State, in: I): (State, O)

  private[heddle] def latency: Int

  override def toString: String =
    s"$name: ${inputWire.shape.width} bits in, ${outputWire.shape.width} bits out, ${stateWire.width} bits of state"

object Circuit:
  // Logic Combinational circuit
  type Stateful[I, St, O] = Circuit[I, O] { type State = St; type Latency = 0 }
  
  type Pure[I, O] = Stateful[I, Unit, O]
  
  inline def pure[I,O](inline f: I >= O)(using input: Wire[I], output: Wire[O]): Pure[I,O]

  /**
    * Circuit implementation
    */

  // A circuit written as one function.
  private final class Basic[I, St, O](
    name: String,
    val initial: St,
    function: (St, I) => (St, O),
    private[heddle] val latency: Int
  )(using input: Wire[I], state: Wire[St], output: Wire[O]) extends Circuit[I, O](name, input, output):

    type State = St

    private[heddle] def stateWire: Wire[St] = state

    def step(state: St, in: I): (St, O) = function(state, in)

  // Two circuit connected together
  private abstract class Composite[I,O,L <: Int](
    name: String,
    val first: Circuit[?, ?],
    val second: Circuit[?, ?],
    input: Wire[I],
    output: Wire[O]
  ) extends Circuit[I, O](name, input, output):

    type State   = (first.State, second.State)
    type Latency = L

    def initial: State = (first.initial, second.initial)
