# Soc-Freqcap-APP 信息架构现状审计

更新时间：2026-12-21（Asia/Shanghai）  
审计基线：`Soc-Freqcap-APP` GitHub `main`，HEAD `d395a856deceda143cbc6891c3bf948e4964997f`（`fix: align restricted-mode scene controls`）。

> 本文件是第一步只读审计产物。当前没有修改业务代码、路由或 UI。下一步目标信息架构方案需用户确认后才能实施。

## 0. 审计范围与方法

已读取：

- `AGENTS.md`
- `.claude/skills/coui-app/SKILL.md`
- COUI skill 的 `references/components.md`、`scaffold.md`、`migration.md`、`pitfalls.md`
- `README.md`
- `docs/UI-CORE-ALIGNMENT.md`
- Native Activity 路由、液态玻璃渲染声明块、COUI `SocPanel` / `NavGlyphs`
- 老版 WebUI `main/webroot/index.html`（下载到临时审计输入后已移除，不作为工程源码）
- ui-ux-pro-max 的移动端导航、返回行为、底栏数量、触控目标与渐进披露规则

源码同步核验：本地 App 目录共 161 个远端 Git blob，和上述 HEAD **161/161 完全一致**，没有本地偏差或缺失文件。

ui-ux-pro-max 检索得到的直接相关规则：

- Mobile Back Button：返回必须保留可预测历史。
- Sticky Navigation：固定底栏必须为内容预留空间，不能遮挡内容。
- Bottom navigation：主导航最多 5 项，必须有图标和文字。
- Progressive disclosure：高级选项应渐进披露，不能把低频设置与高频入口混在首屏。
- Jetpack Compose 专项查询没有命中内置数据库，以下实现约束以仓库 COUI 2.3.0 skill 和通用移动端规则为准。

## A. 完整路由表

约定：

- 栈深度按“底栏根页 = 1，进入一个页面 = +1”计算。
- “典型深度”只记录最短常规入口；同一路由的最深链路另在 B 节列出。
- `只读/跳转` 表示该入口不是第二个写入点；但当前部分首页快捷入口直接进入编辑页，已在 D 节标记。
- 液态与 COUI 均复用 `MainActivity.drawRoute()` 和同一批业务声明块，因而大多数页面的业务结构一致；`主题设置` 是显式的 COUI 专用页面分支，存在额外布局差异。

### A1. 四个底栏根页

| route | 标题 | 进入/典型深度 | 多处可达 | 绑定配置/数据 | 液态 / COUI 一致性（文件:行） |
|---|---|---|---|---|---|
| `home` | 首页 / 概览 | 底栏，1 | 否 | 只读 `status`、`cores`、最近 40 点；读回快捷入口 | 共享 `drawHome()`；液态 `Dashboard.kt:200-275`，COUI `CouiHost.kt:153-225`，结构基本一致 |
| `features` | 功能 | 底栏，1 | 否 | 无直接写入；入口目录 | 液态/COUI共享 `Features.kt:16-28`，分组和入口顺序一致 |
| `apps` | 应用 | 底栏，1 | `policy`、`fas`、`cfg_limits`、首页场景入口均可跳入 | `APP_PROFILE`、`CAMERA_HOLD`、`CAMERA_HOLD_PCT`；`games.txt`、`app_modes.conf`、`app_categories.conf` | 共享 `AppsBook.kt:266-365`；COUI 搜索/行组件为 `SocPanel.kt`，语义一致 |
| `about` | 关于 / 我的 | 底栏，1 | 否 | 无核心配置；包含设置、主题、支持、模块信息 | 共享 `Preferences.kt:154-200`；名称与老 WebUI“我的”不一致，见 C/D |

### A2. 设置与维护路由

