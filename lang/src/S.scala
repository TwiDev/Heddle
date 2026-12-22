package heddle

import scala.annotation.publicInBinary

final class S[W <: Int] private (val value: BigInt):
  
  def +[V <: Int](that: S[V]): S[Max[W, V] + 1] = S.unchecked(value + that.value)
  @targetName("addUnsigned")
  def +[V <: Int](that: U[V]): S[Max[W, V + 1] + 1] = S.unchecked(value + that.value)
  @targetName("addConstant")
  inline def +[N <: Int & Singleton](@unused inline that: N): S[Max[W, SignedWidth[N]] + 1] = plus(S.constant[N])

  def -[V <: Int](that: S[V]): S[Max[W, V] + 1] = S.unchecked(value - that.value)
  @targetName("subtractUnsigned")
  def -[V <: Int](that: U[V]): S[Max[W, V + 1] + 1] = S.unchecked(value - that.value)
  @targetName("subtractConstant")
  inline def -[N <: Int & Singleton](@unused inline that: N): S[Max[W, SignedWidth[N]] + 1] = minus(S.constant[N])

  def *[V <: Int](that: S[V]): S[W + V] = S.unchecked(value * that.value)
  @targetName("multiplyUnsigned")
  def *[V <: Int](that: U[V]): S[W + V] = S.unchecked(value * that.value)
  @targetName("multiplyConstant")
  inline def *[N <: Int & Singleton](@unused inline that: N): S[W + SignedWidth[N]] = times(S.constant[N])

  // What the constant forms above expand to. The lifting macro reads the expansion, so it sees these.
  @publicInBinary private[heddle] def plus[V <: Int](that: S[V]): S[Max[W, V] + 1]  = this + that
  @publicInBinary private[heddle] def minus[V <: Int](that: S[V]): S[Max[W, V] + 1] = this - that
  @publicInBinary private[heddle] def times[V <: Int](that: S[V]): S[W + V]         = this * that

  def unary_- : S[W + 1] = S.unchecked(-value)

  /** The distance to 0. It is unsigned, so even the most negative number has one. */
  def abs: U[W] = U.unchecked(value.abs)

  def <[V <: Int](that: S[V]): Boolean  = value < that.value
  def <=[V <: Int](that: S[V]): Boolean = value <= that.value
  def >[V <: Int](that: S[V]): Boolean  = value > that.value
  def >=[V <: Int](that: S[V]): Boolean = value >= that.value
  def <(that: Int): Boolean             = value < that
  def <=(that: Int): Boolean            = value <= that
  def >(that: Int): Boolean             = value > that
  def >=(that: Int): Boolean            = value >= that
  def ==(that: Int): Boolean            = value == that
  def !=(that: Int): Boolean            = value != that

object S:
  @publicInBinary private[heddle] def unchecked[W <: Int](value: BigInt): S[W] = new S[W](value)

  def apply[W <: Int](value: BigInt)(using width: ValueOf[W]): S[W] =
    require(value.bitLength < width.value || value == 0, s"$value does not fit in S[${width.value}]")
    
    S.unchecked(value)
  