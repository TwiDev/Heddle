package heddle

/** Types whose values can travel on wires and sit in registers.
  *
  * Numbers, Booleans, vectors, tuples, named tuples and options of such values have an instance. Add
  * `derives Wire` to a case class or an enum to get one:
  * {{{
  * enum Command derives Wire:
  *   case Idle
  *   case Write(register: U[4], value: U[32])
  * }}}
  */
@implicitNotFound("${T} cannot travel on wires. If it is an enum or a case class, add 'derives Wire' to it")
sealed abstract class Wire[T](val shape: Shape):
  private[heddle] def toData(value: T): Data
  private[heddle] def fromData(data: Data): T

  /** The number of wires a value takes. */
  final def width: Int = shape.width

sealed trait TupleWire
  //inline given namedTuple: [Names <: Tuple, Values <: Tuple] => Wire[TupleWire[Names, Values]] =

object Wire:
  def apply[T](using wire: Wire[T]): Wire[T] = wire

  private final class Of[T](shape: Shape, to: T => Data, from: Data => T) extends Wire[T](shape):
    private[heddle] def toData(value: T): Data  = to(value)
    private[heddle] def fromData(data: Data): T = from(data)

  // Invalid type
  private def mismatch(shape: Shape, data: Data): Nothing = throw IllegalArgumentException(s"$data is not a $shape")

  /**
   *  Implicit Binary Wires
   **/
  given boolean: Wire[Boolean] =
    Of(Shape.Bit, b => Number(if b then 1 else 0), { case Number(n) => n == 1; case d => mismatch(Shape.Bit, d) })

  given unit: Wire[Unit] = Of(Shape.Record("Unit", Vector.empty), _ => Group(Vector.empty), _ => ())

  given unsigned: [W <: Int] => (width: ValueOf[W]) => Wire[U[W]] =
    val shape = Shape.Unsigned(width.value)
    Of(shape, n => Number(n.value), { case Number(n) => U.unchecked(n); case d => mismatch(shape, d) })

  given signed: [W <: Int] => (width: ValueOf[W]) => Wire[S[W]] =
    val shape = Shape.Signed(width.value)
    Of(shape, n => Number(n.value), { case Number(n) => S.unchecked(n); case d => mismatch(shape, d) })


/** How the values of a type look on wires, as data. It drives encoding, waveforms, traces and the lifting
  * of values into netlists.
  **/

enum Shape:
  case Bit
  case Unsigned(bits: Int)
  case Signed(bits: Int)
  case Record(name: String, fields: Vector[(String, Shape)])
  case Repeat(length: Int, element: Shape)
  case Choice(name: String, cases: Vector[Record])

  /** The number of bits of every value of this shape. */
  lazy val width: Int = this match
    case Bit                     => 1
    case Unsigned(bits)          => bits
    case Signed(bits)            => bits
    case Record(_, fields)       => fields.map(_._2.width).sum
    case Repeat(length, element) => length * element.width
    case choice: Choice          => choice.tagWidth + choice.payloadWidth
  
  /** What registers of this shape hold before anything is written: all bits 0. */
  private[heddle] def zero: Data = this match
    case Bit | Unsigned(_) | Signed(_) => Data.Number(0)
    case Record(_, fields)             => Data.Group(fields.map(_._2.zero))
    case Repeat(length, element)       => Data.Group(Vector.fill(length)(element.zero))
    case Choice(_, cases)              => Data.Case(0, cases.head.fields.map(_._2.zero))

private[heddle] enum Data:
    /** A number or a Boolean, by its numeric value. */
    case Number(value: BigInt)
    case Group(items: Vector[Data])
    case Case(index: Int, payload: Vector[Data])

  