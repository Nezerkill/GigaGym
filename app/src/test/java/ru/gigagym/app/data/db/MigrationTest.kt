package ru.gigagym.app.data.db

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.sql.Connection
import java.sql.DriverManager

/**
 * Миграция проверяется на настоящем SQLite: берём схему версии 1 из exported JSON,
 * наполняем её данными, прогоняем тот же SQL, что и в приложении, и сверяем
 * результат со схемой версии 2, которую ожидает Room.
 */
class MigrationTest {

    private lateinit var db: Connection
    private val json = Json { ignoreUnknownKeys = true }

    private data class Column(
        val name: String,
        val affinity: String,
        val notNull: Boolean,
        val defaultValue: String?,
    )

    @Before
    fun open() {
        db = DriverManager.getConnection("jdbc:sqlite::memory:")
        exec("PRAGMA foreign_keys=ON")
    }

    @After
    fun close() {
        db.close()
    }

    @Test
    fun `миграция 1 в 2 сохраняет строки и добивает снимок плана`() {
        createSchema(schema(1))
        insertV1Data()
        MigrationSql.V1_TO_V2.forEach(::exec)

        assertEquals(2, count("exercises"))
        assertEquals("Становая тяга", text("SELECT name FROM exercises WHERE id = 1"))
        assertEquals(6, count("set_logs"))
        assertEquals(1, count("sessions"))
        assertEquals(1, count("body_weights"))

        assertEquals(2, count("session_exercises"))
        assertEquals("2", text("SELECT plannedSets FROM session_exercises WHERE exerciseId = 1"))
        assertEquals("3", text("SELECT plannedSets FROM session_exercises WHERE exerciseId = 2"))
        assertEquals("0", text("SELECT sortOrder FROM session_exercises WHERE exerciseId = 1"))
        assertEquals("1", text("SELECT sortOrder FROM session_exercises WHERE exerciseId = 2"))
        assertEquals("45", text("SELECT sessionId FROM session_exercises WHERE exerciseId = 2"))

        assertNull(text("SELECT sessionExerciseId FROM set_logs WHERE id = 1"))
        assertEquals("", text("SELECT note FROM set_logs WHERE id = 1"))
    }

    @Test
    fun `после миграции схема совпадает с ожиданиями Room`() {
        createSchema(schema(1))
        insertV1Data()
        MigrationSql.V1_TO_V2.forEach(::exec)
        assertSchemaMatches(schema(2))
    }

    @Test
    fun `новая база версии 2 создаётся из схемы как есть`() {
        createSchema(schema(2))
        assertSchemaMatches(schema(2))
        assertEquals(0, count("session_exercises"))
    }

    @Test
    fun `миграция 2 в 3 создаёт таблицу меток боли`() {
        createSchema(schema(2))
        insertV2Exercise()
        MigrationSql.V2_TO_V3.forEach(::exec)

        exec(
            "INSERT INTO pain_marks (exerciseId, epochDay, zone, createdAt) " +
                "VALUES (1, 20390, 'KNEE', 0)",
        )
        assertEquals(1, count("pain_marks"))

        val duplicate = runCatching {
            exec(
                "INSERT INTO pain_marks (exerciseId, epochDay, zone, createdAt) " +
                    "VALUES (1, 20390, 'KNEE', 0)",
            )
        }
        assertTrue("Повторная метка должна нарушать уникальный индекс", duplicate.isFailure)

        assertSchemaMatches(schema(3))
    }

    @Test
    fun `новая база версии 3 создаётся из схемы как есть`() {
        createSchema(schema(3))
        assertSchemaMatches(schema(3))
        assertEquals(0, count("pain_marks"))
    }

