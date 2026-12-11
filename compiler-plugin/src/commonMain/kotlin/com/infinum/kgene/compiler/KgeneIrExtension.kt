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
import org.jetbrains.kotlin.ir.builders.IrStatementsBuilder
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
import org.jetbrains.kotlin.ir.expressions.IrConstructorCall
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
import org.jetbrains.kotlin.ir.types.classFqName
import org.jetbrains.kotlin.ir.types.isNothing
import org.jetbrains.kotlin.ir.util.fqNameWhenAvailable
import org.jetbrains.kotlin.ir.visitors.transformChildrenVoid
import org.jetbrains.kotlin.name.CallableId
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.name.Name

internal class KgeneConfig(
    val manifestPath: String,
    val idOffset: Int,
    val excludeCalls: Regex,
    val excludeFunctions: Regex?,
    val excludeFiles: Regex? = null,
    val excludeAnnotations: Regex = Regex(DEFAULT_EXCLUDED_ANNOTATIONS),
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
        val skipped = mutableListOf<SkippedSite>()
        moduleFragment.transformChildrenVoid(MutatingTransformer(pluginContext, moduleFragment, check, mutants, config, skipped))
        checkMutantCount(mutants.size, config.module)
        val millis = (System.nanoTime() - started) / 1_000_000
        ManifestWriter.write(File(config.manifestPath), mutants, config.rules, millis, skipped)
    }
}

internal class MutatingTransformer(
    val context: IrPluginContext,
    val moduleFragment: IrModuleFragment,
    private val check: IrSimpleFunctionSymbol,
    private val mutants: MutableList<MutantRecord>,
    val config: KgeneConfig,
    private val skipped: MutableList<SkippedSite> = mutableListOf(),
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
        if (isExcludedFile(declaration)) return declaration
        file = declaration
        fileText = runCatching { File(declaration.fileEntry.name).readText() }.getOrNull()
        return super.visitFileNew(declaration)
    }

    private fun isExcludedFile(file: IrFile): Boolean =
        config.excludeFiles?.matches(file.fileEntry.name.replace('\\', '/')) == true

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
        if (function.annotations.any(::isExcludedAnnotation)) return true
        val name = function.fqNameWhenAvailable?.asString() ?: return false
        return config.excludeFunctions?.matches(name) == true
    }

    private fun isExcludedAnnotation(annotation: IrConstructorCall): Boolean =
        annotation.type.classFqName?.asString()?.let(config.excludeAnnotations::matches) == true

    override fun visitFunctionExpression(expression: IrFunctionExpression): IrExpression =
        if (expression.type.annotations.any(::isExcludedAnnotation)) expression else super.visitFunctionExpression(expression)

    override fun visitCall(expression: IrCall): IrExpression {
        val isUserComparison = expression.symbol in comparisons ||
            (expression.symbol == builtIns.eqeqSymbol && !isGeneratedNullCheck(expression))
        expression.transformChildrenVoid(this)
        if (!inMutableCode || expression.startOffset < 0) return expression
        val replacements = builtInCallReplacements(expression, isUserComparison) + customCallReplacements(expression)
        return if (replacements.isEmpty()) expression else mutateInlineCall(expression, replacements)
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

    private fun mutate(original: IrCall, replacements: List<Replacement>, inlined: Set<Int>): IrExpression {
        val ids = replacements.map { register(original, it.operator, it.description, it.note) }
        return builder(original).irBlock(resultType = original.type) {
            val temps = original.arguments.mapIndexed { index, argument ->
                when {
                    argument == null -> null
                    index in inlined -> null.also { hoistBoundValues(argument) }
                    else -> irTemporary(argument)
                }
            }
            val parent = scope.getLocalDeclarationParent()
            val args = {
                original.arguments.mapIndexed { index, argument ->
                    if (index in inlined) argument?.copyInlined(parent) else temps[index]?.let { irGet(it) }
                }
            }
            val branches = replacements.mapIndexed { index, replacement ->
                irBranch(checkCall(ids[index]), replacement.build(this, args()))
            }
            +irWhen(original.type, branches + irElseBranch(callWith(original.symbol, original.type, args(), original.typeArguments.toList())))
        }
    }

    private fun IrStatementsBuilder<*>.hoistBoundValues(argument: IrExpression) {
        when (argument) {
            is IrCallableReference<*> -> argument.arguments.indices.forEach { index ->
                argument.arguments[index]?.let { argument.arguments[index] = irGet(irTemporary(it)) }
            }
            is IrRichFunctionReference -> argument.boundValues.indices.forEach { index ->
                argument.boundValues[index] = irGet(irTemporary(argument.boundValues[index]))
            }
        }
    }

    private fun mutateInlineCall(call: IrCall, replacements: List<Replacement>): IrExpression {
        val inlined = inlinedArguments(call)
        if (inlined.isEmpty()) return mutate(call, replacements, inlined)
        val kept = replacements.filter { replacement ->
            keepsInlining(replacement, call, inlined).also { keeps ->
                if (!keeps) skip(call, "${replacement.description}: the replacement would stop inlining a lambda that must be inlined")
            }
        }
        if (kept.isEmpty()) return call
        val copied = copiedNodes(call, inlined, kept.size + 1)
        if (copied > COPIED_NODES_LIMIT) {
            skip(call, "mutating this call copies its inline lambdas to $copied IR nodes, over the limit of $COPIED_NODES_LIMIT")
            return call
        }
        return mutate(call, kept, inlined)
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

    private val outerFunction get() = functions.firstOrNull { !it.name.isSpecial } ?: functions.first()

    private val namedFunction: String
        get() {
            val named = functions.lastOrNull { !it.name.isSpecial } ?: outerFunction
            return named.fqNameWhenAvailable?.asString() ?: named.name.asString()
        }

    private fun lineOf(element: IrElement) = file.fileEntry.getLineNumber(element.startOffset) + 1

    fun skip(element: IrElement, reason: String) {
        skipped += SkippedSite(file.fileEntry.name, lineOf(element), namedFunction, reason)
    }

    fun register(element: IrElement, operator: String, description: String, note: String = ""): Int {
        val id = nextId++
        val outer = outerFunction
        mutants += MutantRecord(
            id = id,
            file = file.fileEntry.name,
            line = lineOf(element),
            function = namedFunction,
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
