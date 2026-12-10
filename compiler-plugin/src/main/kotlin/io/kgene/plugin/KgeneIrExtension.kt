package io.kgene.plugin

import org.jetbrains.kotlin.backend.common.IrElementTransformerVoidWithContext
import org.jetbrains.kotlin.backend.common.extensions.IrGenerationExtension
import org.jetbrains.kotlin.backend.common.extensions.IrPluginContext
import org.jetbrains.kotlin.backend.common.lower.DeclarationIrBuilder
import org.jetbrains.kotlin.ir.IrElement
import org.jetbrains.kotlin.ir.IrStatement
import org.jetbrains.kotlin.ir.builders.IrBuilderWithScope
import org.jetbrains.kotlin.ir.builders.irBlock
import org.jetbrains.kotlin.ir.builders.irBranch
import org.jetbrains.kotlin.ir.builders.irCall
import org.jetbrains.kotlin.ir.builders.irElseBranch
import org.jetbrains.kotlin.ir.builders.irFalse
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
import org.jetbrains.kotlin.ir.declarations.IrDeclaration
import org.jetbrains.kotlin.ir.declarations.IrDeclarationOrigin
import org.jetbrains.kotlin.ir.declarations.IrEnumEntry
import org.jetbrains.kotlin.ir.declarations.IrFile
import org.jetbrains.kotlin.ir.declarations.IrFunction
import org.jetbrains.kotlin.ir.declarations.IrModuleFragment
import org.jetbrains.kotlin.ir.declarations.IrPackageFragment
import org.jetbrains.kotlin.ir.declarations.IrParameterKind
import org.jetbrains.kotlin.ir.declarations.IrSimpleFunction
import org.jetbrains.kotlin.ir.expressions.IrBlock
import org.jetbrains.kotlin.ir.expressions.IrBlockBody
import org.jetbrains.kotlin.ir.expressions.IrBody
import org.jetbrains.kotlin.ir.expressions.IrCall
import org.jetbrains.kotlin.ir.expressions.IrConst
import org.jetbrains.kotlin.ir.expressions.IrElseBranch
import org.jetbrains.kotlin.ir.expressions.IrExpression
import org.jetbrains.kotlin.ir.expressions.IrGetEnumValue
import org.jetbrains.kotlin.ir.expressions.IrGetValue
import org.jetbrains.kotlin.ir.expressions.IrReturn
import org.jetbrains.kotlin.ir.expressions.IrStatementOrigin
import org.jetbrains.kotlin.ir.expressions.IrStringConcatenation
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
import org.jetbrains.kotlin.ir.types.isNothing
import org.jetbrains.kotlin.ir.types.isShort
import org.jetbrains.kotlin.ir.types.isString
import org.jetbrains.kotlin.ir.types.isUnit
import org.jetbrains.kotlin.ir.types.typeOrNull
import org.jetbrains.kotlin.ir.util.fqNameWhenAvailable
import org.jetbrains.kotlin.ir.util.kotlinFqName
import org.jetbrains.kotlin.ir.visitors.transformChildrenVoid
import org.jetbrains.kotlin.name.CallableId
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.name.Name
import java.io.File
import java.security.MessageDigest

data class Mutant(
    val id: Int,
    val file: String,
    val line: Int,
    val function: String,
    val operator: String,
    val description: String,
    val functionHash: String,
    val snippet: String,
    val note: String = "",
)

class KgeneConfig(
    val manifestPath: String,
    val idOffset: Int,
    val excludeCalls: Regex,
    val excludeFunctions: Regex?,
    val module: String = "",
    val rules: List<CustomRule> = emptyList(),
)

