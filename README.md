<div align="center">

<br>
<img src="assets/banner.svg" alt="Heddle" width="460">
<br><br>

<h3>A verified FPGA toolchain in Scala</h3>

<p>
  Describe an FPGA, generate its hardware with Chisel and compile circuits for it.<br>
  A proven checker compares every configuration image with its source netlist.
</p>

<p>
  <a href="https://www.scala-lang.org"><img src="https://img.shields.io/badge/Scala-3-4763e0?style=flat-square&labelColor=2b2f36&logo=scala&logoColor=white" alt="Scala: 3"></a>
  <a href="https://www.chisel-lang.org"><img src="https://img.shields.io/badge/hardware-Chisel-5a6170?style=flat-square&labelColor=2b2f36" alt="hardware: Chisel"></a>
  <a href="https://github.com/epfl-lara/stainless"><img src="https://img.shields.io/badge/proofs-Stainless-5a6170?style=flat-square&labelColor=2b2f36" alt="proofs: Stainless"></a>
  <a href="#roadmap"><img src="https://img.shields.io/badge/status-design-5a6170?style=flat-square&labelColor=2b2f36" alt="status: design"></a>
</p>

<p>
  <a href="#example">Example</a> ·
  <a href="#how-it-works">How it works</a> ·
  <a href="#what-is-and-is-not-proven">Guarantees</a> ·
  <a href="#language">Language</a> ·
  <a href="#roadmap">Roadmap</a> ·
  <a href="#contributing">Contributing</a> ·
  <a href="https://github.com/TwiDev/heddle/issues/new">Report an issue</a>
</p>

</div>

---

## About

Heddle is a Scala 3 library for designing an FPGA, its tools and the circuits that run on it. You describe the FPGA once; Chisel generates the hardware, and Heddle compiles circuits for it.

