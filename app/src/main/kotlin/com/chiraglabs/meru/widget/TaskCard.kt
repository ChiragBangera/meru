package com.chiraglabs.meru.widget

import com.chiraglabs.meru.data.TaskEntity
import com.chiraglabs.meru.data.decodeChecklist

/** One checklist item as the task widget draws it; [index] is its place in the task's own list. */
data class TaskCardItem(val index: Int, val title: String, val done: Boolean)

/**
 * What a task widget shows (widgets canvas, board 4): one task and its
 * checklist, what's left first and the ticked ones under it, struck through,
 * until "Clear N done". Pure, so it's JVM-tested (TaskCardTest).
 */
data class TaskCard(
    val taskId: Long,
    val title: String,
    val neverEnds: Boolean,
    /** The task itself is done: a Gone task's widget has nothing left to show. */
    val done: Boolean,
    /** In the order drawn. */
    val items: List<TaskCardItem>,
    /** A task with no checklist shows itself as its one row: "Today, 9:00 am". */
    val due: String,
    val dark: Boolean,
) {
    val left: Int get() = items.count { !it.done }
    val ticked: Int get() = items.count { it.done }

    /** "4 LEFT" · "ALL DONE" · "DONE"; nothing over a task with no list. */
    val stamp: String get() = when {
        done && !neverEnds -> "DONE"
        items.isEmpty() -> ""
        left > 0 -> "$left LEFT"
        else -> "ALL DONE"
    }

    /** Every item ticked on a list that never ends: "Nothing left · Shopping stays here for next time". */
    val nothingLeft: Boolean get() = neverEnds && items.isNotEmpty() && left == 0

    /** [index] ticked or unticked where it is: the list sorts itself a beat later ([sorted]). */
    fun toggled(index: Int): TaskCard =
        copy(items = items.map { if (it.index == index) it.copy(done = !it.done) else it })

    /** "Clear N done": only what's left stays. */
    fun cleared(): TaskCard = copy(items = items.filterNot { it.done })

    /** What's left first, the ticked under it, each in the list's own order. */
    fun sorted(): TaskCard = copy(items = items.filterNot { it.done } + items.filter { it.done })

    companion object {
        fun of(task: TaskEntity, due: String, dark: Boolean): TaskCard = TaskCard(
            taskId = task.id,
            title = task.title,
            neverEnds = task.neverEnds,
            done = task.done,
            items = decodeChecklist(task.checklistJson).mapIndexed { i, it -> TaskCardItem(i, it.title, it.done) },
            due = due,
            dark = dark,
        ).sorted()
    }
}
