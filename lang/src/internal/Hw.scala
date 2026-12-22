package heddle.internal

import heddle.Shape

sealed trait Hw

object Hw:
  /** A `U`, an `S` or a Boolean. */
  final case class Num(id: Int, width: Int, signed: Boolean) extends Hw

  final case class Group(items: Vector[Hw]) extends Hw

  final case class Choice(tag: Num, payloads: Vector[Option[Group]]) extends Hw

  final case class Table(id: Int, depth: Int, element: Shape) extends Hw

/** Code generated from a Scala function: given the arguments as nodes, it adds the nodes of the body and
  * returns the result.
  */
trait Lifted:
  def apply(elaborator: Elaborator, arguments: Vector[Hw]): Hw
