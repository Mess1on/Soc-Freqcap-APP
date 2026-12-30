// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure JVM tests for the custom provider pipeline: no Android class, no org.json,
 * no network and no user data are involved. Android Keystore, the HTTPS exchange and the
 * org.json bridge live in CustomAi and are exercised on a device only.
 */
class CustomAiTest {

    // ------------------------------------------------------------ helpers

    private fun m(vararg pairs: Pair<String, Any?>): Map<String, Any?> = linkedMapOf(*pairs)

    private fun jv(value: Any?): J = when (value) {
        null -> J.Null
        is Boolean -> J.Bool(value)
        is Int -> J.Num(value.toLong(), value.toDouble())
        is Long -> J.Num(value, value.toDouble())
        is Double -> J.Num(null, value)
        is String -> J.Str(value)
        is J -> value
        is Map<*, *> -> {
            val map = LinkedHashMap<String, J>()
            for ((key, item) in value) map[key.toString()] = jv(item)
            J.Obj(map)
        }
        is List<*> -> J.Arr(value.map { jv(it) })
        else -> throw IllegalArgumentException("unsupported test value")
    }

    private fun o(vararg pairs: Pair<String, Any?>): J.Obj = jv(linkedMapOf(*pairs)) as J.Obj

    private fun rejected(block: () -> Unit) {
        val error = runCatching(block).exceptionOrNull()
        assertTrue("expected a policy rejection but got $error", error is PolicyError)
    }

    private fun malformed(block: () -> Unit) {
        val error = runCatching(block).exceptionOrNull()
        assertTrue("expected malformed JSON but got $error", error is JsonFailure)
    }

    private fun code(block: () -> Unit): String =
        (runCatching(block).exceptionOrNull() as? PolicyError)?.code ?: error("expected a policy rejection")

    private fun intAt(node: J?, key: String): Int? = ((node as? J.Obj)?.fields?.get(key) as? J.Num)?.intValue()

    private val device: Map<String, Any?> = m(
        "model" to "Test Phone", "soc" to "sm8850", "androidSdk" to 34, "ramMiB" to 12288,
        "cpu" to listOf(
            m(
                "cores" to 4, "minKHz" to 300000, "maxKHz" to 2000000,
                "capKHz" to 1500000, "oppsKHz" to listOf(300000, 800000, 1500000, 2000000)
            ),
            m("cores" to 4, "minKHz" to 400000, "maxKHz" to 2800000, "capKHz" to 2000000)
        ),
        "gpu" to m(
            "kind" to "kgsl", "model" to "Adreno", "maxMHz" to 900, "capMHz" to 700,
            "oppsMHz" to listOf(200, 400, 700, 900), "tunable" to true
        )
    )

    // ------------------------------------------------------------ strict JSON

    @Test fun jsonAcceptsOnlyStrictDocuments() {
        assertEquals(600, ((parseJ("{\"a\":600}") as J.Obj)["a"] as J.Num).intValue())
        assertEquals("一\"\n", (parseJ("\"\\u4e00\\\"\\n\"") as J.Str).value)
        assertTrue((parseJ("[]") as J.Arr).items.isEmpty())
        assertEquals(J.Null, parseJ(" null "))
        assertTrue(parseJ(" 1.5 ") is J.Num)
        malformed { parseJ("{\"a\":1,\"a\":2}") }
        malformed { parseJ("{\"a\":1,}") }
        malformed { parseJ("[1,2,]") }
        malformed { parseJ("NaN") }
        malformed { parseJ("{\"a\":500.}") }
        malformed { parseJ("{\"a\":01}") }
        malformed { parseJ("{\"a\":1} trailing") }
        malformed { parseJ("") }
        malformed { parseJ("[".repeat(JSON_DEPTH + 2) + "]".repeat(JSON_DEPTH + 2)) }
    }

    @Test fun numbersKeepIntegerAndFractionDistinct() {
        val whole = parseJ("{\"a\":500,\"b\":500.0}") as J.Obj
        assertEquals(500, (whole["a"] as J.Num).intValue())
        assertNull((whole["b"] as J.Num).intValue())
        assertEquals(500.0, (whole["b"] as J.Num).doubleValue(), 0.0)
        assertEquals("{\"a\":500,\"b\":40.5}", o("a" to 500, "b" to 40.5).compact())
        assertEquals("{\"a\":\"x\\ny\"}", o("a" to "x\ny").compact())
        assertEquals("{\"a\":\"一\"}", o("a" to "一").compact())
    }

    // ------------------------------------------------------------ provider address

