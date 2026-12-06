package com.mikasa.ai.agents

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class AgentPlanValidatorTest {
    @Test
    fun `sanitizer bounds plan and normalizes role and text`() {
        val plan = (0..8).map { index ->
            AgentTaskPlan(
                title = "  Step $index  ",
                instructions = "  Do task $index  ",
                agent = if (index == 0) "unknown" else " eren "
            )
        }

        val result = AgentPlanValidator.sanitize(plan)

        assertEquals(AgentPlanValidator.MAX_STEPS, result.size)
        assertEquals("Step 0", result.first().title)
        assertEquals("EREN", result.first().agent)
        assertEquals("EREN", result[1].agent)
    }

    @Test
    fun `sanitizer discards incomplete steps`() {
        val result = AgentPlanValidator.sanitize(
            listOf(
                AgentTaskPlan(title = "", instructions = "missing title"),
                AgentTaskPlan(title = "Useful", instructions = "Keep this")
            )
        )

        assertEquals(1, result.size)
        assertEquals("Useful", result.single().title)
    }

    @Test
    fun `sanitizer rejects a plan without usable steps`() {
        assertThrows(IllegalArgumentException::class.java) {
            AgentPlanValidator.sanitize(listOf(AgentTaskPlan(title = "", instructions = "")))
        }
    }
}
