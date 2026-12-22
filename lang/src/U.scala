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


object U:
  /** The number `value`, which must fit in `W` bits. */
  @publicInBinary private[heddle] def unchecked[W <: Int](value: BigInt): U[W] = new U[W](value)
  
  def apply[W <: Int](value: BigInt)(using width: ValueOf[W]): U[W] =
    require(value >= 0 && value.bitLength <= width.value, s"$value does not fit in U[${width.value}]")
    
    U.unchecked(value)