| route | 标题 | 进入/典型深度 | 多处可达 | 绑定配置/数据 | 液态 / COUI 一致性（文件:行） |
|---|---|---|---|---|---|
| `settings` | 设置 | `about → 设置`，2 | 否 | App 偏好、外观入口、权限/日志/守护入口 | 液态 `Preferences.kt:210-224`；COUI 仍由同一声明块生成，但标题栏动作另有 `CouiHost.kt:122` |
| `theme` | 主题设置 / 外观 | `about → 主题设置` 或 `about → 设置 → 主题设置`，2/3 | 是 | App 偏好：`scheme`、强调色、`uiStyle`、`glass/couiBlur`、`motion`、`motionLevel` | 液态 `Preferences.kt:48-82`；COUI 独立 `Appearance.kt:42-119`，控件结构相近但不是同一渲染声明块 |
| `wallpaper` | 自定义背景 | `about → 主题设置 → 背景`，3；也可从 `设置` 或 `主题设置` 直达 | 是 | App 私有背景文件与 `PaperStyle`，不写模块 | 路径由 `Tabs.kt:15-21` 与 `BackgroundEditor.kt:57-80` 重建；当前允许深度 3/4，见 B |
| `support` | 支持作者 | `about → 支持作者`，2 | 否 | 无 | 共享 `Preferences.kt:201-208` |
| `access` | 游戏识别 | `about → 设置 → 游戏识别`，3 | 否 | `FG_ACC`、`PROBE_CADENCE`，以及系统无障碍授权 | `Preferences.kt:84-100`，两渲染器共享声明块 |
| `manage` | 守护管理 / 守护与配置 | `home → 守护管理` 或 `about → 设置 → 守护与配置`，2/3 | 是 | `pause/resume/restart/safemode_off`；配置导入/导出/恢复默认 | `CouiHost.kt:218-223`、`Preferences.kt:101-153`；同一业务入口，但首页是第二个跳转入口 |
| `logs` | 运行日志 / 诊断与日志 | `about → 设置 → 运行日志`，3 | 否 | `LOG_VERBOSE`，日志读取/导出 | `Preferences.kt:17-46`；老用户名称“诊断与日志”未保留 |
| `quota` | AI 调节额度 | `about → 设置 → AI 调节额度` 或 `ai → AI 调节额度`，3 | 是 | Guest quota 本地状态/云服务额度；不写核心配置 | `Preferences.kt:220`、`Studio.kt:116` |

### A3. 调度、策略与监测路由

