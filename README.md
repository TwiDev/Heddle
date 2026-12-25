<div align="center">

<br>
<img src="assets/banner-animated.svg" alt="Heddle" width="475">
<br><br>

<h3>A verified FPGA toolchain in Scala</h3>

<p>
  Describe a circuit as a Scala function. Heddle proves what it does, for every input and for ever.
  Then it makes the bits for a chip, and a program that is itself proven checks them.
</p>

<p>
  <a href="https://www.scala-lang.org"><img src="https://img.shields.io/badge/Scala-3.9-4763e0?style=flat-square&labelColor=2b2f36&logo=scala&logoColor=white" alt="Scala 3.9"></a>
  <a href="#can-you-trust-it"><img src="https://img.shields.io/badge/kernel-proven%20with%20Stainless-4763e0?style=flat-square&labelColor=2b2f36" alt="Kernel: proven with Stainless"></a>
  <a href="#from-a-function-to-a-board"><img src="https://img.shields.io/badge/makes-SystemVerilog-4763e0?style=flat-square&labelColor=2b2f36" alt="Makes SystemVerilog"></a>
  <a href="#limits"><img src="https://img.shields.io/badge/status-never%20on%20a%20real%20board-f0b400?style=flat-square&labelColor=2b2f36" alt="Status: never on a real board"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-Apache%202.0-5a6170?style=flat-square&labelColor=2b2f36" alt="License: Apache 2.0"></a>
</p>

<p>
  <a href="#watch-it-weave">Watch it weave</a> ·
  <a href="#what-is-heddle">What it is</a> ·
  <a href="#a-test-walks-a-proof-builds-a-wall">Proofs</a> ·
  <a href="#what-you-can-write">Language</a> ·
  <a href="#get-started">Get started</a> ·
  <a href="#check-a-chip-that-somebody-else-made">Check a chip</a> ·
  <a href="#projects">Projects</a> ·
  <a href="#can-you-trust-it">Trust</a> ·
  <a href="#limits">Limits</a>
</p>

<br>
<img src="assets/session.svg" alt="A session: a counter that should stay below 10 is refuted after 10 ticks, with the run that shows it. After the correction it is proven, and compiled for an FPGA." width="752">

<sub>These are the answers of Heddle, a little shortened.</sub>

</div>

---

## Watch it weave

<p align="center">
<a href="assets/weave.webp"><img src="assets/weave.webp" alt="A film in blue and gold light. Clusters of points swap their places on a grid while thousands of threads between them get shorter. Then wires appear, blue ones in one direction and golden ones across them, until the chip looks like cloth. A line of light goes over it, and it starts to run: an old computer writes prime numbers." width="100%"></a>
</p>

**Nothing in this film is made up.** It is an Intel 8080 with 2 KB of memory, on its way to an FPGA that a few lines of Scala describe.

First, its 195 parts look for good places. The threads are the signals between them. Then every signal gets wires of its own, blue ones along and golden ones across. Where two signals want the same wire, it is red, and both bid until one goes another way. A small program that is proven right checks the result. And then the finished image runs, and writes prime numbers.

```scala
val logic  = Columns.logic(luts = 8) * 5
val memory = Columns.memory(depth = 1024, width = 8)
val loom   = Fabric("loom", logic ++ memory ++ logic ++ memory ++ logic,
                    rows = 16, Routing(tracks = 56), pads = 64)

loom.implement(Computer(period = 4))   // 4 seconds later: an image that the proven kernel has accepted
```

<details>
<summary><b>How this film was made</b></summary>
<br>

The placer and the router are those of this repository, with a few more lines that write down where everything is: 205 moments of the placer, and all 7 rounds of the router. Between two moments the parts glide, so that the eye can follow. The number is half the way around each signal, added up, where signals on slow paths count more.

At the end, the image ran for 365,076 clock cycles from its configuration bits alone. Each wire shines as often as its signal changed. The computer starts with a [monitor](projects/i8080/monitor.asm), a [program](projects/i8080/primes.asm) comes in over its serial line, and `G 0100` starts it.

The FPGA exists only in the simulator. In a model of an old 130 nm process, it would run at about 10 MHz.

</details>

## What is Heddle?

