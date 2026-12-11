package com.infinum.kgene.compiler

import org.jetbrains.kotlin.backend.common.extensions.IrPluginContext
import org.jetbrains.kotlin.ir.IrBuiltIns
import org.jetbrains.kotlin.ir.IrStatement
import org.jetbrains.kotlin.ir.builders.IrBuilderWithScope
import org.jetbrains.kotlin.ir.builders.irBlock
import org.jetbrains.kotlin.ir.builders.irBranch
import org.jetbrains.kotlin.ir.builders.irCall
import org.jetbrains.kotlin.ir.builders.irElseBranch
import org.jetbrains.kotlin.ir.builders.irGet
import org.jetbrains.kotlin.ir.builders.irIfThen
import org.jetbrains.kotlin.ir.builders.irIfThenElse
import org.jetbrains.kotlin.ir.builders.irInt
import org.jetbrains.kotlin.ir.builders.irNull
import org.jetbrains.kotlin.ir.builders.irString
import org.jetbrains.kotlin.ir.builders.irTemporary
import org.jetbrains.kotlin.ir.builders.irTrue
import org.jetbrains.kotlin.ir.builders.irWhen
import org.jetbrains.kotlin.ir.declarations.IrClass
import org.jetbrains.kotlin.ir.declarations.IrDeclarationOrigin
import org.jetbrains.kotlin.ir.declarations.IrEnumEntry
import org.jetbrains.kotlin.ir.declarations.IrPackageFragment
import org.jetbrains.kotlin.ir.declarations.IrParameterKind
import org.jetbrains.kotlin.ir.declarations.IrSimpleFunction
import org.jetbrains.kotlin.ir.expressions.IrBlock
import org.jetbrains.kotlin.ir.expressions.IrCall
import org.jetbrains.kotlin.ir.expressions.IrConst
import org.jetbrains.kotlin.ir.expressions.IrElseBranch
import org.jetbrains.kotlin.ir.expressions.IrExpression
import org.jetbrains.kotlin.ir.expressions.IrGetEnumValue
import org.jetbrains.kotlin.ir.expressions.IrGetValue
import org.jetbrains.kotlin.ir.expressions.IrStatementOrigin
import org.jetbrains.kotlin.ir.expressions.IrWhen
import org.jetbrains.kotlin.ir.expressions.impl.IrConstImpl
import org.jetbrains.kotlin.ir.expressions.impl.IrGetEnumValueImpl
import org.jetbrains.kotlin.ir.symbols.IrSimpleFunctionSymbol
import org.jetbrains.kotlin.ir.symbols.IrTypeParameterSymbol
import org.jetbrains.kotlin.ir.types.IrSimpleType
import org.jetbrains.kotlin.ir.types.IrType
import org.jetbrains.kotlin.ir.types.classFqName
import org.jetbrains.kotlin.ir.types.classifierOrNull
import org.jetbrains.kotlin.ir.types.isBoolean
import org.jetbrains.kotlin.ir.types.isByte
import org.jetbrains.kotlin.ir.types.isDouble
import org.jetbrains.kotlin.ir.types.isFloat
import org.jetbrains.kotlin.ir.types.isInt
import org.jetbrains.kotlin.ir.types.isLong
import org.jetbrains.kotlin.ir.types.isMarkedNullable
import org.jetbrains.kotlin.ir.types.isShort
import org.jetbrains.kotlin.ir.types.isString
import org.jetbrains.kotlin.ir.types.isUnit
import org.jetbrains.kotlin.ir.types.typeOrNull
import org.jetbrains.kotlin.ir.util.kotlinFqName
import org.jetbrains.kotlin.name.CallableId
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.name.Name

internal class Replacement(
    val operator: String,
    val description: String,
    val note: String = "",
    val target: IrSimpleFunctionSymbol? = null,
    val build: IrBuilderWithScope.(List<IrExpression?>) -> IrExpression,
)