    @Test fun canonicalBaseNormalisesAndRejectsEverythingElse() {
        assertEquals("https://api.example.com/v1", canonicalBase("  HTTPS://API.Example.com:443/v1/  "))
        assertEquals("https://api.example.com/v1", canonicalBase("https://api.example.com/v1"))
        assertEquals("https://api.example.com", canonicalBase("https://api.example.com/"))
        assertEquals("https://api.example.com:8443/gw/v1", canonicalBase("https://api.example.com:8443/gw/v1"))
        assertEquals("https://[2001:db8::1]:8443/v1", canonicalBase("https://[2001:DB8::1]:8443/v1"))
        for (bad in listOf(
            "", "http://api.example.com/v1", "https//api.example.com", "api.example.com/v1",
            "https://user:pass@api.example.com/v1", "https://api.example.com/v1?x=1",
            "https://api.example.com/v1#frag", "https://api.example.com\\v1",
            "https://api.example.com/v1/../v2", "https://api.example.com/./v1",
            "https://api.example.com:0/v1", "https://api.example.com:70000/v1",
            "https://api.example.com:/v1", "https:///v1", "https://api example.com/v1",
            "https://api.example.com/v1//x", "https://api.example.com//v1", "https://a_b.example.com/v1",
            "https://api.example.com/" + "x".repeat(1020)
        )) rejected { canonicalBase(bad) }
    }

    @Test fun modelIdAndKeyFormats() {
        assertTrue(modelOk("gpt-4.1-mini"))
        assertTrue(modelOk("deepseek-ai/DeepSeek-V3.2:free"))
        assertTrue(modelOk("models/gemini-2.5-flash"))
        for (bad in listOf("", "has space", "line\nbreak", "x".repeat(161), "中文模型", "a|b")) {
            assertFalse(modelOk(bad))
        }
        assertTrue(keyOk("sk-abc123_-."))
        for (bad in listOf("", "has space", "line\nbreak", "x".repeat(1025), "键")) assertFalse(keyOk(bad))
    }

    // ------------------------------------------------------------ legacy (no device context)

    @Test fun legacySampleValidatesWithoutAnyDeviceData() {
        val plan = planFor(syntheticInput())
        assertEquals(Wire.LEGACY, plan.wire)
        assertEquals(setOf("FSM_ALPHA", "FSM_TICK_S", "FSM_LEARN_RATE"), plan.allowed.keys)
        assertTrue(plan.current.isEmpty())
        val body = bodyFor(plan, "gpt-4.1-mini")
        assertTrue(body.contains("\"max_tokens\":650"))
        assertTrue(body.contains("\"stream\":false"))
        for (leak in listOf("requestId", "installation", "package", "Bearer")) {
            assertFalse(body.contains(leak))
        }
        val advice = recommendation(plan, "{\"summary\":\"适度提高省电偏向。\",\"changes\":{\"FSM_ALPHA\":820}}")
        assertEquals("适度提高省电偏向。", (advice["summary"] as J.Str).value)
        assertEquals(820, intAt(advice["changes"], "FSM_ALPHA"))
        assertNull(advice["scope"])
        assertNull(advice["strategy"])
        assertNull(advice["target"])
    }

    @Test fun legacyRejectsGoalAndUnknownTelemetry() {
        assertEquals(
            "INVALID_TUNING_GOAL",
            code { planFor(o("preference" to "balanced", "telemetry" to m("cpuLoadPct" to 42), "goal" to "省电")) }
        )
        rejected { planFor(o("preference" to "balanced", "telemetry" to m("current" to m("FSM_ALPHA" to 500)))) }
        rejected { planFor(o("preference" to "worst", "telemetry" to m("cpuLoadPct" to 42))) }
        rejected { planFor(o("preference" to "balanced", "telemetry" to m("temperatureC" to 500))) }
        rejected { planFor(o("preference" to "balanced", "telemetry" to m("cpuLoadPct" to 42), "extra" to 1)) }
        rejected { planFor(J.Str("not an object")) }
        // A stripped installation id or request id never reaches the wire.
        val plan = planFor(
            o(
                "preference" to "smooth", "telemetry" to m("cpuLoadPct" to 1),
                "installation" to "f".repeat(32), "requestId" to "abcdefgh"
            )
        )
        assertFalse(plan.payload.compact().contains("f".repeat(32)))
        assertFalse(plan.payload.compact().contains("abcdefgh"))
    }

    // ------------------------------------------------------------ v3 strategy (Kin)

    private fun kin(goal: String? = null, sample: Map<String, Any?> = emptyMap()): J.Obj {
        val telemetry = linkedMapOf<String, Any?>()
        telemetry["current"] = m("battery_bias" to "500", "learn_progress" to 200, "learn_rate" to 120)
        telemetry.putAll(sample)
        val pairs = mutableListOf<Pair<String, Any?>>(
            "preference" to "battery",
            "telemetry" to telemetry,
            "strategy" to m(
                "version" to 3, "kind" to "state", "target" to "moderate",
                "current" to m("little" to 60, "big" to 70, "gpu" to 0)
            ),
            "requestId" to "abcdefgh1234"
        )
        if (goal != null) pairs.add("goal" to goal)
        return o(*pairs.toTypedArray())
    }

