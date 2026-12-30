# UI 与核心对齐规范

> 后续维护者必读。**任何**新增/删除/改名配置项，都必须同时满足本文的三条铁律，否则视为不完整的提交。

---

## 一、三条铁律

### 1. 一个键，一个入口

同一个 `socfreq.conf` 键**只允许一个 UI 入口**。出现第二处就是 bug——两处各自显示缓存值，用户改 A 处、B 处不变，会以为是配置没生效。

历史踩坑记录：

| 键 | 曾经的错误做法 | 现在 |
|---|---|---|
| `CPU_PCT_*` / `GPU_PCT` | 性能强度卡 + 常态封顶卡 + 全局「日用调速」三处 | 只在「限频策略 → 频率上限」（`cfg_freq`） |
| `BIG_OFFLINE` | 智能策略「允许分类关核」+ 全局「核心控制」 | 限频策略「核心控制」；智能策略只留分类语义 |
| `TH_*` | 全局配置 + 温控与省电页 | 历史 WebUI 归属为智能温控；当前客户端仅开放 `FSM_TEMP_IN/OUT` |
| `QUIET_NIGHT*` | 智能设置 + 全局配置 | 只在「全局配置 → 低电与夜间」 |

### 2. UI 删掉的入口，核心必须同步停用

UI 不再暴露的键，核心要在 `load_cfg()` 末尾**固定默认值、不再读取 conf**，否则用户把旧 conf 带过来会得到「界面上找不到、但行为还在」的幽灵配置。

当前固定在 `load_cfg()` 末尾的（"UI 已移除的功能"段）：

```
CHG_UNCAP = 0        充电不限制（已移除功能）
TH_CAP    = 0        主动温控（已移除功能）
FSM_GAME_HINT = 1    游戏放开（固定开，不可配）
BG_LIGHT  = 0        后台常驻分组调节固定关闭
CAP_MIN_FOLLOW / CAP_MIN_LO/HI/PCT_LO/PCT_HI
CPU_MIN_PCT_BIG/MID2/MID/LITTLE
CPU_FLOOR_M / CAP_BACKEND
FSM_CPU_HI_IN/OUT、FSM_CPU_MOD_IN/OUT
FSM_GPU_GAME_IN/OUT、FSM_GPU_HI_IN/OUT
FSM_UP_S / FSM_DOWN_S / FSM_PAIR_S / FSM_WARMUP_S
FSM_DWELL_HEAVY_S / GAME_S / SUSTAIN_S / FSM_THERMAL_HOLD_S
FSM_JOINT / FSM_CUR_HEAVY / FSM_CUR_MOD
FSM_SKIN_HI/LO / FSM_ADPF_HI / FSM_HR_SOFT / FSM_HR_HARD
```

> **例外：`LIMITER` 不在这份清单里。** 它是活的配置项——旧版支持它的核心可在「调控 → 限频模式 → 辅助调速器」
> 使用开关。R4 未运行辅助调速器；已保存的配置仅供查看。
> 早期版本把它误列进来，文档（说不读）和实现（在读）就打架了。

### 3. UI 放出来的开关，核心必须有实现

反向也一样：UI 上能点的项，`socfreqd.c` 里必须有对应字段和逻辑。不允许「只写 conf、核心不读」的假开关。

判断方法：在 `socfreqd.c` 里搜 `cfg_get("<键>"`，搜不到就是假开关，要么补核心，要么把 UI 项置灰并标注「当前核心未接入」。

---

## 二、Android 客户端导航与字段归属

`Tabs.kt` 定义底栏和单列目录。`Navigation.kt` 维护根页和至多一个详情页；`MainActivity` 的液态玻璃和 `CouiHost` 的 `NavDisplay` 读取这份历史。详情之间跳转替换当前详情，返回到来源底栏，不额外压栈。页内选择和确认不算详情页。

概览、调控、应用、我的四个根页没有应用内返回目标，交由系统返回桌面或来源任务，不切换底栏。搜索、弹层、页内步骤和未保存确认优先处理。详情页随手势可完整露出上一页；取消不改变导航和草稿，提交只退一级。