internal class ValueOption(
    val operator: String,
    val description: String,
    val note: String = "",
    val build: IrBuilderWithScope.(() -> IrExpression) -> IrExpression,
)

private val ARITHMETIC_SWAPS = mapOf(
    "plus" to "minus", "minus" to "plus", "times" to "div", "div" to "times", "inc" to "dec", "dec" to "inc",
)

private val FUNCTION_SWAPS: Map<String, List<String>> = buildMap {
    fun pair(a: String, b: String) {
        put(a, (get(a) ?: emptyList()) + b)
        put(b, (get(b) ?: emptyList()) + a)
    }
    pair("first", "last")
    pair("firstOrNull", "lastOrNull")
    pair("any", "none")
    pair("all", "any")
    pair("all", "none")
    pair("filter", "filterNot")
    pair("filterTo", "filterNotTo")
    pair("min", "max")
    pair("minOrNull", "maxOrNull")
    pair("minBy", "maxBy")
    pair("minByOrNull", "maxByOrNull")
    pair("minOf", "maxOf")
    pair("minOfOrNull", "maxOfOrNull")
    pair("minWith", "maxWith")
    pair("isEmpty", "isNotEmpty")
    pair("isBlank", "isNotBlank")
    pair("take", "drop")
    pair("takeLast", "dropLast")
    pair("takeWhile", "dropWhile")
    pair("sorted", "sortedDescending")
    pair("sortedBy", "sortedByDescending")
    pair("startsWith", "endsWith")
    pair("coerceAtLeast", "coerceAtMost")
    pair("eq", "neq")
    pair("add", "subtract")
}

private val SWAP_PACKAGES = listOf("kotlin.collections", "kotlin.text", "kotlin.sequences", "kotlin.ranges", "kotlinx.coroutines.flow")

private val IDENTITY_DROPS = setOf(
    "negate", "abs", "unaryMinus", "<get-absoluteValue>", "distinctUntilChanged", "distinct", "reversed", "trim",
    "stripTrailingZeros",
)

private val FLOW_TERMINALS = setOf("first", "last", "firstOrNull", "lastOrNull")

private val EMPTY_FACTORIES = setOf("emptyList", "emptySet", "emptyMap", "listOf", "setOf", "mapOf")

private val SCALE_FUNCTIONS = setOf("scale", "setScale", "divide", "round", "roundTo")

private val ROUNDING_SWAPS = mapOf(
    "HALF_UP" to listOf("HALF_DOWN"), "HALF_EVEN" to listOf("HALF_UP"), "HALF_DOWN" to listOf("HALF_UP"),
    "UP" to listOf("DOWN"), "DOWN" to listOf("UP"), "CEILING" to listOf("FLOOR"), "FLOOR" to listOf("CEILING"),
)

internal fun comparisonSwaps(builtIns: IrBuiltIns): Map<IrSimpleFunctionSymbol, List<Pair<IrSimpleFunctionSymbol, String>>> = buildMap {
    val lt = builtIns.lessFunByOperandType
    val le = builtIns.lessOrEqualFunByOperandType
    val gt = builtIns.greaterFunByOperandType
    val ge = builtIns.greaterOrEqualFunByOperandType
    lt.keys.forEach { k ->
        put(lt.getValue(k), listOf(le.getValue(k) to "< to <=", ge.getValue(k) to "< to >="))
        put(le.getValue(k), listOf(lt.getValue(k) to "<= to <", gt.getValue(k) to "<= to >"))
        put(gt.getValue(k), listOf(ge.getValue(k) to "> to >=", le.getValue(k) to "> to <="))
        put(ge.getValue(k), listOf(gt.getValue(k) to ">= to >", lt.getValue(k) to ">= to <"))
    }
}