| route | 标题 | 进入/典型深度 | 多处可达 | 绑定配置/数据 | 液态 / COUI 一致性（文件:行） |
|---|---|---|---|---|---|
| `policy` | 调度模式 | `features → 调度模式`，2；首页也可达 | 是 | `STRATEGY`（`cap` / `smart`） | `Policy.kt:74-110`；首页/COUI快捷入口为只读展示后跳转，但均可进入编辑页 |
| `smart` | 智能策略 | `features → 智能策略`，2；`policy → 智能策略` | 是 | `FSM_BOUNDS`、六态 `FSM_CPU_*` / `FSM_GPU_*`、智能设置键 | `PolicySmart.kt:10-40` |
| `cfg_state` | 六态具体档位 | `features → 智能策略 → 某状态`，3 | 否 | 对应 `FSM_CPU_<STATE>_*`、`FSM_GPU_<STATE>` | `PolicySmart.kt:44-83` |
| `cfg_learn` | 曲线与学习 | `features → 智能策略 → 曲线与学习`，3 | 否 | `FSM_BOUNDS`、`FSM_LEARN`、`FSM_ALPHA`、`FSM_BATTERY_BIAS`、`FSM_LEARN_PROGRESS`、`FSM_LEARN_RATE`、`COOL_PERF`、`CHARGE_SAVER`、`DRAIN_HIGH` | `PolicySmart.kt:85-112` |
| `cfg_temp` | 温度与负载 / 智能温控 | `features → 智能策略 → 智能温控`，3 | 否 | `FSM_TEMP_IN`、`FSM_TEMP_OUT`，以及温控相关读回 | `PolicySmart.kt:114-126` |
| `global` | 全局配置 | `features → 全局配置`，2 | 否 | `LIMITER`、`LIMITER_APPS`、`LIMITER_SAMPLE`、`AUTO_BATT`、`BATT_LOW`、`BATT_CRIT`、`BATT_CRIT_CUT`、`QUIET_NIGHT*`、`SYS_TUNE`、`BOOT_TRIM`、`BG_TRIM*` | `PolicyGlobal.kt:4-54` |
| `cap` | 限频策略 | `features → 限频策略`，2；`policy → 限频策略` | 是 | `PERF_STRENGTH`、`CPU_PCT_*`、`GPU_PCT`、`GPU_BOOST_OFF`、`BIG_OFFLINE`、`BIG_MIN` | `PolicyCap.kt:9-64`；与 `cfg_freq` 存在同键编辑重叠，见 D |
| `cfg_freq` | CPU / GPU 上限 / GPU 上限 | 首页、功能、读回、限频策略、监控、性能画像均可达，通常2 | 多处 | `CPU_PCT_BIG/MID2/MID/LITTLE`、`GPU_PCT`；读回 `CPU Max/GPU` | `FrequencyPage.kt:9-96`；当前是实际编辑页，不是纯只读详情 |
| `cfg_limits` | 场景与交权 / 场景与核心控制 | `features → 限频策略 → 场景与交权`，3 | `cap` 内部可达 | `SCREEN_POLICY`、固定模式的 `GPU_BOOST_OFF`、`BIG_OFFLINE`、`BIG_MIN` | `PolicyCap.kt:63-91` |
| `monitor` | 智能监控 / 实时监控 | 首页或功能直接2；智能策略内也可达 | 是 | 只读 `fsm/alpha/temp/psi/cur/batt/screen/cpucap_*` | `Monitor.kt:15-120`，首页主卡跳转 `Dashboard.kt:191-218` |
| `energy` | 能耗统计 / 统计 | 功能或首页快捷入口，2 | 是 | 只读能耗统计字段 | `Monitor.kt:15-40`、`Dashboard.kt:259-261`；旧名“统计”未保留 |
| `readback` | 上限明细 / 策略与读回明细 | 功能、首页、监控、频率页均可达，2/3 | 是 | 只读目标/实际读回；首页还有可编辑 `cfg_freq` 快捷入口 | `Monitor.kt:41-110`、`Dashboard.kt:239-256` |

### A4. 限频、线程与 FAS 路由

| route | 标题 | 进入/典型深度 | 多处可达 | 绑定配置/数据 | 液态 / COUI 一致性（文件:行） |
|---|---|---|---|---|---|
| `tuning` | 内核参数调优 | `features → 内核参数调优`，2 | 否 | `KERNEL_TUNE`、`KT_CPUSET`、`KT_HISPEED`、`KT_UP*`、`KT_DN*` | `PolicyCap.kt:93-115` |
| `threads` | 线程分配 | `features → 线程分配`，2 | 否 | `THREAD_ALLOC`、`THREAD_ALLOC_GAME` | `PolicyCap.kt:117-136` |
| `cfg_threads` | 线程高级调节 | `features → 线程分配 → 高级调节`，3 | 否 | `THREAD_SCAN_SEC`、`THREAD_DELAY_SEC`、`THREAD_MAINT/IO/RENDER/WORK` | `PolicyCap.kt:138-163` |
| `fas` | FAS 帧感调频 / FAS 帧率观察 | 功能或监控/场景，2/3 | 是 | `FAS_ENABLED`、`FAS_OBSERVE`；FAS 状态只读 | `PolicyFas.kt:20-67` |
| `cfg_games` | 参与游戏 | `features → FAS → 参与游戏`，3 | 否 | `fas_games` / `fas_game` 参与标记；不等同于应用场景 `games.txt` | `PolicyFas.kt:49-64`、`PolicyApps.kt:22-64` |
| `cfg_fas` | FAS 高级调节 | `features → FAS → 高级调节`，3 | 否 | `FAS_MARGIN_60_X10`、`FAS_TARGET_PM`、`FAS_LOW_FPS`、`FAS_CORRECT`、`FAS_OBSERVE` | `PolicyFas.kt:69-90` |