| 底栏 | 入口与归属 |
|---|---|
| 概览 `home` | 实时读数、使用场景与状态只读；点击相应卡片前往唯一编辑页。受限核心不显示芯片预设。 |
| 调控 `features` | 单列四组。AI 调节独立首卡（包括未连接和预览），接调度模式、全局配置；限频模式含限频策略、辅助调速器、FAS、线程分配和内核参数调优；智能模式含监控、策略、设置、分类和画像；其他保留后台与休眠、统计。应用策略从底栏「应用」进入，守护与配置、诊断与日志从「我的」进入。上限明细仅从概览的「策略与读回明细」进入；频率域和调度模式在概览只展示。 |
| 应用 `apps` | 「应用 / 休眠」页内分段。应用负责归类；休眠负责深睡、巡检，白名单 `white` 是其唯一详情。 |
| 我的 `about` | 主题设置、自定义背景、游戏识别、隐藏最近任务卡片（仅 App 偏好）、守护与配置、诊断与日志、版本与支持；背景选择器恢复固定为 `about → wallpaper`。 |

### 旧路由和返回

| 旧 route | 现在的落点 |
|---|---|
| `settings`、`theme`、`wallpaper` | 分别为我的、主题详情、背景详情。忽略旧背景父级标记，保留选图结果和放弃确认。 |
| `cap`、`cfg_freq`、`cfg_limits` | `cfg_freq` 限频策略的上限 / 场景分段；`GPU` 或 `policyN` 参数用于优先显示该域。 |
| `cfg_threads`、`cfg_games`、`cfg_fas` | 线程与 FAS 高级调节由独立行打开，返回先回到所属页；参与游戏直接显示在 FAS 主页，旧 cfg_games 也到该页。仅观察设备展示会话读回，不提供主动调频参数。 |
| `cfg_state`、`cfg_category` | 智能策略、分类上限各自的页内选择，保留状态后缀或分类 ID，返回先关闭选择。 |
| `cfg_learn`、`cfg_temp` | 智能设置的曲线与学习 / 温控分段；受限核心不开放旧 CPU 学习参数。 |
| `sleep`、`white` | 应用页的休眠分段、深睡白名单；返回白名单的上一页仍是休眠。 |
| `ai_pick`、`ai_prompts`、`ai_survey`、`ai_review`、`ai_preview`、`ai_kin_review`、`ai_kin_preview` | AI/Kin 页内步骤。保持会话与目标、更新请求世代；返回先离开步骤。进程重建只恢复所属页，不重放采样、发送、预览或写入。额度 `quota` 从 AI 调节进入。 |

这里的路由是应用内标识，不新增对外 Intent 或模块命令。读回卡片、搜索结果和跨页快捷入口共用同一目标，不另存草稿。

### 字段表（按实际能力显示）