internal fun MutatingTransformer.builtInCallReplacements(expression: IrCall, isUserComparison: Boolean): List<Replacement> {
    val replacements = mutableListOf<Replacement>()
    val callee = expression.symbol.owner
    val name = callee.name.asString()

    comparisons[expression.symbol]?.forEach { (symbol, description) ->
        replacements += Replacement("CONDITIONAL_BOUNDARY_OR_NEGATE", description) { args -> callWith(symbol, expression.type, args) }
    }
    if (isUserComparison && expression.symbol == builtIns.eqeqSymbol) {
        replacements += Replacement("NEGATE_EQUALITY", "== to !=") { args -> not(callWith(builtIns.eqeqSymbol, expression.type, args)) }
    }
    if (isWrittenNegation(expression)) {
        replacements += Replacement("REMOVE_NEGATION", "!x to x") { args -> args[0]!! }
    }
    if (callee.isOperator && name in ARITHMETIC_SWAPS) {
        counterparts(callee, listOf(ARITHMETIC_SWAPS.getValue(name)), sameContainerOnly = true).forEach { counterpart ->
            replacements += Replacement("MATH", "$name to ${counterpart.owner.name}", target = counterpart) { args ->
                callWith(counterpart, expression.type, args, typeArgumentsFrom(expression, counterpart))
            }
        }
    }
    FUNCTION_SWAPS[name]?.takeUnless { isFlowTerminal(callee) }?.let { swaps ->
        counterparts(callee, swaps, sameContainerOnly = false).forEach { counterpart ->
            replacements += Replacement("SWAP_FUNCTION", "$name to ${counterpart.owner.name}", target = counterpart) { args ->
                callWith(counterpart, expression.type, args, typeArgumentsFrom(expression, counterpart))
            }
        }
    }
    identityDrop(expression)?.let { replacements += it }
    replacements += copyFieldDrops(expression)
    replacements += scaleChanges(expression)
    replacements += argumentSwaps(expression)
    return replacements
}

internal fun MutatingTransformer.returnValueOptions(type: IrType, value: IrExpression): List<ValueOption> {
    val constant = (value as? IrConst)?.value
    return when {
        type.isBoolean() -> listOf(ValueOption("RETURN_VALUE", "return !value") { get -> not(get()) })
        type.isInt() || type.isLong() || type.isShort() || type.isByte() || type.isDouble() || type.isFloat() ->
            if (constant == 0 || constant == 0L || constant == 0.0 || constant == 0f) {
                emptyList()
            } else {
                listOf(ValueOption("RETURN_VALUE", "return 0") { zeroOf(type) })
            }
        type.isString() -> if (constant == "") emptyList() else listOf(ValueOption("RETURN_VALUE", "return \"\"") { irString("") })
        type.isMarkedNullable() -> if (value is IrConst && constant == null) {
            emptyList()
        } else {
            listOf(ValueOption("RETURN_VALUE", "return null") { irNull(type) })
        }
        isEmptyFactoryCall(value) -> emptyList()
        else -> context.emptyCollection(type)?.let { (description, factory) ->
            listOf(ValueOption("RETURN_VALUE", description) { _ -> factory(this) })
        }.orEmpty()
    }
}

private fun isEmptyFactoryCall(value: IrExpression): Boolean {
    val call = value as? IrCall ?: return false
    return call.symbol.owner.name.asString() in EMPTY_FACTORIES && call.arguments.all { it == null }
}

private fun IrBuilderWithScope.zeroOf(type: IrType): IrExpression = when {
    type.isLong() -> IrConstImpl.long(startOffset, endOffset, type, 0L)
    type.isDouble() -> IrConstImpl.double(startOffset, endOffset, type, 0.0)
    type.isFloat() -> IrConstImpl.float(startOffset, endOffset, type, 0f)
    type.isShort() -> IrConstImpl.short(startOffset, endOffset, type, 0)
    type.isByte() -> IrConstImpl.byte(startOffset, endOffset, type, 0)
    else -> irInt(0)
}