### A5. 应用分类与 AI / Kin 路由

| route | 标题 | 进入/典型深度 | 多处可达 | 绑定配置/数据 | 液态 / COUI 一致性（文件:行） |
|---|---|---|---|---|---|
| `categories` | 分类上限 | `features → 分类上限`，2；`smart → 分类上限`，3 | 是 | `app_categories.conf` 分类上限 | `PolicyApps.kt:94-132` |
| `cfg_category` | 某分类上限 | `features → 分类上限 → 分类`，3 | 否 | 对应分类 `cpu_little/cpu_big/gpu` | `PolicyApps.kt:94-132` |
| `ai` | AI 调节 | 功能顶部、首页右上角、应用单应用、智能设置，通常2 | 多处 | AI 采样/建议/覆盖；不直接新增模块键 | `Features.kt:17`、`MainActivity.kt:350`、`Studio.kt:85-170` |
| `ai_profiles` | 性能画像 | 功能、调度/频率页面均可达，2/3 | 是 | 性能画像本地/模块 AI profile 状态；受 `STRATEGY` 和能力限制 | `ProfilePage.kt:93-372` |
| `ai_kin` | 智能目标 | `features → 智能策略 → 智能目标`，3；状态/分类页也可达 | 是 | Kin 目标、硬件快照、预览请求；不改变 UI 字段归属 | `KinStudio.kt:1-150`、`PolicySmart.kt:18-56` |
| `ai_pick` | 选择应用 | `ai → 调节单个应用`，3 | 否 | 只读应用目录与目标包名 | `Studio.kt:111`、`AppsBook.kt:229` |
| `ai_prompts` | 调节目标 | `ai → 调节目标`，3 | 否 | AI 请求草稿 | `Studio.kt:168-170` |
| `ai_survey` | 问答调优 | `ai → 问答调优`，3 | 否 | AI 本地问卷状态 | `Studio.kt:163`、`StudioAdvice.kt:102-112` |
| `ai_review` | 发送前核对 | `ai → AI 调节 → 核对`，3 | 否 | AI 待发送请求；确认后写入已有业务逻辑 | `StudioAdvice.kt:54-99` |
| `ai_preview` | 参数预览 | `ai → AI 调节 → 预览`，3 | 否 | AI 草稿/预览 | `Studio.kt:146`、`StudioAdvice.kt:102-148` |
| `ai_kin_review` | Kin 发送前核对 | `ai_kin → 核对`，3 | 否 | Kin 待发送请求 | `KinAdvice.kt:84-129` |
| `ai_kin_preview` | Kin 调节预览 | `ai_kin → 预览`，3 | 否 | Kin 预览/确认状态 | `KinAdvice.kt:122-189` |

## B. 深度 ≥ 3 链路清单

以下按“用户实际需要经过的页面”列出，页面栈深度超过 2 的原因均为当前显式 `go()` 继续 push 页面；没有页内折叠/底部弹层合并。

### B1. 明确的设置/背景深链

1. `关于 → 设置 → 游戏识别`：`about → settings → access`，深度 3。  
   根因：关于页承载了设置入口，设置页再承载权限入口。
2. `关于 → 设置 → 后台与休眠`：`about → settings → sleep`，深度 3。  
   根因：休眠同时又从功能页、应用页出现，设置页是第三个入口。
3. `关于 → 设置 → AI 调节额度`：`about → settings → quota`，深度 3。  
   根因：AI 页和设置页各有额度入口。
4. `关于 → 设置 → 守护与配置`：`about → settings → manage`，深度 3；首页又能直接到 `manage`。  
   根因：关于页隐藏了运行维护，而首页又做了快捷跳转。
