package com.infinum.kgene.compiler

import java.io.File
import java.security.MessageDigest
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
import org.jetbrains.kotlin.ir.builders.irInt
import org.jetbrains.kotlin.ir.builders.irTemporary
import org.jetbrains.kotlin.ir.builders.irWhen
import org.jetbrains.kotlin.ir.declarations.IrClass
import org.jetbrains.kotlin.ir.declarations.IrDeclarationOrigin
import org.jetbrains.kotlin.ir.declarations.IrFile
import org.jetbrains.kotlin.ir.declarations.IrFunction
import org.jetbrains.kotlin.ir.declarations.IrModuleFragment
import org.jetbrains.kotlin.ir.declarations.IrSimpleFunction
import org.jetbrains.kotlin.ir.expressions.IrBlock
import org.jetbrains.kotlin.ir.expressions.IrBlockBody
import org.jetbrains.kotlin.ir.expressions.IrBody
import org.jetbrains.kotlin.ir.expressions.IrCall
import org.jetbrains.kotlin.ir.expressions.IrCallableReference
import org.jetbrains.kotlin.ir.expressions.IrConst
import org.jetbrains.kotlin.ir.expressions.IrElseBranch
import org.jetbrains.kotlin.ir.expressions.IrExpression
import org.jetbrains.kotlin.ir.expressions.IrFunctionExpression
import org.jetbrains.kotlin.ir.expressions.IrGetEnumValue
import org.jetbrains.kotlin.ir.expressions.IrReturn
import org.jetbrains.kotlin.ir.expressions.IrRichFunctionReference
import org.jetbrains.kotlin.ir.expressions.IrSetValue
import org.jetbrains.kotlin.ir.expressions.IrStatementOrigin
import org.jetbrains.kotlin.ir.expressions.IrStringConcatenation
import org.jetbrains.kotlin.ir.expressions.IrWhen
import org.jetbrains.kotlin.ir.symbols.IrSimpleFunctionSymbol
import org.jetbrains.kotlin.ir.types.IrType
import org.jetbrains.kotlin.ir.types.isNothing
import org.jetbrains.kotlin.ir.util.deepCopyWithSymbols
import org.jetbrains.kotlin.ir.util.fqNameWhenAvailable
import org.jetbrains.kotlin.ir.visitors.IrVisitorVoid
import org.jetbrains.kotlin.ir.visitors.acceptChildrenVoid
import org.jetbrains.kotlin.ir.visitors.acceptVoid
import org.jetbrains.kotlin.ir.visitors.transformChildrenVoid
import org.jetbrains.kotlin.name.CallableId
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.name.Name

internal class KgeneConfig(
    val manifestPath: String,
    val idOffset: Int,
    val excludeCalls: Regex,
    val excludeFunctions: Regex?,
    val module: String = "",
    val rules: List<CustomRule> = emptyList(),
)

internal const val MUTANTS_PER_MODULE = 1 shl 20

internal fun checkMutantCount(count: Int, module: String) {
    check(count <= MUTANTS_PER_MODULE) {
        "kgene: module '$module' has $count mutants, but a module's id range holds at most 1,048,576. " +
            "Exclude functions with -Pkgene.excludeFunctions or split the module."
    }
}

internal class KgeneIrExtension(private val config: KgeneConfig) : IrGenerationExtension {
    override fun generate(moduleFragment: IrModuleFragment, pluginContext: IrPluginContext) {
        val started = System.nanoTime()
        val check = pluginContext.findFunctions(CallableId(FqName("com.infinum.kgene.runtime"), Name.identifier("kgeneCheck")))
            .singleOrNull() ?: error("kgene: com.infinum.kgene.runtime.kgeneCheck is not on the compile classpath")
        val mutants = mutableListOf<MutantRecord>()
        moduleFragment.transformChildrenVoid(MutatingTransformer(pluginContext, moduleFragment, check, mutants, config))
        checkMutantCount(mutants.size, config.module)
        val millis = (System.nanoTime() - started) / 1_000_000
        ManifestWriter.write(File(config.manifestPath), mutants, config.rules, millis)
    }
}

