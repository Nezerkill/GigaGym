package ru.gigagym.app.ui.library

import org.junit.Assert.assertEquals
import org.junit.Test
import ru.gigagym.app.data.db.entity.ExerciseEntity
import ru.gigagym.app.data.model.Equipment
import ru.gigagym.app.data.model.MuscleGroup

class LibraryFilterTest {

    private fun exercise(
        id: Long,
        name: String,
        muscle: MuscleGroup = MuscleGroup.CHEST,
        equipment: Equipment = Equipment.BARBELL,
        archived: Boolean = false,
    ) = ExerciseEntity(
        id = id,
        name = name,
        muscleGroup = muscle,
        equipment = equipment,
        weightStepKg = 2.5,
        repMin = 8,
        repMax = 12,
        restSeconds = 90,
        instructions = "",
        isArchived = archived,
    )

    private val all = listOf(
        exercise(1, "Жим лёжа"),
        exercise(2, "Тяга блока", muscle = MuscleGroup.BACK, equipment = Equipment.CABLE),
        exercise(3, "Старое упражнение", archived = true),
    )

    @Test
    fun `скрытые упражнения не показываются в обычной базе`() {
        val result = filterExercises(all, query = "", muscle = null, equipment = null, showArchived = false)
        assertEquals(listOf(1L, 2L), result.map { it.id })
    }

    @Test
    fun `режим скрытых показывает только архивные`() {
        val result = filterExercises(all, query = "", muscle = null, equipment = null, showArchived = true)
        assertEquals(listOf(3L), result.map { it.id })
    }

    @Test
    fun `поиск и фильтры работают в обоих режимах`() {
        val visible = filterExercises(
            all,
            query = "жим",
            muscle = MuscleGroup.CHEST,
            equipment = Equipment.BARBELL,
            showArchived = false,
        )
        assertEquals(listOf(1L), visible.map { it.id })

        val hidden = filterExercises(
            all,
            query = "старое",
            muscle = null,
            equipment = null,
            showArchived = true,
        )
        assertEquals(listOf(3L), hidden.map { it.id })

        val hiddenMiss = filterExercises(
            all,
            query = "жим",
            muscle = null,
            equipment = null,
            showArchived = true,
        )
        assertEquals(emptyList<Long>(), hiddenMiss.map { it.id })
    }
}