    private fun kinStrategy(kind: String, target: String, current: Map<String, Any?>, bias: Any? = "500"): J.Obj = o(
        "preference" to "battery",
        "telemetry" to m(
            "current" to m("battery_bias" to bias, "learn_progress" to 0, "learn_rate" to 0)
        ),
        "strategy" to m("version" to 3, "kind" to kind, "target" to target, "current" to current)
    )

    @Test fun strategyWireCarriesOnlyAnonymousTarget() {
        val plan = planFor(kin("省电一些", m("cpuLoadPct" to 41.5, "temperatureC" to 38)))
        assertEquals(Wire.STRATEGY, plan.wire)
        assertEquals(listOf("little", "big", "gpu"), plan.axes)
        val wire = plan.payload.compact()
        assertTrue(wire.contains("\"kind\":\"state\""))
        assertTrue(wire.contains("\"target\":\"moderate\""))
        assertTrue(wire.contains("\"battery_bias\":\"500\""))
        assertTrue(wire.contains("\"cpuLoadPct\":41.5"))
        assertFalse(wire.contains("requestId"))
        assertFalse(wire.contains("abcdefgh1234"))
        assertFalse(wire.contains("package"))
        val advice = recommendation(
            plan,
            "```json\n{\"summary\":\"温度平稳，保持现有方向。\",\"steps\":{\"little\":0,\"big\":-1,\"gpu\":0}}\n```"
        )
        assertEquals("温度平稳，保持现有方向。", (advice["summary"] as J.Str).value)
        assertEquals(-1, intAt(advice["steps"], "big"))
        assertEquals(setOf("summary", "steps"), advice.fields.keys)
    }

    @Test fun strategyRejectsBadTargetsSamplesAndSteps() {
        rejected { planFor(kinStrategy("category", "reading", m("gpu" to 0))) }
        rejected { planFor(kinStrategy("state", "game", m("gpu" to 0))) }
        rejected { planFor(kinStrategy("profile", "balance", m("gpu" to 5000))) }
        rejected { planFor(kinStrategy("state", "moderate", m("gpu" to 101))) }
        rejected { planFor(kinStrategy("state", "moderate", m("gpu" to 0), bias = 500)) }
        rejected { planFor(kinStrategy("state", "moderate", m("gpu" to 0), bias = "0500")) }
        rejected { planFor(kinStrategy("state", "moderate", m("gpu" to 0), bias = "99999999999999999999")) }
        val plan = planFor(kin())
        rejected { recommendation(plan, "{\"summary\":\"好\",\"steps\":{\"little\":0,\"big\":2,\"gpu\":0}}") }
        rejected { recommendation(plan, "{\"summary\":\"好\",\"steps\":{\"little\":0,\"gpu\":0}}") }
        rejected { recommendation(plan, "{\"summary\":\"好\",\"steps\":{\"little\":0,\"big\":1,\"gpu\":0,\"extra\":0}}") }
        rejected { recommendation(plan, "{\"summary\":\"好\",\"steps\":{\"little\":0.0,\"big\":1,\"gpu\":0}}") }
        rejected { recommendation(plan, "{\"summary\":\" 好\",\"steps\":{\"little\":0,\"big\":1,\"gpu\":0}}") }
        rejected { recommendation(plan, "{\"summary\":\"好\",\"steps\":{\"little\":0,\"big\":1,\"gpu\":0},\"scope\":\"device\"}") }
        rejected { recommendation(plan, "说明如下：{\"summary\":\"好\",\"steps\":{\"little\":0,\"big\":1,\"gpu\":0}}") }
    }

    @Test fun strategyDoesNotEchoTheGoal() {
        val plan = planFor(kin("希望晚上刷视频时更省电"))
        rejected {
            recommendation(plan, "{\"summary\":\"希望晚上刷视频时更省电\",\"steps\":{\"little\":0,\"big\":0,\"gpu\":0}}")
        }
    }

    // ------------------------------------------------------------ v2 device and app context

    private fun smartInput() = o(
        "preference" to "balanced",
        "telemetry" to m(
            "cpuLoadPct" to 35, "gpuLoadPct" to 12, "temperatureC" to 39, "batteryPct" to 71,
            "current" to m("FSM_BATTERY_BIAS" to 500, "FSM_LEARN_PROGRESS" to 400, "FSM_LEARN_RATE" to 120)
        ),
        "context" to m(
            "device" to device,
            "config" to m("strategy" to "smart", "cpuBigPct" to 80, "fsmBounds" to true, "bigMin" to false)
        ),
        "goal" to "日常均衡",
        "requestId" to "abcdefgh1234"
    )

