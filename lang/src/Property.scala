package heddle

import heddle.core.{Flatten, Netlist, NetlistBuilder, Position, Sort}
import heddle.internal.{Elaborator, Hw, Layout, Lifted, Macros}
import scala.annotation.tailrec

final case class Step[I, State, O](in: I, state: State, out: O, next: State)

final class Predicate[-T](val source: String, val position: Position, val holds: T => Boolean, private[heddle] val lifted: Lifted)

final class Predicate[-T](
  val source: String, 
  val position: Position, 
  val holds: T => Boolean, 
  private[heddle] val lifted: Lifted
)

trait Observed[I, O]:
  type State

  private[heddle] def circuit: Circuit.Stateful[I, State, O]
  private[heddle] def conditions: Vector[Predicate[Step[I, State, O]]]

/** A claim about a circuit, ready to be proven.
  *
  * @param monitor
  *   a netlist without instances that runs the circuit and watches it. For a safety property, each of its
  *   claims must hold on every cycle. Its assumptions restrict the runs to consider.
  * @param replay
  *   runs the original Scala functions on some inputs and reports whether the claim really fails. This is how
  *   a counterexample found on the netlist is confirmed.
  */
final class Property private[heddle] (
    val description: String,
    private[heddle] val subject: Netlist,
    private[heddle] val monitor: Netlist,
    private[heddle] val goal: Property.Goal,
    private[heddle] val replay: (Vector[Vector[BigInt]], Option[Int]) => Option[Trace]
):
  override def toString: String = description

object Property:
  private[heddle] enum Goal:
    /** Every promise made by the circuit, at any depth, holds on every cycle. */
    case Promises

    /** Every claim of the monitor holds on every cycle. As for `Promises`, its outputs are facts that help the proof. */
    case Claims

    /** As for `Claims`, every claim of the monitor holds on every cycle. Besides, output 0 tells whether some trigger is still waiting at the end of the cycle; it must
      * not stay 1 for ever while each of the other outputs keeps coming back to 1.
      */
    case Answer