    @Test
    fun `миграция 3 в 4 сохраняет данные и создаёт таблицы целей`() {
        createSchema(schema(3))
        insertV2Exercise()
        exec(
            """
            INSERT INTO exercises
                (id, name, muscleGroup, equipment, weightStepKg, repMin, repMax, restSeconds,
                 instructions, isCustom, isTimed, isArchived, createdAt)
            VALUES (2, 'Подтягивания', 'BACK', 'BODYWEIGHT', 1, 1, 10, 60, '', 0, 0, 0, 0)
            """.trimIndent(),
        )
        exec(
            """
            INSERT INTO exercises
                (id, name, muscleGroup, equipment, weightStepKg, repMin, repMax, restSeconds,
                 instructions, isCustom, isTimed, isArchived, createdAt)
            VALUES
                (3, 'Прогулка фермера', 'CORE', 'DUMBBELL', 2, 30, 40, 90, '', 0, 1, 0, 0),
                (4, 'Переноска груза у груди', 'CORE', 'DUMBBELL', 2, 30, 40, 90, '', 0, 1, 0, 0)
            """.trimIndent(),
        )
        exec("UPDATE exercises SET isTimed = 1 WHERE id = 1")
        exec(
            """
            INSERT INTO sessions (id, startedAt, finishedAt, title, note, feeling)
            VALUES (1, 1000, 2000, 'Тест', '', '')
            """.trimIndent(),
        )
        exec(
            """
            INSERT INTO set_logs
                (id, sessionId, exerciseId, setNumber, weightKg, reps, isWarmup, isCompleted, loggedAt, note)
            VALUES (2, 1, 2, 1, 0, 8, 0, 1, 1500, '')
            """.trimIndent(),
        )
        exec(
            """
            INSERT INTO set_logs
                (id, sessionId, exerciseId, setNumber, weightKg, reps, isWarmup, isCompleted, loggedAt, note)
            VALUES (1, 1, 1, 1, 20, 45, 0, 1, 1500, '')
            """.trimIndent(),
        )

        migrationV3ToV4().forEach(::exec)

        assertEquals(4, count("exercises"))
        assertEquals("45", text("SELECT reps FROM set_logs WHERE id = 1"))
        assertEquals("45", text("SELECT durationSeconds FROM set_logs WHERE id = 1"))
        assertNull(text("SELECT distanceMeters FROM set_logs WHERE id = 1"))
        assertNull(text("SELECT durationSeconds FROM set_logs WHERE id = 2"))
        assertEquals("8", text("SELECT reps FROM set_logs WHERE id = 2"))
        assertEquals("0", text("SELECT distanceCapable FROM exercises WHERE id = 1"))
        assertEquals("1", text("SELECT distanceCapable FROM exercises WHERE id = 3"))
        assertEquals("1", text("SELECT distanceCapable FROM exercises WHERE id = 4"))
        listOf("goals", "goal_criteria", "body_measurements", "goal_tests", "goal_status_history")
            .forEach { table ->
                assertEquals("Таблица $table должна быть пустой", 0, count(table))
            }
        assertSchemaMatches(schema(4))
    }

    @Test
    fun `миграция 4 в 5 добавляет тип кардио`() {
        createSchema(schema(4))
        exec(
            """
            INSERT INTO cardio_logs (id, epochDay, distanceKm, durationSec, avgPulse, note)
            VALUES (1, 100, 5.5, 1800, 140, 'утро')
            """.trimIndent(),
        )

        MigrationSql.V4_TO_V5.forEach(::exec)

        assertEquals("RUN", text("SELECT type FROM cardio_logs WHERE id = 1"))
        assertEquals("5.5", text("SELECT distanceKm FROM cardio_logs WHERE id = 1"))
        assertEquals("1800", text("SELECT durationSec FROM cardio_logs WHERE id = 1"))
        assertSchemaMatches(schema(5))
    }

    @Test
    fun `миграция 5 в 6 добавляет схему прогрессии`() {
        createSchema(schema(5))
        exec(
            """
            INSERT INTO exercises
                (id, name, muscleGroup, equipment, weightStepKg, repMin, repMax, restSeconds,
                 instructions, machinePhotoPath, techniquePhotoPath, isCustom, barWeightKg,
                 isTimed, isArchived, createdAt, distanceCapable)
            VALUES
                (1, 'Присед', 'LEGS', 'BARBELL', 1.25, 5, 8, 150, 'Садись', NULL, NULL,
                 0, NULL, 0, 0, 0, 0)
            """.trimIndent(),
        )

        MigrationSql.V5_TO_V6.forEach(::exec)

        assertEquals("DOUBLE", text("SELECT progression FROM exercises WHERE id = 1"))
        assertSchemaMatches(schema(6))
    }

