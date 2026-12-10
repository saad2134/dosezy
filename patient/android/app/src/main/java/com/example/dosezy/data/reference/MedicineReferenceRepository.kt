/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.data.reference

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Loads the bundled offline US medicine reference from assets on first use and keeps it in memory.
 * Fully offline (#local-first): no network access, no analytics, nothing written to the user's database.
 */
object MedicineReferenceRepository {
    const val ASSET_PATH = "medicines/us_medicines.tsv"

    private val loadMutex = Mutex()
    @Volatile
    private var index: MedicineReferenceIndex? = null

    suspend fun search(
        context: Context,
        query: String,
        limit: Int = MedicineReferenceIndex.DEFAULT_LIMIT
    ): List<MedicineReferenceProduct> = withContext(Dispatchers.Default) {
        if (MedicineReferenceIndex.normalize(query).length < MedicineReferenceIndex.MIN_QUERY_LENGTH) {
            return@withContext emptyList()
        }
        getIndex(context).search(query, limit)
    }

    private suspend fun getIndex(context: Context): MedicineReferenceIndex {
        index?.let { return it }
        return loadMutex.withLock {
            index ?: withContext(Dispatchers.IO) {
                // Guard: A missing or unreadable asset disables suggestions instead of breaking Add Medicine
                val entries = try {
                    context.applicationContext.assets.open(ASSET_PATH).bufferedReader(Charsets.UTF_8).useLines { lines ->
                        MedicineReferenceParser.parse(lines)
                    }
                } catch (_: Exception) {
                    emptyList()
                }
                MedicineReferenceIndex(entries)
            }.also { index = it }
        }
    }
}