internal class MutatingTransformer(
    val context: IrPluginContext,
    val moduleFragment: IrModuleFragment,
    private val check: IrSimpleFunctionSymbol,
    private val mutants: MutableList<MutantRecord>,
    val config: KgeneConfig,
) : IrElementTransformerVoidWithContext() {
    val builtIns = context.irBuiltIns
    private var nextId = config.idOffset
    lateinit var file: IrFile
    private var fileText: String? = null
    val functions = ArrayDeque<IrFunction>()

    val comparisons: Map<IrSimpleFunctionSymbol, List<Pair<IrSimpleFunctionSymbol, String>>> = comparisonSwaps(builtIns)

    val localFunctions: Map<String, List<IrSimpleFunction>> by lazy {
        moduleFragment.files.flatMap { it.declarations }.filterIsInstance<IrSimpleFunction>()
            .groupBy { it.fqNameWhenAvailable?.asString().orEmpty() }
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
        val replacements = builtInCallReplacements(expression, isUserComparison) + customCallReplacements(expression)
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

    override fun visitSetValue(expression: IrSetValue): IrExpression {
        val original = expression.value
        expression.transformChildrenVoid(this)
        if (expression.value !== original) expression.origin = null
        return expression
    }

    override fun visitGetEnumValue(expression: IrGetEnumValue): IrExpression {
        if (!inMutableCode || expression.startOffset < 0) return expression
        val entry = expression.symbol.owner
        val enumClass = entry.parent as? IrClass ?: return expression
        customEnumReplacement(expression, entry, enumClass)?.let { return it }
        return roundingModeSwap(expression, entry, enumClass)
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
        return replaceConstant(expression)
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

    private fun mutate(original: IrCall, replacements: List<Replacement>): IrExpression {
        val ids = replacements.map { register(original, it.operator, it.description, it.note) }
        return builder(original).irBlock(resultType = original.type) {
            val inlined = inlinedArguments(original)
            val temps = original.arguments.mapIndexed { index, argument -> argument?.takeUnless { index in inlined }?.let { irTemporary(it) } }
            val args = {
                original.arguments.mapIndexed { index, argument ->
                    if (index in inlined) argument?.copyInlinedArgument() else temps[index]?.let { irGet(it) }
                }
            }
            val branches = replacements.mapIndexed { index, replacement ->
                irBranch(checkCall(ids[index]), replacement.build(this, args()))
            }
            +irWhen(original.type, branches + irElseBranch(callWith(original.symbol, original.type, args(), original.typeArguments.toList())))
        }
    }

    private fun inlinedArguments(call: IrCall): Set<Int> {
        val callee = call.symbol.owner
        if (!callee.isInline) return emptySet()
        return callee.parameters.indices.filterTo(mutableSetOf()) { index ->
            !callee.parameters[index].isNoinline && call.arguments[index].isInlinableFunction()
        }
    }

    private fun IrExpression?.isInlinableFunction() =
        this is IrFunctionExpression || this is IrCallableReference<*> || this is IrRichFunctionReference

    private fun IrExpression.copyInlinedArgument(): IrExpression {
        val parent = when (this) {
            is IrFunctionExpression -> function.parent
            is IrRichFunctionReference -> invokeFunction.parent
            else -> null
        }
        return deepCopyWithSymbols(parent).apply { acceptVoid(OwnAttributes) }
    }

    private object OwnAttributes : IrVisitorVoid() {
        override fun visitElement(element: IrElement) {
            element.attributeOwnerId = element
            element.acceptChildrenVoid(this)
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

    fun IrBuilderWithScope.callWith(
        symbol: IrSimpleFunctionSymbol,
        type: IrType,
        args: List<IrExpression?>,
        typeArguments: List<IrType?> = emptyList(),
    ): IrExpression = irCall(symbol, type).apply {
        args.forEachIndexed { index, argument -> if (index < arguments.size) arguments[index] = argument }
        typeArguments.forEachIndexed { index, typeArgument -> if (index < this.typeArguments.size) this.typeArguments[index] = typeArgument }
    }

    fun IrBuilderWithScope.not(expression: IrExpression): IrExpression =
        irCall(builtIns.booleanNotSymbol, builtIns.booleanType).apply { arguments[0] = expression }

    fun IrBuilderWithScope.checkCall(id: Int): IrExpression =
        irCall(check, builtIns.booleanType).apply { arguments[0] = irInt(id) }

    fun builder(element: IrElement) =
        DeclarationIrBuilder(context, currentScope!!.scope.scopeOwnerSymbol, element.startOffset, element.endOffset)

    fun register(element: IrElement, operator: String, description: String, note: String = ""): Int {
        val id = nextId++
        val outer = functions.firstOrNull { !it.name.isSpecial } ?: functions.first()
        val named = functions.lastOrNull { !it.name.isSpecial } ?: outer
        mutants += MutantRecord(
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

    fun sourceOf(start: Int, end: Int): String {
        val text = fileText ?: return ""
        if (start < 0 || end > text.length || start > end) return ""
        return text.substring(start, end)
    }

    private fun hash(text: String): String =
        MessageDigest.getInstance("SHA-1").digest(text.toByteArray()).take(6).joinToString("") { "%02x".format(it) }
}
