package com.tiebatoolbox.android.desk.core

import com.tiebatoolbox.android.desk.ui.DeskUiState
import org.junit.Assert.*
import org.junit.Test

class ProfileCardTests {
    @Test fun livePreviewFromNumericIdWhenEnabled() {
        if (System.getenv("TIEBA_LIVE_TEST") != "1") return
        kotlinx.coroutines.runBlocking {
            val preview = TiebaClient.resolveAccount("3852603603", SearchChannel.TIEBA_ID, profileOnly = true)
            val byName = TiebaClient.resolveAccount("贴吧小管家", SearchChannel.USERNAME)
            assertEquals("3852603603", preview.tiebaId)
            assertEquals(byName.uid, preview.uid)
            assertEquals(byName.displayName, preview.displayName)
            assertEquals(byName.portrait, preview.portrait)
            assertTrue(preview.displayName.isNotBlank() && preview.displayName != "未提供昵称")
            assertTrue((TiebaClient.fetchAvatar(preview)?.size ?: 0) > 64)
        }
    }

    @Test fun editingTargetHidesOldIdentityWithoutLosingResults() {
        val account = ResolvedAccount(123L, "tb.example", "测试", "6789")
        val state = DeskUiState(targetInput = " 6789 ", currentAccount = account,
            resolvedInput = "6789", resolvedChannel = SearchChannel.TIEBA_ID)
        assertEquals(account, state.displayedAccount)
        assertNull(state.copy(searchChannel = SearchChannel.USERNAME).displayedAccount)
        val edited = state.copy(targetInput = "5555")
        assertNull(edited.displayedAccount)
        assertEquals(account, edited.currentAccount)
    }
}
