package com.gpsalarm.app.ringing

import kotlin.random.Random
import kotlinx.coroutines.flow.MutableStateFlow

enum class Phase {
    IDLE,
    CHECKING,
    RINGING,
    QR_WAIT,
    TASK,
    LEAVING,
    WATCH,
}

data class Problem(val text: String, val answer: Int)

data class RingingUiState(
    val phase: Phase = Phase.IDLE,
    val alarmId: Long = -1,
    val label: String = "",
    val needQr: Boolean = false,
    val needLeave: Boolean = false,
    val canLeave: Boolean = false,
    val deadline: Long = 0,
    val watchUntil: Long = 0,
    val stillSec: Int = 0,
    val problems: List<Problem> = emptyList(),
    val solved: Int = 0,
    val dayOffTask: Boolean = false,
    val message: String = "",
    val test: Boolean = false,
    val env: String = "",
    val outputNote: String = "",
)

object RingingStore {
    val state = MutableStateFlow(RingingUiState())

    fun makeProblems(n: Int, hard: Boolean = false): List<Problem> = List(n.coerceIn(1, 40)) { makeProblem(hard) }

    fun makeProblem(hard: Boolean = false): Problem = if (hard) hardProblem() else easyProblem()

    private fun hardProblem(): Problem = when (Random.nextInt(3)) {
        0 -> {
            val a = Random.nextInt(120, 900); val b = Random.nextInt(120, 900)
            Problem("$a + $b", a + b)
        }
        1 -> {
            val a = Random.nextInt(400, 1000); val b = Random.nextInt(120, a - 50)
            Problem("$a − $b", a - b)
        }
        else -> {
            val a = Random.nextInt(6, 10); val b = Random.nextInt(23, 90); val c = Random.nextInt(12, 90)
            Problem("$a × $b + $c", a * b + c)
        }
    }

    private fun easyProblem(): Problem = when (Random.nextInt(3)) {
        0 -> {
            val a = Random.nextInt(12, 90); val b = Random.nextInt(12, 90)
            Problem("$a + $b", a + b)
        }
        1 -> {
            val a = Random.nextInt(40, 100); val b = Random.nextInt(11, a - 5)
            Problem("$a − $b", a - b)
        }
        else -> {
            val a = Random.nextInt(3, 10); val b = Random.nextInt(12, 40)
            Problem("$a × $b", a * b)
        }
    }
}