    private fun capContext(app: Map<String, Any?>? = null): Map<String, Any?> {
        val context = linkedMapOf<String, Any?>(
            "device" to device,
            "config" to m(
                "strategy" to "cap", "cpuBigPct" to 80, "cpuLittlePct" to 70, "gpuPct" to 90,
                "fsmBounds" to false, "bigMin" to true, "appProfile" to true
            )
        )
        if (app != null) context["app"] = app
        return context
    }

    private fun capInput(app: Map<String, Any?>? = null) = o(
        "preference" to "smooth",
        "telemetry" to m(
            "cpuLoadPct" to 55, "gpuLoadPct" to 30, "temperatureC" to 41, "batteryPct" to 66, "appCpuPct" to 22
        ).filterKeys { app != null || it != "appCpuPct" },
        "context" to capContext(app),
        "goal" to "优先保证滑动流畅",
        "requestId" to "abcdefgh1234"
    )

    private fun app(pkg: String, category: String, manual: String = "custom"): Map<String, Any?> = m(
        "package" to pkg, "category" to category, "manualMode" to manual,
        "current" to m("APP_CPU_BIG_PCT" to 80, "APP_CPU_OTHER_PCT" to 0, "APP_GPU_PCT" to 70)
    )

    @Test fun smartDeviceAdvisesLearningPreferencesOnly() {
        val plan = planFor(smartInput())
        assertEquals(Wire.CONTEXT, plan.wire)
        assertEquals("smart", plan.strategy)
        assertEquals("device", plan.scope)
        assertEquals("", plan.target)
        assertEquals(setOf("FSM_BATTERY_BIAS", "FSM_LEARN_PROGRESS", "FSM_LEARN_RATE"), plan.allowed.keys)
        assertEquals(500, plan.current["FSM_BATTERY_BIAS"])
        val wire = plan.payload.compact()
        assertFalse(wire.contains("requestId"))
        assertFalse(wire.contains("abcdefgh1234"))
        assertTrue(wire.contains("\"strategy\":\"smart\""))
        val advice = recommendation(
            plan, "{\"summary\":\"负载平稳，小幅降低省电偏移。\",\"changes\":{\"FSM_BATTERY_BIAS\":300}}"
        )
        assertEquals("smart", (advice["strategy"] as J.Str).value)
        assertEquals("device", (advice["scope"] as J.Str).value)
        assertNull(advice["target"])
        assertEquals(300, intAt(advice["changes"], "FSM_BATTERY_BIAS"))
        rejected { recommendation(plan, "{\"summary\":\"好\",\"changes\":{\"FSM_BATTERY_BIAS\":900}}") }
        rejected { recommendation(plan, "{\"summary\":\"好\",\"changes\":{\"FSM_BATTERY_BIAS\":500}}") }
        rejected { recommendation(plan, "{\"summary\":\"好\",\"changes\":{\"CPU_PCT_BIG\":60}}") }
        rejected { recommendation(plan, "{\"summary\":\"好\",\"changes\":{\"FSM_LEARN_RATE\":200},\"scope\":\"app\"}") }
        rejected { recommendation(plan, "{\"summary\":\"好\",\"changes\":{\"FSM_LEARN_RATE\":200.0}}") }
        rejected { recommendation(plan, "{\"summary\":\"好\",\"changes\":{\"FSM_LEARN_RATE\":\"200.0\"}}") }
        val decimal = recommendation(plan, "{\"summary\":\"好\",\"changes\":{\"FSM_LEARN_RATE\":\"200\"}}")
        assertEquals(200, intAt(decimal["changes"], "FSM_LEARN_RATE"))
    }

    @Test fun appScopeHidesThePackageAndOnlyTightens() {
        val plan = planFor(capInput(app("com.example.video", "video")))
        assertEquals("app", plan.scope)
        assertEquals("com.example.video", plan.target)
        assertEquals(setOf("APP_CPU_BIG_PCT", "APP_CPU_OTHER_PCT", "APP_GPU_PCT"), plan.allowed.keys)
        val wire = plan.payload.compact()
        assertFalse("the package must never reach the provider", wire.contains("com.example.video"))
        assertFalse(wire.contains("\"package\""))
        assertTrue(wire.contains("\"category\":\"video\""))
        val advice = recommendation(
            plan, "{\"summary\":\"前台占用不高，收紧超大核上限。\",\"changes\":{\"APP_CPU_BIG_PCT\":60}}"
        )
        assertEquals("app", (advice["scope"] as J.Str).value)
        assertEquals("com.example.video", (advice["target"] as J.Str).value)
        assertEquals("cap", (advice["strategy"] as J.Str).value)
        rejected { recommendation(plan, "{\"summary\":\"好\",\"changes\":{\"APP_CPU_BIG_PCT\":90}}") }
        // An unset ceiling stays untouched by the increase rule but must stay inside its range.
        val first = recommendation(plan, "{\"summary\":\"好\",\"changes\":{\"APP_CPU_OTHER_PCT\":40}}")
        assertEquals(40, intAt(first["changes"], "APP_CPU_OTHER_PCT"))
        rejected { recommendation(plan, "{\"summary\":\"好\",\"changes\":{\"APP_CPU_OTHER_PCT\":20}}") }
    }

