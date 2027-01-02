/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.ui.components

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.example.dosezy.ui.viewmodels.UserViewModel
import kotlinx.coroutines.flow.first

/**
 * Restores and records a screen's LazyListState position in session memory keyed by screenKey
 * and profile userId so bottom-bar switching, subscreen trips, and system Back preserve scroll
 * offsets until the app is closed (#203).
 */
@Composable
fun BindSessionLazyListScrollState(
    screenKey: String,
    userId: String?,
    isContentReady: Boolean,
    listState: LazyListState,
    userViewModel: UserViewModel
) {
    var scrollSyncedForUserId by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(userId, isContentReady) {
        val uid = userId ?: return@LaunchedEffect
        if (!isContentReady) return@LaunchedEffect
        if (scrollSyncedForUserId == uid) return@LaunchedEffect

        val saved = userViewModel.getSessionScrollPosition(screenKey, uid)
        if (saved != null) {
            if (listState.layoutInfo.totalItemsCount <= 0) {
                snapshotFlow { listState.layoutInfo.totalItemsCount }.first { it > 0 }
            }
            val maxIdx = (listState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)
            listState.scrollToItem(
                index = saved.firstVisibleItemIndex.coerceIn(0, maxIdx),
                scrollOffset = saved.firstVisibleItemScrollOffset.coerceAtLeast(0)
            )
        }
        scrollSyncedForUserId = uid
    }

    LaunchedEffect(listState, userId, isContentReady) {
        val uid = userId ?: return@LaunchedEffect
        snapshotFlow {
            Triple(
                listState.firstVisibleItemIndex,
                listState.firstVisibleItemScrollOffset,
                listState.layoutInfo.totalItemsCount
            )
        }.collect { (index, offset, totalItems) ->
            // Guard: Do not overwrite saved scroll offset with (0, 0) before initial entry restore settles
            if (scrollSyncedForUserId == uid && isContentReady && totalItems > 0) {
                userViewModel.saveSessionScrollPosition(screenKey, uid, index, offset)
            }
        }
    }
}
