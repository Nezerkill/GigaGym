package ru.gigagym.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.gigagym.app.data.db.entity.ExerciseEntity
import ru.gigagym.app.data.model.Equipment
import ru.gigagym.app.data.model.MuscleGroup
import ru.gigagym.app.data.model.RirLevel
import ru.gigagym.app.data.seed.ExerciseSeed
import ru.gigagym.app.domain.model.ExercisePlan
import ru.gigagym.app.domain.model.SessionResult
import ru.gigagym.app.domain.model.WorkSet
import ru.gigagym.app.ui.library.filterExercises
import java.time.LocalDate

class BodyweightSupportTest {

    @Test
    fun `каталог открывает режим своего веса для подходящих упражнений и не ломает жимы и тяги`() {
        val supportedNames = ExerciseSeed.all
            .filter { BodyweightSupport.isSupported(it.name, it.equipment, it.isTimed) }
            .map { it.name }
            .toSet()

        // Значительно больше базовых 89 BODYWEIGHT-упражнений.
        val pureBodyweightCount = ExerciseSeed.all.count { it.equipment == Equipment.BODYWEIGHT }
        assertTrue(supportedNames.size >= pureBodyweightCount + 50)

        // Примеры упражнений, которые теперь можно выполнять со своим весом (0 кг).
        val mustSupport = listOf(
            "Болгарский присед",
            "Выпады с гантелями",
            "Гоблет-присед",
            "Ягодичный мостик",
            "Присед со штангой на плечах",
            "Подъём на носки стоя",
            "Подъём на носки с гантелями",
            "Зашагивания на платформу с гантелями",
            "Скручивания с отягощением",
            "Колесо для пресса",
            "Скручивания с резинкой",
            "Приседания с резинкой",
            "Бег на дорожке",
            "Гребной тренажёр",
            "Ходьба на улице",
            "Y-подъём лёжа на скамье",
            "Отжимания в тренажёре",
        )
        mustSupport.forEach { name ->
            assertTrue("Ожидалась поддержка своего веса для «$name»", name in supportedNames)
        }

        // Упражнения, которым внешний вес обязателен.
        val mustRequireWeight = listOf(
            "Жим лёжа со штангой",
            "Жим штанги с мостом",
            "Становая тяга",
            "Жим ногами",
            "Тяга верхнего блока к груди",
            "Сгибания рук с гантелями",
            "Прогулка фермера",
            "Переноска груза у груди",
            "Удержание блина",
            "Жим блина перед грудью",
        )
        mustRequireWeight.forEach { name ->
            assertFalse("Не должно быть режима своего веса для «$name»", name in supportedNames)
        }
    }

    @Test
    fun `фильтр базы по «Свой вес» находит и подходящие упражнения с гантелями и роликом`() {
        val list = listOf(
            entity(1, "Отжимания от пола", MuscleGroup.CHEST, Equipment.BODYWEIGHT),
            entity(2, "Болгарский присед", MuscleGroup.LEGS, Equipment.DUMBBELL),
            entity(3, "Колесо для пресса", MuscleGroup.CORE, Equipment.OTHER),
            entity(4, "Жим лёжа со штангой", MuscleGroup.CHEST, Equipment.BARBELL),
        )

        val filtered = filterExercises(
            exercises = list,
            query = "",
            muscle = null,
            equipment = Equipment.BODYWEIGHT,
            showArchived = false,
        )

        assertEquals(listOf(1L, 2L, 3L), filtered.map { it.id })
    }

    @Test
    fun `WeightSuggestionEngine корректно формулирует подсказки для истории со своим весом`() {
        val plan = ExercisePlan(
            exerciseId = 10,
            name = "Болгарский присед",
            repMin = 8,
            repMax = 12,
            stepKg = 2.0,
            plannedSets = 3,
        )

        val hold = WeightSuggestionEngine.suggest(
            plan = plan,
            history = listOf(
                SessionResult(1, LocalDate.parse("2026-12-01"), listOf(WorkSet(0.0, 10, RirLevel.CLOSE))),
            ),
        )
        assertEquals(SuggestionKind.HOLD, hold.kind)
        assertEquals(0.0, hold.weightKg!!, 0.001)
        assertTrue(hold.reason.contains("со своим весом"))
        assertTrue(hold.advice.contains("своим весом"))
        assertFalse(hold.reason.contains("0 кг"))

        val deloadOnBarbell = WeightSuggestionEngine.suggest(
            plan = plan,
            history = listOf(
                SessionResult(1, LocalDate.parse("2026-12-01"), listOf(WorkSet(0.0, 12, RirLevel.WITH_RESERVE))),
            ),
            deloadFactor = 0.75,
            minWeightKg = 20.0,
        )
        assertEquals(0.0, deloadOnBarbell.weightKg!!, 0.001)
        assertTrue(deloadOnBarbell.advice.contains("своим весом"))

        val decrease = WeightSuggestionEngine.suggest(
            plan = plan,
            history = listOf(
                SessionResult(2, LocalDate.parse("2026-12-04"), listOf(WorkSet(0.0, 6, RirLevel.FAILURE))),
                SessionResult(1, LocalDate.parse("2026-12-01"), listOf(WorkSet(0.0, 5, RirLevel.FAILURE))),
            ),
            minWeightKg = 20.0,
        )
        assertEquals(SuggestionKind.DECREASE, decrease.kind)
        assertEquals(0.0, decrease.weightKg!!, 0.001)
        assertFalse(decrease.advice.contains("0 кг"))
    }

    private fun entity(
        id: Long,
        name: String,
        muscle: MuscleGroup,
        equipment: Equipment,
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
    )
}