    @Test fun appScopeRejectsGameAndProtectsTheFrame() {
        assertEquals(
            "APP_TUNING_PROTECTED",
            code { planFor(capInput(app("com.example.game", "game", "default"))) }
        )
        val tool = app("com.example.tool", "tool")
        rejected {
            planFor(
                o(
                    "preference" to "smooth",
                    "telemetry" to m("gpuLoadPct" to 10),
                    "context" to m(
                        "device" to device, "config" to m("strategy" to "cap", "cpuBigPct" to 80), "app" to tool
                    )
                )
            )
        }
        rejected {
            planFor(
                o(
                    "preference" to "smooth",
                    "telemetry" to m("cpuLoadPct" to 10, "current" to m("FSM_ALPHA" to 500)),
                    "context" to m(
                        "device" to device, "config" to m("strategy" to "smart", "cpuBigPct" to 80), "app" to tool
                    )
                )
            )
        }
        rejected {
            planFor(
                o(
                    "preference" to "smooth",
                    "telemetry" to m("cpuLoadPct" to 10),
                    "context" to m(
                        "device" to device, "config" to m("strategy" to "cap", "cpuBigPct" to 80),
                        "app" to app("com.example.tool\n", "tool")
                    )
                )
            )
        }
    }

    @Test fun capDeviceUsesOnlySupportedClusters() {
        rejected { planFor(o("preference" to "smooth", "telemetry" to m("appCpuPct" to 22), "context" to capContext(null))) }
        val plan = planFor(capInput(null))
        assertEquals(Wire.CONTEXT, plan.wire)
        assertEquals("cap", plan.strategy)
        assertEquals("device", plan.scope)
        // Two distinct CPU maxima expose BIG and LITTLE (35..100) plus the tunable GPU (30..100).
        assertEquals(setOf("CPU_PCT_BIG", "CPU_PCT_LITTLE", "GPU_PCT"), plan.allowed.keys)
        assertEquals(80, plan.current["CPU_PCT_BIG"])
        assertEquals(90, plan.current["GPU_PCT"])
        val advice = recommendation(plan, "{\"summary\":\"温度不高，略降小核上限。\",\"changes\":{\"CPU_PCT_LITTLE\":60}}")
        assertEquals("device", (advice["scope"] as J.Str).value)
        assertNull(advice["target"])
        assertEquals(60, intAt(advice["changes"], "CPU_PCT_LITTLE"))
        rejected { recommendation(plan, "{\"summary\":\"好\",\"changes\":{\"CPU_PCT_MID\":60}}") }
        rejected { recommendation(plan, "{\"summary\":\"好\",\"changes\":{\"CPU_PCT_BIG\":20}}") }
        rejected { recommendation(plan, "{\"summary\":\"好\",\"changes\":{\"CPU_PCT_BIG\":60,\"CPU_PCT_LITTLE\":60,\"GPU_PCT\":60,\"APP_GPU_PCT\":60}}") }
        rejected { recommendation(plan, "{\"summary\":\"好\",\"changes\":[]}") }
        rejected { recommendation(plan, "{\"summary\":\"**加粗**\",\"changes\":{\"GPU_PCT\":60}}") }
        rejected { recommendation(plan, "{\"summary\":\"好\",\"changes\":{\"GPU_PCT\":60},\"strategy\":\"smart\"}") }
        rejected { recommendation(plan, "合适的小建议：{\"summary\":\"好\",\"changes\":{\"GPU_PCT\":60}}") }
        rejected { recommendation(plan, "{\"summary\":\"好\",\"changes\":{\"GPU_PCT\":60}} and more") }
        rejected { recommendation(plan, "{\"summary\":\"\",\"changes\":{\"GPU_PCT\":60}}") }
        rejected { recommendation(plan, "{\"summary\":\"优先保证滑动流畅\",\"changes\":{\"GPU_PCT\":60}}") }
    }