The compiler itself is not trusted. Every configuration image goes through a checker, written in Scala and verified with [Stainless](https://github.com/epfl-lara/stainless), which decodes the bits, rebuilds the circuit they describe and compares it with the source netlist. If the two differ for any input or any clock cycle, no image is produced.

**Status:** design stage. The library is not implemented. The code in this README type-checks on Scala 3.7.4 against stub signatures, and the sizes and speeds quoted are calculations or targets.

## Example

A decimal counter, and a proof that its output is always a digit:

```scala
import heddle.*

def counter(last: U[4]) =
  Circuit.fold(U[4](0)): (count, tick: Boolean) =>
    if !tick then count
    else if count == last then 0
    else (count + 1).wrap

val decade = counter(last = 9)

@main def checkDecade(): Unit =
  prove(decade.always(_.out <= 9)) match
    case Verdict.Proven(_)      => println("always a digit")
    case Verdict.Refuted(trace) => println(trace.render)
    case Verdict.Unknown(depth) => println(s"holds for $depth cycles, not proven beyond")
```

With `counter(last = 10)`, `prove` returns the input sequence that takes the counter to 10.

The same function is used for simulation, proof and synthesis. A macro reads its body at compile time: `if` becomes a multiplexer, `match` a decoder, arithmetic becomes gates.

An FPGA is described column by column:

```scala
import heddle.fabric.*
import heddle.chisel.*

val logic  = Columns.logic(luts = 8, inputs = 6, carry = true)
val memory = Columns.memory(depth = 1024, width = 36)
val dsp    = Columns.dsp(a = 27, b = 18, accumulator = 48, preAdder = true, cascade = true)

// 384 LUTs, 8 DSPs
val F8 = Fabric(
  name = "F8",
  columns = logic * 2 ++ memory ++ logic * 2 ++ dsp ++ logic * 2,
  rows = 8,
  routing = Routing(tracks = 40, switch = Switch.Wilton),
  pads = 128
)

@main def build(): Unit =
  F8.emitSystemVerilog("build/f8")
  F8.implement(decade) match
    case Right(image)  => println(image.report)
    case Left(failure) => println(s"no image: $failure")
```

`Image` has no public constructor. The only way to get one is through the checker, and its type records which fabric it was built for.

## How it works

```mermaid
flowchart TB
    circuit["Circuit<br/>Scala function"] --> tools["Mapping, placement, routing<br/>(not trusted)"]
    fabric["Fabric description"] --> tools
    fabric --> chisel["Chisel generator"]
    tools -- "image and witness" --> checker["Checker<br/>(verified)"]
    circuit --> checker
    fabric --> checker
    checker -- "checked image" --> board["Board"]
    chisel -- "SystemVerilog" --> board
```

The circuit is lifted to a netlist, simplified with rewrite rules, mapped to LUTs, carry chains and DSPs, then placed by simulated annealing and routed. The result is written as configuration bits, along with a witness that tells the checker how the circuit was laid out.

Since the output is always checked, mapping, placement and routing need no proof. You can replace the placer with your own; a wrong one yields a rejected image, never a wrong circuit on the board.

The correctness proof of the checker has five parts:

1. Decoding an image gives exactly one circuit, or a rejection.
2. An accepted image has no short circuit and no combinational loop.
3. Each LUT computes the same function as the logic it replaces.
4. If all LUTs and connections match, one clock cycle gives the same outputs and next state.
5. By induction, the two circuits agree on every cycle.

It is stated for every fabric the library can describe, not for a particular device.

## Language

**Arithmetic is exact.** `U[8] + U[8]` is a `U[9]`. Narrowing is explicit: `wrap` drops the top bits, `clamp` saturates, and `fit` asks the prover to show that no bit is lost.

**Latency is part of the type.** Joining two paths with different delays does not compile:

```scala
val multiply = Circuit.pure((a: S[18], b: S[18]) => a * b)
val product  = multiply.pipelined[3]

val tagged = product *** Circuit.delay[Tag, 3]
val broken = product *** Circuit.delay[Tag, 2]   // does not compile
```

**Enums travel on wires.** An enum with payloads becomes a bus, and `match` becomes its decoder:

```scala
enum Command derives Wire:
  case Idle
  case Read(register: U[4])
  case Write(register: U[4], value: U[32])

import Command.*

val registerFile =
  Circuit.stateful(Vec.fill[16](U[32](0))): (file, command: Command) =>
    command match
      case Idle                   => (file, None)
      case Read(register)         => (file, Some(file(register)))
      case Write(register, value) => (file.updated(register, value), None)
```

**Clocks are types.** A `Stream` records the clock at each end. Connecting two clock domains without `Stream.cross` does not compile.

**Repetition is explicit.** `grid` and `replicate` keep thousands of copies as one description. This is the cell of a 64 × 64 tensor engine, one DSP per cell:

```scala
enum Down derives Wire:
  case Load(weight: S[8])
  case Sum(total: S[32])

import Down.*

// Activations go right, sums go down.
val cell =
  Circuit.stateful(S[8](0)): (weight, in: (S[8], Down)) =>
    val (activation, down) = in
    down match
      case Load(next) => (next, (activation, Load(weight)))
      case Sum(total) => (weight, (activation, Sum((total + activation * weight).wrap)))

val engine = cell.grid[64, 64].aligned
```

The cell is mapped once and a property proven on it holds for all 4,096 copies. The final image is still checked in full, tile by tile.

### Main operations

| | |
|---|---|
| `Circuit.pure(f)` | logic without memory |
| `Circuit.fold(init)(f)` | a register whose value is the output |
| `Circuit.stateful(init)(f)` | separate state and output |
| `a >>> b`, `a *** b`, `a &&& b` | chain, run side by side, share an input |
| `a <=> b` | equivalence, to pass to `prove` |
| `circuit.always(p)` | a property that holds on every step |
| `circuit.pipelined[N]`, `Circuit.delay[T, N]` | pipeline registers, delay line |
| `cell.grid[R, C]`, `circuit.replicate[N]` | array of connected cells, independent copies |
| `circuit.stream(on = clock)`, `a ~> b` | ready/valid streams and how to chain them |
| `Stream.cross(from, to, depth)` | buffered bridge between two clocks |
| `fabric.implement(design, plan)` | compile and check, returns `Either[Failure, Image]` |
| `design.emitSystemVerilog(dir)` | export for a commercial FPGA |
| `explore(space, circuit)` | search over a set of fabrics |
| `Board(fabric, port)`, `Cluster(boards, link)` | one device, several devices |

## Related work

Most of the ideas in Heddle exist elsewhere:

- [Clash](https://clash-lang.org) describes hardware as pure functions, in Haskell.
- [Filament](https://filamenthdl.com) checks latency with a richer type system.
- [OpenFPGA](https://github.com/lnis-uofu/OpenFPGA), [FABulous](https://github.com/FPGA-Research/FABulous) and PRGA generate an FPGA and its tools from one description. OpenFPGA also [wraps the programmed fabric for formal tools](https://openfpga.readthedocs.io/en/stable/manual/fpga_verilog/testbench/).
- [PV-Bit](https://www.grafresearch.com/pvbit), BFASST, fasm2netlist and fpga-bitstream-check compare a bitstream with a design.
- Lutsig is a proven hardware compiler, down to the mapped netlist.

Heddle aims to combine a checker that is itself proven, that works on the bitstream, and that covers a family of fabrics instead of one device. If you know of a tool that already does this, please open an issue.

## Contributing

At this stage, the most useful contributions are reviews of the design: a flaw in the proof plan, a tool or paper missing from the related work, or experience with an open FPGA flow that `heddle-check` should support. Start with an [issue](https://github.com/TwiDev/heddle/issues); for code, open one before sending a pull request.