<table>
<tr>
<td width="33%" valign="top"><b>A language</b><br>A circuit is an ordinary Scala function. Numbers know their width, clocks are types, and the compiler counts delays.</td>
<td width="33%" valign="top"><b>A prover</b><br>You claim something. The answer is <i>Proven</i>, for every input and for ever, or a run that breaks your claim.</td>
<td width="33%" valign="top"><b>A toolchain</b><br>From the function to Verilog, to the bits of a chip, and to FPGAs of your own. Each step is checked.</td>
</tr>
</table>

What can you do with it?

- **Write** circuits, from an adder to a processor with a computer around it.
- **Prove** that a motor drive never burns, that a fast circuit does what the slow one does, or that a stream never stops.
- **Build** files for a real board with free tools, or design an FPGA yourself and compile for it.
- **Check** what is really inside an image that somebody made from plain Verilog, without any Scala.
- **Learn** how a chip works, from the function down to the last wire.

<p align="center">
<picture>
  <source media="(prefers-color-scheme: dark)" srcset="assets/trust-dark.svg">
  <img src="assets/trust-light.svg" alt="A Scala function becomes a netlist, Verilog, and the bits for a chip. The first step is tested. Each later step is proven for your circuit: a search finds a proof, and a small kernel, which is itself proven, has to accept it." width="820">
</picture>
</p>

Synthesis, placement, routing and the search for proofs are large and clever, so they have mistakes. In Heddle **they do not have to be right**. What they make has to convince a program of 571 lines, and that program is proven.

## A test walks, a proof builds a wall

<p align="center">
<a href="assets/proof.webp"><img src="assets/proof.webp" alt="A film. Points of light on four boards are all states of a motor drive, and the red ones mean fire. A test hops from state to state and leaves a white trail. Then golden walls grow on the boards, fact by fact, between the blue points and the fire. Thousands of blue lines show that every step from inside ends inside. At last, without a pause in the circuit, a white line jumps straight into the fire." width="100%"></a>
</p>

This is one side of a [motor drive](projects/src/Motor.scala). If its upper and its lower transistor conduct shortly after each other, they connect the battery to itself and burn. So one has to rest before the other may start.

```scala
def restsBetween(motor: Circuit[Command, Gates]): Property =
  val watched = motor >>> watch              // counts how long ago each transistor conducted
  watched.always(step => !step.out)

prove(restsBetween(drive))                   // Proven
prove(restsBetween(hurried))                 // Refuted after 3 ticks: without the pause, it burns
```

A test of 20,000 random clock cycles sees 125 of the 140 states that this side can reach, and finds no fire. That says nothing about the other 15. The prover looks for facts instead: they are true at the start, every step keeps them, and none of the states that they allow is a fire. **Together they are a wall, and it stands for ever.**

<details>
<summary><b>What each point is</b></summary>
<br>

The drive and its watcher have 31 bits, so 2,147,483,648 states. In 1.2 seconds, the prover found 30 facts, 15 for each side. They never mention both sides at once, so the film shows the 11 bits of one side: 2,048 states.

Each board is one position of the switch: off, high, low, and a code that has no meaning. From left to right, the other transistor conducted longer and longer ago. From front to back, the pause that is left gets shorter. The wall is a staircase because of a rule that nobody had written down: *what is left of the pause, and how long ago the other one conducted, are always at least 7 cycles together.*

All of it was computed from the circuit: the next state for each of the 2,048 states and each command, the 140 states that can be reached, and that no step from the 840 states inside the wall leads out. The facts are those of the certificate.

</details>

## What you can write

<table>
<tr>
<td width="50%" valign="top">

**Numbers that do not overflow**<br>
Sums and products are exact. You say how to narrow.

```scala
val sum = a + b    // two U[8] give a U[9]

sum.wrap[U[8]]     // drop the carry
sum.clamp[U[8]]    // stop at 255
sum.fit[U[8]]      // prove that it fits
```

</td>
<td width="50%" valign="top">

**Your own types on wires**<br>
An enum becomes a bus, and a `match` its decoder.

```scala
enum Command derives Wire:
  case Idle
  case Read(register: U[4])
  case Write(register: U[4], value: U[32])
```

</td>
</tr>
<tr></tr>
<tr>
<td valign="top">

