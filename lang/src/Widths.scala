package heddle

import scala.compiletime.ops.any.{==, ToString}
import scala.compiletime.ops.boolean.&&
import scala.compiletime.ops.int.{ToString as _, *}
import scala.compiletime.ops.string.+ as ++
import scala.compiletime.{constValue, constValueOpt, error}

type Log2[N <: Int] = 32 - NumberOfLeadingZeros[N - 1]
type UnsignedWidth[N <: Int] = 32 - NumberOfLeadingZeros[N]
type SignedWidth[N <: Int] = 33 - NumberOfLeadingZeros[N ^ (N >> 31)]

// Evidence that an index of `W` bits never leaves a vector of `N` elements. */
sealed trait IndexFits[W <: Int, N <: Int]:
  // `1 << W` overflows from 31 bits on, and no vector is that long. 
  private[heddle] type Holds[W <: Int, N <: Int] = (W <= 30) && ((1 << W) <= N)



// Evidence that the constant `I` is a position in a vector of `N` elements. */
sealed trait PositionExists[I <: Int, N <: Int]