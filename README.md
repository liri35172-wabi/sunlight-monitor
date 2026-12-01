# 日照监测（Android / Wear OS 原型）

Android Studio 多模块工程：`:wear`（手表）、`:mobile`（手机）、`:shared`（本地状态与同步）。手机和手表的 `applicationId` 均为 `org.wabi.sunlight`，要分别安装到不同设备。Debug 安装使用同一构建机的 Android debug key；发布时用环境变量 `SUNLIGHT_STORE_FILE`、`SUNLIGHT_STORE_PASSWORD`、`SUNLIGHT_KEY_ALIAS`、`SUNLIGHT_KEY_PASSWORD` 给两个应用配置同一把 release 签名密钥。不要把密钥提交到仓库。

## 构建

需要 JDK 17、Android SDK Platform 35、Android Build Tools 35.0.0；仓库附带 Gradle Wrapper。用 Android Studio 打开目录并同步 Gradle，或运行 `./gradlew :shared:testDebugUnitTest :wear:assembleDebug :mobile:assembleDebug`。安装到 Galaxy Watch 7 与手机后，需要实机验证传感器、配对、磁贴和表盘复杂功能。

## 已实现

- 手表通过 `Sensor.TYPE_LIGHT` 取短时样本，并在有离腕传感器时结合离腕状态；WorkManager 约每 15 分钟采样，单次取样后注销监听。
- 今日计时按 lux 阈值累计；默认阈值 1,800 lx、目标 30 分钟。手表有本地进度页、目标/阈值调整和未达标提醒；提醒安排在日落前约两小时，最早不早于 15:00。
- Wear OS Tile 以分离的背景弧与进度弧显示本地进度、目标和最近 lux；Short Text / Ranged Value 表盘复杂功能显示今日进度，并在状态更新后请求刷新。
- 手表“立即检测”执行一次最多 2.5 秒的短时测光，不增加累计日照分钟；手机“立即检测”同时做本机临时测光和对已连接手表发起远程采样，本机读数不会写入共享状态。
- 手表列表的触摸 fling 会吸附到单个项目，保持现有首屏尺寸和排版。
- 默认关闭的实验采样模式可选标准 15 分钟、5 分钟或 3 分钟；5/3 分钟在手表使用 AlarmManager 单次链式闹钟，日落后跳到次日日出，充电时跳过，并在开机/时区或系统时间变化后恢复。手机设置可同步频率和息屏选项；手表设置也可独立修改。高精度模式取消标准周期 WorkManager，采样累加上限分别为 180/300/900 秒。
- 可选息屏采样只在高频模式可开：启用时，屏幕息屏且未充电会尝试用最长 3 秒 CPU 部分唤醒锁静默采样，不启动 Activity、不强制点亮屏幕；息屏传感器仍可能被系统/硬件禁用，因此不保证读数，也不承诺绕过息屏光感限制。
- 手机端提供 7/30 天趋势、阈值/目标设置、Glance 桌面小组件、基于粗略定位的 Open-Meteo UVI/日出日落查询。
- 配对且 Google Play 服务可用时，状态通过 Wearable Data Layer 的 DataClient 单路传输（底层传输由系统选择，可能使用蓝牙）；本地状态先保存，可离线继续记录。MessageClient 仅用于手机发起一次性测光指令，不重复发送状态。
- Wear 主屏采用 Wear Compose Material 3 与 ScalingLazyColumn：首屏仅显示居中进度环、分钟和 Lux，设置可向下滚动查看；背景为纯黑。Tile 黑底垂直居中，含环形进度与简明数据。
- 手机端显示上次成功云中继时间；“立即同步”使用可用的 Wear Data Layer，失败后在云配置可用时回退 HTTPS 中继。云同步使用 PUT 返回的合并状态，不再额外 GET。趋势用选中态 7/30 天筛选芯片，日期横轴即使数据全为零仍显示。
- `CloudSyncClient` 是可选 HTTPS 中继客户端；只在 Data Layer 不可用且配置了云端地址时尝试。它不包含/假装已有服务器、账号或密钥。

## 可选无 GMS 云中继

仓库现含独立、可自托管的 `backend/` 服务（不属于 Android Gradle 模块）。它用 Python 3.10+ 标准库、SQLite 和一个 bearer token 实现 `PUT`/`GET /v1/sunlight/state`，协议字段与 `CloudSyncClient` 一致。这是单用户/单实例服务：部署实例只有一个配置 token 和一个状态空间，多个设备使用同一 token 即共享该状态；需要不同用户隔离时应分别部署服务和数据库。服务按日照、光照、天气和设置各自的时间戳合并状态；同一天的日照秒数只增不减，旧写入不会回退数据。PUT 会返回合并后的完整状态；服务不提供账号注册、token 下发或公网上的 TLS。

