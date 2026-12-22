package heddle

import scala.annotation.publicInBinary

/** An unsigned number of `W` bits, from 0 to 2^W - 1.
  *
  * Arithmetic is exact: the result type is always wide enough, so nothing overflows silently. To come back
  * to fewer bits, choose one of
  *
  *   - `fit`: the value always fits; the prover must show it,
  *   - `clamp`: too large values become the largest one,
  *   - `wrap`: the top bits are dropped.
  */
final class U[W <: Int] private (val value: BigInt):
  
  def +[V <: Int](that: U[V]): U[Max[W, V] + 1] = U.unchecked(value + that.value)

  @targetName("addSigned")
  def +[V <: Int](that: S[V]): S[Max[W + 1, V] + 1] = S.unchecked(value + that.value)
  @targetName("addConstant")
  inline def +[N <: Int & Singleton](@unused inline that: N): U[Max[W, UnsignedWidth[N]] + 1] = plus(U.constant[N])

  def -[V <: Int](that: U[V]): S[Max[W, V] + 1] = S.unchecked(value - that.value)
  @targetName("subtractSigned")
  def -[V <: Int](that: S[V]): S[Max[W + 1, V] + 1] = S.unchecked(value - that.value)
  @targetName("subtractConstant")
  inline def -[N <: Int & Singleton](@unused inline that: N): S[Max[W, UnsignedWidth[N]] + 1] = minus(U.constant[N])

  def *[V <: Int](that: U[V]): U[W + V] = U.unchecked(value * that.value)
  @targetName("multiplySigned")
  def *[V <: Int](that: S[V]): S[W + V] = S.unchecked(value * that.value)
  @targetName("multiplyConstant")
  inline def *[N <: Int & Singleton](@unused inline that: N): U[W + UnsignedWidth[N]] = times(U.constant[N])

  @publicInBinary private[heddle] def plus[V <: Int](that: U[V]): U[Max[W, V] + 1]  = this + that
  @publicInBinary private[heddle] def minus[V <: Int](that: U[V]): S[Max[W, V] + 1] = this - that
  @publicInBinary private[heddle] def times[V <: Int](that: U[V]): U[W + V]         = this * that

  def unary_- : S[W + 1] = S.unchecked(-value)

  def <[V <: Int](that: U[V]): Boolean  = value < that.value
  def <=[V <: Int](that: U[V]): Boolean = value <= that.value
  def >[V <: Int](that: U[V]): Boolean  = value > that.value
  def >=[V <: Int](that: U[V]): Boolean = value >= that.value
  def <(that: Int): Boolean             = value < that
  def <=(that: Int): Boolean            = value <= that
  def >(that: Int): Boolean             = value > that
  def >=(that: Int): Boolean            = value >= that
  def ==(that: Int): Boolean            = value == that
  def !=(that: Int): Boolean            = value != that


  override def equals(that: Any): Boolean = that match
    case that: U[?] => value == that.value
    case _          => false
  override def hashCode: Int    = value.hashCode
  override def toString: String = value.toString

object U:
  /** The number `value`, which must fit in `W` bits. */
  @publicInBinary private[heddle] def unchecked[W <: Int](value: BigInt): U[W] = new U[W](value)
  
  def apply[W <: Int](value: BigInt)(using width: ValueOf[W]): U[W] =
    require(value >= 0 && value.bitLength <= width.value, s"$value does not fit in U[${width.value}]")
    
    U.unchecked(value)

  /** Numbers of different widths can be compared. A U and an S cannot: `==` would always be false. */
  given comparable: [W <: Int, V <: Int] => CanEqual[U[W], U[V]] = CanEqual.derived

  given ordering: [W <: Int] => Ordering[U[W]] = Ordering.by(_.value)