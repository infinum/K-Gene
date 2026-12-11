package com.infinum.kgene.compiler

import org.jetbrains.kotlin.backend.common.extensions.IrPluginContext
import org.jetbrains.kotlin.ir.builders.IrBuilderWithScope
import org.jetbrains.kotlin.ir.builders.irBranch
import org.jetbrains.kotlin.ir.builders.irCall
import org.jetbrains.kotlin.ir.builders.irElseBranch
import org.jetbrains.kotlin.ir.builders.irFalse
import org.jetbrains.kotlin.ir.builders.irInt
import org.jetbrains.kotlin.ir.builders.irNull
import org.jetbrains.kotlin.ir.builders.irString
import org.jetbrains.kotlin.ir.builders.irTrue
import org.jetbrains.kotlin.ir.builders.irWhen
import org.jetbrains.kotlin.ir.declarations.IrClass
import org.jetbrains.kotlin.ir.declarations.IrDeclaration
import org.jetbrains.kotlin.ir.declarations.IrEnumEntry
import org.jetbrains.kotlin.ir.declarations.IrSimpleFunction
import org.jetbrains.kotlin.ir.expressions.IrCall
import org.jetbrains.kotlin.ir.expressions.IrConst
import org.jetbrains.kotlin.ir.expressions.IrExpression
import org.jetbrains.kotlin.ir.expressions.IrGetEnumValue
import org.jetbrains.kotlin.ir.expressions.impl.IrConstImpl
import org.jetbrains.kotlin.ir.expressions.impl.IrGetEnumValueImpl
import org.jetbrains.kotlin.ir.symbols.IrSimpleFunctionSymbol
import org.jetbrains.kotlin.ir.types.IrType
import org.jetbrains.kotlin.ir.types.classFqName
import org.jetbrains.kotlin.ir.types.isBoolean
import org.jetbrains.kotlin.ir.types.isDouble
import org.jetbrains.kotlin.ir.types.isFloat
import org.jetbrains.kotlin.ir.types.isInt
import org.jetbrains.kotlin.ir.types.isLong
import org.jetbrains.kotlin.ir.types.isMarkedNullable
import org.jetbrains.kotlin.ir.types.isString
import org.jetbrains.kotlin.ir.util.fqNameWhenAvailable
import org.jetbrains.kotlin.ir.util.kotlinFqName
import org.jetbrains.kotlin.name.CallableId
import org.jetbrains.kotlin.name.FqName

internal fun MutatingTransformer.customCallReplacements(call: IrCall): List<Replacement> {
    val callee = call.symbol.owner
    return config.rules
        .filter { (it.action == CustomAction.REPLACE_CALL || it.action == CustomAction.WRAP_CALL) && matchesCall(it, callee) && inScope(it) }
        .map { rule ->
            rule.sites++
            if (rule.action == CustomAction.REPLACE_CALL) {
                val replacement = resolveFunction(rule, call.arguments.size)
                Replacement("CUSTOM", rule.name, rule.description, target = replacement) { args -> callWith(replacement, call.type, args) }
            } else {
                val wrapper = resolveFunction(rule, 1)
                Replacement("CUSTOM", rule.name, rule.description) { args ->
                    irCall(wrapper, call.type).apply { arguments[0] = callWith(call.symbol, call.type, args, call.typeArguments.toList()) }
                }
            }
        }
}

internal fun MutatingTransformer.customReturnOptions(returnType: IrType, value: IrExpression): List<ValueOption> =
    config.rules
        .filter { (it.action == CustomAction.RETURN_VALUE || it.action == CustomAction.WRAP_RETURN) && inScope(it) }
        .filterNot { it.action == CustomAction.RETURN_VALUE && value is IrConst && value.value.toString() == it.value?.removeSurrounding("\"") }
        .map { rule ->
            rule.sites++
            if (rule.action == CustomAction.RETURN_VALUE) {
                ValueOption("CUSTOM", rule.name, rule.description) { constantOf(this@customReturnOptions.context, returnType, rule.value!!, rule) }
            } else {
                val wrapper = resolveFunction(rule, 1)
                ValueOption("CUSTOM", rule.name, rule.description) { get -> irCall(wrapper, returnType).apply { arguments[0] = get() } }
            }
        }

internal fun MutatingTransformer.customEnumReplacement(expression: IrGetEnumValue, entry: IrEnumEntry, enumClass: IrClass): IrExpression? {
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

internal fun MutatingTransformer.replaceConstant(expression: IrConst): IrExpression {
    val rule = config.rules.firstOrNull {
        it.action == CustomAction.REPLACE_CONSTANT && it.from == expression.value?.toString() && inScope(it)
    } ?: return expression
    rule.sites++
    val id = register(expression, "CUSTOM", rule.name, rule.description)
    return builder(expression).run {
        irWhen(expression.type, listOf(irBranch(checkCall(id), constantOf(this@replaceConstant.context, expression.type, rule.to!!, rule)), irElseBranch(expression)))
    }
}

internal fun MutatingTransformer.customRemoveCallRule(callee: IrSimpleFunction): CustomRule? =
    config.rules.firstOrNull { it.action == CustomAction.REMOVE_CALL && matchesCall(it, callee) && inScope(it) }

private fun MutatingTransformer.inScope(rule: CustomRule): Boolean {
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

private fun IrBuilderWithScope.constantOf(context: IrPluginContext, type: IrType, text: String, rule: CustomRule): IrExpression {
    val where = "kgene: mutant \"${rule.name}\""
    return when {
        text == "null" -> if (type.isMarkedNullable()) irNull(type) else error("$where: cannot use null for non-null ${type.classFqName}")
        text == "empty" || text.startsWith("empty") -> context.emptyCollection(type)?.second?.invoke(this)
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

private fun MutatingTransformer.resolveFunction(rule: CustomRule, arity: Int): IrSimpleFunctionSymbol {
    val fqName = FqName(rule.with!!)
    val referenced = context.findFunctions(CallableId(fqName.parent(), fqName.shortName())).map { it.owner }
    val candidates = (referenced + localFunctions[fqName.asString()].orEmpty()).distinct()
    return candidates.firstOrNull { it.parameters.size == arity }?.symbol ?: error(
        "kgene: mutant \"${rule.name}\": no function ${rule.with} taking $arity parameter(s). " +
            "Found: ${
                candidates.map { f -> f.parameters.joinToString(prefix = "${f.name}(", postfix = ")") { it.type.classFqName?.shortName()?.asString() ?: "?" } }
                    .ifEmpty { listOf("nothing") }
            }. " +
            "replaceCall passes every argument of the call in order, receivers first; wrapCall and wrapReturn pass the one value.",
    )
}