    @Test
    fun `миграция 6 в 7 создаёт таблицу питания с дефолтами`() {
        createSchema(schema(6))

        MigrationSql.V6_TO_V7.forEach(::exec)

        exec(
            """
            INSERT INTO nutrition_entries (epochDay, name, grams, kcal, proteinG, fatG, carbsG, createdAt)
            VALUES (20000, 'Овсянка', 250.0, 180, 6.0, 3.0, 32.0, 1000)
            """.trimIndent(),
        )
        assertEquals(1, count("nutrition_entries"))
        assertEquals("SNACK", text("SELECT meal FROM nutrition_entries WHERE name = 'Овсянка'"))
        assertSchemaMatches(schema(7))
    }

    @Test
    fun `миграция 7 в 8 добавляет программы, кэш продуктов и фото прогресса`() {
        createSchema(schema(7))
        exec(
            """
            INSERT INTO workout_templates (id, name, dayOfWeek, sortOrder, isArchived)
            VALUES (1, 'Ноги', 1, 0, 0)
            """.trimIndent(),
        )

        MigrationSql.V7_TO_V8.forEach(::exec)

        assertEquals("1", text("SELECT programId FROM workout_templates WHERE id = 1"))
        assertEquals(1, count("training_programs"))
        assertEquals("1", text("SELECT isActive FROM training_programs WHERE id = 1"))

        exec(
            """
            INSERT INTO food_products (barcode, name, kcalPer100g, proteinPer100g, fatPer100g, carbsPer100g)
            VALUES ('4607004891234', 'Творог', 121, 18.0, 5.0, 3.0)
            """.trimIndent(),
        )
        assertEquals(1, count("food_products"))
        val dupBarcode = runCatching {
            exec(
                """
                INSERT INTO food_products (barcode, name, kcalPer100g, proteinPer100g, fatPer100g, carbsPer100g)
                VALUES ('4607004891234', 'Дубль', 100, 10.0, 1.0, 1.0)
                """.trimIndent(),
            )
        }
        assertTrue("Повторный штрихкод должен нарушать уникальный индекс", dupBarcode.isFailure)

        exec(
            """
            INSERT INTO progress_photos (epochDay, photoPath)
            VALUES (20100, '/tmp/p1.jpg')
            """.trimIndent(),
        )
        assertEquals("FRONT", text("SELECT pose FROM progress_photos WHERE epochDay = 20100"))
        assertSchemaMatches(schema(8))
    }

    @Test
    fun `миграция 8 в 9 создаёт таблицы воды и шаблонов блюд`() {
        createSchema(schema(8))

        MigrationSql.V8_TO_V9.forEach(::exec)

        exec(
            """
            INSERT INTO water_logs (epochDay, ml, createdAt)
            VALUES (20200, 250, 1000)
            """.trimIndent(),
        )
        assertEquals(1, count("water_logs"))
        assertEquals("250", text("SELECT ml FROM water_logs WHERE epochDay = 20200"))

        exec(
            """
            INSERT INTO meal_templates (name, itemsJson, createdAt)
            VALUES ('Завтрак', '[]', 1000)
            """.trimIndent(),
        )
        assertEquals(1, count("meal_templates"))
        assertEquals("Завтрак", text("SELECT name FROM meal_templates"))
        assertSchemaMatches(schema(9))
    }