    @Test fun contextRejectsMissingOrForeignFields() {
        rejected {
            planFor(
                o(
                    "preference" to "balanced",
                    "telemetry" to m("cpuLoadPct" to 35),
                    "context" to m(
                        "device" to device, "config" to m("strategy" to "cap", "cpuBigPct" to 80),
                        "app" to "com.example.app"
                    )
                )
            )
        }
        rejected {
            planFor(
                o(
                    "preference" to "balanced",
                    "telemetry" to m("cpuLoadPct" to 35),
                    "context" to m("device" to device, "config" to m("strategy" to "cap", "cpuBigPct" to 101))
                )
            )
        }
        rejected {
            planFor(
                o(
                    "preference" to "balanced",
                    "telemetry" to m("cpuLoadPct" to 35, "current" to m("FSM_ALPHA" to 500)),
                    "context" to m("device" to device, "config" to m("strategy" to "cap", "cpuBigPct" to 80))
                )
            )
        }
        rejected {
            planFor(
                o(
                    "preference" to "balanced",
                    "telemetry" to m("cpuLoadPct" to 35),
                    "context" to m("device" to m("androidSdk" to 34), "config" to m("strategy" to "cap"))
                )
            )
        }
        rejected {
            planFor(
                o(
                    "preference" to "balanced",
                    "telemetry" to m("cpuLoadPct" to 35),
                    "context" to m(
                        "device" to device + ("model" to "1234567890123456"),
                        "config" to m("strategy" to "cap")
                    )
                )
            )
        }
        rejected {
            planFor(
                o(
                    "preference" to "balanced",
                    "telemetry" to m("cpuLoadPct" to 35),
                    "context" to m("device" to device, "config" to m("strategy" to "unknown"))
                )
            )
        }
        rejected {
            planFor(
                o(
                    "preference" to "balanced",
                    "telemetry" to m("cpuLoadPct" to 35),
                    "context" to m("device" to device, "config" to m("strategy" to "smart"))
                )
            )
        }
        assertEquals(
            "TUNING_HARDWARE_REQUIRED",
            code {
                planFor(
                    o(
                        "preference" to "balanced", "telemetry" to m("cpuLoadPct" to 35),
                        "context" to m("device" to m("soc" to "sm8850"), "config" to m("strategy" to "cap"))
                    )
                )
            }
        )
    }

    // ------------------------------------------------------------ v4 domains

    private fun domainInput(domain: String, config: Map<String, Any?>, goal: String? = "整体调整"): J.Obj {
        val pairs = mutableListOf<Pair<String, Any?>>(
            "preference" to "balanced",
            "domain" to domain,
            "telemetry" to m("cpuLoadPct" to 44, "gpuLoadPct" to 18, "temperatureC" to 40, "batteryPct" to 58),
            "context" to m("device" to device, "config" to config),
            "requestId" to "abcdefgh1234"
        )
        if (goal != null) pairs.add("goal" to goal)
        return o(*pairs.toTypedArray())
    }

    private val limitConfig: Map<String, Any?> = m(
        "CPU_PCT_BIG" to 85, "CPU_PCT_MID2" to 85, "CPU_PCT_MID" to 80, "CPU_PCT_LITTLE" to 75,
        "GPU_PCT" to 90, "PERF_STRENGTH" to 0, "SCREEN_POLICY" to 1, "GPU_BOOST_OFF" to 0,
        "BIG_MIN" to 1, "BIG_OFFLINE" to 0
    )

    @Test fun mtkLowGpuIsKeptOutOfCustomAdviceWithoutBlockingCpu() {
        val baseline = mapOf("CPU_PCT_BIG" to 50, "GPU_PCT" to 27)
        val plan = planFor(domainInput("limit", domainPromptValues(TuneDomain.LIMIT,baseline)))
        assertEquals(setOf("CPU_PCT_BIG"),plan.allowed.keys)
        assertFalse(plan.payload.compact().contains("GPU_PCT"))
        val reply = recommendation(plan,"""{"summary":"降低大核上限","changes":{"CPU_PCT_BIG":45}}""")
        assertEquals(45,intAt(reply["changes"],"CPU_PCT_BIG"))
        rejected { recommendation(plan,"""{"summary":"不可越权","changes":{"GPU_PCT":50}}""") }
    }