class KgeneIrExtension(private val config: KgeneConfig) : IrGenerationExtension {
    override fun generate(moduleFragment: IrModuleFragment, pluginContext: IrPluginContext) {
        val started = System.nanoTime()
        @Suppress("DEPRECATION")
        val check = pluginContext.referenceFunctions(
            CallableId(FqName("io.kgene.runtime"), Name.identifier("kgeneCheck")),
        ).singleOrNull() ?: error("kgene: io.kgene.runtime.kgeneCheck is not on the compile classpath")
        val mutants = mutableListOf<Mutant>()
        moduleFragment.transformChildrenVoid(MutatingTransformer(pluginContext, moduleFragment, check, mutants, config))
        val millis = (System.nanoTime() - started) / 1_000_000
        File(config.manifestPath).apply { parentFile.mkdirs() }.bufferedWriter().use { out ->
            out.write("#pluginMillis=$millis\n")
            config.rules.forEach { rule ->
                out.write("#rule=" + listOf(rule.name, rule.description, rule.action.jsonName, rule.sites).joinToString("\t") { it.toString().replace(Regex("[\t\r\n]+"), " ") } + "\n")
            }
            mutants.forEach { m ->
                out.write(
                    listOf(m.id, m.file, m.line, m.function, m.operator, m.description, m.functionHash, m.snippet, m.note)
                        .joinToString("\t") { it.toString().replace(Regex("[\t\r\n]+"), " ") },
                )
                out.write("\n")
            }
        }
    }
}

private class Replacement(
    val operator: String,
    val description: String,
    val note: String = "",
    val build: IrBuilderWithScope.(List<IrExpression?>) -> IrExpression,
)

