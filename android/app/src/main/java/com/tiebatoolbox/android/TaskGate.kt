package com.tiebatoolbox.android

import java.util.concurrent.ConcurrentHashMap

/** Workers and the Activity run in the same process. Never queue a second run for the same account. */
internal object TaskGate {
    private val running = ConcurrentHashMap.newKeySet<String>()
    fun enter(key: String) = running.add(key)
    fun leave(key: String) { running.remove(key) }

    suspend fun <T> once(key: String, action: suspend () -> T): T {
        check(enter(key)) { "此账号已有任务正在执行，未重复启动。" }
        try { return action() } finally { leave(key) }
    }
}