    @Test
    fun `сквозная миграция 1 в 9 сохраняет данные и совпадает со схемой`() {
        createSchema(schema(1))
        insertV1Data()

        MigrationSql.V1_TO_V2.forEach(::exec)
        MigrationSql.V2_TO_V3.forEach(::exec)
        MigrationSql.V3_TO_V4.forEach(::exec)
        MigrationSql.V4_TO_V5.forEach(::exec)
        MigrationSql.V5_TO_V6.forEach(::exec)
        MigrationSql.V6_TO_V7.forEach(::exec)
        MigrationSql.V7_TO_V8.forEach(::exec)
        MigrationSql.V8_TO_V9.forEach(::exec)

        assertEquals(2, count("exercises"))
        assertEquals(1, count("sessions"))
        assertEquals(6, count("set_logs"))
        assertEquals("DOUBLE", text("SELECT progression FROM exercises WHERE id = 1"))
        assertEquals(0, count("nutrition_entries"))
        assertEquals(1, count("training_programs"))
        assertEquals(0, count("food_products"))
        assertEquals(0, count("progress_photos"))
        assertEquals(0, count("water_logs"))
        assertEquals(0, count("meal_templates"))
        assertSchemaMatches(schema(9))
    }

    private fun migrationV3ToV4(): List<String> = MigrationSql.V3_TO_V4

    // ------------------------------------------------------------------ данные

    private fun insertV2Exercise() {
        exec(
            """
            INSERT INTO exercises
                (id, name, muscleGroup, equipment, weightStepKg, repMin, repMax, restSeconds,
                 instructions, machinePhotoPath, techniquePhotoPath, isCustom, barWeightKg,
                 isTimed, isArchived, createdAt)
            VALUES
                (1, 'Присед', 'LEGS', 'BARBELL', 1.25, 5, 8, 150, 'Садись', NULL, NULL,
                 0, NULL, 0, 0, 0)
            """.trimIndent(),
        )
    }

    private fun insertV1Data() {
        db.createStatement().use { statement ->
            statement.execute(
                """
                INSERT INTO exercises
                    (id, name, muscleGroup, equipment, weightStepKg, repMin, repMax, restSeconds,
                     instructions, machinePhotoPath, techniquePhotoPath, isCustom)
                VALUES
                    (1, 'Становая тяга', 'LEGS', 'BARBELL', 1.25, 5, 5, 150, 'Тяни', NULL, NULL, 0),
                    (2, 'Жим ногами', 'LEGS', 'MACHINE', 2.5, 10, 12, 150, 'Жми', NULL, NULL, 0)
                """.trimIndent(),
            )
            statement.execute(
                """
                INSERT INTO workout_templates (id, name, dayOfWeek, sortOrder)
                VALUES (1, 'Ноги + жимы', 2, 0)
                """.trimIndent(),
            )
            statement.execute(
                """
                INSERT INTO template_exercises (id, templateId, exerciseId, sortOrder, sets, repMin, repMax, note)
                VALUES (1, 1, 1, 0, 3, 5, 5, ''), (2, 1, 2, 1, 3, 10, 12, '')
                """.trimIndent(),
            )
            statement.execute(
                """
                INSERT INTO sessions (id, startedAt, finishedAt, templateId, title, note)
                VALUES (45, 1764637200000, NULL, 1, 'Ноги + жимы', '')
                """.trimIndent(),
            )
            statement.execute(
                """
                INSERT INTO set_logs
                    (id, sessionId, exerciseId, setNumber, weightKg, reps, rir, isWarmup, isCompleted, loggedAt)
                VALUES
                    (1, 45, 1, 1, 20.0, 10, NULL, 1, 1, 1764637300000),
                    (2, 45, 1, 2, 40.0, 5, 'CLOSE', 0, 1, 1764637400000),
                    (3, 45, 1, 3, 40.0, 5, 'CLOSE', 0, 1, 1764637500000),
                    (4, 45, 2, 1, 55.0, 12, 'WITH_RESERVE', 0, 1, 1764637600000),
                    (5, 45, 2, 2, 55.0, 12, 'WITH_RESERVE', 0, 1, 1764637700000),
                    (6, 45, 2, 3, 55.0, 12, 'WITH_RESERVE', 0, 1, 1764637800000)
                """.trimIndent(),
            )
            statement.execute(
                """
                INSERT INTO body_weights (id, epochDay, kg) VALUES (1, 20390, 78.5)
                """.trimIndent(),
            )
            statement.execute(
                """
                INSERT INTO cardio_logs (id, epochDay, distanceKm, durationSec, avgPulse, note)
                VALUES (1, 20390, 5.0, 1500, 150, '')
                """.trimIndent(),
            )
        }
    }