**Registers**<br>
A function from the state and the input to the next state and the output.

```scala
Circuit.stateful(Vec.fill[16](U[32](0))):
  (regs, command: Command) =>
    command match
      case Idle =>
        (regs, None)
      case Read(r) =>
        (regs, Some(regs(r)))
      case Write(r, v) =>
        (regs.updated(r, v), None)
```

</td>
<td valign="top">

**Delays that the compiler counts**<br>
Values that belong together arrive together.

```scala
val product = multiply.pipelined[3]

product *** Circuit.delay[Tag, 3]

product *** Circuit.delay[Tag, 2]
// does not compile
```

</td>
</tr>
<tr></tr>
<tr>
<td valign="top">

**Claims**<br>
About every moment, or about one that has to come.

```scala
arbiter.always: step =>
  !(step.out.left && step.out.right)

arbiter.assuming(_.in.right)
  .whenever(_.in.right)
  .eventually(_.out.right)

fast <=> standard
```

</td>
<td valign="top">

**Clocks as types**<br>
Two of them meet only on a safe bridge.

```scala
object Bus  extends Clock(100.MHz)
object Core extends Clock(75.MHz)

Stream.cross[U[8]](
  from = Bus, to = Core, depth = 32) ~>
  filter.stream(on = Core)
```

</td>
</tr>
<tr></tr>
<tr>
<td valign="top">

**Thousands of copies**<br>
Described once, and proven once.

```scala
val engine = cell.grid[64, 64].aligned
```

</td>
<td valign="top">

**An FPGA of your own**<br>
Its hardware and its compiler come with it.

```scala
Fabric("mine", logic * 3 ++ dsp,
  rows = 12, Routing(tracks = 40),
  pads = 64)
```

</td>
</tr>
</table>

The body of the function is ordinary code: `if`, `match`, `val`, `map`, `reduce`, functions of your own. A macro reads it while your program compiles, and says on which line something cannot become hardware. [Which Scala code can become hardware](docs/lifting.md)

<details>
<summary><b>All of it in one table</b></summary>
<br>

| | |
|:--|:--|
| Numbers | `U[8]` and `S[8]`. `+`, `-` and `*` are exact. Narrow with `wrap`, `clamp`, or `fit`, which promises that nothing is lost |
| Values | Booleans, enums, case classes, tuples, `Option`, `Vec[N, T]`. Add `derives Wire` to your own types |
| Circuits | `Circuit.pure`, `fold`, `stateful`, `delay`. Join them with `>>>`, `***`, `&&&`, `inside`, `pipelined`. The type counts the delay |
| Simulation | `simulate`, `run` for every step, `waveform` for a file that GTKWave opens |
| Claims | `c.always(...)`, `c.whenever(...).within[4](...)`, `.eventually(...)`, `c.assuming(...)`, `c.promises`, `a <=> b` |
| Copies | `cell.grid[8, 8].aligned`, `circuit.replicate[128]` |
| Clocks | `circuit.stream(on = clock)`, `Stream.cross`, `Stream.buffer`, `~>`, `lossless`, `deadlockFree` |
| Boards | `Cluster(4).parallel(stream)(route)`, `Link` |
| FPGAs | `Fabric`, `Columns`, `Routing`. `fabric.implement(circuit)`, `image.simulate`, `image.report`, `image.toBytes`, `fabric.load`, `Plan`. Bring your own `Placer` |
| Hardware | `emitSystemVerilog` for a circuit, a stream or a fabric, `proveSystemVerilog`, `fabric.proveHardware`, `Board`, `Ulx3s` |
| Search | `oneOf`, `explore`, `Kernel` |
| Machines | `Machine`, `Device`, `Firmware`, `Module` |
| Proofs | `prove(claim)` gives `Proven` with a certificate, `Refuted` with a run, or `Unknown`. `Checked(circuit)` exists only if its promises are proven |

</details>

## Get started

You need Java 17 or later, `curl` and `unzip`. The rest is downloaded once, at pinned versions and checksums.

```sh
git clone https://github.com/TwiDev/heddle
cd heddle
./build console
```

This opens the prompt of the first picture. Type what you see there. The first time, Heddle itself is compiled, which takes 2 or 3 minutes.

