package com.berg.airapp.day15.domain

/**
 * The task's lifecycle.
 *
 * Lives in `domain` because the state machine is keyed on it: [TransitionGuard] used to declare
 * `Map<TaskState, List<TaskState>>` while importing the enum from `presentation`, so the layer
 * that owns the rules depended on the layer that renders them.
 *
 * Declaration order is load-bearing for the UI breadcrumb, which compares ordinals to decide
 * which phases are already behind — keep it in flow order.
 */
enum class TaskState { IDLE, PLANNING, EXECUTION, VALIDATION, DONE }