internal fun IrPluginContext.emptyCollection(type: IrType): Pair<String, IrBuilderWithScope.() -> IrExpression>? {
    val fqName = type.classFqName?.asString() ?: return null
    val (function, description) = when (fqName) {
        "kotlin.collections.List", "kotlin.collections.Collection", "kotlin.collections.Iterable" -> "emptyList" to "return emptyList()"
        "kotlin.collections.Set" -> "emptySet" to "return emptySet()"
        "kotlin.collections.Map" -> "emptyMap" to "return emptyMap()"
        else -> return null
    }
    val symbol = findFunctions(CallableId(FqName("kotlin.collections"), Name.identifier(function)))
        .firstOrNull { it.owner.parameters.isEmpty() } ?: return null
    val typeArguments = (type as? IrSimpleType)?.arguments?.map { it.typeOrNull ?: irBuiltIns.anyNType } ?: return null
    if (typeArguments.size != symbol.owner.typeParameters.size) return null
    return description to {
        irCall(symbol, type).apply { typeArguments.forEachIndexed { index, argument -> this.typeArguments[index] = argument } }
    }
}

internal fun MutatingTransformer.roundingModeSwap(expression: IrGetEnumValue, entry: IrEnumEntry, enumClass: IrClass): IrExpression {
    if (enumClass.name.asString() != "RoundingMode") return expression
    val targets = ROUNDING_SWAPS[entry.name.asString()].orEmpty().mapNotNull { target ->
        enumClass.declarations.filterIsInstance<IrEnumEntry>().firstOrNull { it.name.asString() == target }
    }
    if (targets.isEmpty()) return expression
    val ids = targets.map { register(expression, "ROUNDING_MODE", "${entry.name} to ${it.name}") }
    return builder(expression).run {
        irWhen(
            expression.type,
            targets.mapIndexed { index, target ->
                irBranch(checkCall(ids[index]), IrGetEnumValueImpl(startOffset, endOffset, expression.type, target.symbol))
            } + irElseBranch(expression),
        )
    }
}

internal fun MutatingTransformer.swapLogical(expression: IrWhen): IrExpression {
    val isAnd = expression.origin == IrStatementOrigin.ANDAND
    val left = expression.branches[0].condition
    val right = if (isAnd) expression.branches[0].result else expression.branches[1].result
    val id = register(expression, "LOGICAL", if (isAnd) "&& to ||" else "|| to &&")
    return builder(expression).irBlock(resultType = builtIns.booleanType) {
        val leftValue = irTemporary(left)
        val shortCircuit = irTemporary(if (isAnd) checkCall(id) else not(checkCall(id)))
        +irIfThenElse(
            builtIns.booleanType,
            not(irCall(builtIns.eqeqSymbol, builtIns.booleanType).apply {
                arguments[0] = irGet(leftValue)
                arguments[1] = irGet(shortCircuit)
            }),
            right,
            irGet(shortCircuit),
        )
    }
}

internal fun MutatingTransformer.forceNullBranch(block: IrBlock, operator: String, description: String) {
    val nullCheck = (block.statements.lastOrNull() as? IrWhen)?.branches?.firstOrNull() ?: return
    if (nullCheck is IrElseBranch || block.startOffset < 0) return
    val condition = nullCheck.condition
    val id = register(block, operator, description)
    nullCheck.condition = builder(block).run {
        irWhen(builtIns.booleanType, listOf(irBranch(checkCall(id), irTrue()), irElseBranch(condition)))
    }
}

internal fun MutatingTransformer.removeUnitCalls(statements: MutableList<IrStatement>) {
    statements.replaceAll { statement ->
        if (statement !is IrCall || statement.startOffset < 0 || !statement.type.isUnit()) return@replaceAll statement
        val callee = statement.symbol.owner
        val custom = customRemoveCallRule(callee)
        if (custom == null && config.excludeCalls.matches(callee.kotlinFqName.asString())) return@replaceAll statement
        val id = if (custom != null) {
            custom.sites++
            register(statement, "CUSTOM", custom.name, custom.description)
        } else {
            register(statement, "REMOVE_CALL", "remove call to ${callee.name}")
        }
        builder(statement).run { irIfThen(builtIns.unitType, not(checkCall(id)), statement) }
    }
}