5. `关于 → 设置 → 运行日志`：`about → settings → logs`，深度 3。  
   根因：诊断类低频入口被放入两层“关于/设置”。
6. `关于 → 主题设置 → 自定义背景`：`about → theme → wallpaper`，深度 3。
7. `关于 → 设置 → 自定义背景`：`about → settings → wallpaper`，深度 3。
8. `关于 → 设置 → 主题设置 → 自定义背景`：`about → settings → theme → wallpaper`，深度 4。  
   根因：`BackgroundEditor.restore()` 根据历史路径重建父页面，`wallpaperStack()` 明确保留了两套父级路径；同时设置页和主题页都放了背景入口。

### B2. 调度与智能深链

9. `功能 → 调度模式 → 限频策略 → 调频上限`：`features → policy → cap → cfg_freq`，深度 4。  
   备注：功能页本身已有 `cfg_freq` 与 `cap` 入口，调度模式页又重复给出下一步。
10. `功能 → 调度模式 → 智能策略 → 六态上限`：`features → policy → smart → cfg_state`，深度 4。  
11. `功能 → 调度模式 → 智能策略 → 曲线与学习`：深度 4。
12. `功能 → 调度模式 → 智能策略 → 智能温控`：深度 4。
13. `功能 → 调度模式 → 智能策略 → 智能目标 → Kin 预览/核对`：至少深度 5。  
   根因：智能策略页、状态页、Kin 页面和确认页面连续 push；`PolicySmart.kt:18-69`、`KinStudio.kt:82-124`。
14. `功能 → 智能策略 → 分类上限 → 某分类上限`：`features → smart/categories → cfg_category`，深度 4；从功能直接分类时为深度 3。  
15. `功能 → 智能策略 → 智能目标 → 发送前核对/调节预览`：深度 4。  
16. `功能 → 限频策略 → 场景与交权`：`features → cap → cfg_limits`，深度 3。
17. `功能 → 限频策略 → FAS → 参与游戏/高级调节`：深度 4。  
18. `功能 → 线程分配 → 线程高级调节`：`features → threads → cfg_threads`，深度 3。
19. `功能 → FAS → 参与游戏/高级调节`：`features → fas → cfg_games/cfg_fas`，深度 3。

### B3. 应用与 AI 深链

20. `应用 → 深度睡眠 → 深睡白名单`：`apps → sleep → white`，深度 3。  
   根因：应用页同时展示深睡入口，深睡页再把白名单拆成新页。
21. `应用 → 单应用 AI 调节 → 选择应用/预览/核对`：至少深度 3。  
22. `功能 → AI 调节 → 选择应用/问答/预览/核对`：深度 3；AI 页内的向导状态再以 push 方式切换页面。
23. `功能 → AI 调节 → 发送前核对 → 参数预览`：代码中以 `back(); go("ai_preview")` 主动重排栈，但仍属于显式页面级向导。

### B4. 深度根因归类

- **路由嵌套**：`MainActivity.go()` 每次给 `history` 追加 `Screen`；`back()` 只移除最后一项（`MainActivity.kt:277-288`）。这是所有 `features → policy → ...` 深链的直接根因。
- **渲染器同步而非独立导航**：COUI `CouiHost.render()` 把同一 `history` 映射成 `NavDisplay` back stack（`CouiHost.kt:89-139`），液态渲染器也复用同一历史。因此两套渲染器没有不同的深度策略，整改必须先改共享历史/入口。
- **页内再 push**：AI/Kin 向导通过 `go("ai_review")`、`go("ai_preview")`、`go("ai_kin_review")` 等将步骤全部做成页面，而不是同页分段或 Overlay。
- **父页面重复**：设置、主题、背景三者互相可达，`BackgroundEditor` 为历史恢复保留了 3 条合法路径，但其中一条达到 4 层。

## C. 老版 → 新版映射表

老 WebUI 的确切基线：

