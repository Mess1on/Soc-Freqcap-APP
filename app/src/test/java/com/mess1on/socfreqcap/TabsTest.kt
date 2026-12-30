// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.roundToInt

class TabsTest {
    @Test fun rootTabsDelegateBackToAndroidEvenAfterDetailPop() {
        val nav = Navigation()
        for (tab in mainTabs) {
            nav.open(tab.route)
            assertNull(nav.backTarget)
            assertFalse(nav.back())
            assertEquals(tab.route, nav.route)
            nav.open("global")
            assertEquals(tab.route, nav.backTarget)
            assertTrue(nav.back())
            assertEquals(tab.route, nav.route)
            assertNull(nav.backTarget)
        }
    }

    @Test fun previewTravelsPastHalfWidthAndCanReverseBeforeCommit() {
        for (width in listOf(720, 1080, 1440, 2560)) {
            fun progress(fraction: Float) = edgeProgress(width * fraction + 16f, 16, width)
            assertEquals(0f, progress(0f), 0f)
            assertTrue(progress(.50f) > .5f)
            assertTrue(progress(.70f) > progress(.50f))
            assertEquals(1f, progress(.90f), 0f)
            assertEquals(1f, progress(1f), 0f)
            assertTrue(progress(.10f) < .2f)
            assertEquals(0f, progress(-.1f), 0f)
        }
    }

    @Test fun predictiveTargetDoesNotPopUntilCommit() {
        val nav = Navigation()
        assertNull(nav.backTarget)
        nav.open("features")
        assertNull(nav.backTarget)
        nav.open("cfg_limits", position = 87)
        nav.open("cfg_fixed_scene", arg = "VIDEO", position = 94)
        val before = nav.history.map { it.copy() }
        repeat(12) { assertEquals("cfg_limits", nav.backTarget) }
        assertEquals(before, nav.history)
        assertTrue(nav.back())
        assertEquals("cfg_limits", nav.route)
        assertEquals("features", nav.backTarget)
        nav.open("sleep")
        nav.open("white")
        assertEquals("sleep", nav.backTarget)
        assertTrue(nav.back())
        assertEquals("apps", nav.backTarget)
        assertTrue(nav.back())
        assertNull(nav.backTarget)
    }

