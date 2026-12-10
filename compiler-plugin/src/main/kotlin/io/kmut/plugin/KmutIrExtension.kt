package io.kmut.plugin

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
import org.jetbrains.kotlin.ir.builders.irGet
import org.jetbrains.kotlin.ir.builders.irIfThen
import org.jetbrains.kotlin.ir.builders.irInt
import org.jetbrains.kotlin.ir.builders.irTemporary
import org.jetbrains.kotlin.ir.builders.irWhen
import org.jetbrains.kotlin.ir.declarations.IrClass
import org.jetbrains.kotlin.ir.declarations.IrDeclarationOrigin
import org.jetbrains.kotlin.ir.declarations.IrDeclarationWithName
import org.jetbrains.kotlin.ir.declarations.IrFile
import org.jetbrains.kotlin.ir.declarations.IrFunction
import org.jetbrains.kotlin.ir.declarations.IrModuleFragment
import org.jetbrains.kotlin.ir.declarations.IrPackageFragment
import org.jetbrains.kotlin.ir.declarations.IrSimpleFunction
import org.jetbrains.kotlin.ir.expressions.IrBlock
import org.jetbrains.kotlin.ir.expressions.IrBlockBody
import org.jetbrains.kotlin.ir.expressions.IrCall
import org.jetbrains.kotlin.ir.expressions.IrConst
import org.jetbrains.kotlin.ir.expressions.IrGetValue
import org.jetbrains.kotlin.ir.expressions.IrElseBranch
import org.jetbrains.kotlin.ir.expressions.IrExpression
import org.jetbrains.kotlin.ir.expressions.IrStatementOrigin
import org.jetbrains.kotlin.ir.expressions.IrWhen
import org.jetbrains.kotlin.ir.symbols.IrSimpleFunctionSymbol
import org.jetbrains.kotlin.ir.types.IrType
import org.jetbrains.kotlin.ir.types.classifierOrNull
import org.jetbrains.kotlin.ir.types.isMarkedNullable
import org.jetbrains.kotlin.ir.types.isUnit
import org.jetbrains.kotlin.ir.util.fqNameWhenAvailable
import org.jetbrains.kotlin.ir.expressions.IrBody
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
)

class KmutIrExtension(private val manifestPath: String, private val idOffset: Int) : IrGenerationExtension {
    override fun generate(moduleFragment: IrModuleFragment, pluginContext: IrPluginContext) {
        val started = System.nanoTime()
        @Suppress("DEPRECATION")
        val check = pluginContext.referenceFunctions(
            CallableId(FqName("io.kmut.runtime"), Name.identifier("kmutCheck")),
        ).singleOrNull() ?: error("kmut: io.kmut.runtime.kmutCheck is not on the compile classpath")
        val mutants = mutableListOf<Mutant>()
        moduleFragment.transformChildrenVoid(MutatingTransformer(pluginContext, check, mutants, idOffset))
        val millis = (System.nanoTime() - started) / 1_000_000
        File(manifestPath).apply { parentFile.mkdirs() }.bufferedWriter().use { out ->
            out.write("#pluginMillis=$millis\n")
            mutants.forEach { m ->
                out.write(
                    listOf(m.id, m.file, m.line, m.function, m.operator, m.description, m.functionHash, m.snippet)
                        .joinToString("\t") { it.toString().replace(Regex("[\t\r\n]+"), " ") },
                )
                out.write("\n")
            }
        }
    }
}

private class Replacement(val operator: String, val description: String, val build: IrBuilderWithScope.(List<IrExpression?>) -> IrExpression)