- 底栏：`概览 / 调控 / 应用 / 我的`
- 调控 `funcGrid` 四组 11 个 tile
- 概览 `省电 / 均衡 / 自定义` 使用场景分段
- 应用 `应用 / 休眠` 分段与搜索

| 老版入口 | 当前新 route | 当前从底栏起点击 | 当前问题 | 目标审计结论 |
|---|---|---:|---|---|
| 概览 | `home` | 0 | 现有首页主卡和读回保留；使用场景分段未恢复为概览首屏显式入口 | P0；应恢复“使用场景”只读状态/跳转入口，编辑唯一落到 `cap/cfg_freq` |
| 调控 | `features` | 0 | 名称改成“功能”，首屏是 16 行/3 组设置目录，不是老版 4 组宫格；AI 卡单独置顶 | P0；改名“调控”，恢复四组、P0 首屏宫格/紧凑卡目录 |
| AI 调节 | `ai` | 1 | 可从调控顶部、首页右上角、应用页、智能策略进入；AI 内还有 5 个步骤页 | P1/P2；保留熟名，向导在同一页分段/底部面板；额度只保留 AI 页入口 |
| 全局配置 | `global` | 1 | 当前在设备调优组；入口可见但低于前两组 | P1；放入调控“AI 调节 · 全局配置”组，老名保留 |
| 限频策略 | `cap` | 1 | 当前设备调优组，进入后又有 `cfg_freq` 与 `cfg_limits` | P0；调控首屏可见；父页聚合频率/场景，避免再 push |
| 线程分配 | `threads` | 1 | 当前设备调优组尾部；`cfg_threads` 再下一级 | P2；移入“限频模式”高级折叠，父页内展开高级调节 |
| 内核参数调优 | `tuning` | 1 | 当前设备调优组尾部 | P2；进入高级区，保留原名/搜索词 |
| FAS 帧感调频 | `fas` | 1 | 当前可见，但会再到 `cfg_games/cfg_fas` | P1/P2；保留 FAS 名称，参与游戏与参数在父页分段/底部面板 |
| 智能监控 | `monitor` | 1 | 设备监测组可见；首页实时卡另有跳转 | P0/P1；首页仅只读跳转，功能入口保留一个 |
| 智能策略 | `smart` | 1 | 智能调度组可见，调度模式页重复出现 | P1；保留一个编辑入口；调度模式页只读状态+跳转 |
| 智能设置 | 当前拆成 `cfg_learn` + `cfg_temp` + `global` 部分 | 1→3 | 没有名为“智能设置”的单一入口，字段分散 | P1；恢复一个父页/分段语义，子项页内展开 |
| 统计 | `energy` | 1 | 新名为能耗统计，首页也有快捷入口 | P1；改名“统计”（副标题保留能耗说明），首页只读跳转 |
| 后台与休眠 | `sleep` | 1 | 功能、设置、应用三处可达；白名单再 push | P0/P1；只保留调控入口和应用页“休眠”分段，设置页移除可编辑重复入口 |
| 诊断与日志 | `logs` | 1→3 | 藏在关于→设置，名称改为运行日志 | P2；改名“诊断与日志”，移到调控“其他”组 |
| 其他设置 | 当前没有同名父路由；能力散在 `manage/settings/theme/access` | 1→3 | 设置、守护、主题、权限混在“关于”下 | P1/P2；“我的”页集中设备与维护，单一入口 |

老版共 11 个 tile 的落点：

1. AI 调节 → `ai`
2. 全局配置 → `global`
3. 限频策略 → `cap`
4. 线程分配 → `threads`
5. 内核参数调优 → `tuning`
6. FAS 帧感调频 → `fas`
7. 智能监控 → `monitor`
8. 智能策略 → `smart`
9. 智能设置 → 目标父页（当前 `cfg_learn/cfg_temp/global` 的合并语义）
10. 统计 → `energy`
11. 后台与休眠 → `sleep`

## D. 重复与歧义清单

### D1. 可编辑入口重复