    @Test fun couiOutlineAndFillKeepTheSameGeometry() {
        val items = com.mess1on.socfreqcap.coui.NavGlyphs.items
        assertEquals(mainTabs.size, items.size)
        for (pair in items) {
            val idle = pair.outline.root.map { it as androidx.compose.ui.graphics.vector.VectorPath }
            val active = pair.filled.root.map { it as androidx.compose.ui.graphics.vector.VectorPath }
            assertTrue(idle.isNotEmpty())
            assertEquals(idle.map { it.pathData }, active.map { it.pathData })
            assertTrue(idle.all { it.fill == null && it.stroke != null })
            assertTrue(active.all { it.fill != null })
        }
        assertEquals("HomeOutline", items[0].outline.name)
        val tracks = items[1].outline.root.first() as androidx.compose.ui.graphics.vector.VectorPath
        val heights = tracks.pathData.filterIsInstance<androidx.compose.ui.graphics.vector.PathNode.MoveTo>()
            .map { it.y }.distinct()
        assertEquals("PersonOutline", items[3].outline.name)
        assertEquals(listOf(7f,17f), heights)
        assertEquals(3, items[1].filled.root.count()) // 一组轨道和两个旋钮
    }
    @Test fun routesLabelsAndIconsShareOneOrder(){
        assertEquals(listOf("home","features","apps","about"), mainTabs.map { it.route })
        assertEquals(listOf("概览","调控","应用","我的"), mainTabs.map { it.title })
        assertEquals(listOf("gauge","sliders","app","person"), mainTabs.map { it.icon })
        assertEquals(listOf(R.string.ia_home, R.string.ia_features, R.string.ia_apps, R.string.ia_about), mainTabs.map { it.label })
    }
    @Test fun legacyRoutesAndRepeatedJumpsStayWithinTwoScreens() {
        val nav = Navigation()
        nav.open("settings")
        assertEquals("about", nav.route)
        nav.open("theme")
        nav.open("wallpaper")
        assertEquals(listOf("about", "wallpaper"), nav.history.map { it.name })
        assertNotSame(roots.last(), nav.history.first())
        assertTrue(nav.back())
        assertEquals("about", nav.route)
        nav.open("policy")
        assertEquals("features", nav.route)
        assertEquals(1, nav.history.size)
        nav.open("cap", arg = "GPU", position = 91)
        assertEquals("cfg_freq", nav.route)
        assertEquals("GPU", nav.args)
        assertFalse(nav.open("cfg_freq", arg = "GPU"))
        for ((pane, owner) in listOf("cfg_limits" to "cfg_freq", "cfg_fas" to "fas",
            "cfg_learn" to "smart_settings", "cfg_temp" to "smart_settings")) {
            nav.open(pane)
            assertEquals(listOf("features", owner), nav.history.map { it.name })
            assertEquals(pane, nav.route)
        }
        nav.back()
        assertEquals("features", nav.route)
        assertEquals(91, nav.history.first().y)
    }
    @Test fun advancedRowsReturnToTheMatchingControls() {
        for ((owner, pane) in listOf("fas" to "cfg_fas")) {
            val nav = Navigation()
            nav.open("features")
            nav.open(if (owner == "fas") "cfg_games" else owner)
            assertEquals(owner, nav.route)
            nav.open(pane)
            assertTrue(nav.backWithinPage)
            nav.back()
            assertEquals(owner, nav.route)
            nav.back()
            assertEquals("features", nav.route)
        }
    }
    @Test fun fixedSceneStaysInLimits() {
        val nav = Navigation()
        nav.open("features")
        nav.open("cfg_limits")
        nav.open("cfg_fixed_scene", arg = "VIDEO", position = 129)
        assertEquals("cfg_freq", nav.history.last().name)
        assertTrue(nav.backWithinPage)
        nav.back()
        assertEquals("cfg_limits", nav.route)
        assertEquals("", nav.args)
        assertEquals(129, nav.history.last().y)
        nav.back()
        assertEquals("features", nav.route)
    }
    @Test fun selectedEditorsReturnToTheirOwnList() {
        val nav = Navigation()
        nav.open("features")
        for ((pane, arg, owner) in listOf(Triple("cfg_state", "HEAVY", "smart"), Triple("cfg_category", "video", "categories"))) {
            nav.open(pane, arg = arg)
            assertEquals(arg, nav.args)
            assertEquals(owner, nav.history.last().name)
            nav.back()
            assertEquals(owner, nav.route)
            assertEquals("", nav.args)
        }
        nav.open("sleep")
        assertEquals(listOf("apps"), nav.history.map { it.name })
        nav.open("white")
        assertEquals(2, nav.history.size)
        nav.back()
        assertEquals("sleep", nav.route)
        nav.back()
        assertEquals("apps", nav.route)
        nav.open("white")
        assertEquals(listOf("sleep", "white"), nav.history.map { it.route })
        assertFalse(nav.backWithinPage)
        nav.back()
        assertTrue(nav.backWithinPage)
    }
    @Test fun wizardStepsPreserveIdentityAndNeverRestorePendingSubmissions() {
        for (owner in listOf("ai", "ai_kin")) {
            val nav = Navigation()
            nav.open("apps")
            val arg = if (owner == "ai") "test.app" else "state:light"
            nav.open(owner, arg = arg)
            val page = nav.history.last()
            for (step in listOf("ai_pick", "ai_prompts", "ai_survey", "${owner}_review", "${owner}_preview")) {
                assertTrue(nav.open(step))
                assertTrue(nav.backWithinPage)
                assertSame(page, nav.history.last())
                assertEquals(2, nav.history.size)
                assertEquals(step, nav.route)
                assertEquals(arg, nav.args)
            }
            assertEquals(owner, restoredRoute(nav.route))
            nav.back()
            assertEquals(owner, nav.route)
            assertFalse(nav.backWithinPage)
            assertEquals(arg, nav.args)
            nav.back()
            assertEquals("apps", nav.route)
        }
    }
    @Test fun actionsStayScopedToTheirPages(){
        assertEquals(RefreshAction.BOOK,refreshAction(mainTabs[2].route,false,true,false))
        assertEquals(RefreshAction.RELOAD,refreshAction(mainTabs[1].route,false,true,false))
        for(tab in mainTabs){
            assertEquals(RefreshAction.CONFIRM,refreshAction(tab.route,true,false,false))
            assertEquals(RefreshAction.WAIT,refreshAction(tab.route,false,true,true))
        }
        assertEquals(RefreshAction.BOOK,refreshAction("apps",false,true,false))
    }
    @Test fun fullAndLimitedFeaturesStayReachableWithoutNewRootTabs(){
        val core=setOf("ai","policy","smart","smart_settings","monitor","energy",
            "cfg_freq","global","limiter","fas","sleep","threads","tuning")
        for(mode in listOf(null,"smart","cap")) for(cap in listOf(true,false)) for(restricted in listOf(true,false)){
            val groups=featureGroups(mode,cap,restricted,false,false)
            assertEquals(listOf(R.string.ia_common,R.string.ia_fixed,R.string.ia_smart,R.string.ia_other),groups.map{it.name})
            assertEquals(listOf("policy","ai","global"),groups.first().items.map{it.route})
            assertEquals("gauge", groups.first().items.first().icon)
            assertEquals("spark", groups.first().items[1].icon)
            val links=groups.flatMap{it.items}.map{it.route}
            assertEquals(core, links.toSet())
            assertEquals(links.size,links.distinct().size)
            val fixed = groups[1].items
            assertEquals(listOf("cfg_freq", "limiter", "fas", "threads", "tuning"), fixed.map { it.route })
            assertEquals(if (cap || restricted) R.string.ia_thread_view else R.string.ia_thread_hint, fixed[3].detail)
            assertEquals(if (cap || restricted) R.string.ia_kernel_view else R.string.ia_tuning_hint, fixed[4].detail)
            assertEquals(listOf("sleep", "energy"), groups.last().items.map { it.route })
            assertTrue(mainTabs.any { it.route == "apps" })
        }
    }
    @Test fun removedEntriesNeverProduceAnEditorOrAnAppLabel() {
        for (name in listOf("ai_profiles", restoredRoute("ai_profiles"))) {
            val nav = Navigation()
            nav.open("features")
            nav.open(name, arg = "profile:fast")
            assertEquals("ai", nav.route)
            assertEquals("", nav.args)
            assertFalse(nav.step)
            nav.back()
            assertEquals("features", nav.route)
        }
        for (system in listOf(true, false)) for (mode in listOf(null, "smart", "cap")) {
            val smart = featureGroups(mode, true, true, system, false)[2].items
            assertEquals(listOf("monitor", "smart", "smart_settings"), smart.map { it.route })
            assertEquals(if (mode == "smart") R.string.ia_gpu_states else R.string.ia_states_readonly, smart[1].detail)
        }
    }
    @Test fun preserveR2R3AndDraftHints(){
        val system=featureGroups("smart",true,true,true,true).flatMap{it.items}.associateBy{it.route}
        assertEquals("gpu", system.getValue("cfg_freq").icon)
        assertEquals(R.string.ia_draft, system.getValue("cfg_freq").detail)
        assertEquals(R.string.ia_observe, system.getValue("fas").detail)
        val down=featureGroups("cap",true,true,false,false).flatMap{it.items}.associateBy{it.route}
        assertEquals("cpu", down.getValue("cfg_freq").icon)
        assertEquals(R.string.ia_down_hint, down.getValue("cfg_freq").detail)
        assertEquals(R.string.ia_temp_hint, down.getValue("smart_settings").detail)
    }
    @Test fun plk110AndTabletKeepKinGlassDimensions(){
        val phone=TabLayout(1272,3.5f,1f)
        assertEquals(1176,phone.width);assertEquals(224,phone.height)
        assertEquals(42,phone.gap);assertEquals(266,phone.clearance)
        assertEquals(224,phone.header);assertEquals(56,phone.gutter)
        assertEquals(336,TabLayout(1024,1f,1f).width)
        assertEquals(212,TabLayout(1024,1f,1f).gutter)
    }
    @Test fun measuredSafeWidthUsesRealPixelsAndProtectsTapTargets(){
        for(d in listOf(1f,1.5f,2f,2.625f,3.5f,4f)) for(dp in 192..760){
            val safe=(dp*d).roundToInt();val spec=TabLayout(safe,d,1f)
            assertEquals(dp<220,spec.docked)
            assertTrue(spec.width in 1..safe)
            val occupied=if(spec.docked)0 else 2*(4*d).roundToInt()
            assertTrue((spec.width-occupied)/4f>=48*d-1)
            if(spec.docked){assertEquals(0,spec.gap);assertEquals(safe,spec.width)}
            else assertTrue(spec.width<=safe-(20*d).roundToInt())
        }
    }
    @Test fun largeTextAndNarrowWindowsDoNotSqueezeTheGrid(){
        assertEquals(2,TabLayout.columns(363,1f));assertEquals(1,TabLayout.columns(290,1f))
        assertEquals(1,TabLayout.columns(320,1.2f));assertEquals(1,TabLayout.columns(363,1.5f))
        assertEquals(64,TabLayout(360,1f,1.3f).height);assertEquals(76,TabLayout(360,1f,1.31f).height)
        assertEquals(24,TabLayout.iconDp(1.5f));assertEquals(20,TabLayout.iconDp(2f))
    }
    @Test fun r4HintsFollowEachGrant() {
        val st = fields("alive=1\ncpu_downonly=1\ncpu_control=downonly\ncap_only=1\nstrat=0\nr4_threads=1\nr4_limiter=1")
        val fixed = featureGroups("cap", true, true, false, false, st)[1].items.associateBy { it.route }
        assertEquals(R.string.ia_thread_hint, fixed.getValue("threads").detail)
        assertEquals(R.string.ia_limiter_hint, fixed.getValue("limiter").detail)
        assertEquals(R.string.ia_kernel_view, fixed.getValue("tuning").detail)
        assertEquals(R.string.ia_observe, fixed.getValue("fas").detail)
    }
}
