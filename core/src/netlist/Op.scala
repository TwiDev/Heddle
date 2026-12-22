package heddle.core

/** What a node computes. Operands are the numbers of earlier nodes.
  *
  * Every word is an unsigned number in `[0, 2^width)`. Arithmetic wraps, so a wider result is asked
  * for by extending the operands first. Operations on signed numbers say so in their name and read
  * the same bits as two's complement.
  */
enum Op:
  case Input(index: Int)
  case Register(index: Int)

  // An output of an instance of another netlist.
  case Output(instance: Int, port: Int)

  case Constant(value: BigInt)
  case Not(a: Int)
  case And(a: Int, b: Int)
  case Or(a: Int, b: Int)
  case Xor(a: Int, b: Int)
  case Add(a: Int, b: Int)
  case Subtract(a: Int, b: Int)
  case Multiply(a: Int, b: Int)
  case Equal(a: Int, b: Int)
  case Less(a: Int, b: Int)
  case LessSigned(a: Int, b: Int)

  case Select(condition: Int, whenTrue: Int, whenFalse: Int)

  case Extract(a: Int, low: Int)

  case Concat(low: Int, high: Int)
  case ZeroExtend(a: Int)
  case SignExtend(a: Int)
  case ShiftLeft(a: Int, amount: Int)
  case ShiftRight(a: Int, amount: Int)
  case ShiftRightSigned(a: Int, amount: Int)

  case Fill(a: Int)

  case Read(memory: Int, address: Int)

  case Write(memory: Int, address: Int, data: Int)

  case SameMemory(a: Int, b: Int)