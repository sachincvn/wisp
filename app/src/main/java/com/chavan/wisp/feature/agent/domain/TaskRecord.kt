package com.chavan.wisp.feature.agent.domain

import kotlinx.serialization.Serializable

enum class Outcome { DONE, FAILED, STOPPED }

@Serializable
data class TaskRecord(
    val id: Long,
    val goal: String,
    val outcome: Outcome,
    val message: String,
    val steps: Int,
    val tokens: Int,
    val costMicros: Long = 0,
    val durationMs: Long,
    val modelMs: Long = 0,
)

const val MAX_RECORDS = 100