| 唯一编辑位置 | 字段 / 文件 |
|---|---|
| 调度模式 `policy` | `STRATEGY`；预设本身仍按原协议切到 `cap` |
| 辅助调速器 `limiter` | `LIMITER`、`LIMITER_APPS`、`LIMITER_SAMPLE` |
| 全局配置 `global` | `SCREEN_POLICY`、`CHG_UNCAP`、`AUTO_BATT`、`BATT_LOW`、`BATT_CRIT`、`BATT_CRIT_CUT`、`QUIET_NIGHT`、`QUIET_NIGHT_S/START/END`、`SYS_TUNE`、`BOOT_TRIM`、`BG_TRIM`、`BG_TRIM_INTERVAL` |
| 限频策略 `cfg_freq` · 频率上限 | `PERF_STRENGTH`、`CPU_PCT_BIG/MID2/MID/LITTLE`、`GPU_PCT`。整体强度和手动频点 / 百分比共用一个表单；仅对已映射域开放手动编辑。 |
| 限频策略 · 场景与核心 | `GPU_BOOST_OFF`、`BIG_OFFLINE`、`BIG_MIN`；CPU 下限由系统管理 |
| 线程分配 / 内核参数调优 | `THREAD_ALLOC`、`THREAD_ALLOC_GAME`、`THREAD_SCAN_SEC`、`THREAD_DELAY_SEC`、`THREAD_MAINT/IO/RENDER/WORK`；`KERNEL_TUNE`、`KT_CPUSET`、`KT_HISPEED`、`KT_UP*`、`KT_DN*` |
| FAS 帧感调频 | `FAS_ENABLED`、`FAS_OBSERVE`、`FAS_MARGIN_60_X10`、`FAS_TARGET_PM`、`FAS_LOW_FPS`、`FAS_CORRECT`；`fas_game` 调整参与标记，不改游戏名单 |
| 智能策略 `smart` | 六态 `FSM_CPU_<状态>_BIG/OTHER`、`FSM_GPU_<状态>` |
| 智能设置 `smart_settings` | `FSM_BOUNDS`、`FSM_LEARN`、`FSM_ALPHA`、`FSM_BATTERY_BIAS`、`FSM_LEARN_PROGRESS/RATE`、`COOL_PERF`、`CHARGE_SAVER`、`DRAIN_HIGH`、`FSM_TEMP_IN/OUT` |
| 分类上限 `categories` | `app_categories.conf` 的分类 CPU/GPU 值；不是应用归类 |
| 应用 / 休眠 | `APP_PROFILE`、`CAMERA_HOLD`、`CAMERA_HOLD_PCT`、应用名单与场景；`SOFF_INTERVAL`、`IDLE_INTERVAL`、`GAME_DND`、深睡与白名单 |
| 游戏识别 / 诊断与日志 / 守护与配置 | `FG_ACC`、`PROBE_CADENCE` / `LOG_VERBOSE` / 运行控制、导入导出和恢复默认 |

智能监控、统计和上限明细只展示读回或跳转。AI 建议、画像授权与覆盖仍走既有预览、校验和确认流程，不是第二套手工配置页。

## 三、模式与能力约束

- 固定模式专属的联动强度与预设、场景控制、线程和 FAS 由 `pCap` 等原有能力检查控制；智能专属的六态、学习和温控由 `pSmart` 控制。两种模式共用的手动天花板保持原 `cfg_freq` 的策略一致性校验，不用预设切换智能模式。
- 旧 `capOnly` 仅展示核心控制、线程、内核和辅助调速器，不开放写入；未提供调节能力时 FAS 仅观察，游戏排除名单仍可调整。R1 Next Preview1 在固定限频且能力与配置校验通过时，手动打开 FAS 直接提交自动控制；高级页只保存目标帧率微调（‰）、实时修正（禁用、平均延迟、温度感知）和余量偏移（MHz），不改总开关和授权。FAS 优先于当前游戏的线程分配。`ktune_info` 的 `supported` 只表示存在节点，不能作为守护写入授权；`restrictedCpu` 不提供预设、整体强度或旧 CPU 调优。系统接管时只编辑 GPU，`downOnlyCpu` 仅在映射有效时允许分簇 CPU Max，Min、WALT 和调速器归系统。
- 预览、未连接、忙碌时不允许模块写入。导航本身不调用写接口，不放宽写前复核、确认或写后回读。

## 四、使用场景

- 有作者预设时选择省电（`sav`）或均衡（`bal`），确认后调用 `preset_apply`。只有 `preset_get` 返回 `none=1` 才沿用原有通用省电分支。
- 未读取预设前不猜测档位。读取后按可用域逐一匹配；不匹配显示「自定义」，不是第三个可点击预设。手动设置仍由核心清除强度联动。

## 五、提交前检查与构建

- 核对每个变更键的核心读取、真实写入、能力限制和唯一手动编辑位置。检查旧路由、系统返回、双风格与中英文，重点确认恢复不会重复提交。
- 从本仓库根目录使用 Gradle；`:app` 和 `:couiui` 为同级模块。独立预览版不包含核心，不依赖旧 WebUI 资产。

```sh
sh gradlew --no-daemon -PsocPreview=true :app:testDebugUnitTest :app:assembleDebug
```

发布与签名见 [README](../README.md)。