    @Test fun limitDomainFiltersClustersByMeasuredTiers() {
        val plan = planFor(domainInput("limit", limitConfig))
        assertEquals(Wire.DOMAIN, plan.wire)
        assertEquals("limit", plan.domainKey)
        assertEquals(
            setOf(
                "CPU_PCT_BIG", "CPU_PCT_LITTLE", "GPU_PCT", "PERF_STRENGTH", "SCREEN_POLICY",
                "GPU_BOOST_OFF", "BIG_MIN", "BIG_OFFLINE"
            ),
            plan.allowed.keys
        )
        val wire = plan.payload.compact()
        assertFalse(wire.contains("requestId"))
        assertFalse(wire.contains("abcdefgh1234"))
        assertFalse(wire.contains("CPU_PCT_MID"))
        assertTrue(wire.contains("\"domain\":\"limit\""))
        assertTrue(plan.instructions.contains("CPU_PCT_BIG"))
        val advice = recommendation(
            plan, "{\"summary\":\"温度适中，略降超大核上限。\",\"changes\":{\"CPU_PCT_BIG\":70,\"GPU_PCT\":80}}"
        )
        assertEquals("limit", (advice["domain"] as J.Str).value)
        assertEquals("domain", (advice["scope"] as J.Str).value)
        assertNull(advice["strategy"])
        assertNull(advice["target"])
        assertEquals(70, intAt(advice["changes"], "CPU_PCT_BIG"))
        assertEquals(80, intAt(advice["changes"], "GPU_PCT"))
        rejected { recommendation(plan, "{\"summary\":\"好\",\"changes\":{\"CPU_PCT_MID\":60}}") }
        rejected { recommendation(plan, "{\"summary\":\"好\",\"changes\":{\"CPU_PCT_BIG\":85}}") }
        rejected { recommendation(plan, "{\"summary\":\"好\",\"changes\":{\"BIG_OFFLINE\":1}}") }
        rejected { recommendation(plan, "{\"summary\":\"好\",\"changes\":{\"PERF_STRENGTH\":10}}") }
        rejected { recommendation(plan, "{\"summary\":\"好\",\"changes\":{\"GPU_PCT\":60},\"target\":\"com.example.app\"}") }
    }

    @Test fun smartDomainChecksTemperatureOrderAndBiasStep() {
        val config = linkedMapOf<String, Any?>(
            "FSM_BATTERY_BIAS" to 500, "FSM_LEARN_PROGRESS" to 400, "FSM_LEARN_RATE" to 150,
            "FSM_BOUNDS" to 1, "FSM_LEARN" to 1, "FSM_ALPHA" to 700,
            "FSM_TEMP_IN" to 47, "FSM_TEMP_OUT" to 44, "COOL_PERF" to 1, "CHARGE_SAVER" to 0,
            "DRAIN_HIGH" to 20
        )
        for (state in listOf("DEEP", "LIGHT", "MOD", "HEAVY", "SUSTAIN", "GAME")) {
            config["FSM_CPU_${state}_BIG"] = 70
            config["FSM_CPU_${state}_OTHER"] = 65
            config["FSM_GPU_$state"] = 60
        }
        val plan = planFor(domainInput("smart", config))
        assertEquals(29, plan.allowed.size)
        val advice = recommendation(plan, "{\"summary\":\"夜间待机多，降低恢复温度。\",\"changes\":{\"FSM_TEMP_OUT\":42}}")
        assertEquals(42, intAt(advice["changes"], "FSM_TEMP_OUT"))
        rejected { recommendation(plan, "{\"summary\":\"好\",\"changes\":{\"FSM_TEMP_OUT\":47}}") }
        rejected { recommendation(plan, "{\"summary\":\"好\",\"changes\":{\"FSM_BATTERY_BIAS\":1001}}") }
        rejected { recommendation(plan, "{\"summary\":\"好\",\"changes\":{\"DRAIN_HIGH\":4}}") }
        rejected { planFor(domainInput("smart", m("FSM_TEMP_IN" to 47, "FSM_TEMP_OUT" to 47))) }
        rejected { planFor(domainInput("smart", m("FSM_ALPHA" to 5000))) }
        rejected { planFor(domainInput("app", m("video_gpu" to 101))) }
    }

    @Test fun appDomainCoversCategoryCeilings() {
        val config = linkedMapOf<String, Any?>()
        for (category in listOf("video", "social", "reading", "news", "audio")) {
            config["${category}_cpu_little"] = 80
            config["${category}_cpu_big"] = 80
            config["${category}_gpu"] = 0
        }
        val plan = planFor(domainInput("app", config, null))
        assertEquals(15, plan.allowed.size)
        assertEquals("", plan.goal)
        assertFalse(plan.instructions.contains("untrusted preference data"))
        val advice = recommendation(
            plan, "{\"summary\":\"视频长时间播放，降低分类上限。\",\"changes\":{\"video_cpu_big\":70}}"
        )
        assertEquals(70, intAt(advice["changes"], "video_cpu_big"))
        rejected { recommendation(plan, "{\"summary\":\"好\",\"changes\":{\"music_gpu\":10}}") }
        rejected { recommendation(plan, "{\"summary\":\"好\",\"changes\":{\"video_cpu_big\":80}}") }
    }

