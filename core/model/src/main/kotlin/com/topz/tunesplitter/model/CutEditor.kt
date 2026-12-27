package com.topz.tunesplitter.model

const val MIN_GAP_US = 100_000L

/** Cuts plus undo history. [manual] is true once the user has changed the automatic result. */
class CutEditor(private val durationUs: Long, detected: List<Boundary>) {
    private data class Step(val cuts: List<Boundary>, val manual: Boolean)

    private var present = Step(detected, false)
    private val past = ArrayDeque<Step>()
    private val future = ArrayDeque<Step>()

    val cuts get() = present.cuts
    val manual get() = present.manual
    val canUndo get() = past.isNotEmpty()
    val canRedo get() = future.isNotEmpty()

    /** Takes new automatic results; ignored while manual edits are active. */
    fun detected(boundaries: List<Boundary>) {
        if (manual) return
        present = Step(boundaries, false)
        past.clear()
        future.clear()
    }

    fun reset(boundaries: List<Boundary>) = commit(Step(boundaries, false))

    fun add(positionUs: Long): Boolean {
        if (positionUs < MIN_GAP_US || positionUs > durationUs - MIN_GAP_US) return false
        if (cuts.any { kotlin.math.abs(it.positionUs - positionUs) < MIN_GAP_US }) return false
        commit(Step((cuts + Boundary(positionUs, 0)).sortedBy { it.positionUs }, true))
        return true
    }

    fun remove(index: Int) {
        if (index !in cuts.indices) return
        commit(Step(cuts.filterIndexed { i, _ -> i != index }, true))
    }

    /** Moves a cut without letting it cross its neighbors. */
    fun move(index: Int, deltaUs: Long) {
        if (index !in cuts.indices) return
        val low = (cuts.getOrNull(index - 1)?.positionUs ?: 0L) + MIN_GAP_US
        val high = (cuts.getOrNull(index + 1)?.positionUs ?: durationUs) - MIN_GAP_US
        if (low > high) return
        val target = (cuts[index].positionUs + deltaUs).coerceIn(low, high)
        if (target == cuts[index].positionUs) return
        commit(Step(cuts.toMutableList().also { it[index] = Boundary(target, 0) }, true))
    }

    fun undo() {
        val step = past.removeLastOrNull() ?: return
        future.addLast(present)
        present = step
    }

    fun redo() {
        val step = future.removeLastOrNull() ?: return
        past.addLast(present)
        present = step
    }

    private fun commit(step: Step) {
        past.addLast(present)
        present = step
        future.clear()
    }
}
