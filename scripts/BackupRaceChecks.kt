package com.nuvio.app.features.player

import kotlinx.coroutines.*

fun main() = runBlocking {
    var active = 0
    var peak = 0
    val started = mutableListOf<String>()
    val backups = listOf("slow", "bad", "unknown", "good")
    val race = raceBackups(backups, emptySet()) { source ->
        started += source
        active++
        peak = maxOf(peak, active)
        try {
            when (source) {
                "slow" -> awaitCancellation()
                "bad" -> { delay(20); "HTTP 404" }
                "unknown" -> { delay(30); "English unconfirmed" }
                else -> { delay(50); "yes" }
            }
        } finally { active-- }
    }
    check(peak == 3 && active == 0 && started.size == 4)
    check(race.winner == "good" && race.failures.keys == setOf("bad", "unknown"))
    val left = backups.filter { it != race.winner && it !in race.failures.keys }
    check(left == listOf("slow"))
    check(raceBackups(left, emptySet()) { delay(3500); "yes" }.winner == "slow")
    check(raceBackups(backups, setOf("good")) { if (it == "good") "yes" else "failed" }.winner == "good")
    val thrown = raceBackups(listOf("throws", "good"), emptySet()) {
        if (it == "throws") error("provider error")
        delay(20)
        "yes"
    }
    check(thrown.winner == "good" && thrown.failures.keys == setOf("throws"))
    val failed = raceBackups(backups, emptySet()) { "Timed out" }
    check(failed.winner == null && failed.failures.size == 4)
    check(raceBackups(emptyList(), emptySet()) { error("empty") }.winner == null)
    val waiting = launch {
        raceBackups(backups, emptySet()) {
            active++
            try { awaitCancellation() } finally { active-- }
        }
    }
    delay(50)
    check(active == 3)
    waiting.cancelAndJoin()
    check(active == 0)
    println("PASS: concurrency cap, first winner, cancellation, retry, slow response, verified, exhausted and empty queues")
}