Or write a program, `First.scala`:

```scala
import heddle.*
import heddle.fabric.*
import heddle.hardware.*

val decade = Circuit.fold(U[4](0)): (count, tick: Boolean) =>
  if !tick then count else if count == 9 then 0 else (count + 1).wrap

@main def first(): Unit =
  println(decade.simulate(Seq.fill(12)(true)))    // Vector(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 0, 1)
  println(prove(decade.always(_.out <= 9)))       // Proven

  val chip = Fabric("chip", Columns.logic(luts = 8) * 4, rows = 4, Routing(tracks = 24), pads = 32)
  println(chip.implement(decade))                 // an image with 4 LUTs, or what stands in the way
  decade.emitSystemVerilog("out/decade")          // the same circuit for other tools
```

```sh
./build run First.scala
```

<details>
<summary><b>All commands of <code>./build</code></b></summary>
<br>

| Command | What it does |
|:--|:--|
| `./build` | compiles, runs all tests and examples, proves the kernel |
| `./build console` | a Scala prompt that knows Heddle |
| `./build run FILE` | compiles your file with Heddle, and runs it |
| `./build test Caches` | the tests whose name contains the word |
| `./build examples` | the example programs |
| `./build check` | makes the command `heddle-check`, in `out/heddle-check` |
| `./build projects` | real projects, up to files for a board that are proven right: 3 minutes |
| `./build 8080` | an Intel 8080, proven against its manual, and a computer around it: 15 minutes |
| `./build quern` | a RISC-V computer with an operating system: 3 minutes |
| `./build titan` | 4,096 DSPs: 10 minutes and 12 GB of memory |
| `./build verify` | only the proof of the kernel (Linux on x86-64) |

</details>

<details>
<summary><b>Heddle in a project of your own</b></summary>
<br>

There is no published package yet. Put `out/kernel.jar`, `out/core.jar`, `out/language.jar`, `out/prover.jar`, `out/tools.jar`, `out/hardware.jar` and `out/search.jar` on the class path of your project, with Scala 3.9.

</details>

The [examples](examples/src) are short and complete: an adder, 1,024 registers, a sound detector, two caches that share a memory, a processor that starts three operations at once, a matrix multiplier between two clocks, and more.

## From a function to a board

```scala
import heddle.*
import heddle.board.*
import heddle.hardware.*

prove(Motor.restsBetween(Motor.drive))      // 1. the function is right
Motor.onBoard.proveSystemVerilog()          // 2. the Verilog is the function
Ulx3s.design(                               // 3. everything that the free tools need
  Motor.onBoard,
  inputs = Pin.switches ++ Seq(Pin.up, Pin.fire2, Pin.down),
  outputs = Pin.plus.take(4),
  folder = "out/projects/motor"
)
```

```text
$ out/projects/motor/build.sh               # 4. Yosys, nextpnr and ecppack make board.bit
  TRELLIS_COMB: 60/83640
  clock: 162.18 MHz (PASS at 25.00 MHz)
SAME: the image does what board says, whatever comes in. The verified kernel has accepted the proof
```

The last line is step 5: the bits for the chip are the Verilog. The board is a ULX3S with a Lattice ECP5.

## Check a chip that somebody else made

`heddle-check` needs no Scala, and nothing from Heddle in your design. It reads the bits of an image for an ECP5, builds the circuit that they make, and compares it with your Verilog.

<p align="center">
<img src="assets/check.svg" alt="heddle-check says that an image does something else than its source, and shows a run in which one can see it. After the image is built again, it says that both are the same." width="820">
</p>

