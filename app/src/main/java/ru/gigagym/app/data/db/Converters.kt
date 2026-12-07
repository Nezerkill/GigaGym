package ru.gigagym.app.data.db

import androidx.room.TypeConverter
import ru.gigagym.app.data.model.Equipment
import ru.gigagym.app.data.model.MuscleGroup
import ru.gigagym.app.data.model.Progression
import ru.gigagym.app.data.model.RirLevel

class Converters {
    @TypeConverter
    fun muscleGroupToString(value: MuscleGroup): String = value.name

    @TypeConverter
    fun stringToMuscleGroup(value: String): MuscleGroup =
        MuscleGroup.entries.firstOrNull { it.name == value } ?: MuscleGroup.CORE

    @TypeConverter
    fun equipmentToString(value: Equipment): String = value.name

    @TypeConverter
    fun stringToEquipment(value: String): Equipment =
        Equipment.entries.firstOrNull { it.name == value } ?: Equipment.OTHER

    @TypeConverter
    fun progressionToString(value: Progression): String = value.name

    @TypeConverter
    fun stringToProgression(value: String): Progression =
        Progression.entries.firstOrNull { it.name == value } ?: Progression.DOUBLE

    @TypeConverter
    fun rirToString(value: RirLevel?): String? = value?.name

    @TypeConverter
    fun stringToRir(value: String?): RirLevel? =
        value?.let { name -> RirLevel.entries.firstOrNull { it.name == name } }
}