    // ---------------------------------------------------------------- проверки

    private fun assertSchemaMatches(root: JsonObject) {
        root["database"]!!.jsonObject["entities"]!!.jsonArray.forEach { element ->
            val entity = element.jsonObject
            val table = entity["tableName"]!!.jsonPrimitive.content
            val expected = entity["fields"]!!.jsonArray.map { fieldElement ->
                val field = fieldElement.jsonObject
                Column(
                    name = field["columnName"]!!.jsonPrimitive.content,
                    affinity = field["affinity"]!!.jsonPrimitive.content,
                    notNull = field["notNull"]?.jsonPrimitive?.boolean ?: false,
                    defaultValue = field["defaultValue"]?.jsonPrimitive?.contentOrNull,
                )
            }
            val actual = columns(table)
            assertEquals("Колонки таблицы $table", expected.map { it.name }.toSet(), actual.map { it.name }.toSet())
            expected.forEach { exp ->
                val act = actual.first { it.name == exp.name }
                assertEquals("$table.${exp.name}: notNull", exp.notNull, act.notNull)
                assertEquals("$table.${exp.name}: тип", exp.affinity, act.affinity)
                assertEquals("$table.${exp.name}: default", exp.defaultValue, act.defaultValue)
            }

            val expectedIndices = entity["indices"]?.jsonArray
                ?.map { it.jsonObject["name"]!!.jsonPrimitive.content }
                ?.toSet()
                .orEmpty()
            assertEquals("Индексы таблицы $table", expectedIndices, indices(table))
        }
    }

    private fun columns(table: String): List<Column> {
        val result = mutableListOf<Column>()
        db.createStatement().use { statement ->
            statement.executeQuery("PRAGMA table_info(`$table`)").use { rs ->
                while (rs.next()) {
                    result += Column(
                        name = rs.getString("name"),
                        affinity = rs.getString("type"),
                        notNull = rs.getInt("notnull") != 0,
                        defaultValue = rs.getString("dflt_value"),
                    )
                }
            }
        }
        return result
    }

    private fun indices(table: String): Set<String> {
        val result = mutableSetOf<String>()
        db.createStatement().use { statement ->
            statement.executeQuery("PRAGMA index_list(`$table`)").use { rs ->
                while (rs.next()) {
                    val name = rs.getString("name")
                    if (!name.startsWith("sqlite_autoindex")) result += name
                }
            }
        }
        return result
    }

    private fun count(table: String): Int = text("SELECT COUNT(*) FROM `$table`")!!.toInt()

    private fun text(sql: String): String? {
        db.createStatement().use { statement ->
            statement.executeQuery(sql).use { rs ->
                return if (rs.next()) rs.getString(1) else null
            }
        }
    }

    private fun schema(version: Int): JsonObject {
        val file = File("schemas/ru.gigagym.app.data.db.AppDatabase/$version.json")
        assertTrue("Не найден экспорт схемы: ${file.absolutePath}", file.exists())
        return json.parseToJsonElement(file.readText()).jsonObject
    }

    private fun createSchema(root: JsonObject) {
        root["database"]!!.jsonObject["entities"]!!.jsonArray.forEach { element ->
            val entity = element.jsonObject
            val table = entity["tableName"]!!.jsonPrimitive.content
            exec(entity["createSql"]!!.jsonPrimitive.content.replace("\${TABLE_NAME}", table))
            entity["indices"]?.jsonArray?.forEach { indexElement ->
                exec(indexElement.jsonObject["createSql"]!!.jsonPrimitive.content.replace("\${TABLE_NAME}", table))
            }
        }
    }

    private fun exec(sql: String) {
        db.createStatement().use { it.execute(sql) }
    }
}
