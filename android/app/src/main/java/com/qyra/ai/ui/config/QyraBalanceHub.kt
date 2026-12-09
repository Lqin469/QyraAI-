package com.qyra.ai.ui.config

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 余额的**进程级共享状态**：抽屉那一行与设置页那张卡读的是同一份。
 *
 * 为什么做成单例而不是在 `QyraRoot` 里 remember 一层层传下去：
 * 消费方有三处（抽屉底部、设置页余额卡、以后可能加的输入框上方余额栏），
 * 而 `QyraRoot → Sidebar`、`QyraRoot → SettingsScreen` 两条路径都要为此各加
 * 一两个形参；传参版本一旦有人漏传，界面就出现"抽屉查到了、设置页还是没查"。
 *
 * 这与 [QyraModels] 是同一类东西：不是 UI 状态，是**一份从远端取回的事实**。
 * 单 Activity、单进程，写只发生在 [refresh] 的回调里（主线程），读走 Compose 快照，
 * 所以不需要额外同步。
 */
object QyraBalanceHub {

    /** 当前状态。界面直接读它，状态一变两处一起重组。 */
    var state: QyraBalanceState by mutableStateOf<QyraBalanceState>(QyraBalanceState.Idle)
        private set

    /**
     * 查一次。正在查时再点直接忽略 —— 抽屉卡与设置页按钮可能同时被连点，
     * 两次请求回来的顺序不保证，后到的旧值会把新值盖掉。
     */
    fun refresh(config: QyraConfig) {
        if (state is QyraBalanceState.Loading) return
        state = QyraBalanceState.Loading
        QyraBalanceApi.fetchAsync(config.baseUrl, config.apiKey) { result ->
            state = result
        }
    }

    /**
     * 清空结果，回到「点一下查询」。
     *
     * 换了 API Key 或 Base URL 就必须清：上一个密钥查到的 ¥110 挂在新密钥下面，
     * 是这类界面最典型的骗人方式（用户会以为新账号里有这笔钱）。
     */
    fun reset() {
        state = QyraBalanceState.Idle
    }
}