private class ValueOption(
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

private class MutatingTransformer(
    private val context: IrPluginContext,
    private val moduleFragment: IrModuleFragment,
    private val check: IrSimpleFunctionSymbol,
    private val mutants: MutableList<Mutant>,
    private val config: KgeneConfig,
) : IrElementTransformerVoidWithContext() {
    private val builtIns = context.irBuiltIns
    private var nextId = config.idOffset
    private lateinit var file: IrFile
    private var fileText: String? = null
    private val functions = ArrayDeque<IrFunction>()

    private val comparisons: Map<IrSimpleFunctionSymbol, List<Pair<IrSimpleFunctionSymbol, String>>> = buildMap {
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

    private val inMutableCode get() = functions.isNotEmpty()

    override fun visitFileNew(declaration: IrFile): IrFile {
        file = declaration
        fileText = runCatching { File(declaration.fileEntry.name).readText() }.getOrNull()
        return super.visitFileNew(declaration)
    }

    override fun visitClassNew(declaration: IrClass): IrStatement {
        val saved = functions.toList()
        functions.clear()
        val result = super.visitClassNew(declaration)
        functions.addAll(saved)
        return result
    }

    override fun visitFunctionNew(declaration: IrFunction): IrStatement {
        if (!isMutable(declaration) || isExcludedFunction(declaration)) return declaration
        functions.addLast(declaration)
        declaration.body = declaration.body?.transform(this, null)
        functions.removeLast()
        return declaration
    }

    private fun isMutable(function: IrFunction): Boolean =
        function.startOffset >= 0 &&
            (function as? IrSimpleFunction)?.isFakeOverride != true &&
            function.origin in setOf(
                IrDeclarationOrigin.DEFINED,
                IrDeclarationOrigin.LOCAL_FUNCTION,
                IrDeclarationOrigin.LOCAL_FUNCTION_FOR_LAMBDA,
            )

    private fun isExcludedFunction(function: IrFunction): Boolean {
        if (function.name.asString() in setOf("hashCode", "toString")) return true
        val name = function.fqNameWhenAvailable?.asString() ?: return false
        return config.excludeFunctions?.matches(name) == true
    }

    override fun visitCall(expression: IrCall): IrExpression {
        val isUserComparison = expression.symbol in comparisons ||
            (expression.symbol == builtIns.eqeqSymbol && !isGeneratedNullCheck(expression))
        expression.transformChildrenVoid(this)
        if (!inMutableCode || expression.startOffset < 0) return expression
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
                replacements += Replacement("MATH", "$name to ${counterpart.owner.name}") { args ->
                    callWith(counterpart, expression.type, args, typeArgumentsFrom(expression, counterpart))
                }
            }
        }
        FUNCTION_SWAPS[name]?.takeUnless { isFlowTerminal(callee) }?.let { swaps ->
            counterparts(callee, swaps, sameContainerOnly = false).forEach { counterpart ->
                replacements += Replacement("SWAP_FUNCTION", "$name to ${counterpart.owner.name}") { args ->
                    callWith(counterpart, expression.type, args, typeArgumentsFrom(expression, counterpart))
                }
            }
        }
        identityDrop(expression)?.let { replacements += it }
        replacements += copyFieldDrops(expression)
        replacements += scaleChanges(expression)
        replacements += argumentSwaps(expression)
        replacements += customCallReplacements(expression)

        return if (replacements.isEmpty()) expression else mutate(expression, replacements)
    }

    override fun visitReturn(expression: IrReturn): IrExpression {
        expression.transformChildrenVoid(this)
        if (!inMutableCode || expression.startOffset < 0) return expression
        val target = expression.returnTargetSymbol.owner as? IrFunction ?: return expression
        if (target.origin == IrDeclarationOrigin.LOCAL_FUNCTION_FOR_LAMBDA || !isMutable(target)) return expression
        val value = expression.value
        if (value.startOffset < 0 || value.type.isNothing()) return expression
        val returnType = target.returnType
        val options = returnValueOptions(returnType, value) + customReturnOptions(returnType, value)
        if (options.isEmpty()) return expression
        expression.value = switchValue(value, returnType, options)
        return expression
    }

    private fun returnValueOptions(type: IrType, value: IrExpression): List<ValueOption> {
        val constant = (value as? IrConst)?.value
        return when {
            type.isBoolean() -> listOf(ValueOption("RETURN_VALUE", "return !value") { get -> not(get()) })
            type.isInt() || type.isLong() || type.isShort() || type.isByte() || type.isDouble() || type.isFloat() ->
                if (constant == 0 || constant == 0L || constant == 0.0 || constant == 0f) emptyList() else
                    listOf(ValueOption("RETURN_VALUE", "return 0") { zeroOf(type) })
            type.isString() -> if (constant == "") emptyList() else listOf(ValueOption("RETURN_VALUE", "return \"\"") { irString("") })
            type.isMarkedNullable() -> if (value is IrConst && constant == null) emptyList() else
                listOf(ValueOption("RETURN_VALUE", "return null") { irNull(type) })
            isEmptyFactoryCall(value) -> emptyList()
            else -> emptyCollection(type)?.let { (description, factory) ->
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

    private fun emptyCollection(type: IrType): Pair<String, IrBuilderWithScope.() -> IrExpression>? {
        val fqName = type.classFqName?.asString() ?: return null
        val (function, description) = when (fqName) {
            "kotlin.collections.List", "kotlin.collections.Collection", "kotlin.collections.Iterable" -> "emptyList" to "return emptyList()"
            "kotlin.collections.Set" -> "emptySet" to "return emptySet()"
            "kotlin.collections.Map" -> "emptyMap" to "return emptyMap()"
            else -> return null
        }
        @Suppress("DEPRECATION")
        val symbol = context.referenceFunctions(CallableId(FqName("kotlin.collections"), Name.identifier(function)))
            .firstOrNull { it.owner.parameters.isEmpty() } ?: return null
        val typeArguments = (type as? IrSimpleType)?.arguments?.map { it.typeOrNull ?: builtIns.anyNType } ?: return null
        if (typeArguments.size != symbol.owner.typeParameters.size) return null
        return description to {
            irCall(symbol, type).apply { typeArguments.forEachIndexed { index, argument -> this.typeArguments[index] = argument } }
        }
    }

    override fun visitGetEnumValue(expression: IrGetEnumValue): IrExpression {
        if (!inMutableCode || expression.startOffset < 0) return expression
        val entry = expression.symbol.owner
        val enumClass = entry.parent as? IrClass ?: return expression
        customEnumReplacement(expression, entry, enumClass)?.let { return it }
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

    private var stringTemplateDepth = 0

    override fun visitStringConcatenation(expression: IrStringConcatenation): IrExpression {
        stringTemplateDepth++
        try {
            return super.visitStringConcatenation(expression)
        } finally {
            stringTemplateDepth--
        }
    }

    override fun visitConst(expression: IrConst): IrExpression {
        if (!inMutableCode || expression.startOffset < 0 || stringTemplateDepth > 0) return expression
        val rule = config.rules.firstOrNull {
            it.action == CustomAction.REPLACE_CONSTANT && it.from == expression.value?.toString() && inScope(it)
        } ?: return expression
        rule.sites++
        val id = register(expression, "CUSTOM", rule.name, rule.description)
        return builder(expression).run {
            irWhen(expression.type, listOf(irBranch(checkCall(id), constantOf(expression.type, rule.to!!, rule)), irElseBranch(expression)))
        }
    }

    private fun inScope(rule: CustomRule): Boolean {
        if (rule.module?.matches(config.module) == false) return false
        if (rule.packageName?.matches(file.packageFqName.asString()) == false) return false
        val named = functions.lastOrNull { !it.name.isSpecial } ?: functions.firstOrNull() ?: return false
        if (rule.functionName?.matches(named.name.asString()) == false) return false
        rule.className?.let { pattern ->
            val owner = generateSequence(named.parent) { (it as? IrDeclaration)?.parent }.filterIsInstance<IrClass>().firstOrNull()
                ?: return false
            if (!pattern.matches(owner.name.asString()) && !pattern.matches(owner.fqNameWhenAvailable?.asString().orEmpty())) return false
        }
        return true
    }

    private fun matchesCall(rule: CustomRule, callee: IrSimpleFunction): Boolean {
        val pattern = rule.call ?: return false
        val names = listOfNotNull(
            callee.kotlinFqName.asString(),
            callee.correspondingPropertySymbol?.owner?.fqNameWhenAvailable?.asString(),
        )
        return names.any(pattern::matches)
    }

    private fun customCallReplacements(call: IrCall): List<Replacement> {
        val callee = call.symbol.owner
        return config.rules
            .filter { (it.action == CustomAction.REPLACE_CALL || it.action == CustomAction.WRAP_CALL) && matchesCall(it, callee) && inScope(it) }
            .map { rule ->
                rule.sites++
                if (rule.action == CustomAction.REPLACE_CALL) {
                    val replacement = resolveFunction(rule, call.arguments.size)
                    Replacement("CUSTOM", rule.name, rule.description) { args -> callWith(replacement, call.type, args) }
                } else {
                    val wrapper = resolveFunction(rule, 1)
                    Replacement("CUSTOM", rule.name, rule.description) { args ->
                        irCall(wrapper, call.type).apply { arguments[0] = callWith(call.symbol, call.type, args, call.typeArguments.toList()) }
                    }
                }
            }
    }

    private fun customReturnOptions(returnType: IrType, value: IrExpression): List<ValueOption> =
        config.rules
            .filter { (it.action == CustomAction.RETURN_VALUE || it.action == CustomAction.WRAP_RETURN) && inScope(it) }
            .filterNot { it.action == CustomAction.RETURN_VALUE && value is IrConst && value.value.toString() == it.value?.removeSurrounding("\"") }
            .map { rule ->
                rule.sites++
                if (rule.action == CustomAction.RETURN_VALUE) {
                    ValueOption("CUSTOM", rule.name, rule.description) { constantOf(returnType, rule.value!!, rule) }
                } else {
                    val wrapper = resolveFunction(rule, 1)
                    ValueOption("CUSTOM", rule.name, rule.description) { get -> irCall(wrapper, returnType).apply { arguments[0] = get() } }
                }
            }

    private fun customEnumReplacement(expression: IrGetEnumValue, entry: IrEnumEntry, enumClass: IrClass): IrExpression? {
        val names = listOf("${enumClass.name}.${entry.name}", "${enumClass.fqNameWhenAvailable}.${entry.name}")
        val rule = config.rules.firstOrNull { it.action == CustomAction.REPLACE_ENUM && it.from in names && inScope(it) } ?: return null
        val targetName = rule.to!!.substringAfterLast('.')
        val target = enumClass.declarations.filterIsInstance<IrEnumEntry>().firstOrNull { it.name.asString() == targetName }
            ?: error("kgene: mutant \"${rule.name}\": ${enumClass.name} has no entry $targetName")
        rule.sites++
        val id = register(expression, "CUSTOM", rule.name, rule.description)
        return builder(expression).run {
            irWhen(
                expression.type,
                listOf(
                    irBranch(checkCall(id), IrGetEnumValueImpl(startOffset, endOffset, expression.type, target.symbol)),
                    irElseBranch(expression),
                ),
            )
        }
    }

    private fun IrBuilderWithScope.constantOf(type: IrType, text: String, rule: CustomRule): IrExpression {
        val where = "kgene: mutant \"${rule.name}\""
        return when {
            text == "null" -> if (type.isMarkedNullable()) irNull(type) else error("$where: cannot use null for non-null ${type.classFqName}")
            text == "empty" || text.startsWith("empty") -> emptyCollection(type)?.second?.invoke(this)
                ?: error("$where: \"$text\" needs a List, Set or Map type, not ${type.classFqName}")
            type.isBoolean() -> if (text.toBooleanStrictOrNull() == true) irTrue() else if (text == "false") irFalse() else error("$where: \"$text\" is not a Boolean")
            type.isString() -> irString(text.removeSurrounding("\""))
            type.isInt() -> irInt(text.toIntOrNull() ?: error("$where: \"$text\" is not an Int"))
            type.isLong() -> IrConstImpl.long(startOffset, endOffset, type, text.removeSuffix("L").toLongOrNull() ?: error("$where: \"$text\" is not a Long"))
            type.isDouble() -> IrConstImpl.double(startOffset, endOffset, type, text.toDoubleOrNull() ?: error("$where: \"$text\" is not a Double"))
            type.isFloat() -> IrConstImpl.float(startOffset, endOffset, type, text.removeSuffix("f").toFloatOrNull() ?: error("$where: \"$text\" is not a Float"))
            else -> error("$where: cannot build the value \"$text\" for type ${type.classFqName}; use a wrapReturn function instead")
        }
    }

    private fun resolveFunction(rule: CustomRule, arity: Int): IrSimpleFunctionSymbol {
        val fqName = FqName(rule.with!!)
        @Suppress("DEPRECATION")
        val referenced = context.referenceFunctions(CallableId(fqName.parent(), fqName.shortName())).map { it.owner }
        val candidates = (referenced + localFunctions[fqName.asString()].orEmpty()).distinct()
        return candidates.firstOrNull { it.parameters.size == arity }?.symbol ?: error(
            "kgene: mutant \"${rule.name}\": no function ${rule.with} taking $arity parameter(s). " +
                "Found: ${candidates.map { f -> f.parameters.joinToString(prefix = "${f.name}(", postfix = ")") { it.type.classFqName?.shortName()?.asString() ?: "?" } }.ifEmpty { listOf("nothing") }}. " +
                "replaceCall passes every argument of the call in order, receivers first; wrapCall and wrapReturn pass the one value.",
        )
    }

    private val localFunctions: Map<String, List<IrSimpleFunction>> by lazy {
        moduleFragment.files.flatMap { it.declarations }.filterIsInstance<IrSimpleFunction>()
            .groupBy { it.fqNameWhenAvailable?.asString().orEmpty() }
    }

    override fun visitWhen(expression: IrWhen): IrExpression {
        val negatable = expression.branches.map { branch ->
            branch !is IrElseBranch && expression.origin == IrStatementOrigin.IF && !isComparison(branch.condition)
        }
        expression.transformChildrenVoid(this)
        if (!inMutableCode || expression.startOffset < 0) return expression

        if ((expression.origin == IrStatementOrigin.ANDAND || expression.origin == IrStatementOrigin.OROR) && expression.branches.size == 2) {
            return swapLogical(expression)
        }
        expression.branches.forEachIndexed { index, branch ->
            if (branch is IrElseBranch || branch.condition.startOffset < 0) return@forEachIndexed
            val condition = branch.condition
            when {
                negatable[index] -> {
                    val id = register(condition, "NEGATE_CONDITIONAL", "if (c) to if (!c)")
                    branch.condition = builder(condition).run {
                        irBlock(resultType = builtIns.booleanType) {
                            val value = irTemporary(condition)
                            +irWhen(builtIns.booleanType, listOf(irBranch(checkCall(id), not(irGet(value))), irElseBranch(irGet(value))))
                        }
                    }
                }
                expression.origin == IrStatementOrigin.WHEN -> {
                    val id = register(condition, "SKIP_WHEN_BRANCH", "skip when branch")
                    branch.condition = builder(condition).run {
                        irWhen(builtIns.booleanType, listOf(irBranch(checkCall(id), irFalse()), irElseBranch(condition)))
                    }
                }
            }
        }
        return expression
    }

    private fun swapLogical(expression: IrWhen): IrExpression {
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

    override fun visitBlockBody(body: IrBlockBody): IrBody {
        body.transformChildrenVoid(this)
        if (inMutableCode) removeUnitCalls(body.statements)
        return body
    }

    override fun visitBlock(expression: IrBlock): IrExpression {
        expression.transformChildrenVoid(this)
        if (!inMutableCode) return expression
        when (expression.origin) {
            null -> removeUnitCalls(expression.statements)
            IrStatementOrigin.ELVIS -> forceNullBranch(expression, "NULL_PATH", "always use the ?: default")
            IrStatementOrigin.SAFE_CALL -> forceNullBranch(expression, "NULL_PATH", "treat ?. receiver as null")
        }
        return expression
    }

    private fun forceNullBranch(block: IrBlock, operator: String, description: String) {
        val nullCheck = (block.statements.lastOrNull() as? IrWhen)?.branches?.firstOrNull() ?: return
        if (nullCheck is IrElseBranch || block.startOffset < 0) return
        val condition = nullCheck.condition
        val id = register(block, operator, description)
        nullCheck.condition = builder(block).run {
            irWhen(builtIns.booleanType, listOf(irBranch(checkCall(id), irTrue()), irElseBranch(condition)))
        }
    }

    private fun removeUnitCalls(statements: MutableList<IrStatement>) {
        statements.replaceAll { statement ->
            if (statement !is IrCall || statement.startOffset < 0 || !statement.type.isUnit()) return@replaceAll statement
            val callee = statement.symbol.owner
            val custom = config.rules.firstOrNull { it.action == CustomAction.REMOVE_CALL && matchesCall(it, callee) && inScope(it) }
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

    private fun identityDrop(call: IrCall): Replacement? {
        val name = call.symbol.owner.name.asString()
        if (name !in IDENTITY_DROPS) return null
        val receiver = call.arguments.singleOrNull() ?: return null
        if (!sameShape(receiver.type, call.type)) return null
        return Replacement("DROP_CALL", "drop $name()") { args -> args[0]!! }
    }

    private fun copyFieldDrops(call: IrCall): List<Replacement> {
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

    private fun scaleChanges(call: IrCall): List<Replacement> {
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

    private fun intPlus(): IrSimpleFunctionSymbol =
        builtIns.intClass.owner.declarations.filterIsInstance<IrSimpleFunction>()
            .first { it.name.asString() == "plus" && it.parameters.size == 2 && it.parameters[1].type.isInt() }.symbol

    private fun argumentSwaps(call: IrCall): List<Replacement> {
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

    private fun isGeneratedNullCheck(call: IrCall): Boolean {
        val args = call.arguments
        val comparesNull = args.any { it is IrConst && it.value == null }
        val onTemporary = args.any { (it as? IrGetValue)?.symbol?.owner?.origin == IrDeclarationOrigin.IR_TEMPORARY_VARIABLE }
        return comparesNull && onTemporary
    }

    private fun isComparison(expression: IrExpression): Boolean {
        if (expression !is IrCall) return false
        if (expression.symbol in comparisons || expression.symbol == builtIns.eqeqSymbol) return true
        if (isWrittenNegation(expression)) return true
        return isBooleanNot(expression) && (expression.arguments[0] as? IrCall)?.symbol == builtIns.eqeqSymbol
    }

    private fun counterparts(function: IrSimpleFunction, names: List<String>, sameContainerOnly: Boolean): List<IrSimpleFunctionSymbol> {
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

    private fun referencePackageFunctions(packageName: FqName, name: String): List<IrSimpleFunction> {
        @Suppress("DEPRECATION")
        return context.referenceFunctions(CallableId(packageName, Name.identifier(name))).map { it.owner }
    }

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

    private fun typeArgumentsFrom(call: IrCall, counterpart: IrSimpleFunctionSymbol): List<IrType?> {
        val needed = counterpart.owner.typeParameters.size
        if (call.typeArguments.size == needed) return call.typeArguments.toList()
        val receiverType = call.arguments.firstOrNull()?.type as? IrSimpleType
        return List(needed) { index -> receiverType?.arguments?.getOrNull(index)?.typeOrNull ?: builtIns.anyNType }
    }

    private fun mutate(original: IrCall, replacements: List<Replacement>): IrExpression {
        val ids = replacements.map { register(original, it.operator, it.description, it.note) }
        return builder(original).irBlock(resultType = original.type) {
            val temps = original.arguments.map { argument -> argument?.let { irTemporary(it) } }
            val args = { temps.map { temp -> temp?.let { irGet(it) } } }
            val branches = replacements.mapIndexed { index, replacement ->
                irBranch(checkCall(ids[index]), replacement.build(this, args()))
            }
            +irWhen(original.type, branches + irElseBranch(callWith(original.symbol, original.type, args(), original.typeArguments.toList())))
        }
    }

    private fun switchValue(original: IrExpression, resultType: IrType, options: List<ValueOption>): IrExpression {
        val ids = options.map { register(original, it.operator, it.description, it.note) }
        return builder(original).irBlock(resultType = resultType) {
            val temp = irTemporary(original)
            val branches = options.mapIndexed { index, option -> irBranch(checkCall(ids[index]), option.build(this) { irGet(temp) }) }
            +irWhen(resultType, branches + irElseBranch(irGet(temp)))
        }
    }

    private fun IrBuilderWithScope.callWith(
        symbol: IrSimpleFunctionSymbol,
        type: IrType,
        args: List<IrExpression?>,
        typeArguments: List<IrType?> = emptyList(),
    ): IrExpression = irCall(symbol, type).apply {
        args.forEachIndexed { index, argument -> if (index < arguments.size) arguments[index] = argument }
        typeArguments.forEachIndexed { index, typeArgument -> if (index < this.typeArguments.size) this.typeArguments[index] = typeArgument }
    }

    private fun IrBuilderWithScope.not(expression: IrExpression): IrExpression =
        irCall(builtIns.booleanNotSymbol, builtIns.booleanType).apply { arguments[0] = expression }

    private fun IrBuilderWithScope.checkCall(id: Int): IrExpression =
        irCall(check, builtIns.booleanType).apply { arguments[0] = irInt(id) }

    private fun builder(element: IrElement) =
        DeclarationIrBuilder(context, currentScope!!.scope.scopeOwnerSymbol, element.startOffset, element.endOffset)

    private fun register(element: IrElement, operator: String, description: String, note: String = ""): Int {
        val id = nextId++
        val outer = functions.firstOrNull { !it.name.isSpecial } ?: functions.first()
        val named = functions.lastOrNull { !it.name.isSpecial } ?: outer
        mutants += Mutant(
            id = id,
            file = file.fileEntry.name,
            line = file.fileEntry.getLineNumber(element.startOffset) + 1,
            function = named.fqNameWhenAvailable?.asString() ?: named.name.asString(),
            operator = operator,
            description = description,
            functionHash = hash(sourceOf(outer.startOffset, outer.endOffset)),
            snippet = sourceOf(element.startOffset, element.endOffset).take(160),
            note = note,
        )
        return id
    }

    private fun sourceOf(start: Int, end: Int): String {
        val text = fileText ?: return ""
        if (start < 0 || end > text.length || start > end) return ""
        return text.substring(start, end)
    }

    private fun hash(text: String): String =
        MessageDigest.getInstance("SHA-1").digest(text.toByteArray()).take(6).joinToString("") { "%02x".format(it) }
}
