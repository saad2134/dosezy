/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.data.model

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.Locale

/**
 * Household/family shared medication stock pool (#161).
 * Multiple user profiles taking medications with the same name can link to a single [SharedStock]
 * so dose deductions, undos, refills, and low-stock alerts stay unified across profiles.
 */
@Entity(
    tableName = "shared_stocks",
    indices = [
        Index("normalizedMedicationName"),
        Index("createdByUserId")
    ]
)
@androidx.compose.runtime.Immutable
data class SharedStock(
    @PrimaryKey val sharedStockId: String,
    val name: String,
    val medicationName: String,
    val normalizedMedicationName: String = normalizeMedicationName(medicationName),
    val createdByUserId: String? = null,
    val createdByName: String = "",
    val currentStock: Double? = null,
    val refillThreshold: Double? = null,
    val createdAtMillis: Long = System.currentTimeMillis()
) {
    companion object {
        fun normalizeMedicationName(rawName: String): String =
            rawName.trim().lowercase(Locale.ROOT)
    }
}
