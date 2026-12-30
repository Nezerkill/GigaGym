package ru.gigagym.app.data.repo

import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import ru.gigagym.app.data.db.AppDatabase
import ru.gigagym.app.data.db.entity.FoodProductEntity
import ru.gigagym.app.data.db.entity.MealTemplateEntity
import ru.gigagym.app.data.db.entity.NutritionEntryEntity
import ru.gigagym.app.data.db.entity.WaterLogEntity
import ru.gigagym.app.domain.MealTemplateCodec
import ru.gigagym.app.domain.MealTemplateItem

/** Доменный стор питания и локального каталога/кэша продуктов. */
internal class NutritionStore(
    private val db: AppDatabase,
    private val notifyChanged: () -> Unit,
) {
    private val nutritionDao = db.nutritionDao()
    private val foodProductDao = db.foodProductDao()
    private val waterLogDao = db.waterLogDao()
    private val mealTemplateDao = db.mealTemplateDao()

    val allNutrition: Flow<List<NutritionEntryEntity>> = nutritionDao.observeAll()
    val foodProducts: Flow<List<FoodProductEntity>> = foodProductDao.observeAll()
    val mealTemplates: Flow<List<MealTemplateEntity>> = mealTemplateDao.observeAll()

    fun waterLogs(epochDay: Long): Flow<List<WaterLogEntity>> =
        waterLogDao.observeDay(epochDay)

    suspend fun waterMlOnce(epochDay: Long): Int =
        waterLogDao.dayOnce(epochDay).sumOf { it.ml }.coerceAtLeast(0)

    suspend fun addWater(epochDay: Long, deltaMl: Int) {
        if (deltaMl == 0) return
        db.withTransaction {
            val current = waterLogDao.dayOnce(epochDay).sumOf { it.ml }
            val safeDelta = if (current + deltaMl < 0) -current else deltaMl
            if (safeDelta != 0) {
                waterLogDao.upsert(
                    WaterLogEntity(
                        epochDay = epochDay,
                        ml = safeDelta,
                        createdAt = System.currentTimeMillis(),
                    ),
                )
            }
        }
        notifyChanged()
    }

    suspend fun clearWaterDay(epochDay: Long) {
        waterLogDao.clearDay(epochDay)
        notifyChanged()
    }

    suspend fun saveMealTemplate(id: Long, name: String, items: List<MealTemplateItem>): Long {
        val cleanName = name.trim().take(120)
        if (cleanName.isBlank() || items.isEmpty()) return 0L
        val saved = mealTemplateDao.upsert(
            MealTemplateEntity(
                id = id,
                name = cleanName,
                itemsJson = MealTemplateCodec.encode(items),
                createdAt = System.currentTimeMillis(),
            ),
        )
        notifyChanged()
        return if (saved > 0) saved else id
    }

    suspend fun deleteMealTemplate(id: Long) {
        mealTemplateDao.delete(id)
        notifyChanged()
    }

    suspend fun logMealTemplate(
        template: MealTemplateEntity,
        epochDay: Long,
        multiplier: Double = 1.0,
    ): Int {
        val items = MealTemplateCodec.decode(template.itemsJson)
        if (items.isEmpty()) return 0
        val totals = MealTemplateCodec.totals(items, multiplier)
        val suffix = if (kotlin.math.abs(multiplier - 1.0) > 0.01) {
            " (${multiplier.toString().replace('.', ',')}×)"
        } else {
            ""
        }
        nutritionDao.upsert(
            NutritionEntryEntity(
                epochDay = epochDay,
                meal = "SNACK",
                name = "${template.name}$suffix".take(120),
                grams = totals.totalGrams,
                kcal = totals.totalKcal,
                proteinG = totals.totalProteinG,
                fatG = totals.totalFatG,
                carbsG = totals.totalCarbsG,
                createdAt = System.currentTimeMillis(),
            ),
        )
        notifyChanged()
        return 1
    }

    fun entries(epochDay: Long): Flow<List<NutritionEntryEntity>> =
        nutritionDao.observeDay(epochDay)

    fun range(fromDay: Long, toDay: Long): Flow<List<NutritionEntryEntity>> =
        nutritionDao.observeRange(fromDay, toDay)

    suspend fun entriesOnce(epochDay: Long): List<NutritionEntryEntity> =
        nutritionDao.dayOnce(epochDay)

    suspend fun addEntry(entry: NutritionEntryEntity): Long {
        val id = nutritionDao.upsert(entry)
        notifyChanged()
        return if (id > 0) id else entry.id
    }

    suspend fun updateEntry(entry: NutritionEntryEntity): Long {
        val id = nutritionDao.upsert(entry)
        notifyChanged()
        return if (id > 0) id else entry.id
    }

    suspend fun copyDay(
        fromEpochDay: Long,
        toEpochDay: Long,
        mealFilter: String? = null,
    ): Int {
        if (fromEpochDay == toEpochDay) return 0
        val copied = db.withTransaction {
            val source = nutritionDao.dayOnce(fromEpochDay)
                .filter { mealFilter == null || it.meal == mealFilter }
            val now = System.currentTimeMillis()
            source.forEachIndexed { index, entry ->
                nutritionDao.upsert(
                    entry.copy(
                        id = 0,
                        epochDay = toEpochDay,
                        createdAt = now + index,
                    ),
                )
            }
            source.size
        }
        if (copied > 0) notifyChanged()
        return copied
    }

    suspend fun deleteEntry(id: Long) {
        nutritionDao.delete(id)
        notifyChanged()
    }

    suspend fun clear() {
        nutritionDao.clear()
        notifyChanged()
    }

    suspend fun productByBarcode(barcode: String): FoodProductEntity? =
        foodProductDao.byBarcode(barcode.trim())

    suspend fun deleteProduct(id: Long) {
        foodProductDao.delete(id)
        notifyChanged()
    }

    suspend fun saveProduct(product: FoodProductEntity): Long {
        val barcode = product.barcode.trim()
        val id = db.withTransaction {
            val existing = foodProductDao.byBarcode(barcode)
            val saved = foodProductDao.upsert(
                product.copy(
                    id = existing?.id ?: 0L,
                    barcode = barcode,
                    updatedAt = System.currentTimeMillis(),
                ),
            )
            if (saved > 0) saved else (existing?.id ?: 0L)
        }
        notifyChanged()
        return id
    }
}
