// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

import kotlin.math.roundToInt

/** Navigation, heading and accessibility all consume this same ordered list. */
internal data class MainTab(val route: String, val title: String, val icon: String, val label: Int)
internal val mainTabs = listOf(
    MainTab("home", "概览", "gauge", R.string.ia_home),
    MainTab("features", "调控", "sliders", R.string.ia_features),
    MainTab("apps", "应用", "app", R.string.ia_apps),
    MainTab("about", "我的", "person", R.string.ia_about),
)

internal data class Screen(val name: String, val title: String, var param: String = "", var y: Int = 0, var pane: String = "") {
    val route get() = pane.ifEmpty { name }
}
internal val roots = mainTabs.map { Screen(it.route, it.title) }

/** Dimensions in px except where marked. Width excludes both system side insets. */
internal class TabLayout(safeWidth: Int, private val density: Float, fontScale: Float) {
    private fun px(dp: Int) = (dp * density).roundToInt()
    val docked = safeWidth < px(220)
    val width = if (docked) safeWidth.coerceAtLeast(0) else (safeWidth - px(20)).coerceAtMost(px(336))
    val height = px(if (fontScale > 1.3f) 76 else 64)
    val gap = if (docked) 0 else px(12)
    val gutter = maxOf(px(16), (safeWidth - px(600)) / 2)
    val header = px(64)
    val clearance = height + gap
    companion object {
        fun iconDp(fontScale: Float) = if (fontScale > 1.5f) 20 else 24
        fun columns(widthDp: Int, fontScale: Float) =
            if (widthDp < 300 || fontScale > 1.35f || (widthDp < 350 && fontScale > 1.15f)) 1 else 2
    }
}

internal data class Feature(val route: String, val title: Int, val detail: Int, val icon: String)
internal data class FeatureGroup(val name: Int, val items: List<Feature>)

/** Single column, in reading order. Only destinations can edit configuration. */
internal fun featureGroups(
    mode: String?, capOnly: Boolean, restricted: Boolean, systemCpu: Boolean, frequencyPending: Boolean,
    status: Fields = emptyMap(), config: Fields = emptyMap(),
): List<FeatureGroup> {
    val modeLabel = when (mode) {
        "smart" -> R.string.ia_mode_smart
        "cap" -> R.string.ia_mode_cap
        else -> R.string.ia_mode_hint
    }
    val frequencyHint = when {
        frequencyPending -> R.string.ia_draft
        systemCpu -> R.string.ia_gpu_hint
        restricted -> R.string.ia_down_hint
        else -> R.string.ia_strength_hint
    }
    val restrictedTools = capOnly || restricted
    fun hint(granted: Boolean, readOnly: Int, edit: Int) = when {
        !restrictedTools -> edit
        !granted -> readOnly
        mode != "cap" || status["strat"] != "0" -> R.string.ia_fixed_only
        else -> edit
    }
    return listOf(
        FeatureGroup(R.string.ia_common, listOf(
            Feature("ai", R.string.ia_ai, R.string.ia_ai_hint, "spark"),
            Feature("policy", R.string.ia_mode, modeLabel, "gauge"),
            Feature("global", R.string.ia_global, R.string.ia_battery, "bolt"),
        )),
        FeatureGroup(R.string.ia_fixed, listOf(
            Feature("cfg_freq", R.string.ia_cap, frequencyHint, if (systemCpu) "gpu" else "cpu"),
            Feature("limiter", R.string.ia_limiter, hint(status.offersControl("r4_limiter"), R.string.ia_limiter_view, R.string.ia_limiter_hint), "gauge"),
            Feature("fas", R.string.ia_fas, hint(status.r4FasTuning(config), R.string.ia_observe, R.string.ia_fas_hint), "game"),
            Feature("threads", R.string.ia_threads, hint(status.offersControl("r4_threads"), R.string.ia_thread_view, R.string.ia_thread_hint), "cpu"),
            Feature("tuning", R.string.ia_tuning, hint(status.offersControl("r4_kernel"), R.string.ia_kernel_view, R.string.ia_tuning_hint), "gear"),
        )),
        FeatureGroup(R.string.ia_smart, listOf(
            Feature("monitor", R.string.ia_monitor, R.string.ia_monitor_hint, "chart"),
            Feature("smart", R.string.ia_strategy, when {
                mode != "smart" -> R.string.ia_states_readonly
                restricted -> R.string.ia_gpu_states
                else -> R.string.ia_states
            }, "spark"),
            Feature("smart_settings", R.string.ia_smart_settings, if (restricted) R.string.ia_temp_hint else R.string.ia_learning_hint, "temp"),
            Feature("categories", R.string.ia_categories, R.string.ia_categories_hint, "app"),
            Feature("ai_profiles", R.string.ia_profiles, if (systemCpu) R.string.ia_gpu_profile else R.string.ia_profile_hint, "layers"),
        )),
        FeatureGroup(R.string.ia_other, listOf(
            Feature("sleep", R.string.ia_background, R.string.ia_background_hint, "moon"),
            Feature("energy", R.string.ia_stats, R.string.ia_stats_hint, "battery"),
        )),
    )
}
