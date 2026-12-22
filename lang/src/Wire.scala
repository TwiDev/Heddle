package heddle

import heddle.core.Word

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

  final def encode(value: T): BigInt = shape.encode(toData(value))

  final def decode(bits: BigInt): Option[T] =
    require(bits >= 0 && bits.bitLength <= width, s"$bits is not a pattern of $width bits")
    shape.decode(bits).map(fromData)

  final def zero: T = fromData(shape.zero)


sealed trait TupleWire
  //inline given namedTuple: [Names <: Tuple, Values <: Tuple] => Wire[TupleWire[Names, Values]] =

object Wire:
  import Data.{Case, Group, Number}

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

  private[heddle] def encode(data: Data): BigInt = (this, data) match
    case (Bit | Unsigned(_), Data.Number(value))     => value
    case (Signed(bits), Data.Number(value))          => Word.truncate(value, bits)
    case (Record(_, fields), Data.Group(items))      => Shape.pack(fields.map(_._2).zip(items))
    case (Repeat(_, element), Data.Group(items))     => Shape.pack(items.map(element -> _))
    case (choice: Choice, Data.Case(index, payload)) =>
      val fields = choice.cases(index).fields.map(_._2)
      BigInt(index) | (Shape.pack(fields.zip(payload)) << choice.tagWidth)
    case _ => throw IllegalArgumentException(s"$data is not a $this")

  private[heddle] def decode(bits: BigInt): Option[Data] = this match
    case Bit | Unsigned(_)       => Some(Data.Number(bits))
    case Signed(width)           => Some(Data.Number(Word.signed(bits, width)))
    case Record(_, fields)       => Shape.unpack(fields.map(_._2), bits).map(Data.Group(_))
    case Repeat(length, element) => Shape.unpack(Vector.fill(length)(element), bits).map(Data.Group(_))
    case choice: Choice          =>
      val index = Word.truncate(bits, choice.tagWidth).toInt
      for
        record <- choice.cases.lift(index)
        payload = bits >> choice.tagWidth
        if payload.bitLength <= record.width
        items <- Shape.unpack(record.fields.map(_._2), payload)
      yield Data.Case(index, items)

object Shape:
  extension (choice: Choice)
    private[heddle] def tagWidth: Int     = BigInt(choice.cases.size - 1).bitLength
    private[heddle] def payloadWidth: Int = choice.cases.map(_.width).max

  private def pack(items: Vector[(Shape, Data)]): BigInt =
    items.foldRight(Word.zero) { case ((shape, data), above) => shape.encode(data) | (above << shape.width) }

  private def unpack(shapes: Vector[Shape], bits: BigInt): Option[Vector[Data]] =
    shapes
      .foldLeft(Option((bits, Vector.empty[Data]))): (state, shape) =>
        for
          (rest, done) <- state
          data         <- shape.decode(Word.truncate(rest, shape.width))
        yield (rest >> shape.width, done :+ data)
      .map(_._2)

private[heddle] enum Data:
  /** A number or a Boolean, by its numeric value. */
  case Number(value: BigInt)
  case Group(items: Vector[Data])
  case Case(index: Int, payload: Vector[Data])

  