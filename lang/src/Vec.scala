package heddle

final class Vec[N <: Int, +T] private (private[heddle] val items: Vector[T]):
  def length: Int = items.size

  def apply[W <: Int](index: U[W])(using IndexFit[W, N]): T = items(index.value.toInt)

  @targetName("applyConstant")
  def apply[I <: Int & Singleton](position: I)(using PositionExists[I, N]): T = items(position)

  /** The value at a position known when the circuit is built, such as the counter of `Vec.tabulate`. */
  def at(position: Int): T =
    require(items.isDefinedAt(position), s"position $position does not exist in a Vec of $length elements")
    items(position)

  override def equals(that: Any): Boolean = that match
    case that: Vec[?, ?] => items == that.items
    case _               => false
  override def hashCode: Int    = items.hashCode
  override def toString: String = items.mkString("Vec(", ", ", ")")


object Vec:
  def fill[N <: Int](using length: ValueOf[N])[T](value: T): Vec[N, T] =
    unchecked(Vector.fill(length.value)(value))

  private[heddle] def unchecked[N <: Int, T](items: Vector[T]): Vec[N, T] = new Vec[N, T](items)