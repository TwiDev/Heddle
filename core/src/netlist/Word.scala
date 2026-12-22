package heddle.core

/** Arithmetic on words: unsigned numbers of a known number of bits. The single definition of what each
  * operation of a netlist computes, used by the interpreter and by constant folding.
  */
private[heddle] object Word:
  val zero: BigInt = BigInt(0)
  val one: BigInt  = BigInt(1)

  def mask(width: Int): BigInt = (one << width) - 1

  def truncate(value: BigInt, width: Int): BigInt = value & mask(width)
  
  def signed(value: BigInt, width: Int): BigInt =
    if width > 0 && value.testBit(width - 1) then value - (one << width) else value
  
  def bit(condition: Boolean): BigInt = if condition then one else zero

  def evaluate(op: Op, width: Int, value: Int => BigInt, widthOf: Int => Int): BigInt =
    import Op.*
    op match
      case Constant(v)            => v
      case Not(a)                 => mask(width) - value(a)
      case And(a, b)              => value(a) & value(b)
      case Or(a, b)               => value(a) | value(b)
      case Xor(a, b)              => value(a) ^ value(b)
      case Add(a, b)              => truncate(value(a) + value(b), width)
      case Subtract(a, b)         => truncate(value(a) - value(b), width)
      case Multiply(a, b)         => truncate(value(a) * value(b), width)
      case Equal(a, b)            => bit(value(a) == value(b))
      case Less(a, b)             => bit(value(a) < value(b))
      case LessSigned(a, b)       => bit(signed(value(a), widthOf(a)) < signed(value(b), widthOf(b)))
      case Select(c, a, b)        => if value(c) == one then value(a) else value(b)
      case Extract(a, low)        => truncate(value(a) >> low, width)
      case Concat(low, high)      => value(low) | (value(high) << widthOf(low))
      case ZeroExtend(a)          => value(a)
      case SignExtend(a)          => truncate(signed(value(a), widthOf(a)), width)
      case ShiftLeft(a, n)        => if value(n) >= width then zero else truncate(value(a) << value(n).toInt, width)
      case ShiftRight(a, n)       => if value(n) >= width then zero else value(a) >> value(n).toInt
      case ShiftRightSigned(a, n) =>
        truncate(signed(value(a), widthOf(a)) >> value(n).min(width).toInt, width)
      case Input(_) | Register(_) | Output(_, _) | Fill(_) | Read(_, _) | Write(_, _, _) | SameMemory(_, _) =>
        throw IllegalArgumentException(s"$op does not only read words")
    
    