private fun isFlowTerminal(function: IrSimpleFunction) =
    function.name.asString() in FLOW_TERMINALS && function.kotlinFqName.asString().startsWith("kotlinx.coroutines.flow.")

private fun MutatingTransformer.identityDrop(call: IrCall): Replacement? {
    val name = call.symbol.owner.name.asString()
    if (name !in IDENTITY_DROPS) return null
    val receiver = call.arguments.singleOrNull() ?: return null
    if (!sameShape(receiver.type, call.type)) return null
    return Replacement("DROP_CALL", "drop $name()") { args -> args[0]!! }
}

private fun MutatingTransformer.copyFieldDrops(call: IrCall): List<Replacement> {
    val callee = call.symbol.owner
    if (callee.name.asString() != "copy" || (callee.parent as? IrClass)?.isData != true) return emptyList()
    return callee.parameters.withIndex()
        .filter { (index, parameter) -> parameter.kind == IrParameterKind.Regular && call.arguments[index] != null }
        .map { (index, parameter) ->
            Replacement("COPY_FIELD", "drop ${parameter.name} in copy()") { args ->
                callWith(call.symbol, call.type, args.toMutableList().also { it[index] = null }, call.typeArguments.toList())
            }
        }
}

private fun MutatingTransformer.scaleChanges(call: IrCall): List<Replacement> {
    val callee = call.symbol.owner
    if (callee.name.asString() !in SCALE_FUNCTIONS) return emptyList()
    return callee.parameters.withIndex()
        .filter { (index, parameter) ->
            parameter.kind == IrParameterKind.Regular && parameter.type.isInt() && call.arguments[index] != null &&
                parameter.name.asString().contains("scale", ignoreCase = true)
        }
        .map { (index, _) ->
            Replacement("SCALE", "scale + 1 in ${callee.name}()") { args ->
                val bumped = irCall(intPlus(), builtIns.intType).apply {
                    arguments[0] = args[index]
                    arguments[1] = irInt(1)
                }
                callWith(call.symbol, call.type, args.toMutableList().also { it[index] = bumped }, call.typeArguments.toList())
            }
        }
}

private fun MutatingTransformer.intPlus(): IrSimpleFunctionSymbol =
    builtIns.intClass.owner.declarations.filterIsInstance<IrSimpleFunction>()
        .first { it.name.asString() == "plus" && it.parameters.size == 2 && it.parameters[1].type.isInt() }.symbol

private fun MutatingTransformer.argumentSwaps(call: IrCall): List<Replacement> {
    val callee = call.symbol.owner
    if (call.symbol in comparisons || call.symbol == builtIns.eqeqSymbol) return emptyList()
    if (callee.kotlinFqName.asString().startsWith("kotlin.")) return emptyList()
    val regular = callee.parameters.withIndex().filter { it.value.kind == IrParameterKind.Regular }
    return regular.zipWithNext().mapNotNull { (a, b) ->
        val first = call.arguments[a.index] ?: return@mapNotNull null
        val second = call.arguments[b.index] ?: return@mapNotNull null
        if (!isSwappableType(a.value.type) || !sameShape(a.value.type, b.value.type)) return@mapNotNull null
        if (sourceOf(first.startOffset, first.endOffset) == sourceOf(second.startOffset, second.endOffset)) return@mapNotNull null
        Replacement("SWAP_ARGUMENTS", "swap ${a.value.name} and ${b.value.name}") { args ->
            callWith(call.symbol, call.type, args.toMutableList().also {
                it[a.index] = args[b.index]
                it[b.index] = args[a.index]
            }, call.typeArguments.toList())
        }
    }
}

private fun isSwappableType(type: IrType) =
    type.isInt() || type.isLong() || type.isDouble() || type.isString() || type.classFqName?.shortName()?.asString() == "BigDecimal"

