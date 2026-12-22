package heddle.core

final case class Node(op: Op, sort: Sort)

// A named value entering or leaving a netlist. Ports always carry words.
final case class Port(name: String, width: Int)