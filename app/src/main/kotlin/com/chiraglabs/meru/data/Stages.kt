package com.chiraglabs.meru.data

import androidx.room.Entity
import androidx.room.PrimaryKey

// ── Stages (Room v21) ────────────────────────────────────────────────────
// The Board's "Your stages" columns. tasks.stage holds a stage id. The four
// seeded ids are the old TaskStage ordinals, so every stage written before v21
// still points at its column: Next = 0, Doing = 1, Waiting = 2, Done = 3.
// Done is always the last column and Next is where a reopened task goes, so
// neither can be deleted; both can be renamed.

/** A Board column you name. [id] is chosen by the app, never generated. */
@Entity(tableName = "stages")
data class StageEntity(
    @PrimaryKey val id: Long,
    val name: String,
    /**
     * Stored but no longer drawn: tasks have no hue (Foundations), so a
     * column's dot comes from [Stages.dot]. Kept for backups and old rows.
     */
    val colorKey: String,
    val sortOrder: Int,
)

const val STAGE_NEXT: Long = 0L
const val STAGE_DONE: Long = 3L

/** What every install starts with, and what the v21 migration seeds. */
val DEFAULT_STAGES: List<StageEntity> = listOf(
    StageEntity(id = STAGE_NEXT, name = "Next", colorKey = "ink3", sortOrder = 0),
    StageEntity(id = 1L, name = "Doing", colorKey = "ink2", sortOrder = 1),
    StageEntity(id = 2L, name = "Waiting", colorKey = "ink2", sortOrder = 2),
    StageEntity(id = STAGE_DONE, name = "Done", colorKey = "ink", sortOrder = 3),
)

object Stages {
    /** Board order: by [StageEntity.sortOrder], Done always last. */
    fun ordered(stages: List<StageEntity>): List<StageEntity> {
        val list = stages.ifEmpty { DEFAULT_STAGES }
        val (done, rest) = list.partition { it.id == STAGE_DONE }
        return rest.sortedWith(compareBy({ it.sortOrder }, { it.id })) + done.ifEmpty { listOf(DEFAULT_STAGES.last()) }
    }

    /** The column a task sits in: its stage, Next when that stage is gone, Done when done. */
    fun of(task: TaskEntity, stages: List<StageEntity>): Long = when {
        task.done -> STAGE_DONE
        task.stage == STAGE_DONE.toInt() -> STAGE_NEXT
        stages.any { it.id == task.stage.toLong() } -> task.stage.toLong()
        else -> STAGE_NEXT
    }

    /** A column's dot: ink for Done, the ring grey for Next, Ink 2 between. */
    fun dot(stage: StageEntity): String = when (stage.id) {
        STAGE_DONE -> "ink"
        STAGE_NEXT -> "ink3"
        else -> "ink2"
    }

    fun deletable(stage: StageEntity): Boolean = stage.id != STAGE_NEXT && stage.id != STAGE_DONE

    /** A fresh stage named [name], placed just before Done. */
    fun newStage(name: String, stages: List<StageEntity>): StageEntity {
        val list = stages.ifEmpty { DEFAULT_STAGES }
        val id = (list.maxOf { it.id } + 1).coerceAtLeast(4L)
        val order = (list.filter { it.id != STAGE_DONE }.maxOfOrNull { it.sortOrder } ?: 0) + 1
        return StageEntity(id = id, name = name.trim(), colorKey = "ink2", sortOrder = order)
    }

    /**
     * [stage] moved one place earlier (-1) or later (+1) among the columns
     * before Done. Returns every stage with its new sortOrder.
     */
    fun moved(stage: StageEntity, by: Int, stages: List<StageEntity>): List<StageEntity> {
        val open = ordered(stages).filter { it.id != STAGE_DONE }.toMutableList()
        val i = open.indexOfFirst { it.id == stage.id }
        val j = i + by
        if (i < 0 || j !in open.indices) return stages
        open.add(j, open.removeAt(i))
        val done = stages.filter { it.id == STAGE_DONE }
        return open.mapIndexed { n, s -> s.copy(sortOrder = n) } + done.map { it.copy(sortOrder = open.size) }
    }
}