private fun isBooleanNot(call: IrCall): Boolean {
    val callee = call.symbol.owner
    return callee.name.asString() == "not" && callee.parameters.size == 1 && callee.parameters[0].type.isBoolean()
}

private fun isWrittenNegation(call: IrCall) =
    isBooleanNot(call) && call.startOffset >= 0 && (call.origin == null || call.origin == IrStatementOrigin.EXCL)

internal fun isGeneratedNullCheck(call: IrCall): Boolean {
    val args = call.arguments
    val comparesNull = args.any { it is IrConst && it.value == null }
    val onTemporary = args.any { (it as? IrGetValue)?.symbol?.owner?.origin == IrDeclarationOrigin.IR_TEMPORARY_VARIABLE }
    return comparesNull && onTemporary
}

internal fun MutatingTransformer.isComparison(expression: IrExpression): Boolean {
    if (expression !is IrCall) return false
    if (expression.symbol in comparisons || expression.symbol == builtIns.eqeqSymbol) return true
    if (isWrittenNegation(expression)) return true
    return isBooleanNot(expression) && (expression.arguments[0] as? IrCall)?.symbol == builtIns.eqeqSymbol
}

private fun MutatingTransformer.counterparts(function: IrSimpleFunction, names: List<String>, sameContainerOnly: Boolean): List<IrSimpleFunctionSymbol> {
    val parent = function.parent
    return names.mapNotNull { swap ->
        val candidates = buildList {
            when (parent) {
                is IrClass -> addAll(parent.declarations.filterIsInstance<IrSimpleFunction>().filter { it.name.asString() == swap })
                is IrPackageFragment -> addAll(referencePackageFunctions(parent.packageFqName, swap))
            }
            if (!sameContainerOnly) SWAP_PACKAGES.forEach { addAll(referencePackageFunctions(FqName(it), swap)) }
        }
        candidates.firstOrNull { candidate ->
            candidate.parameters.size == function.parameters.size &&
                candidate.parameters.indices.all {
                    candidate.parameters[it].kind.isReceiver() == function.parameters[it].kind.isReceiver() &&
                        sameShape(candidate.parameters[it].type, function.parameters[it].type)
                } &&
                sameShape(candidate.returnType, function.returnType) &&
                candidate.isSuspend == function.isSuspend
        }?.symbol
    }
}

private fun IrParameterKind.isReceiver() = this == IrParameterKind.DispatchReceiver || this == IrParameterKind.ExtensionReceiver

private fun MutatingTransformer.referencePackageFunctions(packageName: FqName, name: String): List<IrSimpleFunction> =
    context.findFunctions(CallableId(packageName, Name.identifier(name))).map { it.owner }

private fun sameShape(a: IrType, b: IrType): Boolean {
    val ca = a.classifierOrNull
    val cb = b.classifierOrNull
    if (ca is IrTypeParameterSymbol && cb is IrTypeParameterSymbol) return ca.owner.index == cb.owner.index
    if (ca == null || ca != cb || a.isMarkedNullable() != b.isMarkedNullable()) return false
    val argsA = (a as? IrSimpleType)?.arguments.orEmpty()
    val argsB = (b as? IrSimpleType)?.arguments.orEmpty()
    if (argsA.size != argsB.size) return false
    return argsA.indices.all { index ->
        val ta = argsA[index].typeOrNull
        val tb = argsB[index].typeOrNull
        if (ta == null || tb == null) ta == tb else sameShape(ta, tb)
    }
}

private fun MutatingTransformer.typeArgumentsFrom(call: IrCall, counterpart: IrSimpleFunctionSymbol): List<IrType?> {
    val needed = counterpart.owner.typeParameters.size
    if (call.typeArguments.size == needed) return call.typeArguments.toList()
    val receiverType = call.arguments.firstOrNull()?.type as? IrSimpleType
    return List(needed) { index -> receiverType?.arguments?.getOrNull(index)?.typeOrNull ?: builtIns.anyNType }
}