| 功能/键 | 当前重复位置 | 结论 |
|---|---|---|
| `CPU_PCT_*` / `GPU_PCT` | `cap` 的性能强度/分簇滑杆；`cfg_freq` 的频点/百分比；首页读回行点击后进入 `cfg_freq`；频率页又提供 `性能画像/智能目标/读回` | `cfg_freq` 与 `cap` 都是写入口，违反“一键一个编辑入口”的意图。需要保留一个统一编辑页；快捷入口只读或跳转。 |
| `SCREEN_POLICY` | `cap → cfg_limits`；`cfg_limits` 是独立编辑页 | 只有一处实际写入，但父页再套一层。应并入限频策略父页分段。 |
| `FAS_ENABLED` | `fas`；老 WebUI 的 FAS 入口语义；`Snapshot.kt` 只读状态 | `fas` 是唯一编辑入口，老入口不是独立实现；保留 `FAS` 熟名。 |
| `FAS_MARGIN_*`、`FAS_TARGET_PM`、`FAS_LOW_FPS` | `cfg_fas` | 单一写入口，但被多余的 `fas → 高级调节` 链路包裹。 |
| `THREAD_*` | `threads` 基础开关；`cfg_threads` 高级参数 | 键分属不同层级但同一功能，应该成为 `threads` 父页内展开区，避免第三级。 |
| `FSM_*` | `smart` 六态、`cfg_state` 单态、`cfg_learn`、`cfg_temp`、`ai_kin` | 不是同一键重复写入，但用户必须在四个层级间跳转，信息架构分散。应合并为智能策略父页内分段/向导。 |
| `app_categories.conf` | `categories` 列表、`cfg_category` 详情、应用页场景选择 | 应用页的分类归类是应用策略写入；分类上限是唯一上限写入。两者需明确区分，标题/副标题不能混淆。 |
| `SOFF_INTERVAL/IDLE_INTERVAL` | `sleep` | 只有 `AppsBook.drawSleepBook()` 写入，入口重复但可合并。 |
| `LIMITER*`、`AUTO_BATT`、`QUIET_NIGHT*` | `global` | 单一写入页，当前位置不符合老版“全局配置”首屏习惯。 |

### D2. 只读快捷方式 / 跳转入口

- 首页读回域点击 `cfg_freq`：当前看起来像读数点击，实际进入编辑页。应明确为“查看/编辑上限”并与唯一编辑页绑定。
- 首页“策略与读回明细”进入 `readback`：只读，合理；但 `readback` 中的“设置 CPU Max”又能到 `cfg_freq`，必须保留只读/跳转分层。
- 首页“调度模式”“能耗统计”“守护管理”：是跳转快捷方式，不是第二套写入逻辑；应继续保留为只读卡片/跳转，但不要在首页显示可编辑控件。
- 监控页“设置 GPU 上限”、性能画像页受限模式入口、频率页底部链接：都是跳转到 `cfg_freq` 的快捷方式，需统一文案说明“前往唯一上限编辑页”。

### D3. 标题/落点歧义

1. 底栏 `features` 标题“功能”信息量低；老 WebUI 的 `调控` 更符合用户预期。
2. 底栏 `about` 里放了设置、主题、权限、日志、守护，实际语义是“我的/设备与维护”，不是“关于”。
3. 底栏 `features` 和 `apps` 都使用 `app` 图标（`Tabs.kt:10-11`），COUI `NavGlyphs` 已经用 `tune/grid` 几何，液态仍从 `mainTabs.icon` 读 `app`，两套渲染器存在图标语义不一致。
4. `应用策略` route 实际落在底栏“应用”页（`go("apps", "应用")`），标题与功能落点混淆；保留“应用策略”作为副标题/搜索词即可。
5. `FAS` 在 capOnly 下显示“FAS 帧率观察”，老名“FAS 帧感调频”消失；应保留旧名并用副标题说明“当前仅观察”。
6. `energy` 显示“能耗统计”，老用户入口叫“统计”；建议标题改为“统计”，副标题保留“亮屏与待机耗电”。
7. `logs` 显示“运行日志”，老用户入口叫“诊断与日志”；建议改为“诊断与日志”。
8. `global` 在受限模式只显示“低电与夜间设置”，但用户仍按“全局配置”寻找；应保留标题，副标题说明当前可用字段。