private class MutatingTransformer(
    private val context: IrPluginContext,
    private val check: IrSimpleFunctionSymbol,
    private val mutants: MutableList<Mutant>,
    private var nextId: Int,
) : IrElementTransformerVoidWithContext() {
    private val builtIns = context.irBuiltIns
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

    private val arithmeticSwaps = mapOf("plus" to "minus", "minus" to "plus", "times" to "div", "div" to "times")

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

    override fun visitCall(expression: IrCall): IrExpression {
        val wasComparison = expression.symbol in comparisons ||
            (expression.symbol == builtIns.eqeqSymbol && !isGeneratedNullCheck(expression))
        expression.transformChildrenVoid(this)
        if (!inMutableCode || expression.startOffset < 0) return expression
        comparisons[expression.symbol]?.let { options ->
            return mutate(expression, options.map { (symbol, description) ->
                Replacement("CONDITIONAL_BOUNDARY_OR_NEGATE", description) { args -> callWith(symbol, expression.type, args) }
            })
        }
        if (wasComparison && expression.symbol == builtIns.eqeqSymbol) {
            return mutate(expression, listOf(
                Replacement("NEGATE_EQUALITY", "== to !=") { args -> not(callWith(builtIns.eqeqSymbol, expression.type, args)) },
            ))
        }
        arithmeticCounterpart(expression)?.let { counterpart ->
            val description = "${expression.symbol.owner.name} to ${counterpart.owner.name}"
            return mutate(expression, listOf(
                Replacement("MATH", description) { args -> callWith(counterpart, expression.type, args, expression) },
            ))
        }
        return expression
    }

    override fun visitWhen(expression: IrWhen): IrExpression {
        val negatable = expression.branches.map { branch ->
            branch !is IrElseBranch && expression.origin == IrStatementOrigin.IF && !isComparison(branch.condition)
        }
        expression.transformChildrenVoid(this)
        if (!inMutableCode || expression.startOffset < 0) return expression
        expression.branches.forEachIndexed { index, branch ->
            if (!negatable[index] || branch.condition.startOffset < 0) return@forEachIndexed
            val condition = branch.condition
            val id = register(condition, "NEGATE_CONDITIONAL", "if (c) to if (!c)")
            branch.condition = builder(condition).run {
                irBlock(resultType = builtIns.booleanType) {
                    val value = irTemporary(condition)
                    +irWhen(
                        builtIns.booleanType,
                        listOf(irBranch(checkCall(id), not(irGet(value))), irElseBranch(irGet(value))),
                    )
                }
            }
        }
        return expression
    }

    override fun visitBlockBody(body: IrBlockBody): IrBody {
        body.transformChildrenVoid(this)
        if (inMutableCode) removeUnitCalls(body.statements)
        return body
    }

    override fun visitBlock(expression: IrBlock): IrExpression {
        expression.transformChildrenVoid(this)
        if (inMutableCode && expression.origin == null) removeUnitCalls(expression.statements)
        return expression
    }

    private fun removeUnitCalls(statements: MutableList<IrStatement>) {
        statements.replaceAll { statement ->
            if (statement !is IrCall || statement.startOffset < 0 || !statement.type.isUnit()) return@replaceAll statement
            val callee = statement.symbol.owner
            val id = register(statement, "REMOVE_CALL", "remove call to ${callee.name}")
            builder(statement).run { irIfThen(builtIns.unitType, not(checkCall(id)), statement) }
        }
    }

    private fun isGeneratedNullCheck(call: IrCall): Boolean {
        val args = call.arguments
        val comparesNull = args.any { it is IrConst && it.value == null }
        val onTemporary = args.any { (it as? IrGetValue)?.symbol?.owner?.origin == IrDeclarationOrigin.IR_TEMPORARY_VARIABLE }
        return comparesNull && onTemporary
    }

    private fun isExcludedFunction(function: IrFunction) = function.name.asString() in setOf("hashCode", "toString")

    private fun isComparison(expression: IrExpression): Boolean {
        if (expression !is IrCall) return false
        if (expression.symbol in comparisons || expression.symbol == builtIns.eqeqSymbol) return true
        return expression.symbol == builtIns.booleanNotSymbol && (expression.arguments[0] as? IrCall)?.symbol == builtIns.eqeqSymbol
    }

    private fun arithmeticCounterpart(call: IrCall): IrSimpleFunctionSymbol? {
        val function = call.symbol.owner
        if (!function.isOperator) return null
        val swap = arithmeticSwaps[function.name.asString()] ?: return null
        val candidates: List<IrSimpleFunction> = when (val parent = function.parent) {
            is IrClass -> parent.declarations.filterIsInstance<IrSimpleFunction>()
            is IrPackageFragment -> {
                @Suppress("DEPRECATION")
                context.referenceFunctions(CallableId(parent.packageFqName, Name.identifier(swap))).map { it.owner }
            }
            else -> emptyList()
        }
        return candidates.firstOrNull { candidate ->
            candidate.name.asString() == swap &&
                candidate.parameters.size == function.parameters.size &&
                candidate.parameters.indices.all { sameType(candidate.parameters[it].type, function.parameters[it].type) } &&
                sameType(candidate.returnType, function.returnType)
        }?.symbol
    }

    private fun sameType(a: IrType, b: IrType) =
        a.classifierOrNull != null && a.classifierOrNull == b.classifierOrNull && a.isMarkedNullable() == b.isMarkedNullable()

    private fun mutate(original: IrCall, replacements: List<Replacement>): IrExpression {
        val ids = replacements.map { register(original, it.operator, it.description) }
        return builder(original).irBlock(resultType = original.type) {
            val temps = original.arguments.map { argument -> argument?.let { irTemporary(it) } }
            val args = { temps.map { temp -> temp?.let { irGet(it) } } }
            val branches = replacements.mapIndexed { index, replacement ->
                irBranch(checkCall(ids[index]), replacement.build(this, args()))
            }
            +irWhen(original.type, branches + irElseBranch(callWith(original.symbol, original.type, args(), original)))
        }
    }

    private fun IrBuilderWithScope.callWith(
        symbol: IrSimpleFunctionSymbol,
        type: IrType,
        args: List<IrExpression?>,
        typeArgumentsFrom: IrCall? = null,
    ): IrExpression = irCall(symbol, type).apply {
        args.forEachIndexed { index, argument -> if (index < arguments.size) arguments[index] = argument }
        typeArgumentsFrom?.typeArguments?.forEachIndexed { index, typeArgument ->
            if (index < typeArguments.size) typeArguments[index] = typeArgument
        }
    }

    private fun IrBuilderWithScope.not(expression: IrExpression): IrExpression =
        irCall(builtIns.booleanNotSymbol, builtIns.booleanType).apply { arguments[0] = expression }

    private fun IrBuilderWithScope.checkCall(id: Int): IrExpression =
        irCall(check, builtIns.booleanType).apply { arguments[0] = irInt(id) }

    private fun builder(element: IrElement) =
        DeclarationIrBuilder(context, currentScope!!.scope.scopeOwnerSymbol, element.startOffset, element.endOffset)

    private fun register(element: IrElement, operator: String, description: String): Int {
        val id = nextId++
        val outer = functions.firstOrNull { (it as? IrDeclarationWithName)?.name?.isSpecial == false } ?: functions.first()
        val name = functions.lastOrNull { !it.name.isSpecial } ?: outer
        mutants += Mutant(
            id = id,
            file = file.fileEntry.name,
            line = file.fileEntry.getLineNumber(element.startOffset) + 1,
            function = name.fqNameWhenAvailable?.asString() ?: name.name.asString(),
            operator = operator,
            description = description,
            functionHash = hash(sourceOf(outer.startOffset, outer.endOffset)),
            snippet = sourceOf(element.startOffset, element.endOffset).take(160),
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
