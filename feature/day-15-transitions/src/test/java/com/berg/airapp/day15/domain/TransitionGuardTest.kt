package com.berg.airapp.day15.domain

import com.berg.airapp.day15.presentation.TaskState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The canonical topology. Guards 2-4 still live in the ViewModel and move here in этап 3. */
class TransitionGuardTest {

    @Test
    fun `the forward path is allowed`() {
        assertAllowed(TaskState.IDLE, TaskState.PLANNING)
        assertAllowed(TaskState.PLANNING, TaskState.EXECUTION)
        assertAllowed(TaskState.EXECUTION, TaskState.VALIDATION)
        assertAllowed(TaskState.VALIDATION, TaskState.DONE)
    }

    @Test
    fun `both rollbacks are allowed`() {
        assertAllowed(TaskState.VALIDATION, TaskState.EXECUTION)
        assertAllowed(TaskState.EXECUTION, TaskState.PLANNING)
    }

    @Test
    fun `skipping a phase is rejected`() {
        assertRejected(TaskState.PLANNING, TaskState.VALIDATION)
        assertRejected(TaskState.PLANNING, TaskState.DONE)
        assertRejected(TaskState.EXECUTION, TaskState.DONE)
    }

    @Test
    fun `a self-transition is rejected`() {
        assertRejected(TaskState.EXECUTION, TaskState.EXECUTION)
    }

    @Test
    fun `DONE is terminal`() {
        assertEquals(emptyList<TaskState>(), TransitionGuard.allowedFrom(TaskState.DONE))
        assertRejected(TaskState.DONE, TaskState.EXECUTION)
    }

    @Test
    fun `a rejection explains what was allowed instead`() {
        val result = TransitionGuard.validate(TaskState.PLANNING, TaskState.DONE)
        val reason = (result as TransitionResult.Rejected).reason
        assertTrue("must name the attempted transition", reason.contains("PLANNING → DONE"))
        assertTrue("must name the legal alternative", reason.contains("EXECUTION"))
    }

    @Test
    fun `rollbacks are recognised as such`() {
        assertTrue(TransitionGuard.isRollback(TaskState.VALIDATION, TaskState.EXECUTION))
        assertTrue(TransitionGuard.isRollback(TaskState.EXECUTION, TaskState.PLANNING))
        assertEquals(false, TransitionGuard.isRollback(TaskState.PLANNING, TaskState.EXECUTION))
    }

    private fun assertAllowed(from: TaskState, to: TaskState) =
        assertTrue("$from → $to must be allowed", TransitionGuard.validate(from, to) is TransitionResult.Allowed)

    private fun assertRejected(from: TaskState, to: TaskState) =
        assertTrue("$from → $to must be rejected", TransitionGuard.validate(from, to) is TransitionResult.Rejected)
}