    @Test fun domainDisallowsMixedWireShapes() {
        rejected {
            planFor(
                o(
                    "preference" to "balanced", "domain" to "limit", "telemetry" to m(),
                    "context" to m("device" to device, "config" to limitConfig),
                    "strategy" to m("version" to 3)
                )
            )
        }
        assertEquals("INVALID_TUNING_GOAL", code { planFor(domainInput("limit", limitConfig, " ")) })
        assertEquals("INVALID_TUNING_GOAL", code { planFor(domainInput("limit", limitConfig, "目标\u0007控制")) })
        assertEquals("INVALID_TUNING_GOAL", code { planFor(domainInput("limit", limitConfig, "目".repeat(161))) })
        assertEquals("INVALID_TUNING_GOAL", code { planFor(domainInput("limit", limitConfig, "目".repeat(159) + "😀")) })
        rejected { planFor(domainInput("profile", limitConfig)) }
        rejected { planFor(domainInput("limit", m("CPU_PCT_BIG" to 20))) }
        rejected { planFor(domainInput("limit", limitConfig + ("FSM_ALPHA" to 500))) }
    }

    // ------------------------------------------------------------ device shaping

    @Test fun longFrequencyTablesAreShortenedOnlyWhenNeeded() {
        val points = listOf(300000, 500000, 800000, 1100000, 1500000, 1800000, 2000000)
        val rows = (0 until 5).map { index ->
            m(
                "cores" to 2, "minKHz" to 300000, "maxKHz" to 2000000 + index * 100000,
                "capKHz" to 1500000, "oppsKHz" to points
            )
        }
        val big = m("soc" to "sm8850", "cpu" to rows)
        val full = promptDevice(jv(big) as J.Obj)
        val row = (full["cpu"] as J.Arr).items[0] as J.Arr
        assertEquals(5, (row.items[4] as J.Arr).items.size)
        assertTrue((row.items[4] as J.Arr).items.all { it is J.Num })
        val short = promptDevice(jv(big) as J.Obj, 3)
        val trimmed = ((short["cpu"] as J.Arr).items[0] as J.Arr).items[4] as J.Arr
        assertEquals(3, trimmed.items.size)
        assertEquals(300000, (trimmed.items.first() as J.Num).intValue())
        assertEquals(2000000, (trimmed.items.last() as J.Num).intValue())
        val none = promptDevice(jv(big) as J.Obj, 0)
        assertEquals(J.Null, ((none["cpu"] as J.Arr).items[0] as J.Arr).items[4])
        // Three policies keep their full table because the row count is small.
        val small = promptDevice(jv(m("soc" to "sm8850", "cpu" to rows.take(3))) as J.Obj)
        assertEquals(7, (((small["cpu"] as J.Arr).items[0] as J.Arr).items[4] as J.Arr).items.size)
    }

    // ------------------------------------------------------------ model list

    @Test fun modelListIsSanitised() {
        val listed = parseJ(
            "{\"object\":\"list\",\"data\":[{\"id\":\"gpt-4.1-mini\"},{\"id\":\"gpt-4.1-mini\"}," +
                "{\"id\":\"bad id\"},{\"id\":\"  padded  \"},{\"object\":\"model\"},\"deepseek-chat\",42]}"
        )
        assertEquals(listOf("gpt-4.1-mini", "deepseek-chat"), modelsFrom(listed))
        assertEquals(emptyList<String>(), modelsFrom(parseJ("{\"data\":\"nope\"}")))
        assertEquals(emptyList<String>(), modelsFrom(parseJ("[]")))
        assertEquals(emptyList<String>(), modelsFrom(parseJ("null")))
        val many = (0 until MODEL_LIMIT + 20).joinToString(",") { "{\"id\":\"m$it\"}" }
        assertEquals(MODEL_LIMIT, modelsFrom(parseJ("{\"data\":[$many]}")).size)
    }

    // ------------------------------------------------------------ whole wire audit

    @Test fun noIdentifierEverReachesAnyWire() {
        val inputs = listOf(
            syntheticInput(), kin("省电"), smartInput(), capInput(null),
            capInput(app("com.example.video", "video")), domainInput("limit", limitConfig)
        )
        for (input in inputs) {
            val plan = planFor(input)
            val body = bodyFor(plan, "gpt-4.1-mini")
            for (banned in listOf(
                "requestId", "abcdefgh1234", "installation", "installationId", "package", "Bearer", "com.example"
            )) {
                assertFalse("$banned leaked in ${plan.wire}", body.contains(banned))
            }
            assertTrue(body.length < 8192)
            // The wire is one JSON string inside the user message; it must survive a real round trip.
            assertTrue(parseJ(body) is J.Obj)
        }
    }
}
