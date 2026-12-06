package com.mikasa.ai.agents

/** Normalizes untrusted model output into a small, predictable plan. */
object AgentPlanValidator {
    const val MAX_STEPS = 6

    fun sanitize(input: List<AgentTaskPlan>): List<AgentTaskPlan> {
        val steps = input.take(MAX_STEPS).mapIndexedNotNull { index, item ->
            val agent = item.agent.trim().uppercase().takeIf { it == "MIKASA" || it == "EREN" }
                ?: if (index % 2 == 0) "EREN" else "MIKASA"
            if (item.title.isBlank() || item.instructions.isBlank()) null
            else item.copy(
                title = item.title.trim().take(100),
                instructions = item.instructions.trim().take(1200),
                agent = agent
            )
        }
        require(steps.isNotEmpty()) { "Mikasa task plan nahi bana payi. Dobara try kijiye." }
        return steps
    }
}
