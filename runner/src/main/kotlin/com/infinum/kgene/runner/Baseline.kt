package com.infinum.kgene.runner

import com.infinum.kgene.runtime.KgeneState
import org.junit.platform.engine.TestExecutionResult
import org.junit.platform.launcher.Launcher
import org.junit.platform.launcher.TestExecutionListener
import org.junit.platform.launcher.TestIdentifier
import org.junit.platform.launcher.TestPlan

internal class TestInfo(val uniqueId: String, val name: String, val millis: Long, val passed: Boolean, val coverage: Set<Int>)

internal class Baseline(val tests: List<TestInfo>) {
    val failing = tests.filterNot { it.passed }
    val coveringTests: Map<Int, List<TestInfo>> = buildMap<Int, MutableList<TestInfo>> {
        tests.filter { it.passed }.forEach { test -> test.coverage.forEach { id -> getOrPut(id) { mutableListOf() }.add(test) } }
    }.mapValues { (_, tests) -> tests.sortedBy { it.millis } }
}

internal class BaselineRecorder(private val plan: TestPlan) : TestExecutionListener {
    private val started = mutableMapOf<String, Long>()
    private val hitsByTest = mutableMapOf<String, MutableSet<Int>>()
    private val containerHits = mutableMapOf<String, MutableSet<Int>>()
    private val results = mutableMapOf<String, Pair<Long, Boolean>>()
    private val identifiers = mutableMapOf<String, TestIdentifier>()

    fun run(launcher: Launcher): Baseline {
        KgeneState.drainHits()
        KgeneState.recording = true
        launcher.execute(plan, this)
        KgeneState.recording = false
        return Baseline(
            results.map { (id, result) ->
                TestInfo(id, describe(identifiers.getValue(id)), result.first, result.second, hitsByTest[id].orEmpty())
            },
        )
    }

    private fun describe(test: TestIdentifier): String {
        val parent = test.parentId.flatMap { plan.getTestIdentifier(it).let { p -> java.util.Optional.of(p.displayName) } }.orElse("")
        return "$parent.${test.displayName}"
    }

    override fun executionStarted(identifier: TestIdentifier) {
        val leftover = KgeneState.drainHits()
        identifier.parentId.ifPresent { parent -> containerHits.getOrPut(parent) { mutableSetOf() }.addAll(leftover.toList()) }
        if (identifier.isTest) started[identifier.uniqueId] = System.nanoTime()
    }

    override fun executionFinished(identifier: TestIdentifier, result: TestExecutionResult) {
        val hits = KgeneState.drainHits()
        if (identifier.isTest) {
            identifiers[identifier.uniqueId] = identifier
            hitsByTest.getOrPut(identifier.uniqueId) { mutableSetOf() }.addAll(hits.toList())
            val millis = (System.nanoTime() - (started[identifier.uniqueId] ?: System.nanoTime())) / 1_000_000
            results[identifier.uniqueId] = millis to (result.status == TestExecutionResult.Status.SUCCESSFUL)
        } else {
            val shared = (containerHits.remove(identifier.uniqueId) ?: mutableSetOf()).apply { addAll(hits.toList()) }
            if (shared.isNotEmpty()) {
                plan.getDescendants(identifier).filter { it.isTest }.forEach { test ->
                    hitsByTest.getOrPut(test.uniqueId) { mutableSetOf() }.addAll(shared)
                }
            }
        }
    }
}