| Design, by others and unchanged | LUTs and carries | Registers | Answer | Time |
|:--|--:|--:|:--|--:|
| [`aes`](https://github.com/secworks/aes), encryption | 13,188 | 2,994 | same | 390 s |
| [`sha256`](https://github.com/secworks/sha256), hashing | 9,757 | 2,399 | same, trusting some sums | 84 s |
| [`picorv32`](https://github.com/YosysHQ/picorv32), a RISC-V processor | 2,300 | 573 | same | 122 s |
| [`wbuart`](https://github.com/ZipCPU/wbuart32), a serial port | 820 | 342 | same | 16 s |
| [`serv`](https://github.com/olofk/serv), the smallest RISC-V processor | 773 | 184 | same | 52 s |

**It found a wrong image.** We sent 259 random designs through the free tools. 248 images were right, 10 had no answer in time, and in one the chip computed `change < 1` where the source says `change < -1`. The mistake was in Yosys, and nothing in the tools warns about it.

<details>
<summary><b>More about this mistake</b></summary>
<br>

```verilog
input signed [3:0] change;
assign fast = change < -1;    // the image computes change < 1
```

Yosys turns a comparison with a constant into one LUT, and took a short negative constant for a positive one. Icarus Verilog, which shares nothing with Heddle, agrees. Version 0.33 has it, which comes with Ubuntu 24.04. It was corrected in 0.69, so others had found it before us.

We also damaged images on purpose, one bit at a time, 1,128 times. No damaged image was accepted without a proof. [All about `heddle-check`](docs/check.md)

</details>

It is a first version: images with block memories, DSPs or PLLs have no answer yet.

## Projects

Each goes the whole way, up to a checked file for a board. `./build projects` makes them, and `./build 8080` the processor.

<table>
<tr>
<td width="33%" valign="top"><a href="projects/src/Motor.scala"><img src="assets/project-motor.svg" alt="Four transistors around a motor. Two of them conduct, all four rest for a moment, and then the other two conduct." width="100%"></a><br><b>A motor drive</b><br>Its transistors never burn, and stop means stop, in the same cycle.<br><sub>60 LUTs · 162 MHz</sub></td>
<td width="33%" valign="top"><a href="projects/src/Network.scala"><img src="assets/project-network.svg" alt="Bytes of a frame go through a circuit that computes a check sum of 32 bits." width="100%"></a><br><b>Ethernet frames</b><br>A byte in each cycle. The fast circuit is the text of the standard.<br><sub>122 LUTs · 230 MHz</sub></td>
<td width="33%" valign="top"><a href="projects/src/Space.scala"><img src="assets/project-space.svg" alt="A register of 22 bits. A ray turns a bit over, and it is repaired in the next cycle. What the others see never changes." width="100%"></a><br><b>Memory for space</b><br>Radiation may hit it in every cycle, at any place. Nobody can tell.<br><sub>197 LUTs · 98 MHz</sub></td>
</tr>
<tr></tr>
<tr>
<td valign="top"><a href="projects/src/Digits.scala"><img src="assets/project-digits.svg" alt="Twelve handwritten digits of 8 by 8 pixels, and what the circuit reads. Two answers are wrong." width="100%"></a><br><b>Handwritten digits</b><br>It reads 91.4 % of 360 pictures that it has never seen. Two of these it gets wrong.<br><sub>1,508 LUTs · 36 MHz</sub></td>
<td valign="top"><a href="docs/i8080.md"><img src="assets/project-i8080.svg" alt="A chip with 40 pins that is called 8080 and writes prime numbers" width="100%"></a><br><b>The Intel 8080</b><br>Proven against its manual, for all programs. It passes the test programs of its time.<br><sub>1,463 LUTs · 72 MHz</sub></td>
<td valign="top"><a href="projects/verilog"><img src="assets/project-verilog.svg" alt="Words go into a queue and leave it in the same order. A line below says SAME." width="100%"></a><br><b>A queue in Verilog</b><br>Without any Scala: only the check at the end is from Heddle.<br><sub>59 LUTs · 238 MHz</sub></td>
</tr>
</table>

<details>
<summary><b>How one proves a processor</b></summary>
<br>

The 8080 is written twice. [`Manual`](projects/src/i8080/Manual.scala) is a copy of the book: one entry for each instruction, nothing shared, easy to compare with the paper, and far too large as a chip. [`Chip`](projects/src/i8080/Chip.scala) is what one would build. `prove` shows in 2 to 4 minutes that nobody can tell the two apart: for all programs, devices, wait states and interrupts.

Whether the copy is really the 8080, no proof can say, since the manual is a book. So four test programs of the time have to pass, among them 8080EXM with its 25 check sums from a real chip. They passed at the first try, after the proof. If it is asked to, the chip takes as many clock cycles for them as others give for the original: 23,803,381,171 for 8080EXM. [All about the 8080](docs/i8080.md)

</details>

## An FPGA of your own

An FPGA is a grid of small parts, and a lot of wire. In Heddle it is an expression. Choose the columns, the rows and the wires, and you get a compiler for it, its images, and its hardware.

```scala
val logic = Columns.logic(luts = 8)
val dsp   = Columns.dsp(a = 18, b = 18, accumulator = 48)
val chip  = Fabric("mine", logic * 3 ++ dsp ++ logic * 3, rows = 12, Routing(tracks = 40), pads = 64)

chip.implement(circuit)                  // compiles for it
chip.emitSystemVerilog("out/chip")       // the FPGA itself, as SystemVerilog
chip.proveHardware()                     // every wire of it does what the model says
explore(candidates, circuit)             // which FPGA is best for this circuit?
```

<p align="center">
<picture>
  <source media="(prefers-color-scheme: dark)" srcset="assets/explore-dark.svg">
  <img src="assets/explore-light.svg" alt="Size and speed of 38 FPGAs for one circuit. Four of them, at the upper left, are the best: no other is both smaller and faster." width="820">
</picture>
<br><sub>One <a href="examples/src/SoundDetector.scala">circuit</a>, compiled for 72 FPGAs in a minute and a half. 34 of them cannot hold it. Size and speed are those of a model of an open 130 nm process.</sub>
</p>

The hardware comes from the same list of wires that the kernel checks. An image loads byte by byte, and until its checksum is right, no pad moves. [The hardware](docs/hardware.md) · [Choosing an FPGA](docs/exploration.md)

### Thousands of DSPs

<p align="center">
<a href="assets/titan.webp"><img src="assets/titan.webp" alt="A wide piece of cloth, woven from blue and golden light, that goes far away to a dark horizon. White lights stand on it in long rows, like pearls." width="100%"></a>
</p>

This is a corner of an FPGA with 176,640 LUTs, and a circuit that multiplies matrices of 64 by 64. Each white light is one of its **4,096 DSPs**. Each thread is a wire that is in use, and there are 1.2 million pieces of them. The proven kernel has checked them all.

It takes 10 minutes on two processor cores and 12 GB of memory. And it is slow, about 2 MHz: every wire of this FPGA is one tile long, where real ones have long wires too. [Thousands of DSPs](docs/scale.md)

## A computer, and a system for it

A machine is a few lines too: a RISC-V processor, memory, devices, and an accelerator with up to 16 lanes. The same lines choose what runs on it.

```scala
import heddle.system.*

val computer = Machine("robot", clock = 20, memory = 64)
  .add(Device.Uart())
  .add(Device.Gpio)
  .add(Device.Pwm)
  .add(Device.Accelerator(lanes = 8))

val firmware = Firmware(computer).enable(Module.Shell, Module.Files()).run("robot")

computer.simulate(firmware.build(), "speed 30\n").text
```

[**Quern**](https://github.com/TwiDev/Quern) is the operating system for these machines: tasks, drivers, files, a shell, and a compiler for the accelerator. Its page shows such a machine at work, wire by wire. [Machines and firmware](docs/system.md)

## How it works

<details>
<summary><b>From a circuit to an image</b></summary>
<br>

| Step | How |
|:--|:--|
| Promises | every `fit` is proven first |
| Logic | gates with six rules, carry chains, sums of products in DSPs, large vectors in memories |
| LUTs | the best few cuts of each gate: fewest levels, then fewest LUTs |
| Places | simulated annealing, or a `Placer` of your own |
| Wires | signals negotiate about wires until nobody shares one |
| Check | the proven kernel, then 32 random cycles against the netlist |

**Only the last step has to be right.** A mistake before it, in your placer or in ours, gives a refusal that names the tile, the signal and the line of source. [More](docs/fabric.md)

</details>

<details>
<summary><b>How <code>prove</code> finds an answer</b></summary>
<br>

The circuit and the claim become one netlist of single bits. Then two searches run side by side. One lays more and more cycles next to each other and looks for a run that breaks the claim. The other looks for facts, with the IC3 method.

A run is replayed on your original functions before you see it. A proof becomes a certificate with every deduction written down, and counts only if the kernel accepts it. If neither search ends in time, the answer is `Unknown`, with the number of cycles that are known to be harmless. [More](docs/prover.md)

</details>

<details>
<summary><b>Modules</b></summary>
<br>

| Module | Job | May use |
|:--|:--|:--|
| [`kernel`](kernel) | checks certificates and images; proven | nothing |
| [`core`](core) | netlists and their meaning | nothing |
| [`language`](language) | Scala functions to netlists, simulation, claims | `core` |
| [`prover`](prover) | proofs, counterexamples, certificates | `kernel`, `core`, `language` |
| [`tools`](tools) | FPGAs, compiler, images | `kernel`, `core`, `language`, `prover` |
| [`hardware`](hardware) | SystemVerilog, its proof, boards | `tools` and what it uses |
| [`system`](system) | computers with RISC-V, their firmware, simulation | `hardware` and what it uses |
| [`search`](search) | the best FPGA for a circuit, kernels | `hardware` and what it uses |
| [`check`](check) | images of a real FPGA against their source | `kernel`, `core`, `prover`, `hardware` |
| [`projects`](projects) | whole projects | everything but `check` |
| [`examples`](examples) | programs that use the public API only | all |

The build enforces the last column.

</details>

## Can you trust it?

| Step | What is known about it |
|:--|:--|
| Your function → netlist | **tested**, on 10,000 random runs for each example. `CrossCheck(circuit)` does the same for yours |
| Netlist → Verilog | **proven** for one circuit at a time, except what `*` means |
| Verilog → bits for an ECP5 | **proven** for each image. You trust Yosys as a reader, and the database of Project Trellis |
| Netlist → gates | **tested**, on 12,000 random circuits, and again on yours each time that it is compiled |
| Gates → image for your own FPGA | **proven** for each image. What is inside a multiplier or a memory is tested |
| The kernel, which accepts the proofs | **proven** by Stainless: 1,232 conditions. With 18 mistakes put into it, one at a time, Stainless refused each |

Two more reviews looked for holes. They found one way to a wrong image, through a memory of an impossible shape, and ten more mistakes. All are fixed, each with a test. [What is proven, tested and assumed](docs/trust.md) says it exactly.

<details>
<summary><b>What the theorems say</b></summary>
<br>

- **Proofs.** If the kernel accepts a certificate, your claim holds on every run: for all inputs, and for any number of cycles.
- **Images.** If the kernel accepts an image, each output leaves from its pad with the right value, on every cycle, whatever comes in. This is proven for every FPGA that one can describe with Heddle, not for a certain one.
- **And not because nothing can run.** For an accepted image, there is a value for every wire on every cycle. Together, the two theorems about images rule out loops. Short circuits cannot be written down at all: each wire has one driver.

They are in [`kernel/proof`](kernel/proof), with the definition of what a circuit does in about 60 lines that a reader has to agree with.

</details>

## Limits

> [!WARNING]
> **Nothing here has run on a real chip or board yet.** Images are checked and circuits are simulated, but nobody has loaded one.

- The prover has been tried on circuits of some thousands of gates, not on industrial designs. Products of two unknown numbers are hard for it.
- `heddle-check` knows the ECP5 only, and no block memories, DSPs or PLLs.
- FPGAs of your own have wires that are one tile long, so large ones are slow.
- Proofs are about logic. Voltages, delays, and what happens while a signal changes are not looked at.
- There is no published package.

It is for research, for teaching, and for a second opinion about an image. For a product, use the tools of the manufacturer, and let `heddle-check` look over their shoulder where it can.

## Questions

<details>
<summary><b>Why not Chisel, SpinalHDL or Clash?</b></summary>
<br>

They describe hardware very well, and they are used for real chips. Take them for that. Heddle is about what comes after the description: a proof of what you claim, in the same language, and a check that the bits for the chip are your circuit. [Beside other tools](docs/comparison.md)

</details>

<details>
<summary><b>Does it replace Vivado or Quartus?</b></summary>
<br>

No. They know everything about the chips of their makers, and what they build is far larger and faster. For a chip that you can buy, Heddle writes SystemVerilog, and other tools do the rest. Its own placer and router are for FPGAs that you describe yourself.

</details>

<details>
<summary><b>Do I have to prove something?</b></summary>
<br>

No. Write circuits, simulate them, and make Verilog. `prove` is one line that you can add when you want to know.

</details>

<details>
<summary><b>Can I use it at work?</b></summary>
<br>

The license allows it. The part that is closest to it is `heddle-check`, as one more look at an image before it ships, for the designs that it can read. [Heddle for companies](docs/industry.md) says what is missing.

</details>

<details>
<summary><b>Why this name?</b></summary>
<br>

An FPGA is a fabric: wires in two directions that cross everywhere. A heddle is the part of a loom that decides which threads go over and which go under. That is what the bits of an image do.

</details>

## Related work

Most ideas in Heddle exist elsewhere:

- [Clash](https://clash-lang.org) describes hardware as pure functions, in Haskell. [Chisel](https://www.chisel-lang.org) builds it with Scala.
- [Filament](https://filamenthdl.com) checks delays with a richer type system.
- [OpenFPGA](https://github.com/lnis-uofu/OpenFPGA), [FABulous](https://github.com/FPGA-Research/FABulous) and PRGA make an FPGA and its tools from one description.
- [PV-Bit](https://www.grafresearch.com/pvbit), BFASST, [fasm2netlist](https://github.com/openXC7/fasm2netlist) and [fpga-bitstream-check](https://github.com/mfatgg/fpga-bitstream-check) compare the bits of an image with a design.
- [Lutsig](https://www.doc.ic.ac.uk/~aloow/papers/cpp2021.pdf) is a proven hardware compiler, down to the mapped netlist.

What we have not found elsewhere is a checker that is itself proven, that works on the bits of the image, and that covers a family of FPGAs instead of one. If you know such a tool, [please say so](https://github.com/TwiDev/heddle/issues/new). [What existed before](docs/prior-work.md)

## Roadmap

- [x] A language, a simulator and a prover, with a proven kernel
- [x] FPGAs of your own, with a compiler, hardware and a search for the best one
- [x] SystemVerilog that is proven equal to the circuit
- [x] Images of a real FPGA, checked against their Verilog
- [x] A RISC-V computer, and an operating system for it
- [ ] **Run on a real board**
- [ ] Block memories and DSPs in `heddle-check`
- [ ] A published package
- [ ] [Loom](loom/README.md), a modern x86-64 processor. It is a draft that has not been compiled yet
- [ ] Other FPGAs than the ECP5

## Documentation

| To understand | To build | To judge |
|:--|:--|:--|
| [What a circuit means](docs/semantics.md) | [From a circuit to an image](docs/fabric.md) | [What is proven, tested and assumed](docs/trust.md) |
| [Which Scala code can become hardware](docs/lifting.md) | [The hardware](docs/hardware.md) | [Beside other tools](docs/comparison.md) |
| [How `prove` works](docs/prover.md) | [Several clocks, several boards](docs/streams.md) | [What existed before](docs/prior-work.md) |
| [Projects](docs/projects.md) | [Thousands of DSPs](docs/scale.md) | [Heddle for companies](docs/industry.md) |
| [An Intel 8080](docs/i8080.md) | [Choosing an FPGA](docs/exploration.md) | [Decisions](docs/decisions.md) |
| [Machines and firmware](docs/system.md) | [Checking images of a real FPGA](docs/check.md) | [Changes](CHANGELOG.md) |

## Contributing

**Try to break it.** A wrong *Proven*, an image that should not have been accepted, or a circuit that gets no answer helps most. An FPGA board helps too: load a file from `./build projects`, and [tell how it went](https://github.com/TwiDev/heddle/issues/new).

A tool or a paper that is missing above is welcome too. For code, open an issue first, and run `./build` and `./build style` before a pull request.

## License

[Apache License 2.0](LICENSE)

Heddle builds on the work of the people behind [Stainless](https://github.com/epfl-lara/stainless), [Yosys](https://github.com/YosysHQ/yosys), [nextpnr](https://github.com/YosysHQ/nextpnr), [Project Trellis](https://github.com/YosysHQ/prjtrellis), [Verilator](https://www.veripool.org/verilator/) and the open [SkyWater process](https://github.com/google/skywater-pdk). Thank you.

<div align="center">
<br>
<img src="assets/logo.svg" alt="" width="42">
<br><br>
</div>
