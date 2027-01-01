// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

/** A pane is a selection inside its owner, not another entry in either renderer. */
private val steps = setOf("ai_pick", "ai_prompts", "ai_survey", "ai_review", "ai_preview", "ai_kin_review", "ai_kin_preview", "ai_domain_review", "ai_domain_preview")
internal fun restoredRoute(name: String) = when (name) {
    "ai_domain_review", "ai_domain_preview" -> "ai"
    in steps -> if (name.startsWith("ai_kin_")) "ai_kin" else "ai"
    "energy_record" -> "energy_record"
    "settings" -> "about"
    "policy" -> "features"
    "cap" -> "cfg_freq"
    "cfg_games" -> "fas"
    "thread_status", "thread_manage", "thread_rules", "cfg_threads", "rule_edit", "rule_apps" -> "thread_apps"
    "thread_text" -> "thread_text"
    // Removed performance profiles: preserve old links without opening an editor.
    "ai_profiles" -> "ai"
    else -> name
}


internal class Navigation {
    private val stack = mutableListOf(roots.first().copy())
    private var editorY = 0
    val history: List<Screen> get() = stack
    val index get() = roots.indexOfFirst { it.name == stack.first().name }
    private val current get() = stack.last()
    val route get() = current.route
    val args get() = current.param
    val step get() = route in steps || (route == "quota" && current.name != "quota")
    val backWithinPage get() = step || route in setOf("energy_record", "cfg_state", "cfg_fixed_scene", "cfg_category", "sleep", "cfg_threads", "cfg_fas")
    /** Pure lookup: a drag or cancellation must never mutate the current editor. */
    val backTarget: String? get() = when {
        route == "cfg_fixed_scene" -> "cfg_limits"
        backWithinPage -> current.name
        stack.size > 1 -> stack.first().route
        else -> null
    }

    fun open(name: String, title: String = "", arg: String = "", position: Int = 0): Boolean {
        val studio = current.name == "ai" || current.name == "ai_kin"
        val next = if (studio && name in steps) name else restoredRoute(name)
        // Process restore can already have mapped ai_profiles to ai, with the old argument still attached.
        val targetArg = if (next == "ai" && (name == "ai_profiles" || !studioTarget(arg))) "" else arg
        val owner = when {
            next in steps || (studio && next == "quota") -> current.name
            else -> when (next) {
                "energy_record" -> "energy"
                "sleep" -> "apps"
                "cfg_limits", "cfg_fixed_scene" -> "cfg_freq"
                "cfg_fas" -> "fas"
                "cfg_state" -> "smart"
                "cfg_category" -> "categories"
                "cfg_learn", "cfg_temp" -> "smart_settings"
                else -> next
            }
        }
        val pane = if (next == owner) "" else next
        if (owner == current.name) {
            // Keep the exact page object for StudioState and its wizard steps.
            val param = if (studio && pane.isNotEmpty()) current.param else targetArg
            if (pane == current.pane && param == current.param) return false
            if (current.pane.isEmpty() || next == "cfg_fixed_scene") current.y = position
            current.pane = pane
            current.param = param
            return true
        }
        val root = roots.firstOrNull { it.name == owner }
        if (root != null) {
            stack.clear()
            stack.add(root.copy(pane = pane))
            return true
        }
        val parent = when (owner) {
            "wallpaper" -> "about"
            "white" -> "sleep"
            else -> stack.first().route
        }
        if (stack.first().route != parent) open(parent)
        else if (stack.size == 1) current.y = position
        val page = Screen(owner, title, targetArg, pane = pane)
        if (stack.size == 1) stack.add(page) else stack[1] = page
        return true
    }

    fun back(): Boolean {
        when {
            backWithinPage -> {
                if (!step) current.param = ""
                current.pane = backTarget.takeUnless { it == current.name }.orEmpty()
            }
            stack.size == 2 -> stack.removeAt(1)
            else -> return false
        }
        return true
    }
}