### D4. 两套渲染器差异

- **入口位置**：液态和 COUI 业务声明块基本共享，这是优点；但 COUI `SocPanel` 对 `theme` 进行独立 `CouiAppearance` 分支，主题页不是同一份 `Element` 行结构。
- **导航图标**：液态 `LiquidDock` 从 `mainTabs` 直接使用 `gauge/app/app/info`（`LiquidDock.kt:12`）；COUI `NavGlyphs.items` 使用 Home/Tune/Grid/Info。应用与调控的液态图标都为 `app`，语义不对齐。
- **标题资源**：COUI 底栏使用 `shell_home/features/apps/about`，液态使用 `MainTab.title` 硬编码中文；中英文切换时两套渲染器的底栏文案不会同源。
- **搜索**：COUI 使用 `TopAppBarSearchBar` 绑定搜索状态；液态应用/白名单仍使用 `searchBook()` 输入对话框。入口位置和交互不同，违反“材质差异而非信息架构差异”的目标。
- **主题/背景路径**：液态由 `BackgroundEditor` 重建历史；COUI 主题页直接 `onWallpaper`，回到同一 Activity 历史，但页面栈仍由共享 `history` 推进。
- **固定底栏**：COUI 已有 `FloatingNavigationBarScrim`；液态由 `LiquidDock` 自己处理底栏和内容 clearance。两者的视觉材质可以不同，但应共享同一四页命名、顺序和入口语义。

## E. 主次划分

### P0：每天会用，必须在根页/调控页首屏可达

1. 使用场景：省电、均衡；自定义作为推断状态，不可点击。
2. 调度模式：固定限频 / 智能调度。
3. 性能强度/频率上限：`CPU_PCT_*`、`GPU_PCT` 的唯一编辑入口。
4. 应用策略：游戏、满血、视频、社交、阅读等场景和搜索。
5. 后台与休眠：深睡开关、白名单入口。
6. 实时监控：频率、温度、电量、当前状态。
7. 上限明细：目标与实际读回。

### P1：常用但不必占满首屏

1. 智能策略与智能设置。
2. 全局配置：低电、夜间、辅助调速。
3. 统计 / 能耗。
4. FAS 帧感调频（受限设备显示“仅观察”）。
5. 性能画像。
6. 守护与配置。
7. 游戏识别。
8. 主题、外观、背景。

### P2：低频/高级，进入高级折叠区或页尾

1. 线程分配和线程高级调节。
2. 内核参数调优。
3. FAS 高级参数。
4. 诊断与日志。
5. AI 调节额度。
6. 配置导入/导出、恢复默认、支持作者。

## F. 结论

当前 App 已经对齐 GitHub 最新 HEAD，但信息架构仍是“路由目录 + 多级详情页”模型，不满足用户给出的 2 层栈和老版 11 tile 肌肉记忆：

- 四个底栏数量正确，但命名应向老版恢复为“概览 / 调控 / 应用 / 我的”。
- 功能页应从三组长列表改为老版四组、P0 优先的紧凑入口目录。
- `cfg_freq` 与 `cap` 的同键编辑冲突必须在方案阶段明确合并成唯一入口。
- `about → settings → theme → wallpaper` 是当前最明显的 4 层链路。
- AI/Kin 是当前最深的向导链，必须在目标方案中改为页内步骤/底部面板，而不是继续 push。
- Liquid 与 COUI 已共享大部分业务结构，但底栏图标、字符串来源、搜索交互和主题页结构还不完全一致。

本审计没有修改源码，也没有运行构建。