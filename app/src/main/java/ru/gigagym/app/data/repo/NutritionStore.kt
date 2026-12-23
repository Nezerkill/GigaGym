package ru.gigagym.app.data.repo

import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import ru.gigagym.app.data.db.AppDatabase
import ru.gigagym.app.data.db.entity.FoodProductEntity
import ru.gigagym.app.data.db.entity.NutritionEntryEntity

/** Доменный стор питания и локального каталога/кэша продуктов. */
internal class NutritionStore(
    private val db: AppDatabase,
    private val notifyChanged: () -> Unit,
) {
    private val nutritionDao = db.nutritionDao()
    private val foodProductDao = db.foodProductDao()

    val allNutrition: Flow<List<NutritionEntryEntity>> = nutritionDao.observeAll()
    val foodProducts: Flow<List<FoodProductEntity>> = foodProductDao.observeAll()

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
