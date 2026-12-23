// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

/** 只在主线程使用。每次手势有自己的凭据，过期或取消的回调不得更新草稿。 */
internal class SliderGate {
    private val held = mutableSetOf<Any>()
    private var dirty = false
    val active get() = held.isNotEmpty()
    fun begin() = Any().also { held.add(it) }
    fun defer(): Boolean {
        if (active) dirty = true
        return active
    }
    fun end(token: Any) = held.remove(token) && !active && dirty
    fun consume(): Boolean {
        if (active || !dirty) return false
        dirty = false
        return true
    }
}
