package com.infinum.kgene.compiler

import org.jetbrains.kotlin.ir.IrElement
import org.jetbrains.kotlin.ir.declarations.IrDeclarationParent
import org.jetbrains.kotlin.ir.declarations.IrFunction
import org.jetbrains.kotlin.ir.declarations.IrSimpleFunction
import org.jetbrains.kotlin.ir.expressions.IrCall
import org.jetbrains.kotlin.ir.expressions.IrCallableReference
import org.jetbrains.kotlin.ir.expressions.IrExpression
import org.jetbrains.kotlin.ir.expressions.IrFunctionExpression
import org.jetbrains.kotlin.ir.expressions.IrReturn
import org.jetbrains.kotlin.ir.expressions.IrReturnableBlock
import org.jetbrains.kotlin.ir.expressions.IrRichFunctionReference
import org.jetbrains.kotlin.ir.symbols.IrReturnTargetSymbol
import org.jetbrains.kotlin.ir.util.deepCopyWithSymbols
import org.jetbrains.kotlin.ir.visitors.IrVisitorVoid
import org.jetbrains.kotlin.ir.visitors.acceptChildrenVoid
import org.jetbrains.kotlin.ir.visitors.acceptVoid

internal const val COPIED_NODES_LIMIT = 4000

internal fun inlinedArguments(call: IrCall): Set<Int> {
    val callee = call.symbol.owner
    if (!callee.isInline) return emptySet()
    return callee.parameters.indices.filterTo(mutableSetOf()) { index ->
        !callee.parameters[index].isNoinline && call.arguments[index].isInlinableFunction()
    }
}

private fun IrExpression?.isInlinableFunction() =
    this is IrFunctionExpression || this is IrCallableReference<*> || this is IrRichFunctionReference

internal fun keepsInlining(replacement: Replacement, call: IrCall, inlined: Set<Int>): Boolean {
    val target = replacement.target?.owner ?: return true
    val inlinesAll = target.isInline && inlined.all { index -> target.parameters.getOrNull(index)?.isNoinline == false }
    return inlinesAll || inlined.none { index -> call.arguments[index]!!.needsInlining() }
}

internal fun copiedNodes(call: IrCall, inlined: Set<Int>, copies: Int): Int =
    inlined.sumOf { index -> call.arguments[index]!!.nodeCount() } * copies

internal fun IrExpression.copyInlined(fallbackParent: IrDeclarationParent): IrExpression {
    val parent = when (this) {
        is IrFunctionExpression -> function.parent
        is IrRichFunctionReference -> invokeFunction.parent
        else -> fallbackParent
    }
    return deepCopyWithSymbols(parent).apply { acceptVoid(OwnAttributes) }
}

private object OwnAttributes : IrVisitorVoid() {
    override fun visitElement(element: IrElement) {
        element.attributeOwnerId = element
        element.acceptChildrenVoid(this)
    }
}

private fun IrElement.nodeCount(): Int {
    var count = 0
    acceptVoid(object : IrVisitorVoid() {
        override fun visitElement(element: IrElement) {
            count++
            element.acceptChildrenVoid(this)
        }
    })
    return count
}

private fun IrExpression.needsInlining(): Boolean {
    if (this !is IrFunctionExpression) return false
    val declared = mutableSetOf<IrReturnTargetSymbol>()
    acceptVoid(object : IrVisitorVoid() {
        override fun visitElement(element: IrElement) {
            when (element) {
                is IrFunction -> declared += element.symbol
                is IrReturnableBlock -> declared += element.symbol
            }
            element.acceptChildrenVoid(this)
        }
    })
    var needs = false
    val suspending = ArrayDeque<Boolean>()
    acceptVoid(object : IrVisitorVoid() {
        override fun visitElement(element: IrElement) {
            if (element is IrFunction) suspending.addLast((element as? IrSimpleFunction)?.isSuspend == true)
            if (element is IrReturn && element.returnTargetSymbol !in declared) needs = true
            if (element is IrCall && element.symbol.owner.isSuspend && suspending.none { it }) needs = true
            element.acceptChildrenVoid(this)
            if (element is IrFunction) suspending.removeLast()
        }
    })
    return needs
}