### 本地运行与部署

```sh
cd backend
export SUNLIGHT_BEARER_TOKEN="$(openssl rand -hex 32)"
export SUNLIGHT_DB_PATH="$PWD/data/sunlight.sqlite3"
python3 server.py
```

默认只监听 `127.0.0.1:8080`，可用 HTTP 客户端在本机做 API 冒烟测试；Android 客户端明确拒绝 HTTP，因此本地直连不能验证 app 同步。生产部署需在受控主机运行服务，并由 Caddy、nginx 等反向代理提供受 Android 默认信任的有效 HTTPS 证书，再把公网 HTTPS 地址转发到本地端口。不要把服务直接暴露为明文 HTTP，也不要将 token 放进 URL、日志、Git 或截图；备份并限制 SQLite 文件访问。服务器支持环境变量 `SUNLIGHT_HOST`、`SUNLIGHT_PORT`、`SUNLIGHT_DB_PATH` 和必需的 `SUNLIGHT_BEARER_TOKEN`。token 至少 32 个字符，建议使用上面的随机生成命令。测试运行：`python3 -m unittest -v test_server.py`。

部署后，在手机和手表各自的 App 页面底部“无 GMS 云同步”区域输入同一 HTTPS 根地址和 Bearer token（根地址不要附加 `/v1/sunlight/state`），分别点击保存；两端配置必须分别完成，应用不假设手机存储可被手表读取，也不会通过 Data Layer 传送 token。输入的 token 在每台设备上由各自 Android Keystore 生成的 AES-GCM 密钥加密，存于该应用私有 SharedPreferences；界面以密码样式显示，保存后清空输入框。服务根地址必须是有效 HTTPS URL，token 至少 32 字符且不能含空白。点击“立即同步”会向服务执行 PUT，读取其中直接返回的合并状态；界面只报告请求完成，不代表两台实机之间已验证。

该配置入口不部署服务、不生成 token，也不创建云账号。启用前仍需用户/集成方自行部署上面的后端与 HTTPS 代理，并安全取得服务器 token，再在手机和手表上分别配置同一组值。无 GMS 时，两个安装实例通过相同的云端状态空间交换状态；如果两端无法联网则本地记录保留，下次状态变化或手动同步时重试。

## 权限、隐私与限制

- 手机只请求粗略定位；手动更新或每 6 小时的天气后台任务会把坐标发给 Open-Meteo。先用系统缓存位置；没有缓存时尝试一次低功耗 Fused Location 定位，手动刷新会显示失败/成功状态。无法获取位置时不会编造坐标。手机“立即检测”的本机读数仅保留在当前界面的临时状态，不写入历史、桌面小组件或同步。
- 日照分钟是稀疏腕部 lux 读数的区间估算，不是紫外线剂量、皮肤暴露测量或医学建议；衣袖、遮挡、佩戴方向和系统延迟都会影响估算。默认一份样本最多代表 15 分钟。
- WorkManager 周期任务并不准点，可能因省电策略延迟。高频闹钟优先请求 `setExactAndAllowWhileIdle`（仅系统已允许精确闹钟时）；否则降级到 `setAndAllowWhileIdle`。Doze/App Standby 会节流甚至延后空闲闹钟，3/5 分钟是目标间隔而非可靠准点保证。应用没有自动请求精确闹钟特殊访问权限；如系统未授权，将静默使用不精确闹钟。无离腕传感器时原型按“佩戴中”处理。若一次唤醒没有收到有效光照回调，不记样本也不推进采样时间。请在目标设备验证。
- Tile 与表盘复杂功能代码已加入；debug APK 已在本构建环境生成并通过编译，但不能证明其在 Galaxy Watch 7 上安装、渲染或自动刷新正常。
- 云端服务源码已包含基本 bearer token 认证、单 token 实例隔离、SQLite 持久化及字段级合并；后端未部署，没有外部 HTTPS 域名或托管账号。手机与手表端各有配置入口，但仍需分别录入用户自行部署所得的同一 HTTPS 根地址和 token。Wear Compose 当前仍使用 alpha 依赖，本轮未升级：需在单独验证 UI/API 兼容后再切换稳定版。Android 单元测试覆盖日照估算与字段合并；后端测试覆盖客户端协议往返、认证、并发字段合并、跨日行为和输入校验。
