/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.dosezy.data.model.SharedStock
import kotlinx.coroutines.flow.Flow

@Dao
interface SharedStockDao {
    @Query("SELECT * FROM shared_stocks ORDER BY createdAtMillis DESC, name ASC")
    fun getAllSharedStocks(): Flow<List<SharedStock>>

    @Query("SELECT * FROM shared_stocks ORDER BY createdAtMillis DESC, name ASC")
    suspend fun getAllSharedStocksDirect(): List<SharedStock>

    @Query("SELECT * FROM shared_stocks WHERE normalizedMedicationName = :normalizedName ORDER BY createdAtMillis DESC, name ASC")
    fun getSharedStocksForMedication(normalizedName: String): Flow<List<SharedStock>>

    @Query("SELECT * FROM shared_stocks WHERE sharedStockId = :sharedStockId")
    suspend fun getSharedStockByIdDirect(sharedStockId: String): SharedStock?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSharedStock(sharedStock: SharedStock)

    @Update
    suspend fun updateSharedStock(sharedStock: SharedStock)

    @Query("DELETE FROM shared_stocks WHERE sharedStockId = :sharedStockId")
    suspend fun deleteSharedStockById(sharedStockId: String)

    @Query("DELETE FROM shared_stocks")
    suspend fun deleteAllSharedStocks()
}
