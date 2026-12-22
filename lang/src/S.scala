package heddle

import scala.annotation.publicInBinary

final class S[W <: Int] private (val value: BigInt):
  
  def +[V <: Int](that: S[V]): S[Max[W, V] + 1] = S.unchecked(value + that.value)


object S:
  @publicInBinary private[heddle] def unchecked[W <: Int](value: BigInt): S[W] = new S[W](value)

  def apply[W <: Int](value: BigInt)(using width: ValueOf[W]): S[W] =
    require(value.bitLength < width.value || value == 0, s"$value does not fit in S[${width.value}]")
    
    S.unchecked(value)
  