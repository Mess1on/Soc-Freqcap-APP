// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

import java.util.Locale
import kotlin.math.roundToInt

/**
 * Read-only audit of the shipped saver/balanced presets against the real hardware.
 *
 * Mirrors R4 `down_ceiling()`: a percentage is a ceiling on the hardware peak and the
 * daemon keeps the highest real OPP not above it. Nothing here writes a value, proposes
 * a different preset, migrates a saved percentage or invents an OPP when the table is
 * missing. Only the real peak and the real table read from the device are used, so the
 * same code audits every SoC without knowing its name.
 */
internal enum class PresetLandingState { LANDED, BELOW_TABLE, UNKNOWN }

internal data class PresetLanding(
    val state: PresetLandingState,
    val percent: Int?,
    /** Real OPP the request lands on; null whenever the result is not provable. */
    val landed: Long?,
    /** Next higher real OPP above [landed], if any. */
    val nextUp: Long?,
    /** Smallest integer percentage that actually lands on [nextUp]; null if none does. */
    val nextUpPercent: Int?,
    /** Next lower real OPP below [landed], if any. */
    val nextDown: Long?,
    /** How much higher [nextUp] is, in permille of [landed]. */
    val upGainPermille: Int?,
    /** How far [nextDown] drops, in permille of [landed]. */
    val downDropPermille: Int?,
)

/** Exact floor(peak * pct / 100) without overflowing at the upper end of Long. */
private fun presetCeiling(max: Long, pct: Int): Long = max / 100 * pct + max % 100 * pct / 100

/** Highest real OPP not above the request; null when the request is below every OPP. */
private fun floorOpp(max: Long, table: LongArray, pct: Int): Long? {
    val ceiling = presetCeiling(max, pct)
    var best: Long? = null
    for (value in table) {
        if (value > ceiling) break
        best = value
    }
    return best
}

private fun permille(part: Long, whole: Long): Int =
    if (whole <= 0L) 0 else (part.toDouble() * 1000.0 / whole.toDouble()).roundToInt()

internal fun presetLanding(maxNative: Long, points: List<Long>, percent: Int?): PresetLanding {
    val pct = percent?.takeIf { it in 1..100 }
        ?: return PresetLanding(PresetLandingState.UNKNOWN, percent, null, null, null, null, null, null)
    if (maxNative <= 0L) {
        return PresetLanding(PresetLandingState.UNKNOWN, pct, null, null, null, null, null, null)
    }
    // A boost-only point above the hardware peak is not an OPP this percentage can reach.
    val table = points.filter { it in 1..maxNative }.distinct().sorted()
    if (table.isEmpty()) {
        return PresetLanding(PresetLandingState.UNKNOWN, pct, null, null, null, null, null, null)
    }
    val array = table.toLongArray()
    val landed = floorOpp(maxNative, array, pct)
        ?: return PresetLanding(PresetLandingState.BELOW_TABLE, pct, null, null, null, null, null, null)
    val at = array.indexOf(landed)
    val nextUp = array.getOrNull(at + 1)
    val nextDown = array.getOrNull(at - 1)
    return PresetLanding(
        state = PresetLandingState.LANDED,
        percent = pct,
        landed = landed,
        nextUp = nextUp,
        nextUpPercent = nextUp?.let { up -> (1..100).firstOrNull { floorOpp(maxNative, array, it) == up } },
        nextDown = nextDown,
        upGainPermille = nextUp?.let { permille(it - landed, landed) },
        downDropPermille = nextDown?.let { permille(landed - it, landed) },
    )
}

internal fun presetLanding(domain: FrequencyDomain, percent: Int?): PresetLanding =
    presetLanding(domain.maxNative, domain.points, percent)

/** One decimal of a permille value, e.g. 170 -> "17.0". Locale-independent. */
internal fun presetAuditGap(permille: Int): String = String.format(Locale.ROOT, "%.1f", permille / 10.0)

/** Preset axis name used by adapt files and `preset_get`; only real editable domains. */
internal fun presetAxis(key: String): String? = when (key) {
    "CPU_PCT_BIG" -> "big"
    "CPU_PCT_MID2" -> "mid2"
    "CPU_PCT_MID" -> "mid"
    "CPU_PCT_LITTLE" -> "little"
    "GPU_PCT" -> "gpu"
    else -> null
}

/**
 * Percentage a preset would write for one domain, parsed exactly like `presetCaps()`.
 * Generic installs (`none=1`) only carry the saver tier. Missing or malformed values
 * return null so the UI shows nothing instead of a guessed number.
 */
internal fun presetPercent(preset: Fields, mode: String, key: String): Int? {
    val axis = presetAxis(key) ?: return null
    if (mode != "sav" && mode != "bal") return null
    if (preset["none"] == "1") {
        return if (mode == "sav") genericSaver[key]?.toIntOrNull()?.takeIf { it in 1..100 } else null
    }
    val raw = preset["${mode}_$axis"] ?: return null
    val value = raw.toIntOrNull() ?: return null
    return value.takeIf { it in 1..100 && value.toString() == raw }
}

private val presetAuditModes = listOf("sav" to R.string.preset_audit_mode_sav, "bal" to R.string.preset_audit_mode_bal)

private fun MainActivity.presetAuditText(mode: String, pct: Int, kind: FrequencyKind, landing: PresetLanding): String {
    val head = "$mode $pct%"
    return when (landing.state) {
        PresetLandingState.UNKNOWN -> "$head · ${getString(R.string.preset_audit_unknown)}"
        PresetLandingState.BELOW_TABLE -> "$head · ${getString(R.string.preset_audit_below)}"
        PresetLandingState.LANDED -> {
            val landed = landing.landed ?: return "$head · ${getString(R.string.preset_audit_unknown)}"
            val parts = ArrayList<String>(3)
            parts += getString(R.string.preset_audit_landed, mode, pct, formatFrequencyMHz(landed, kind))
            val upPercent = landing.nextUpPercent
            parts += when {
                landing.nextUp == null -> getString(R.string.preset_audit_top)
                upPercent == null -> getString(R.string.preset_audit_up_absent)
                else -> getString(R.string.preset_audit_up, upPercent)
            }
            landing.downDropPermille?.let { parts += getString(R.string.preset_audit_down, presetAuditGap(it)) }
            parts.joinToString(" · ")
        }
    }
}

/**
 * Read-only card: what each preset tier really selects on this device. Shared by both
 * appearances through `section` / `card` / `row` / `note`; it never edits a value and
 * never offers a write, so a read-only GPU stays read-only.
 */
internal fun MainActivity.presetAuditCard(preset: Fields, domains: List<FrequencyDomain>) {
    val rows = ArrayList<Pair<String, String>>()
    for (domain in domains) {
        val lines = ArrayList<String>(2)
        for ((mode, label) in presetAuditModes) {
            val pct = presetPercent(preset, mode, domain.configKey) ?: continue
            lines += presetAuditText(getString(label), pct, domain.kind, presetLanding(domain, pct))
        }
        if (lines.isNotEmpty()) rows += domain.title to lines.joinToString("\n")
    }
    if (rows.isEmpty()) return
    section(getString(R.string.preset_audit_title))
    card { rows.forEach { (title, detail) -> row(this, title, detail) } }
    note(getString(R.string.preset_audit_hint))
}
