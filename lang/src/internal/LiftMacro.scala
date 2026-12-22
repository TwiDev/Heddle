package heddle.internal

import heddle.{Narrow, Wire}
import scala.annotation.tailrec
import scala.quoted.*

/** Reads the body of a Scala function and generates code that builds the same computation as a netlist.
  *
  * The generated code runs when the circuit is built. Whatever does not depend on the function's arguments
  * is left as ordinary Scala and evaluated then; only what depends on them becomes nodes.
  */
object LiftMacro:

  /** The name of the `val` or `def` being initialised, so that circuits are named after it. */
  def enclosingName(using Quotes): Expr[String] =
    import quotes.reflect.*
    @tailrec def named(symbol: Symbol): String =
      if symbol.isNoSymbol || symbol.isPackageDef then "circuit"
      else if symbol.isClassDef then symbol.name.stripSuffix("$").stripSuffix("$package")
      else if symbol.flags.is(Flags.Synthetic) || symbol.name.startsWith("$") || symbol.name == "macro" then named(symbol.owner)
      else symbol.name.trim
    Expr(named(Symbol.spliceOwner))

  def lift(function: Expr[Any])(using quotes: Quotes): Expr[Lifted] =
    import quotes.reflect.*
    '{
      new Lifted:
        def apply(elaborator: Elaborator, arguments: Vector[Hw]): Hw =
          ${
            // The same tree, seen through the quotes of this splice.
            val lifter = new Lifter(using summon[Quotes])('elaborator)
            lifter.function(function.asTerm.asInstanceOf[lifter.q.reflect.Term], 'arguments)
          }
    }

  private final class Lifter(using val q: Quotes)(elaborator: Expr[Elaborator]):
    import q.reflect.*

    /** What a name of the user's function stands for in the generated code. */
    private enum Binding:
      /** Nodes, held by a value of type `Hw`. */
      case Nodes(hw: Term)

      /** An ordinary Scala value, known when the circuit is built. */
      case Known(value: Term)

      /** A local function, expanded where it is called. A lazy value or a parameter passed by name is one without
        * parameters. The parameters in `late` are passed by name.
        */
      case Function(parameters: List[Symbol], body: Term, scope: Scope, late: Set[Symbol] = Set.empty)

    private type Scope = Map[Symbol, Binding]
    import Binding.*

    // Entry point

    def function(term: Term, arguments: Expr[Vector[Hw]]): Expr[Hw] =
      val (parameters, body) = lambda(term).getOrElse(
        stop(
          term,
          "Heddle reads the source of this function, so it must be written here as '(x, y) => ...'.",
          "write the function in place, or call it from one: '(x, y) => f(x, y)' with 'inline def f'"
        )
      )
      val owner  = Symbol.spliceOwner
      val scope  = parameters.zipWithIndex.map((p, i) => p -> Nodes('{ $arguments(${ Expr(i) }) }.asTerm)).toMap
      val result = lift(body, body.tpe.widen, scope, owner).asExprOf[Hw]
      '{ $elaborator.named($result, ${ Expr(s"result (${lineOf(body)})") }) }

    private def lineOf(term: Tree): String = s"${term.pos.sourceFile.name}:${term.pos.startLine + 1}"

    /** The parameters and the body of a function literal. */
    @tailrec private def lambda(term: Term): Option[(List[Symbol], Term)] = term match
      case Inlined(_, Nil, body)                                                                   => lambda(body)
      case Typed(body, _)                                                                          => lambda(body)
      case Block(Nil, body)                                                                        => lambda(body)
      case Block(List(DefDef(_, List(TermParamClause(parameters)), _, Some(body))), Closure(_, _)) =>
        Some((parameters.map(_.symbol), body))
      case _ => None

    // Errors

    private def stop(at: Tree, problem: String, fix: String): Nothing =
      report.errorAndAbort(s"$problem\n\nTo fix it: $fix.", at.pos)

    private def show(tpe: TypeRepr): String = tpe.widen.show(using Printer.TypeReprShortCode)

    private def sourceOf(term: Term): String =
      term.pos.sourceCode.getOrElse(term.show).linesIterator.map(_.trim).mkString(" ")

    private def place(term: Term): (Expr[String], Expr[Int]) =
      (Expr(term.pos.sourceFile.name), Expr(term.pos.startLine + 1))

    // What is known when the circuit is built

    /** Whether a function takes and gives only values that never become wires, such as positions. */
    private def isPlain(parameters: List[Symbol], result: TypeRepr): Boolean =
      parameters.nonEmpty && (result :: parameters.map(_.termRef)).forall(t => wireOf(t.widen).isEmpty)

    private def isKnown(term: Tree, scope: Scope): Boolean =
      var insideFunction = false
      val finder         = new TreeAccumulator[Boolean]:
        def foldTree(known: Boolean, tree: Tree)(owner: Symbol): Boolean =
          known && (tree match
            case id: Ident =>
              scope.get(id.symbol) match
                case Some(Nodes(_) | Function(_, _, _, _)) => false
                case _                                     => true
            // A promise about a constant may be in a place that is never reached, so it must not be checked yet.
            case Select(_, "fit") if tree.symbol.owner.fullName.startsWith("heddle.") && !insideFunction => false
            case DefDef(_, _, _, _)                                                                      =>
              val outside = insideFunction
              insideFunction = true
              try foldOverTree(known, tree)(owner)
              finally insideFunction = outside
            case _ => foldOverTree(known, tree)(owner))
      finder.foldTree(true, term)(Symbol.spliceOwner)

    /** `term` with the names of known values replaced by their counterparts in the generated code. */
    private def known(term: Term, scope: Scope, owner: Symbol): Term =
      val replace = new TreeMap:
        override def transformTerm(tree: Term)(inside: Symbol): Term = tree match
          case id: Ident =>
            (scope.get(id.symbol), aliases.get(id.symbol)) match
              case (Some(Known(value)), _) => again(value)
              case (_, Some(module))       => Ref(module.termSymbol)
              case _                       =>
                refuseVariable(id, id.name)
                super.transformTerm(tree)(inside)
          case Select(_, name) =>
            refuseVariable(tree, name)
            super.transformTerm(tree)(inside)
          case _ => super.transformTerm(tree)(inside)
        override def transformTypeTree(tree: TypeTree)(inside: Symbol): TypeTree = tree match
          case Inferred() => Inferred(unaliased(tree.tpe))
          case _          => super.transformTypeTree(tree)(inside)
      replace.transformTerm(term)(Symbol.spliceOwner).changeOwner(owner)

    private def refuseVariable(at: Term, name: String): Unit =
      if at.symbol.flags.is(Flags.Mutable) then
        stop(at, s"$name is a var, so it may change after the circuit is built.", "use a val; what must be remembered goes in the state")

    private def knownInt(term: Term, scope: Scope, owner: Symbol, what: String): Expr[Int] =
      if isKnown(term, scope) then known(term, scope, owner).asExprOf[Int]
      else
        stop(term, s"$what must be known when the circuit is built, but this one depends on an input.", "use a U instead of an Int")

    private def wireOf(aliased: TypeRepr): Option[Term] =
      val tpe = unaliased(aliased)
      if tpe =:= TypeRepr.of[Nothing] || tpe =:= TypeRepr.of[Null] || tpe =:= TypeRepr.of[Any] then None
      else
        tpe.asType match
          case '[t] => Expr.summon[Wire[t]].map(_.asTerm)

    private def mentionsNothing(tpe: TypeRepr): Boolean = tpe.dealias match
      case AppliedType(_, arguments) => arguments.exists(mentionsNothing)
      case t                         => t =:= TypeRepr.of[Nothing]

    /** Nodes for a value known when the circuit is built. */
    private def constant(term: Term, expected: TypeRepr, scope: Scope, owner: Symbol): Option[Term] =
      val own        = term.tpe.widen
      val candidates = List(expected, own).map(unaliased).filter(t => unaliased(own) <:< t && !mentionsNothing(t))
      candidates.iterator.map(t => wireOf(t).map(t -> _)).collectFirst { case Some(found) => found }.map: (tpe, wire) =>
        tpe.asType match
          case '[t] =>
            '{ $elaborator.constant[t](${ known(term, scope, owner).asExprOf[t] }, ${ wire.asExprOf[Wire[t]] }) }.asTerm

    // Types

    private def is(tpe: TypeRepr, name: String): Boolean = tpe.widen.dealias.baseClasses.exists(_.fullName == name)

    private def isInt(tpe: TypeRepr): Boolean = tpe.widen <:< TypeRepr.of[Int]

    /** The types of the parts of a tuple, a named tuple or a pair. */
    private def partsOf(tpe: TypeRepr): Option[List[TypeRepr]] = tpe.widen.dealias match
      case AppliedType(constructor, List(_, values)) if constructor.typeSymbol.fullName.endsWith("NamedTuple") => partsOf(values)
      case AppliedType(constructor, List(first, rest)) if constructor.typeSymbol.fullName == "scala.*:"        =>
        partsOf(rest).map(first :: _)
      case AppliedType(constructor, parts) if constructor.typeSymbol.fullName.startsWith("scala.Tuple") => Some(parts)
      case AndType(left, right)               => partsOf(left).orElse(partsOf(right))
      case t if t =:= TypeRepr.of[EmptyTuple] => Some(Nil)
      case _                                  => None

    private def argumentsOf(tpe: TypeRepr): List[TypeRepr] = tpe.widen.dealias match
      case AppliedType(_, arguments) => arguments
      case _                         => Nil

    /** A case of an enum, a sealed trait or `Option`: its position among all the cases. */
    private case class Case(index: Int, count: Int)

    private def caseOf(symbol: Symbol): Option[Case] =
      if symbol == Symbol.requiredModule("scala.None") || symbol == Symbol.requiredModule("scala.None").moduleClass then
        Some(Case(0, 2))
      else if symbol == Symbol.requiredClass("scala.Some") then Some(Case(1, 2))
      else if symbol.fullName.startsWith("scala.") then None // Tuples have a sealed parent, but are not cases.
      else
        val self    = if symbol.isTerm && symbol.flags.is(Flags.Module) then symbol.moduleClass else symbol
        val parents =
          if self.isClassDef then self.typeRef.baseClasses.drop(1)
          else self.termRef.widen.dealias.typeSymbol :: Nil
        val found =
          for
            parent <- parents if parent.flags.is(Flags.Sealed)
            children = parent.children
            index    = children.indexWhere(c => c == symbol || c == self || (c.isTerm && c.flags.is(Flags.Module) && c.moduleClass == self))
            if index >= 0
          yield parent -> Case(index, children.size)
        // A class can extend several sealed traits. The one that travels on wires decides how the case is numbered.
        found.filter((parent, _) => hasWire(parent)) match
          case List((_, only))      => Some(only)
          case Nil if hasWire(self) => None // It travels as itself, and not as a case of something.
          case Nil                  => found.headOption.map(_._2)
          case several              =>
            report.errorAndAbort(
              s"${symbol.name} is a case of ${several.map(_._1.name).mkString(" and of ")}, which both travel on wires.\n\n" +
                "To fix it: derive Wire for only one of them."
            )

    /** Whether a class says how its values travel on wires, with `derives Wire` or with a given written by hand. */
    private def hasWire(symbol: Symbol): Boolean =
      def result(tpe: TypeRepr): TypeRepr = tpe match
        case PolyType(_, _, inner)   => result(inner)
        case MethodType(_, _, inner) => result(inner)
        case ByNameType(inner)       => result(inner)
        case other                   => other.widen.dealias
      def gives(member: Symbol): Boolean = result(member.termRef.widen) match
        case AppliedType(wire, List(of)) => wire.typeSymbol.fullName == "heddle.Wire" && of.typeSymbol == symbol
        case _                           => false
      symbol.isClassDef && {
        val companion = symbol.companionModule
        !companion.isNoSymbol && {
          val members = companion.moduleClass.declarations
          members.exists(m => m.name == "derived$Wire" || m.flags.is(Flags.Given) && m.isTerm && gives(m))
        } || !symbol.typeMembers.exists(_.isTypeParam) && wireOf(symbol.typeRef).isDefined
      }

    /** The case that a type is, when it can also travel by itself. A value read from wires then has no case number. */
    private def ownCase(tpe: TypeRepr): Option[Case] =
      val symbol = tpe.widen.dealias.typeSymbol
      if symbol.isClassDef && symbol.flags.is(Flags.Case) && !symbol.fullName.startsWith("scala.") && hasWire(symbol) then caseOf(symbol)
      else None

    /** The case class whose fields this method takes one by one: its constructor, or the `apply` that Scala writes.
      * An `apply` or a constructor written by hand can do anything, so it is not one of these.
      */
    private def constructedClass(function: Symbol): Option[Symbol] =
      val owner = function.owner
      if function.isClassConstructor && owner.flags.is(Flags.Case) then Some(owner).filter(_.primaryConstructor == function)
      else if function.name == "apply" && owner.flags.is(Flags.Module) && function.flags.is(Flags.Synthetic) then
        Some(owner.companionClass).filter(c => !c.isNoSymbol && c.flags.is(Flags.Case))
      else None

    // Calls

    /** A method call with its receiver and all its arguments, including implicit ones. */
    private case class Call(method: Symbol, receiver: Option[Term], types: List[TypeRepr], arguments: List[Term])

    private def callOf(term: Term): Option[Call] =
      @tailrec def unfold(term: Term, types: List[TypeRepr], arguments: List[Term]): Option[Call] = term match
        case Apply(f, more)            => unfold(f, types, more ++ arguments)
        case TypeApply(f, more)        => unfold(f, more.map(_.tpe) ++ types, arguments)
        case Select(receiver, _)       => Some(Call(term.symbol, Some(receiver), types, arguments))
        case Ident(_)                  => Some(Call(term.symbol, None, types, arguments))
        case Inlined(None, Nil, inner) => unfold(inner, types, arguments)
        case _                         => None
      unfold(term, Nil, Nil)

    // Terms

    private def lift(term: Term, expected: TypeRepr, scope: Scope, owner: Symbol): Term =
      val hw = liftTerm(term, expected, scope, owner)
      ownCase(term.tpe).fold(hw)(c => asCase(hw.asExprOf[Hw], c).asTerm)

    private def asCase(value: Expr[Hw], c: Case): Expr[Hw] = '{ $elaborator.asCase($value, ${ Expr(c.index) }, ${ Expr(c.count) }) }

    private def liftTerm(term: Term, expected: TypeRepr, scope: Scope, owner: Symbol): Term = term match
      case NamedField(value, index) =>
        '{ $elaborator.field(${ lift(value, value.tpe.widen, scope, owner).asExprOf[Hw] }, ${ Expr(index) }) }.asTerm
      case Inlined(_, bindings, body) =>
        // An inline method, already expanded. Only the expansion is read: the call itself, which the compiler
        // keeps for error messages, may mention names that no longer exist.
        sequence(withoutAliases(bindings), scope, owner)(lift(body, expected, _, owner))
      case Typed(body, tpt)                                => lift(body, tpt.tpe, scope, owner)
      case Block(statements, body) if lambda(term).isEmpty =>
        sequence(statements, scope, owner)(lift(body, expected, _, owner))
      case NamedArg(_, value)                     => lift(value, expected, scope, owner)
      case Retyped(value)                         => lift(value, value.tpe.widen, scope, owner)
      case _ if term.tpe <:< TypeRepr.of[Nothing] =>
        if callOf(term).forall(_.method.isNoSymbol) then
          // What the compiler leaves in place of code it has already refused. One message is enough.
          '{ throw IllegalStateException("this program does not compile") }.asTerm
        else
          stop(
            term,
            "This gives no value: it stops the program, and a circuit cannot stop.",
            "return an Option, or a case of your enum that says what went wrong"
          )
      case CaseObject(c)             => '{ $elaborator.variant(${ Expr(c.index) }, ${ Expr(c.count) }, Vector.empty) }.asTerm
      case _ if isKnown(term, scope) =>
        constant(term, expected, scope, owner).getOrElse(liftStructure(term, expected, scope, owner))
      case _ => liftStructure(term, expected, scope, owner)

    /** One part of a tuple, `t(0)`, or of a named tuple, `t.name`. Both expand to a search by position, followed
      * by a cast to the type of that part.
      */
    private object NamedField:
      def unapply(term: Term): Option[(Term, Int)] = callOf(term) match
        case Some(Call(cast, Some(found), _, Nil)) if isCast(cast) =>
          callOf(found) match
            case Some(Call(search, _, _, List(tuple, index))) if search.fullName == "scala.runtime.Tuples$.apply" =>
              index.tpe.widenTermRefByName match
                case ConstantType(IntConstant(i)) => Some((withoutCasts(tuple), i))
                case _                            => None
            case _ => None
        case _ => None

    private def isCast(method: Symbol): Boolean = method.name == "asInstanceOf" || method.name == "$asInstanceOf$"

    /** A cast that only changes how a type is written, which Scala adds when it reads tuples and named tuples. */
    private object Retyped:
      def unapply(term: Term): Option[Term] = callOf(term) match
        case Some(Call(cast, Some(value), List(target), Nil)) if isCast(cast) =>
          val sameTuple = partsOf(target).isDefined && partsOf(value.tpe).map(_.size) == partsOf(target).map(_.size)
          Option.when(sameTuple || value.tpe.widen <:< target)(value)
        case _ => None

    @tailrec private def withoutCasts(term: Term): Term = term match
      case Retyped(value) => withoutCasts(value)
      case _              => stripped(term)

    /** A case without fields: `None`, or `Order.Idle`. */
    private object CaseObject:
      def unapply(term: Term): Option[Case] = term match
        case Ident(_) | Select(_, _) => caseOf(term.symbol)
        case _                       => None

    /** Names that the compiler gave to modules while expanding their methods. They disappear with the expansion,
      * so whatever mentions one must mention the module instead.
      */
    private var aliases: Map[Symbol, TermRef] = Map.empty

    /** The definitions of an expansion, without the names it gives to modules. */
    private def withoutAliases(definitions: List[Definition]): List[Definition] =
      definitions.filter:
        case d @ ValDef(_, _, Some(value)) =>
          val target = value match
            case TypeApply(Select(inner, "$asInstanceOf$"), _) => inner
            case other                                         => other
          val isAlias = target.symbol.flags.is(Flags.Module)
          if isAlias then aliases = aliases.updated(d.symbol, target.symbol.termRef)
          !isAlias
        case _ => true

    private def unaliased(tpe: TypeRepr): TypeRepr =
      if aliases.isEmpty then tpe else tpe.substituteTypes(aliases.keys.toList, aliases.values.toList)

    private def liftStructure(term: Term, expected: TypeRepr, scope: Scope, owner: Symbol): Term = term match
      case id: Ident =>
        scope.get(id.symbol) match
          case Some(Nodes(hw))                    => again(hw)
          case Some(Function(Nil, body, home, _)) => expand(id, id.symbol, Nil, Set.empty, body, home, Nil, expected, scope, owner)
          case Some(Function(_, _, _, _))         =>
            stop(term, s"The function ${id.name} is used as a value.", "call it, or write a function in place")
          case Some(Known(_)) | None => notOnWires(term)
      case If(condition, a, b) =>
        val test = liftBoolean(condition, scope, owner)
        '{
          $elaborator.ifElse($test, ${ lift(a, expected, scope, owner).asExprOf[Hw] }, ${ lift(b, expected, scope, owner).asExprOf[Hw] })
        }.asTerm
      case Match(scrutinee, cases) if isKnown(scrutinee, scope) && wireOf(scrutinee.tpe.widen).isEmpty =>
        let(owner, "choice", known(scrutinee, scope, owner)): value =>
          liftKnownCases(term, value, cases, expected, scope, owner)
      case Match(scrutinee, cases) =>
        named(owner, "scrutinee", lift(scrutinee, scrutinee.tpe.widen, scope, owner)): value =>
          liftCases(term, value, scrutinee.tpe.widen, cases, expected, scope, owner)
      case While(_, _) | Assign(_, _) =>
        stop(
          term,
          "A circuit computes everything at once, so it cannot loop or change a variable.",
          "use foldLeft or mapAccumulate on a Vec, or a tail of vals"
        )
      case Return(_, _) => stop(term, "A circuit cannot return early.", "use if and else")
      case Try(_, _, _) => stop(term, "A circuit has no exceptions.", "return an Option")
      case _            =>
        callOf(term) match
          case Some(call) => liftCall(term, call, expected, scope, owner)
          case None       =>
            stop(term, "Heddle cannot turn this expression into hardware.", "use values of Heddle types, if, match, vals and method calls")

    /** One more use of a value. A tree may appear only once in the generated code, so a name is made anew. */
    private def again(hw: Term): Term = hw match
      case Ident(_) => Ref(hw.symbol)
      case _        => hw

    private def notOnWires(term: Term): Nothing =
      val tpe = term.tpe.widen
      if isInt(tpe) then
        stop(term, "An Int has no size in hardware, so it cannot be used here.", "give it a width with U[8](...) or S[8](...)")
      else
        stop(
          term,
          s"${show(tpe)} cannot travel on wires.",
          "add 'derives Wire' to its definition if it is an enum or a case class made of Heddle types"
        )

    private def liftBoolean(term: Term, scope: Scope, owner: Symbol): Expr[Hw] =
      lift(term, TypeRepr.of[Boolean], scope, owner).asExprOf[Hw]

    /** `val name = value`, followed by whatever `use` makes with it. */
    private def let(owner: Symbol, name: String, value: Term)(use: Term => Term): Term =
      val symbol     = Symbol.newVal(owner, name, unaliased(value.tpe.widen), Flags.EmptyFlags, Symbol.noSymbol)
      val definition = ValDef(symbol, Some(value.changeOwner(symbol)))
      // Quotes give their own owner to what is spliced into them, so the owner is set again here.
      Block(List(definition), use(Ref(symbol)).changeOwner(owner))

    /** Stores nodes in a value of the generated code, so that they are built once. */
    private def named(owner: Symbol, name: String, hw: Term)(use: Term => Term): Term =
      hw match
        case Ident(_) => use(hw)
        case _        => let(owner, name, hw)(use(_))

    /** Processes local definitions, then what follows them. */
    private def sequence(statements: List[Statement], scope: Scope, owner: Symbol)(use: Scope => Term): Term =
      statements match
        case Nil                                          => use(scope)
        case (_: Import) :: rest                          => sequence(rest, scope, owner)(use)
        case (d @ ValDef(name, tpt, Some(value))) :: rest =>
          if d.symbol.flags.is(Flags.Mutable) then
            stop(d, s"$name is a var, but nothing changes inside a clock cycle.", "use a val; what must be remembered goes in the state")
          def continue(binding: Binding): Term = sequence(rest, scope.updated(d.symbol, binding), owner)(use)
          lambda(value) match
            case Some((parameters, body)) if !(isPlain(parameters, body.tpe) && isKnown(value, scope)) =>
              continue(Function(parameters, body, scope))
            case _ if isKnown(value, scope) =>
              // Kept as ordinary Scala: it may be an Int used as a position, or a constant for the circuit.
              let(owner, name, known(value, scope, owner))(ref => continue(Known(ref)))
            case _ if d.symbol.flags.is(Flags.Lazy) => continue(Function(Nil, value, scope))
            case _                                  =>
              val hw    = lift(value, tpt.tpe, scope, owner).asExprOf[Hw]
              val label = if name.contains('$') then hw else '{ $elaborator.named($hw, ${ Expr(s"$name (${lineOf(d)})") }) }
              let(owner, name, label.asTerm)(ref => continue(Nodes(ref)))
        case (d @ DefDef(_, clauses, _, Some(body))) :: rest =>
          val parameters = clauses.collect { case TermParamClause(ps) => ps }.flatten
          val late       = parameters.filter(p => isLate(p.tpt.tpe)).map(_.symbol).toSet
          val isOrdinary = (body.tpe :: parameters.map(_.tpt.tpe)).forall(t => wireOf(t.widen).isEmpty) &&
            clauses.forall { case TermParamClause(_) => true; case _ => false } &&
            isKnown(body, scope.updated(d.symbol, Known(Ref(d.symbol))))
          if isOrdinary && clauses.isEmpty then
            let(owner, d.name, known(body, scope, owner))(ref => sequence(rest, scope.updated(d.symbol, Known(ref)), owner)(use))
          else if isOrdinary then
            // A function on ordinary values, such as positions, becomes one of the generated code.
            val lists                                          = clauses.collect { case TermParamClause(ps) => ps }
            def signature(lists: List[List[ValDef]]): TypeRepr = lists match
              case Nil           => body.tpe.widen
              case first :: more => MethodType(first.map(_.name))(_ => first.map(_.tpt.tpe), _ => signature(more))
            val plain  = Symbol.newMethod(owner, d.name, signature(lists))
            val self   = scope.updated(d.symbol, Known(Ref(plain)))
            val copied = DefDef(
              plain,
              arguments =>
                val names = parameters.map(_.symbol).zip(arguments.flatten.map(a => Known(a.asInstanceOf[Term])))
                Some(known(body, self ++ names, plain))
            )
            Block(List(copied), sequence(rest, self, owner)(use).changeOwner(owner))
          else sequence(rest, scope.updated(d.symbol, Function(parameters.map(_.symbol), body, scope, late)), owner)(use)
        case (definition @ (TypeDef(_, _) | ClassDef(_, _, _, _, _))) :: _ =>
          stop(definition, "A type cannot be defined inside a circuit.", "define it before the circuit")
        case (term: Term) :: rest if isUnit(term)                                        => sequence(rest, scope, owner)(use)
        case (command @ (While(_, _) | Assign(_, _) | Try(_, _, _) | Return(_, _))) :: _ =>
          liftStructure(command.asInstanceOf[Term], TypeRepr.of[Unit], scope, owner)
        case other :: _ =>
          stop(other, "This statement has no effect in hardware.", "remove it; to check something, state a property with always")

    /** Whether a parameter is passed by name: `=> T`. */
    private def isLate(tpe: TypeRepr): Boolean = tpe match
      case ByNameType(_) => true
      case _             => false

    private def isUnit(term: Term): Boolean = term match
      case Literal(UnitConstant()) => true
      case _                       => false

    // Patterns

    /** What a pattern needs to know: whether it matches, and what its names stand for. */
    private case class Matched(test: Option[Expr[Hw]], scope: Scope)

    private def liftCases(
        whole: Term,
        value: Term,
        tpe: TypeRepr,
        cases: List[CaseDef],
        expected: TypeRepr,
        scope: Scope,
        owner: Symbol
    ): Term =
      val complete                         = covers(cases.collect { case CaseDef(pattern, None, _) => pattern }, tpe)
      def next(cases: List[CaseDef]): Term = (cases: @unchecked) match
        case CaseDef(pattern, guard, body) :: rest =>
          val matched = matches(pattern, value.asExprOf[Hw], tpe, scope, owner)
          val test    = guard match
            case None    => matched.test
            case Some(g) =>
              val also = liftBoolean(g, matched.scope, owner)
              Some(matched.test.fold(also)(t => '{ $elaborator.and($t, $also) }))
          val result = lift(body, expected, matched.scope, owner).asExprOf[Hw]
          (test, rest) match
            case (None, _)                  => result.asTerm
            case (Some(_), Nil) if complete => result.asTerm
            case (Some(t), Nil)             =>
              val (file, line) = place(whole)
              '{
                $elaborator.promise($t, "one of the cases of this match applies", $file, $line)
                $result
              }.asTerm
            case (Some(t), _) => '{ $elaborator.ifElse($t, $result, ${ next(rest).asExprOf[Hw] }) }.asTerm
      next(cases)

    /** A `match` on an ordinary value, such as an Int parameter. It is decided when the circuit is built. */
    private def liftKnownCases(whole: Term, value: Term, cases: List[CaseDef], expected: TypeRepr, scope: Scope, owner: Symbol): Term =
      def test(pattern: Tree): (Expr[Boolean], Scope) = pattern match
        case Wildcard()         => ('{ true }, scope)
        case b @ Bind(_, inner) =>
          val (applies, names) = test(inner)
          (applies, names.updated(b.symbol, Known(value)))
        case Alternatives(options) => (options.map(test(_)._1).reduce((a, b) => '{ $a || $b }), scope)
        case constant: Term        => ('{ ${ again(value).asExpr } == ${ known(constant, scope, owner).asExpr } }, scope)
        case _                     =>
          stop(
            pattern,
            "When a match is decided while the circuit is built, its patterns can only be constants and names.",
            "use if and else"
          )
      cases match
        case Nil =>
          wireOf(expected) match
            case Some(wire) =>
              val (file, line) = place(whole)
              '{ $elaborator.unmatched(${ again(value).asExpr }, ${ wire.asExprOf[Wire[?]] }.shape, $file, $line) }.asTerm
            case None => '{ throw MatchError(${ again(value).asExpr }) }.asTerm
        case CaseDef(pattern, guard, body) :: rest =>
          val (applies, names) = test(pattern)
          val also             = guard match
            case Some(g) if !isKnown(g, names) =>
              stop(g, "This guard depends on an input, but the match does not.", "move the condition inside, with if and else")
            case Some(g) => known(g, names, owner).asExprOf[Boolean]
            case None    => '{ true }
          '{
            if $applies && $also then ${ lift(body, expected, names, owner).asExprOf[Hw] }
            else ${ liftKnownCases(whole, value, rest, expected, scope, owner).asExprOf[Hw] }
          }.asTerm

    private def matches(pattern: Tree, raw: Expr[Hw], tpe: TypeRepr, scope: Scope, owner: Symbol): Matched =
      val value                                          = ownCase(tpe).fold(raw)(asCase(raw, _))
      def test(condition: Expr[Hw])                      = Matched(Some(condition), scope)
      def isCase(c: Case)                                = '{ $elaborator.isCase($value, ${ Expr(c.index) }) }
      def both(a: Option[Expr[Hw]], b: Option[Expr[Hw]]) = (a, b) match
        case (Some(x), Some(y)) => Some('{ $elaborator.and($x, $y) })
        case _                  => a.orElse(b)
      def fields(first: Option[Expr[Hw]], parts: List[(Tree, Expr[Hw], TypeRepr)]) =
        parts.foldLeft(Matched(first, scope)): (sofar, part) =>
          val next = matches(part._1, part._2, part._3, sofar.scope, owner)
          Matched(both(sofar.test, next.test), next.scope)

      pattern match
        case Wildcard()             => Matched(None, scope)
        case Typed(Wildcard(), tpt) => typeTest(pattern, tpt.tpe, tpe, value, scope)
        case TypedOrTest(inner, _)  => matches(inner, value, tpe, scope, owner)
        case Typed(inner, _)        => matches(inner, value, tpe, scope, owner)
        case b @ Bind(_, inner)     =>
          val rest = matches(inner, value, tpe, scope, owner)
          rest.copy(scope = rest.scope.updated(b.symbol, Nodes(value.asTerm)))
        case Alternatives(options) =>
          val tests = options.map(matches(_, value, tpe, scope, owner).test)
          if tests.exists(_.isEmpty) then Matched(None, scope)
          else test(tests.flatten.reduce((a, b) => '{ $elaborator.or($a, $b) }))
        case Literal(BooleanConstant(true))  => test(value)
        case Literal(BooleanConstant(false)) => test('{ $elaborator.not($value) })
        case Unapply(extractor, _, parts)    =>
          val module = extractorModule(extractor)
          val target = module.companionClass
          partsOf(tpe) match
            case Some(types) if target.fullName.startsWith("scala.Tuple") =>
              fields(None, parts.zip(types).zipWithIndex.map { case ((p, t), i) => (p, '{ $elaborator.field($value, ${ Expr(i) }) }, t) })
            case _ if target.isNoSymbol || !target.flags.is(Flags.Case) || !isWrittenByScala(extractor) =>
              stop(
                pattern,
                "Only patterns of case classes, enums, tuples and options can be read as hardware.",
                "match on the value itself, or test it with if"
              )
            case _ =>
              val instance = instanceOf(target, tpe)
              val types    = target.caseFields.map(instance.memberType(_).widen)
              val used     = parts.zipWithIndex.map:
                case (NamedArg(name, inner), _) => inner -> target.caseFields.indexWhere(_.name == name)
                case (part, i)                  => part  -> i
              caseOf(target) match
                case Some(c) => fields(Some(isCase(c)), used.map((p, i) => (p, caseField(value, c, i, types(i)), types(i))))
                case None    => fields(None, used.map((p, i) => (p, '{ $elaborator.field($value, ${ Expr(i) }) }, types(i))))
        case id: Term =>
          // Scala compares with ==, which must mean the same here.
          refuseOwnEquals(pattern, tpe)
          caseOf(id.symbol) match
            case Some(c) if !scope.contains(id.symbol) =>
              test(isCase(c))
            case _ => test('{ $elaborator.equal($value, ${ lift(id, tpe, scope, owner).asExprOf[Hw] }) })
        case _ => stop(pattern, "Heddle cannot read this pattern.", "match on cases, tuples, constants and names")

    private def typeTest(at: Tree, target: TypeRepr, tpe: TypeRepr, value: Expr[Hw], scope: Scope): Matched =
      if tpe <:< target then Matched(None, scope)
      else
        caseOf(target.typeSymbol) match
          case Some(c) => Matched(Some('{ $elaborator.isCase($value, ${ Expr(c.index) }) }), scope)
          case None    => stop(at, "The type of a value is not known in hardware, except for the cases of an enum.", "match on the cases")

    /** Whether an `unapply` is the one that comes with a case class, which gives the fields as they are. */
    @tailrec private def isWrittenByScala(extractor: Tree): Boolean = extractor match
      case TypeApply(f, _)  => isWrittenByScala(f)
      case Inlined(_, _, f) => isWrittenByScala(f)
      case other            => other.symbol.flags.is(Flags.Synthetic)

    /** The object `C` of a pattern `C(...)`. */
    private def extractorModule(extractor: Tree): Symbol = extractor match
      case Select(module, "unapply") => module.symbol
      case TypeApply(f, _)           => extractorModule(f)
      case Inlined(_, _, f)          => extractorModule(f)
      case other                     => other.symbol.owner.companionModule

    /** `target` applied to the type arguments it has inside `tpe`, such as `Some[U[4]]` for `Option[U[4]]`. */
    private def instanceOf(target: Symbol, tpe: TypeRepr): TypeRepr =
      val own = tpe.widen.dealias
      if own.typeSymbol == target then own
      else if target.typeMembers.exists(_.isTypeParam) && argumentsOf(own).nonEmpty then target.typeRef.appliedTo(argumentsOf(own))
      else target.typeRef

    private def caseField(value: Expr[Hw], c: Case, field: Int, tpe: TypeRepr): Expr[Hw] =
      val shape = wireOf(tpe) match
        case Some(wire) => '{ ${ wire.asExprOf[Wire[?]] }.shape }
        case None       => '{ throw IllegalStateException("this case is never built") }
      '{ $elaborator.caseField($value, ${ Expr(c.index) }, ${ Expr(field) }, $shape) }

    /** Whether some pattern applies to every value of `tpe`, judging one level of cases. */
    private def covers(patterns: List[Tree], tpe: TypeRepr): Boolean =
      def isTotal(pattern: Tree): Boolean = pattern match
        case Wildcard()             => true
        case Bind(_, inner)         => isTotal(inner)
        case Typed(Wildcard(), tpt) => tpe <:< tpt.tpe
        case Typed(inner, _)        => isTotal(inner)
        case TypedOrTest(inner, _)  => isTotal(inner)
        case Alternatives(options)  => options.exists(isTotal)
        case Unapply(e, _, parts)   =>
          val target = extractorModule(e).companionClass
          (target.fullName.startsWith("scala.Tuple") || (target.flags.is(Flags.Case) && caseOf(target).isEmpty)) && parts.forall(isAny)
        case _ => false
      def isAny(pattern: Tree): Boolean = pattern match
        case NamedArg(_, inner)   => isAny(inner)
        case Wildcard()           => true
        case Bind(_, inner)       => isAny(inner)
        case Unapply(e, _, parts) =>
          extractorModule(e).companionClass.fullName.startsWith("scala.Tuple") && parts.forall(isAny)
        case Typed(Wildcard(), _) => false
        case _                    => false
      def casesOf(pattern: Tree): List[Case] = pattern match
        case Bind(_, inner)                              => casesOf(inner)
        case Typed(Wildcard(), tpt)                      => caseOf(tpt.tpe.typeSymbol).toList
        case Typed(inner, _)                             => casesOf(inner)
        case TypedOrTest(inner, _)                       => casesOf(inner)
        case Alternatives(options)                       => options.flatMap(casesOf)
        case Unapply(e, _, parts) if parts.forall(isAny) => caseOf(extractorModule(e).companionClass).toList
        case Unapply(_, _, _)                            => Nil
        case Literal(_)                                  => Nil
        case id: Term                                    => caseOf(id.symbol).toList
        case _                                           => Nil
      def literals(pattern: Tree): List[Boolean] = pattern match
        case Literal(BooleanConstant(b)) => List(b)
        case Alternatives(options)       => options.flatMap(literals)
        case _                           => Nil
      val found = patterns.flatMap(casesOf)
      patterns.exists(isTotal) ||
      found.headOption.exists(c => found.map(_.index).toSet.size == c.count) ||
      patterns.flatMap(literals).toSet.size == 2

    // Method calls

    private def liftCall(term: Term, call: Call, expected: TypeRepr, scope: Scope, owner: Symbol): Term =
      val Call(method, receiver, types, arguments) = call
      val name                                     = method.name
      val methodHome                               = method.maybeOwner.fullName

      def hw(t: Term, expected: TypeRepr): Expr[Hw] =
        if isInt(t.tpe) then
          if callOf(t).exists(c => c.method.name == "length" && c.receiver.exists(r => is(r.tpe, "heddle.Vec"))) then
            stop(t, "The length of a Vec is an Int, which has no size in hardware.", "write the number")
          '{ $elaborator.integer(${ knownInt(t, scope, owner, "This number") }) }
        else lift(t, expected, scope, owner).asExprOf[Hw]

      /** A value that ends up beside others, where a plain Int would not be equal to a U of the same value. */
      def part(t: Term, expected: TypeRepr): Expr[Hw] =
        if isInt(t.tpe) then
          stop(t, "An Int has no size in hardware, so it cannot be used here.", "write U[8](n) or S[8](n), with the right width")
        else lift(t, expected, scope, owner).asExprOf[Hw]
      def value(t: Term): Expr[Hw]          = hw(t, t.tpe.widen)
      def self: Expr[Hw]                    = value(receiver.get)
      def argument(i: Int): Expr[Hw]        = value(arguments(i))
      def position(i: Int): Expr[Int]       = knownInt(arguments(i), scope, owner, "A position given as an Int")
      def length(i: Int): Expr[Int]         = '{ ${ known(arguments(i), scope, owner).asExprOf[ValueOf[? <: Int]] }.value }
      def one(i: Int): Expr[Hw => Hw]       = function1(arguments(i), scope, owner)
      def two(i: Int): Expr[(Hw, Hw) => Hw] = function2(arguments(i), scope, owner)
      def unknown: Nothing                  =
        val home = receiver.filterNot(_.symbol.flags.is(Flags.Module)).map(r => s" of ${show(r.tpe)}").getOrElse("")
        stop(
          term,
          s"Heddle cannot see the source of '$name'$home, so it cannot turn it into hardware.",
          "make it an 'inline def', a local 'def', or a circuit of its own with Circuit.pure"
        )

      val result: Expr[Hw] =
        scope.get(method) match
          case Some(Function(parameters, body, home, late)) if receiver.isEmpty =>
            return expand(term, method, parameters, late, body, home, arguments, expected, scope, owner)
          case _ => ()
        // A function held by a val: `f(x)` is `f.apply(x)`.
        receiver.map(stripped).flatMap(r => scope.get(r.symbol)) match
          case Some(Function(parameters, body, home, late)) if name == "apply" =>
            return expand(term, receiver.get.symbol, parameters, late, body, home, arguments, expected, scope, owner)
          case _ => ()

        // Equality is the same for every type.
        if (name == "==" || name == "!=") && receiver.isDefined && arguments.size == 1 then
          val (left, right) = (receiver.get, arguments.head)
          val same          = '{ $elaborator.equal(${ hw(left, right.tpe.widen) }, ${ hw(right, left.tpe.widen) }) }
          comparable(term, left.tpe, right.tpe, direct = true)
          if name == "==" then same else '{ $elaborator.not($same) }
        else if receiver.exists(r => r.tpe.widen <:< TypeRepr.of[Boolean]) then
          name match
            case "&&"      => '{ $elaborator.and($self, ${ argument(0) }) }
            case "||"      => '{ $elaborator.or($self, ${ argument(0) }) }
            case "&"       => '{ $elaborator.bothOf($self, ${ argument(0) }) }
            case "|"       => '{ $elaborator.oneOf($self, ${ argument(0) }) }
            case "^"       => '{ $elaborator.xor($self, ${ argument(0) }) }
            case "unary_!" => '{ $elaborator.not($self) }
            case _         => unknown
        else if methodHome == "heddle.U" || methodHome == "heddle.S" then
          if name == "value" then
            stop(term, "The value of a number is a BigInt, which has no size in hardware.", "compute with the U or the S itself")
          liftNumber(term, call, scope, owner, unknown)
        else if (methodHome == "heddle.U$" || methodHome == "heddle.S$") && name == "apply" then
          stop(
            term,
            "This number depends on an input, but U(...) and S(...) are for numbers known when the circuit is built.",
            "compute with the U or the S itself, and change its width with fit, clamp, wrap or extend"
          )
        else if methodHome == "heddle.Vec" then
          name match
            case "apply" if isInt(arguments(0).tpe) => '{ $elaborator.at($self, ${ position(0) }) }
            case "apply"                            => '{ $elaborator.read($self, ${ argument(0) }) }
            case "at"                               => '{ $elaborator.at($self, ${ position(0) }) }
            case "head"                             => '{ $elaborator.at($self, 0) }
            case "last"                             => '{ $elaborator.last($self) }
            case "map"                              => '{ $elaborator.map($self, ${ one(0) }) }
            case "mapWithPosition"                  => '{ $elaborator.mapWithPosition($self, ${ positioned2(arguments(0), scope, owner) }) }
            case "zip"                              => '{ $elaborator.zip($self, ${ argument(0) }) }
            case "foldLeft"                         => '{ $elaborator.foldLeft($self, ${ part(arguments(0), types.head) }, ${ two(1) }) }
            case "reduce"                           => '{ $elaborator.reduce($self, ${ two(0) }) }
            case "mapAccumulate" => '{ $elaborator.mapAccumulate($self, ${ part(arguments(0), types.head) }, ${ two(1) }) }
            case "exists"        => '{ $elaborator.exists($self, ${ one(0) }) }
            case "forall"        => '{ $elaborator.forall($self, ${ one(0) }) }
            case "++"            => '{ $elaborator.join($self, ${ argument(0) }) }
            case ":+"            => '{ $elaborator.append($self, ${ argument(0) }) }
            case "+:"            => '{ $elaborator.prepend(${ argument(0) }, $self) }
            case "push"          => '{ $elaborator.push($self, ${ argument(0) }) }
            case "updated" if isInt(arguments(0).tpe) => '{ $elaborator.replaceAt($self, ${ position(0) }, ${ argument(1) }) }
            case "updated"                            => '{ $elaborator.replace($self, ${ argument(0) }, ${ argument(1) }) }
            case "reverse"                            => '{ $elaborator.reverse($self) }
            case _                                    => unknown
        else if methodHome == "heddle.Vec$" then
          name match
            case "fill"     => '{ $elaborator.fill(${ length(0) }, ${ part(arguments(1), types(1)) }) }
            case "tabulate" => '{ $elaborator.tabulate(${ length(0) }, ${ positioned1(arguments(1), scope, owner) }) }
            case "listed"   =>
              arguments.head match
                case Varargs1(items) => '{ $elaborator.tuple(Vector(${ Varargs(items.map(part(_, types(1)))) }*)) }
                case _               => unknown
            case _ => unknown
        else if method.flags.is(Flags.ExtensionMethod) && methodHome.startsWith("heddle.") then
          name match
            case "asUnsigned" => '{ $elaborator.fromBits(${ argument(0) }) }
            case "sum"        => '{ $elaborator.total(${ argument(0) }, ${ numberOf(term.tpe) }) }
            case "dot"        => '{ $elaborator.dot(${ argument(0) }, ${ argument(1) }, ${ numberOf(term.tpe) }) }
            case "apply" if receiver.isEmpty || !isKnown(receiver.get, scope) => unknown
            case "apply"                                                      => instantiate(arguments(0), arguments(1), scope, owner)
            case _                                                            => unknown
        else if receiver.exists(r => is(r.tpe, "scala.Option")) && !method.flags.is(Flags.CaseAccessor) then
          name match
            case "isDefined" | "nonEmpty" => '{ $elaborator.isDefined($self) }
            case "isEmpty"                => '{ $elaborator.isEmpty($self) }
            case "getOrElse"              => '{ $elaborator.getOrElse($self, ${ part(arguments(0), types.head) }) }
            case "orElse"                 => '{ $elaborator.orElse($self, ${ argument(0) }) }
            case "map"                    => '{ $elaborator.mapOption($self, ${ one(0) }) }
            case "exists"                 => '{ $elaborator.existsOption($self, ${ one(0) }) }
            case "forall"                 => '{ $elaborator.forallOption($self, ${ one(0) }) }
            case "contains"               =>
              comparable(term, argumentsOf(receiver.get.tpe).headOption.getOrElse(TypeRepr.of[Any]), arguments(0).tpe.widen, direct = false)
              '{ $elaborator.containsOption($self, ${ argument(0) }) }
            case "get" => stop(term, "The option may be empty, and hardware has no exceptions.", "use getOrElse or match")
            case _     => unknown
        else
          constructedClass(method) match
            case Some(target) => liftConstruction(target, term, arguments, expected, scope, owner)
            case None         =>
              receiver match
                case Some(r) if name.matches("_\\d+") && partsOf(r.tpe).isDefined =>
                  '{ $elaborator.field($self, ${ Expr(name.drop(1).toInt - 1) }) }
                case Some(r) if name == "apply" && partsOf(r.tpe).isDefined && arguments.size == 1 =>
                  '{ $elaborator.field($self, ${ position(0) }) }
                case Some(r) if name == "copy" && r.tpe.widen.dealias.typeSymbol.flags.is(Flags.Case) && method.flags.is(Flags.Synthetic) =>
                  val target = r.tpe.widen.dealias.typeSymbol
                  liftConstruction(target, term, arguments.filterNot(isEvidence), r.tpe.widen, scope, owner)
                case Some(r) if name.startsWith("copy$default$") =>
                  liftField(r, name.stripPrefix("copy$default$").toInt - 1, scope, owner)
                case Some(r) if r.tpe.widen.dealias.typeSymbol.caseFields.contains(method) =>
                  liftField(r, r.tpe.widen.dealias.typeSymbol.caseFields.indexOf(method), scope, owner)
                case Some(r) if name == "->" =>
                  val left = callOf(r).flatMap(_.arguments.headOption).getOrElse(r)
                  '{ $elaborator.tuple(Vector(${ value(left) }, ${ argument(0) })) }
                case _ => unknown
      result.asTerm

    /** The width and the sign of a number type, if they are known here. */
    private def numberOf(tpe: TypeRepr): Expr[Option[Narrow[?]]] = tpe.widen.asType match
      case '[t] =>
        Expr.summon[Narrow[t]] match
          case Some(narrow) => '{ Some($narrow) }
          case None         => '{ None }

    private object Varargs1:
      def unapply(term: Term): Option[List[Term]] = term match
        case Repeated(items, _)     => Some(items)
        case Typed(inner, _)        => unapply(inner)
        case Inlined(_, Nil, inner) => unapply(inner)
        case _                      => None

    private def isEvidence(term: Term): Boolean = term.tpe.widen <:< TypeRepr.of[ValueOf[?]]

    /** Refuses comparisons whose answer in Scala does not depend on what the values stand for.
      *
      * @param direct
      *   whether `==` itself compares the two, which also accepts a `U` or an `S` with an `Int`
      */
    private def comparable(at: Term, left: TypeRepr, right: TypeRepr, direct: Boolean): Unit =
      def refuse(why: String) =
        stop(at, s"Values of types ${show(left)} and ${show(right)} are never equal$why.", "compare values of the same type")
      def length(t: TypeRepr) = argumentsOf(t).headOption.map(_.widenTermRefByName.dealias).collect { case ConstantType(IntConstant(n)) =>
        n
      }
      def family(t: TypeRepr) = t.baseClasses.filter(c => c.flags.is(Flags.Sealed) || c.flags.is(Flags.Case))
      def check(a: TypeRepr, b: TypeRepr, direct: Boolean): Unit =
        def both(name: String) = is(a, name) && is(b, name)
        if both("heddle.U") || both("heddle.S") || isBoolean(a) && isBoolean(b) then ()
        else if is(a, "heddle.U") && is(b, "heddle.S") || is(a, "heddle.S") && is(b, "heddle.U") then
          stop(at, "A U and an S are never equal in Scala, even when they are the same number.", "convert the U with toSigned first")
        else if isInt(a) || isInt(b) then
          (if !direct then refuse(", because an Int is not a U or an S")
        )
        else if both("heddle.Vec") then
          if length(a).zip(length(b)).exists(_ != _) then refuse(", because their lengths differ")
          check(argumentsOf(a)(1), argumentsOf(b)(1), direct = false)
        else
          (partsOf(a), partsOf(b)) match
            case (Some(x), Some(y)) =>
              if x.size != y.size then refuse("")
              for (p, q) <- x.zip(y) do check(p, q, direct = false)
            case _ =>
              val shared = family(a).filter(family(b).contains)
              if shared.isEmpty then refuse("")
              // Both sides are seen as their common parent: `Some[U[4]]` and `Option[S[4]]` as options of different things.
              for parent <- shared; (p, q) <- argumentsOf(a.baseType(parent)).zip(argumentsOf(b.baseType(parent))) do
                if wireOf(p).isDefined && wireOf(q).isDefined then check(p, q, direct = false)
      check(left.widen.dealias, right.widen.dealias, direct)
      for t <- List(left, right) do refuseOwnEquals(at, t)

    /** Refuses types where some class decides for itself what is equal: Heddle compares the fields. */
    private def refuseOwnEquals(at: Tree, tpe: TypeRepr): Unit =
      val seen                       = scala.collection.mutable.HashSet.empty[Symbol]
      def visit(tpe: TypeRepr): Unit =
        argumentsOf(tpe).foreach(visit)
        visitClass(tpe.widen.dealias.typeSymbol, tpe)
      def visitClass(symbol: Symbol, tpe: TypeRepr): Unit =
        val isForeign = List("scala.", "java.", "heddle.U", "heddle.S", "heddle.Vec").exists(symbol.fullName.startsWith)
        if symbol.isClassDef && !isForeign && seen.add(symbol) then
          for
            home  <- symbol.typeRef.baseClasses if !home.fullName.startsWith("scala.") && !home.fullName.startsWith("java.")
            found <- home.declaredMethod("equals") if !found.flags.is(Flags.Synthetic)
          do stop(at, s"${symbol.name} has its own 'equals', which Heddle does not read.", "compare the fields")
          symbol.caseFields.foreach(field => visit(tpe.memberType(field)))
          if symbol.flags.is(Flags.Sealed) then
            for child <- symbol.children do
              val self = if child.isTerm && child.flags.is(Flags.Module) then child.moduleClass else child
              if self.isClassDef then visitClass(self, self.typeRef)
      visit(tpe)

    private def isBoolean(tpe: TypeRepr): Boolean = tpe.widen <:< TypeRepr.of[Boolean]

    private def liftField(value: Term, index: Int, scope: Scope, owner: Symbol): Expr[Hw] =
      val target = value.tpe.widen.dealias.typeSymbol
      val inner  = lift(value, value.tpe.widen, scope, owner).asExprOf[Hw]
      caseOf(target) match
        case Some(c) => caseField(inner, c, index, value.tpe.widen.dealias.memberType(target.caseFields(index)).widen)
        case None    => '{ $elaborator.field($inner, ${ Expr(index) }) }

    private def liftConstruction(
        target: Symbol,
        at: Term,
        arguments: List[Term],
        expected: TypeRepr,
        scope: Scope,
        owner: Symbol
    ): Expr[Hw] =
      val names = target.caseFields.map(_.name)
      if arguments.size < names.size then
        stop(at, s"${target.name} is not built directly from its fields here.", "give every field of the case class")
      val parts  = partsOf(expected)
      val given_ = arguments.take(names.size).zipWithIndex.map: (argument, i) =>
        val index = argument match
          case NamedArg(name, _) => names.indexOf(name)
          case _                 => i
        val wanted = parts match
          case Some(types) if types.size == names.size => types(index)
          case _ if target.fullName == "scala.Some"    => argumentsOf(expected).headOption.getOrElse(argument.tpe.widen)
          case _                                       => argument.tpe.widen
        index -> lift(argument, wanted, scope, owner).asExprOf[Hw]
      val fields = Varargs(given_.sortBy(_._1).map(_._2))
      caseOf(target) match
        case Some(c) => '{ $elaborator.variant(${ Expr(c.index) }, ${ Expr(c.count) }, Vector($fields*)) }
        case None    => '{ $elaborator.tuple(Vector($fields*)) }

    private def liftNumber(term: Term, call: Call, scope: Scope, owner: Symbol, unknown: => Nothing): Expr[Hw] =
      val Call(method, receiver, _, arguments) = call
      def hw(t: Term): Expr[Hw]                =
        if isInt(t.tpe) then '{ $elaborator.integer(${ knownInt(t, scope, owner, "This number") }) }
        else lift(t, t.tpe.widen, scope, owner).asExprOf[Hw]
      val self                    = hw(receiver.get)
      def that: Expr[Hw]          = hw(arguments.head)
      def thatIsInt               = isInt(arguments.head.tpe)
      def places                  = knownInt(arguments.head, scope, owner, "A constant position or shift")
      def narrow: Expr[Narrow[?]] = known(arguments.last, scope, owner).asExprOf[Narrow[?]]
      method.name match
        case "+" | "plus"      => '{ $elaborator.add($self, $that) }
        case "-" | "minus"     => '{ $elaborator.subtract($self, $that) }
        case "*" | "times"     => '{ $elaborator.multiply($self, $that) }
        case "unary_-"         => '{ $elaborator.negate($self) }
        case "<"               => '{ $elaborator.less($self, $that) }
        case "<="              => '{ $elaborator.lessOrEqual($self, $that) }
        case ">"               => '{ $elaborator.greater($self, $that) }
        case ">="              => '{ $elaborator.greaterOrEqual($self, $that) }
        case "&" | "bitAnd"    => '{ $elaborator.bitAnd($self, $that) }
        case "|" | "bitOr"     => '{ $elaborator.bitOr($self, $that) }
        case "^" | "bitXor"    => '{ $elaborator.bitXor($self, $that) }
        case "unary_~"         => '{ $elaborator.complement($self) }
        case ">>" if thatIsInt => '{ $elaborator.shiftRight($self, $places) }
        case ">>"              => '{ $elaborator.shiftRightBy($self, $that) }
        case "shiftedLeft"     => '{ $elaborator.shiftLeft($self, $places) }
        case "apply"           => '{ $elaborator.testBit($self, $places) }
        case "bits"            => '{ $elaborator.bits($self) }
        case "abs"             => '{ $elaborator.absolute($self) }
        case "min"             => '{ $elaborator.minimum($self, $that) }
        case "max"             => '{ $elaborator.maximum($self, $that) }
        case "toSigned"        => '{ $elaborator.toSigned($self) }
        case "asSigned"        => '{ $elaborator.reinterpret($self, signed = true) }
        case "asUnsigned"      => '{ $elaborator.reinterpret($self, signed = false) }
        case "wrap"            => '{ $elaborator.wrap($self, $narrow) }
        case "clamp"           => '{ $elaborator.clamp($self, $narrow) }
        case "extend"          =>
          term.tpe.widen.asType match
            case '[t] =>
              Expr.summon[Narrow[t]] match
                case Some(to) => '{ $elaborator.extend($self, $to.width) }
                case None     => stop(term, "The new width is not known.", "write it out, for example extend[16]")
        case "fit" =>
          val (file, line) = place(term)
          '{ $elaborator.fit($self, $narrow, ${ Expr(sourceOf(term)) }, $file, $line) }
        case _ => unknown

    /** Uses a circuit without state as a function. */
    private def instantiate(circuit: Term, argument: Term, scope: Scope, owner: Symbol): Expr[Hw] =
      if !isKnown(circuit, scope) then
        stop(circuit, "The circuit itself cannot depend on an input.", "choose between the results of two circuits instead")
      val input = lift(argument, argument.tpe.widen, scope, owner).asExprOf[Hw]
      '{ $elaborator.call(${ known(circuit, scope, owner).asExprOf[heddle.Circuit[?, ?]] }, $input) }

    // Local functions

    private var expanding: List[Symbol] = Nil

    private def expand(
        at: Term,
        method: Symbol,
        parameters: List[Symbol],
        late: Set[Symbol],
        body: Term,
        home: Scope,
        arguments: List[Term],
        expected: TypeRepr,
        scope: Scope,
        owner: Symbol
    ): Term =
      if expanding.contains(method) then
        stop(at, s"${method.name} calls itself, so its hardware would never end.", "use foldLeft, reduce or tabulate on a Vec")
      def bind(pairs: List[(Symbol, Term)], inside: Scope): Term = pairs match
        case Nil =>
          expanding = method :: expanding
          try lift(body, expected, inside, owner)
          finally expanding = expanding.tail
        case (parameter, argument) :: rest =>
          if late.contains(parameter) then bind(rest, inside.updated(parameter, Function(Nil, argument, scope)))
          else if isKnown(argument, scope) then
            let(owner, parameter.name, known(argument, scope, owner))(ref => bind(rest, inside.updated(parameter, Known(ref))))
          else
            val hw = lift(argument, argument.tpe.widen, scope, owner)
            let(owner, parameter.name, hw)(ref => bind(rest, inside.updated(parameter, Nodes(ref))))
      // A local function sees itself, which is how recursion is noticed.
      bind(parameters.zip(arguments), home.updated(method, Function(parameters, body, home, late)))

    /** A function literal, or a local function given by name, as a function on nodes. */
    private def functionBody(term: Term, scope: Scope): (List[Symbol], Term, Scope) =
      lambda(term) match
        case Some((parameters, body)) => (parameters, body, scope)
        case None                     =>
          stripped(term) match
            case id: Ident if scope.get(id.symbol).exists(_.isInstanceOf[Function]) =>
              val Function(parameters, body, home, _) = scope(id.symbol): @unchecked
              (parameters, body, home)
            case _ => stop(term, "Heddle reads the source of this function, so it must be visible here.", "write it in place: 'x => f(x)'")

    @tailrec private def stripped(term: Term): Term = term match
      case Inlined(_, Nil, inner) => stripped(inner)
      case Typed(inner, _)        => stripped(inner)
      case Block(Nil, inner)      => stripped(inner)
      case _                      => term

    private def makeFunction(parameters: List[TypeRepr], owner: Symbol)(body: (Symbol, List[Term]) => Term): Term =
      val tpe = MethodType(parameters.indices.map(i => s"x$i").toList)(_ => parameters, _ => TypeRepr.of[Hw])
      Lambda(owner, tpe, (inside, arguments) => body(inside, arguments.map(_.asInstanceOf[Term])).changeOwner(inside))

    private def function1(term: Term, scope: Scope, owner: Symbol): Expr[Hw => Hw] =
      val (parameters, body, home) = functionBody(term, scope)
      makeFunction(List(TypeRepr.of[Hw]), owner): (inside, arguments) =>
        lift(body, body.tpe.widen, home ++ parameters.zip(arguments.map(Nodes(_))), inside)
      .asExprOf[Hw => Hw]

    private def function2(term: Term, scope: Scope, owner: Symbol): Expr[(Hw, Hw) => Hw] =
      val (parameters, body, home) = functionBody(term, scope)
      makeFunction(List(TypeRepr.of[Hw], TypeRepr.of[Hw]), owner): (inside, arguments) =>
        lift(body, body.tpe.widen, home ++ parameters.zip(arguments.map(Nodes(_))), inside)
      .asExprOf[(Hw, Hw) => Hw]

    /** A function whose first parameter is a position, known when the circuit is built. */
    private def positioned1(term: Term, scope: Scope, owner: Symbol): Expr[Int => Hw] =
      val (parameters, body, home) = functionBody(term, scope)
      makeFunction(List(TypeRepr.of[Int]), owner): (inside, arguments) =>
        lift(body, body.tpe.widen, home ++ parameters.zip(arguments.map(Known(_))), inside)
      .asExprOf[Int => Hw]

    private def positioned2(term: Term, scope: Scope, owner: Symbol): Expr[(Int, Hw) => Hw] =
      val (parameters, body, home) = functionBody(term, scope)
      makeFunction(List(TypeRepr.of[Int], TypeRepr.of[Hw]), owner): (inside, arguments) =>
        val bindings = List(Known(arguments(0)), Nodes(arguments(1)))
        lift(body, body.tpe.widen, home ++ parameters.zip(bindings), inside)
      .asExprOf[(Int, Hw) => Hw]
