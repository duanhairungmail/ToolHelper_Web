# Java 本机服务：阶段 1～12 实现与验收说明

更新日期：2026-11-27。electerm、DBX、极早期接口验证、设备 MAC 台账、Druid 检测、KylinOS运维策略、密钥激活、基本串口、Modbus、群 Ping、Cron 和 SQL 工具已接入同一个 Java 本机服务。不同阶段的历史验收结果不互相替代。

## 1. 已实现范围

- electerm 下载、启动、检查并确认更新、确认删除、打开所在目录。
- SSH / SFTP / RDP / VNC：Web 提交 IP、端口、用户名，Java 直接通过固定 EXE 的 CLI 发起连接。
- 下载和更新使用异步任务；页面展示进度、错误码和请求标识，刷新页面接续已有任务。
- 官方资产唯一筛选、SHA-256、下载/解压配额、Windows 路径校验、链接与重解析点拒绝。
- 更新先准备完整候选，再保留便携用户数据并切换；失败恢复旧版，重启检查切换记录。
- 删除只针对本服务拥有的安装；保留已识别用户数据，不结束用户进程，不接管旧 ToolHelper 或其他 electerm 安装。
- 基本串口调试：本机Windows串口枚举、单活动会话、参数与流控配置、文本/HEX收发、校验追加、定时发送、有界内存事件和手动TXT导出。
- 极早期 Modbus RTU：申弘/南瑞怡和协议的固定点表读取、设备扫描、单台读取、逐台轮询、原始报文和手动TXT导出；南瑞复位需二次确认并且只发送一次。两个串口工具共用 `SerialService` 的单活动会话和所有权保护，阻止跨工具读取、写入或关闭。

Java 只提交 GUI/连接请求，不声称窗口已就绪或远程已连接。密码、密钥选择、MFA、首次信任和协议错误在 electerm 中处理，不在 Web 保存凭据。

## 2. 运行与构建

环境：Windows x64、Java 21、Maven 3.9+；前端使用项目已有 Node/npm 依赖。在当前登录用户的桌面启动服务，不安装为 Windows 系统服务。

以下命令均在项目根目录执行。开发时两个终端分别运行：

```powershell
mvn -f backend-java/pom.xml spring-boot:run
```

```powershell
npm ci
npm run dev
```

开发地址 `http://127.0.0.1:5173`，Java `127.0.0.1:18081`。默认端口冲突直接报错。正式本机运行：

```powershell
npm run build
mvn -f backend-java/pom.xml clean package
java -jar backend-java/target/toolhelper-local-service-0.1.0.jar
```

访问 `http://127.0.0.1:18081`。Java 提供 Vue 静态产物与 History 路由回退，API 不回退成 HTML。Maven 不自动执行 npm；必须先生成 `dist/`。仅开发 Java API 时可以不构建前端，但包含页面响应验证的完整 HTTP 测试应先执行 `npm run build`。

可选配置均为**启动本进程**的配置，不需要改变系统环境：

| 配置 | 默认/用途 |
| --- | --- |
| `TOOLHELPER_DATA_ROOT` | 项目下 `.runtime/local-data`，插件与任务专用根目录 |
| `TOOLHELPER_PORT` | `18081`；修改时同步调整 Vite 代理 target |
| `TOOLHELPER_LOG_FILE` | 数据根的 `logs/service.log`，10 MiB 轮转、保留 7 天 |
| `--toolhelper.data-root=...` | 命令行指定隔离数据目录 |
| `--logging.file.name=...` | 单独指定日志；未指定时自动跟随最终生效的数据根目录 |

串口调试使用 `com.fazecast:jSerialComm:2.11.4`，按 Apache License 2.0 条款分发；第三方声明见 `src/main/resources/META-INF/NOTICE-jSerialComm.txt`。当前实现只承诺 Windows 11 x64，项目目标运行时为 Java 21。

发布 ZIP 启动器显式设置 `%LOCALAPPDATA%\ToolHelper_Web\data` 为数据根，并将日志单独写入 `%LOCALAPPDATA%\ToolHelper_Web\logs`；开发默认路径保持不变。发布启动器另提供 `/internal/health` 就绪检测和令牌保护的 `/internal/shutdown` 优雅停止接口，未配置令牌的开发运行不可远程关闭。默认数据根为 `<项目根目录>/.runtime/local-data`，本项目对应 `D:\DevlopProject\ToolHelper_Web\.runtime\local-data`；安装包暂存、插件、便携用户数据、任务与日志均保存在该目录内。VS Code 的 Java 调试配置和 Maven `spring-boot:run` 已将工作目录固定到项目根目录；执行 JAR 时也应先进入项目根目录。相对数据路径以进程工作目录为基准，不依赖项目在某一盘符上的固定位置。

## 极早期协议模拟（MQTT / Modbus RTU）

极早期、电表和 I/O 模拟共用 MQTT 客户端。Broker 解析为私网、回环、链路本地或 IPv6 ULA 地址时，MQTT 套接字直连。其他地址沿用 JVM 默认代理行为。此设置仅作用于 MQTT 连接。

入口 `/tools/early-modbus-mqtt`，接口 `/api/v1/mqtt-modbus`。Java 21 服务使用已批准的 Eclipse Paho 1.2.5，支持 MQTT 3.1.1 的 `mqtt://` / `tcp://` 连接，首版不支持 TLS 或 WebSocket。第三方声明见 `src/main/resources/META-INF/NOTICE-Paho.txt`。

1. 添加网关和设备，指定唯一绑定、从站地址、Broker；可填写 Client ID、用户名、密码与自定义上下行主题。主题留空按 `firetopic/{gatewayId}/down` 和 `/up` 派生，Client ID 留空随机生成。
2. 点击“连接当前网关”，后端订阅 down。监测软件发来的 MQTT payload 必须是完整的原始 RTU 二进制帧，包含 CRC，不带 MBAP，也不是 HEX 文本或 JSON。
3. 后端仅在收到查询后应答到该网关 up。支持 FC 01 读取 10 个线圈、03 读取 39 个保持寄存器、04 读取 63 个输入寄存器；地址从 1 开始，寄存器高字节先发、CRC 低字节先发、线圈低位先打包。发布 Retain=false，默认 QoS 0。
4. 运行中修改寄存器后，点击“应用当前网关数据”；按当前编辑设备的实际绑定网关提交，服务端用 expectedVersion 校验并原子替换整个网关的数据快照。绑定、地址和设备增删需先停止全部活动网关再编辑。当前网关 Broker、主题、QoS 与 Client ID 运行时锁定。
5. 点击“停止当前网关”释放该客户端，其余网关继续运行。页面每 15 秒续租，离开后停止续租；最后一次心跳后 60 秒到期，后台每 5 秒回收。返回时恢复仍活动的会话，刷新页面恢复服务端运行快照；服务退出后会话不持久化。

前端采用设备列表、设备数据编辑、报文预览与模拟活动三栏工作台，桌面三卡等高并在内部滚动；右栏报文在上、活动在下。序列号、硬件版本和软件版本各合并为一行编辑，底层仍分别占用 11、14、16 个输入寄存器；故障类型使用浮层多选，不撑高数据行。用户名、密码、Client ID 与自定义主题位于“展开配置”中。本地预览与自动预览不连接 Broker，也不计入服务端收发数。新增、复制网关只操作配置，设备通过绑定选择归属；原路由和 API 保持不变。

限制为 8 个并发网关、每网关 247 台设备、64 条处理队列、每会话 200 条事件、RTU 单帧 256 字节、HTTP 请求体 512 KiB。一个网关最多一个会话；同 Broker 的 Client ID 和收发主题不能冲突，设备 ID 不能同时属于两个活动会话。Broker 地址按协议、主机名和端口规范化，不探测不同 DNS 别名是否指向同一 Broker，配置时需统一写法。

API 包括 capabilities、sessions 创建/列表/状态/删除、events?after=cursor、profile 和 heartbeat，沿用本机会话令牌与 requestId/data/error。游标过期返回 gap=true 和现有事件窗口。POST/DELETE 结果不明时前端只查询状态核对，不自动重发。断线和发布失败进入 FAILED，关闭连接并保留可查询的错误事件，用户停止后才能重新连接；不自动重连。

CRC 错误、非法长度、未知从站及带 Retain 标记的历史查询重放被丢弃。可识别设备的越界请求按 V1.5 文档返回异常：01 起始地址、02 数量、03 地址加数量；未支持的写功能返回功能异常，绝不执行写入。MQTT 3.1.1 实时转发会清除 Retain 标记，因此实时收到的查询仍正常处理；发布测试查询应使用 Retain=false。

密码仅用于连接过程，随后清空页面字段和 Paho 选项，不写日志、事件、API 状态或持久化存储。事件记录网关、设备、方向、主题、长度、地址、功能码、CRC 状态、HEX、结果与配置版本；界面收包/发布计数独立于本地预览。单次 `publish` 完成只表示客户端完成对应 QoS 的发送流程，不证明监测软件已解析。

协议原文的 CRC 表格算法对 `01 01 00 01 00 0A` 得到 `ED CD`。原文线圈示例 `00 9F` 与低位打包正文不一致，当前按正文与标准低位打包；ASCII 每寄存器低字节一个字符及软件版本长度仍需现场帧核对。设备完整数据与报警界面在目标虚拟机上的端到端验收尚未执行。

固定向量、参数、HTTP 保护和实际 EMQX 隔离测试见 `src/test/java/com/toolhelper/mqttmodbus/`。普通 `mvn test` 不自动连接外部 Broker；真实 MQTT 集成测试需显式指定隔离地址，例如 `mvn '-Dmqtt.test.broker=tcp://127.0.0.1:21883' '-Dtest=EarlyModbusCodecTest,MqttModbusHttpTest,MqttModbusIntegrationTest' test`。不要使用生产主题执行该测试。

## I/O 模块 MQTT 模拟（2026-11-29）

正式入口为 /tools/meter-io-mqtt 的 I/O 页签。兼容 JY-DAM0404 和已核对的旧监测程序，固定地址 254/FE、profile=firesys-io-legacy-v1；模拟器订阅 firetopic/__alarmSendTopicKey/down，发布 firetopic/__alarmSendTopicKey/up。一条 MQTT payload 是一帧带 CRC 的 RTU 二进制，收到请求才应答，不主动定时上报。

- FC01 读取四路输出、FC02 读取四路输入，子区间从返回 bit0 重新打包；DI/DO 独立。
- FC05 绝对设置单路输出并回显，FC0F 原子设置多路输出；重复设置不提升版本，FC0F 数量以外填充位忽略。
- 网页开关和输出编辑先修改草稿，点击“应用当前网关数据”后更新运行值。MQTT 控制、查询和 HTTP 应用共用串行队列，HTTP 在执行时检查 expectedVersion。外部控制先发生时，旧草稿提交返回409，保留草稿，可显式加载运行值。
- 每个 I/O 会话只允许一模块，不能混合电表/极早期设备；同 Broker 固定主题独占。主题、FE、标识及四布尔状态由后端验证，不接受字符串或数字强制转换。
- 沿用会话、事件、心跳、停止和资源上限。停止/失败取消排队配置等待；发布失败保留已提交输出并进入 FAILED，不重放控制。

操作顺序：添加空网关 → 切换 I/O → 绑定网关 → 填写 Broker/认证 → 连接 I/O 网关 → 编辑 IN/OUT → 应用。固定主题无需手填。旧监测软件的四路状态读取 OUT，单独修改 IN 只改变 FC02 应答。

验证：前端121项通过；Java完整回归235项（232通过/3项可选跳过），含隔离 Broker 的 I/O、电表、极早期集成。最后协议长度校验修正后，I/O及HTTP定向10项再次通过。正式浏览器验证绑定、连接、草稿应用到v2和停止，无控制台错误。

目标虚拟机192.168.31.126只读核对了实际 MQTT/alarmio 配置和关键 class 哈希，实际 down 收到 FE010000000429C6；短时模拟返回 FE010109A19A 两次后，实际 GET /index/getIOLastStatusData 返回 ioStatus_0..3=1,0,0,1。已停止临时模拟会话。尚未通过监测页面按钮触发实际 FC05；该写控制与FC0F已由隔离 Broker 验证，不能替代目标页面控制验收。实施方案及详细记录位于知识库的“模拟IO模块-后端实施方案.md”和“模拟IO模块-后端实现与验收记录.md”。

## 极早期 Modbus 调试

页面路径为 `/tools/modbus`，接口位于 `/api/v1/modbus`。串口参数默认 9600、8/N/1；打开串口本身不会发送设备请求。扫描、单台读取和轮询使用用户确认过的厂家映射及有界超时；普通读取最多重试两次，南瑞复位需要明确确认且不自动重试。停止轮询会阻止下一台设备请求，当前单台读取正常完成后停止。

后端及模拟串口测试覆盖 CRC/帧解析、两种协议数据映射、分片响应、扫描与读取、读取重试、复位单次发送、轮询停止、阶段8串口所有权和受保护 HTTP 接口。真实设备通信、站端响应地址/长度与现场映射仍待授权设备验收；本次没有访问实体串口或发送真实设备指令。

例如临时指定另一个项目内数据目录，日志自动写入该目录的 `logs/service.log`：

```powershell
java -jar backend-java/target/toolhelper-local-service-0.1.0.jar `
  --toolhelper.data-root=".runtime/custom-data"
```

旧版本位于 `%LOCALAPPDATA%\ToolHelper_Web` 的数据不会自动搬迁或删除。切换到新默认目录后只读取新目录；如果旧目录已有安装或用户数据，须先停止后端和 electerm，再核对迁移。本次检查旧目录没有 `current/install.json` 安装清单，未迁移旧目录。

`application.yml` 可配置配额：下载 512 MiB、解压总量 2 GiB、单文件 1 GiB、最多 30000 条目/24 层、用户数据 2 GiB、任务 7 天/1000 条。默认预留空间按上限保守估算；不足时停止安装或更新。

### 开发代理与后端启动排查

页面提示 `SERVICE_UNAVAILABLE` 时，先检查 Java 启动日志是否出现 `Started ToolHelperApplication`，并确认实际监听 `127.0.0.1:18081`。Vite 开发/预览代理在连接失败时返回 HTTP 503 JSON；GET 显示服务不可用，POST 保留 `REQUEST_OUTCOME_UNKNOWN`，避免把不确定的操作自动重发。正常业务响应仍按原样转发。

如果 Java 启动失败并提示“已有服务管理该数据目录”，说明有另一个 JVM 持有数据根的进程锁。先核对已有启动终端和进程，再停止对应服务或复用已在正确端口运行的实例；仅修改端口不能解除同一数据目录的互斥。不要通过删除 `service.lock` 或结束所有 Java 进程处理。结束临时验证服务时，须确认实际 JVM 已退出，而不是只结束 Java 启动器。

### 下载网络策略

Java 启动入口在 Spring 和网络客户端初始化前默认启用 `java.net.useSystemProxies=true`。从 VS Code 的 Java 入口运行、Maven `spring-boot:run` 或可执行 JAR 启动，均执行相同初始化；不修改 Windows 设置，不增加第三方依赖。

- 通过 JDK 的系统代理选择器，分别为 GitHub API、安装包地址及重定向后的资产域名选择路由；遵循系统代理和绕过规则，无适用代理时直接下载，不要求用户安装代理软件。
- 如果代理软件使用规则模式，请求交给系统选择的 HTTP 代理后，再由代理软件判断直连或转发；应用不读取特定代理软件的私有配置。TUN/VPN 下的直连仍可能由系统网络层接管，日志不代表最终出口。
- 代理不可用时明确返回 `UPSTREAM_CONNECTION_FAILED`，不会自行重试直连。只选择系统返回的首选路由；不探测常见代理端口、不切换镜像，也不修改 TLS 或官方 SHA-256 校验。
- JDK `HttpClient` 的代理通道使用 HTTP CONNECT 承载 HTTPS。若选择器返回 SOCKS，则报告 `PROXY_TYPE_UNSUPPORTED`，需将系统代理配置为代理软件的 HTTP/Mixed 监听端口；不把 SOCKS 悄悄当作直连。
- 保留用户显式提供的 JVM `-D` 代理配置；`-Djava.net.useSystemProxies=false` 可关闭系统代理读取。仅设置浏览器扩展、npm/Maven 代理或 `HTTP_PROXY` / `HTTPS_PROXY` 环境变量，不视为已经配置了 Java 的系统代理。自动配置脚本的解析与支持范围由当前 JDK/Windows 的系统代理机制决定。

每个目标首次选路或路由发生变化时，在控制台及服务日志记录 `mode=DIRECT` 或 `mode=HTTP_PROXY proxyHost=... proxyPort=...`，不在选路日志中记录签名下载 URL。该日志表示应用选择的连接方式，不保证代理软件的最终出口或下载速度。

切换本机代理设置后，建议重启 Java 后端并重新检查版本/下载，确保新的系统配置生效；正在传输的连接不会中途切换。若使用已有 JAR，须重新打包才能包含本次修改。

### GitHub API 限流

`GITHUB_RATE_LIMITED` 表示官方版本查询或下载服务返回限流响应，不表示本机代理未生效。GitHub 未认证 REST API 的主配额通常为每个出口 IP 每小时 60 次；共用代理出口的其他请求也可能消耗同一配额，不能仅按本项目的点击次数判断。项目当前未配置 GitHub Token，安装前需要官方 API 返回的发行信息和 SHA-256。

后端遵守 `Retry-After`，主配额耗尽时同时等待 `X-RateLimit-Reset`；两者均无有效未来时间时至少冷却一分钟。页面错误包含预计可重试的本机时间及 UTC 偏移。冷却期间，重复查询在本地返回同一提示，不再访问该域名；到期后由用户重新点击触发查询，不后台自动重试。

冷却按上游域名隔离，并保存在当前进程内存中；已有合法资产选择的安装不因 API 域名冷却而直接中断，但选择仍遵守原来的 15 分钟有效期。重启后端会清除本地冷却记录，不能重置 GitHub 的服务端配额。普通 403 权限响应不误报为限流；上游日志记录状态、配额和恢复时间，便于根据请求标识定位。

出现此错误时，先等到提示时间后再试。应用不会自动关闭代理、轮换节点或使用第三方镜像来规避限流。若使用场景经常触及匿名配额，可另外评估可选的用户 GitHub Token 认证；当前版本尚未实现该配置，不应把 Token 提交到代码库或前端。

## 3. 分层与数据目录

```text
RemoteTool.vue → useRemotePlugin.js → remotePlugin.js
  → LocalRequestFilter → RemotePluginController → RemotePluginService
    ├─ TaskCoordinator：互斥、幂等、持久任务与中断标记
    ├─ ReleaseClient / DownloadProxySelector：官方发行选择、系统代理选路与下载校验
    ├─ ArchiveExtractor：受限 TAR.GZ / ZIP 解压
    ├─ InstallationStore：清单、便携数据、目录切换与恢复
    └─ ProcessAdapter：平台、进程观察、固定参数启动与目录打开
```

串口调试的分层边界：

```text
SerialTool.vue → serial.js → SerialController
  → SerialService（单会话、生命周期、有界事件、串行TX、周期发送）
  → SerialPortAdapter → JSerialCommAdapter → Windows COM设备
```

串口接口位于 `/api/v1/serial`。会话和接收事件仅保存在内存，页面关闭或Java服务退出时释放端口；串口日志不写入业务日志。单次TX上限4096字节，事件缓存最多2000条/约1 MB，前端仅保留最近2000条。

```text
<项目根目录>/.runtime/local-data/  # 默认 dataRoot
├─ service.lock
├─ plugins/electerm/
│  ├─ current/{app/,install.json}
│  ├─ staging/<taskId>/
│  ├─ backup/<taskId>/          # 更新旧版本，含原用户数据
│  ├─ preserved/<taskId>/       # 卸载保留的便携数据
│  └─ transaction.json         # 仅切换事务进行中存在
├─ tasks/<taskId>.json
└─ logs/service.log
```

备份和保留数据不自动删除。任务记录过期清理仅清任务元数据，不删除备份。用户 home 下 `.ssh` 不在管理范围。检测到未知文件、junction、占用、布局不明或修订冲突时停止操作并保留现场。

单次目录移动要求文件系统支持同盘 `ATOMIC_MOVE`，两个移动不构成整体原子事务。事务记录用于失败恢复；不能安全恢复时进入 `RECOVERY_REQUIRED`，只允许查询及打开管理目录，人工核对后再处理。失败候选/无法清理目录会保留用于诊断；不要通过反复点击更新来处理恢复状态。

## 4. 本机接口契约

所有接口返回 `{requestId,data}` 或 `{requestId,error:{code,message,retryable}}`。仅允许 loopback、受控 Host/Origin；不开放跨域 OPTIONS。不支持任意程序、路径、URL 或 CLI 参数。

先 `GET /api/v1/session`，请求头 `X-ToolHelper-Client: web`，将 `data.token` **仅保存在内存**。后续请求带 `X-ToolHelper-Session`。运行时 token 随 Java 重启变化；GET 可更新 token 后重试一次，POST 不自动重放。

| 方法 | `/api/v1` 下路径 | 请求/行为 |
| --- | --- | --- |
| GET | `/plugins/electerm` | 安装状态、版本、修订、进程观察、当前任务 |
| GET | `/plugins/electerm/update-check` | 官方候选版本、大小、兼容性及 15 分钟有效选择 ID；不下载安装 |
| GET | `/tasks/{taskId}` | 任务阶段、进度、结果/错误 |
| POST | `/plugins/electerm/install` | `releaseSelectionId`，后台安装，202 返回任务 |
| POST | `/plugins/electerm/update` | `releaseSelectionId`、`expectedInstallRevision`、`confirmed:true` |
| POST | `/plugins/electerm/uninstall` | `expectedInstallRevision`、`confirmed:true` |
| POST | `/plugins/electerm/launch` | 空 JSON `{}`，请求启动或报告已运行 |
| POST | `/plugins/electerm/open-directory` | 空 JSON `{}`；未安装或恢复状态打开管理目录 |
| POST | `/plugins/electerm/connect` | 下面所示四字段；只报告 `CONNECTION_REQUESTED` |

POST 要求 `Content-Type: application/json`、16～128 位 `[A-Za-z0-9_-]` 格式的 `Idempotency-Key`。同键同请求返回已有结果，同键不同请求 409；超过 7 天不保证去重。请求体最多 16 KiB，未知字段及非整数端口被拒绝。

```json
{"protocol":"RDP","host":"2001:db8::1","port":3390,"username":"DOMAIN\\user"}
```

只支持 IPv4/IPv6 字面量，暂不支持主机名、IPv6 zone ID；端口 1～65535。SSH/SFTP/RDP 需要用户名，VNC 可空。拒绝控制字符，用户名最多 256 字符。

常见状态：`NOT_INSTALLED`、`INSTALLED`、`BROKEN`、`RECOVERY_REQUIRED`。进程状态独立，为 `NOT_OBSERVED`、`RUNNING`、`UNKNOWN`，均不代表真实远程会话状态。常见错误包括 `PLUGIN_BUSY`、`PLUGIN_IN_USE`、`PLUGIN_INSTANCE_CONFLICT`、`INSTALL_REVISION_CONFLICT`、`PLUGIN_VERSION_UNVERIFIED`、`GITHUB_RATE_LIMITED`、`CHECKSUM_MISMATCH`。保留后台任务 ID 或 HTTP 请求标识，结合服务日志定位。

安装/更新成功结果包含 `cleanupPending`、`cleanupDirectory`；更新结果包含 `backupDirectory`，卸载结果包含 `preservedDirectory`。页面日志会展示需保留或人工检查的目录。

## 5. electerm 版本与连接适配

首次下载、卸载后重装和插件更新都使用 `electerm/electerm` 的 `/releases/latest`。只接受唯一、与发行标签对应的 Windows x64 便携包（`.tar.gz` 或 `.zip`），要求有 GitHub 官方 SHA-256。下载校验和安全解压通过后才切换安装。最新版缺包或校验失败时保留当前安装和数据，不退回旧版。

2026-11-23 已核实官方 tag `v5.12.6`，源码 commit `67048909b11a9f66b0ef7580166358c5aedc0d03`；安装包 `electerm-5.12.6-win-x64-portable.tar.gz`，152677808 字节，SHA-256：

```text
352aa63e90ea78847416f01f7c0b7a4bf57da97336810f45fab4df54f5e78cf8
```

连接使用 `--tp ssh|rdp|vnc --opts <JSON>`，SFTP 为 `--tp ssh` 加 `--sftp-only`。源码 `command-line.js`、`load-data.js` 已确认结构化参数入口和发起会话分支。Java 在当前 JVM 固定 JDK 21 Windows 的安全 EXE 参数编码模式，原生子进程测试验证 JSON 引号、空格、IPv6、域用户名及特殊字符完整传递，不使用 shell。

子进程 `DATA_PATH` 固定为本安装 EXE 同级的 `electerm` 数据目录，清理继承的 `ELECTRON_RUN_AS_NODE` / `NODE_OPTIONS`。不主动注册 URI 协议；electerm 自身的运行行为仍需目标环境验收。

该发行版存在跨安装单实例转交：发现其他 electerm 进程时拒绝发起连接；新实例启动后的 10 秒内拒绝转交第二个连接请求。10 秒只是保守防误发窗口，不是“窗口已就绪”的确认；进程观察也不能提供绝对的 GUI/会话就绪证明。

网页带参连接使用本服务管理的当前 electerm 安装，不按版本号设名单。已核对官方 `v5.12.6` 和 `v6.3.6` 的参数入口；后续发行版只要保留上述 CLI 参数，就可继续接收网页提交的请求。`CONNECTION_REQUESTED` 表示 Java 已提交请求，实际会话及认证结果以 electerm 为准。

## 6. 验证与待验收

常规验证：

```powershell
npm test
npm run build
mvn -f backend-java/pom.xml test
```

自动测试使用 `target` 中的隔离夹具；不会删除真实用户插件或连接真实设备。官方包验收是显式可选项，包路径不写死到生产逻辑：

```powershell
mvn -f backend-java/pom.xml `
  "-Dtoolhelper.acceptance.archive=D:\DevlopProject\ToolHelper_Web\.runtime\electerm-5.12.6-win-x64-portable.tar.gz" test
```

阶段 1 历史验证记录（2026-11-23，阶段 2 当前结果见第 7 节）：

- 后端常规验证 51 项中 50 项通过、1 项可选官方包验收跳过；此前已单独完成官方包解压验收，本次目录配置修改未重复执行该项。
- 前端 11 项请求、开发代理和任务生命周期测试通过，Vue 构建及 Java 可执行 JAR 打包通过。
- 覆盖正式资产与摘要、下载长度/散列、ZIP/TAR 越界与链接/配额/大小写冲突、四协议参数、原生 Windows 进程参数、更新失败保留旧版、切换回滚、用户数据保留、互斥/幂等、重启中断、Host/Origin/session、请求实际长度、未知字段及 HTTP 路由。
- 官方包实际下载、SHA-256、安全解压、唯一 EXE 和安装清单通过；Java 实际 GitHub 版本检查、开发代理 session、状态接口和打包后的页面 HTTP 响应通过。
- 浏览器检查开发代理和 JAR 同源页面均正确显示未安装状态；停止隔离测试 Java 服务后，页面显示“本机服务不可用”并禁用插件操作。
- 新增 10 项代理测试，覆盖无代理直连、按域名绕过、首选路由与变化、不支持的 SOCKS、无效配置、独立 JVM 初始化及本机 HTTP CONNECT 代理集成；新 JAR 在隔离数据目录与随机端口启动后，实际通过 Windows 系统代理完成 GitHub 版本查询，HTTP 200。未重新下载完整安装包，未进行代理/直连速度对比。
- 新增 6 项限流测试，覆盖主配额恢复时间、冷却期间不重复联网、到期恢复及原有缓存、秒数/HTTP 日期形式的 Retry-After、无效/过期响应头、普通 403 区分和下载域名隔离。实际只读核对了代理出口的 GitHub 403、60/60 已用配额与恢复时间；不会通过反复请求执行真实限流恢复测试。
- 新增 2 项数据目录测试，验证默认路径不依赖用户目录、显式相对/绝对路径仍生效；HTTP 集成验证只覆盖数据根时日志自动跟随。新 JAR 从项目根目录、不传数据和日志参数启动后，已验证默认目录、日志文件及本机状态接口；随机端口验证进程已停止，未停止原有后端。
- 新增 2 项 Vite 代理集成测试，覆盖后端未监听、正常业务 JSON 转发及 POST 断线不重发。实际验证 `18081` 直连与 `5173` 代理的会话和状态接口均返回 JSON；停止验证 JVM 后，开发代理返回 `503 SERVICE_UNAVAILABLE`。已核对实际 JVM PID 并确认退出，释放数据目录进程锁。

**尚不能标记为完成的验收：**真实 electerm GUI 启动/目录打开，SSH/SFTP/RDP/VNC 各协议使用实际服务、非默认端口、IPv6/域用户名的连接，首次认证/已有凭据、单实例转交、窗口就绪后再次连接，以及真实 GUI 生成的数据在升级后的可用性。当前没有用户提供的测试目标或凭据，不能把参数和源码验证写成真实连接成功。

建议在专用测试目录中安装，通过用户授权的四种测试服务逐项验收；更新验收还需核对两个官方发行版之间的升级和数据迁移。本轮未执行真实用户安装的卸载、系统配置变更或远程推送。

## 7. 阶段 2：DBX 数据库外挂

### 已实现范围与分层

数据库页面 `/tools/database` 已接入五项管理操作，以及 MySQL/PostgreSQL 带参连接。没有新增 Java 数据库驱动或第三方依赖，真实数据库会话由 DBX 建立。

```text
DatabaseTool.vue → useDatabasePlugin / useDatabaseConnection → databasePlugin.js
  → LocalRequestFilter → DatabasePluginController → DatabasePluginService
    ├─ plugin/common：官方传输、发行选择、安装事务、进程基础操作、管理流程
    ├─ plugin/dbx：DBX 包名、平铺布局、完整 data、固定 EXE 与深链参数
    └─ LocalDataRoot / TaskCoordinator：共享根锁、任务目录与全局单任务互斥
```

electerm 保留原接口，由薄适配器复用公共能力。任务新增 `pluginId`；旧任务缺失此字段时按 electerm 读取。页面只接续自身插件任务，另一个插件工作时显示占用。两个仓库的发行缓存和选择 ID 分开，同一上游域名的限流冷却共享，不通过切换插件绕过限流。

### 官方便携包与数据目录

首次下载、卸载后重装和更新都通过 `t8y2/dbx` 的 `/releases/latest` 选择官方最新正式版。只接受与发行标签对应的 `DBX_<版本>_x64-portable.zip`，要求有官方 SHA-256；不接受 `.zip.sig`、安装器或其他架构。最新版缺包、摘要缺失或解包校验失败时报告原因，保留当前安装。

包内必须平铺 `DBX.exe`、空的 `portable.dbx`、`portable-update.json`、`LICENSE`、`README.md`。仅允许额外包含 `NOTICE`（已用 `v0.6.81` 实包验证），存在时同样记录并校验摘要。更新器元数据须声明 schema 1、x64 和 `DBX.exe`，可执行文件 SHA-256 须一致。包内版本须等于发行标签的数字部分，或是同一个版本号加官方 `-beta.日期.构建号` 后缀。确认下载时显示发行标签，通过解包校验后才记录并显示实际包内版本。

`toolhelper.dbx.supported-versions` 仅限制带参连接，安装与普通启动不受此名单影响。当前名单包含 `v0.6.72`、`v0.6.77` 和 `v0.6.81`。已核对 v0.6.81 的深链解析源码，真实数据库连接效果仍需在 DBX 中确认。

```text
<dataRoot>/
├─ service.lock                    # 两个插件只持有一份根锁
├─ plugins/electerm/               # 保持阶段 1 布局
├─ plugins/dbx/
│  ├─ current/
│  │  ├─ install.json              # 标识、修订、包内版本、文件清单与摘要
│  │  └─ app/
│  │     ├─ DBX.exe / portable.dbx / portable-update.json / LICENSE / README.md / NOTICE（可选）
│  │     └─ data/                  # DBX 完整便携数据
│  │        ├─ dbx.db              # DBX 运行后生成
│  │        ├─ .dbx/secret.key     # 如有，随完整 data 一起保留
│  │        └─ webview2/、logs/、tmp/
│  ├─ staging/<taskId>/
│  ├─ backup/<taskId>/
│  ├─ preserved/<taskId>/
│  └─ transaction.json            # 仅未完成切换存在
├─ tasks/<taskId>.json
└─ logs/service.log
```

默认 `dataRoot` 仍为项目 `.runtime/local-data`。更新完整复制 `data`，保留原安装备份；卸载先保留完整用户数据，再处理受管程序文件。不得只复制 `dbx.db` 而遗漏可能存在的密钥。程序文件摘要变化、外部自更新、未知文件或运行占用会阻止操作，不覆盖未知状态。

启动子进程时移除继承的 `DBX_DATA_DIR`，将 WebView2 用户数据、启动日志和 TEMP/TMP 定位到受管 `data` 子目录。首次受管 `data/dbx.db` 不存在但用户默认 `%APPDATA%/com.dbx.app/dbx.db` 存在时，返回 `DBX_EXISTING_DATA_CONFLICT`，阻止上游隐式导入。Java 不主动注册 URI 协议；未审计 DBX 的全部系统行为，不能据此承诺第三方程序绝不写入其他目录或注册表。

### DBX 接口与密码边界

沿用第 4 节 session、Host/Origin、请求大小、幂等键和错误响应规则。

| 方法 | `/api/v1` 下路径 | 请求/行为 |
| --- | --- | --- |
| GET | `/plugins/dbx` | 状态、发行版本、`packageVersion`、目录、进程观察、当前任务 |
| GET | `/plugins/dbx/update-check` | 查询官方最新正式版。返回候选发行标签、包大小、安装资格和限时选择 ID；包内版本在下载后校验。 |
| POST | `/plugins/dbx/install` | `releaseSelectionId`；返回后台任务 |
| POST | `/plugins/dbx/update` | `releaseSelectionId`、`expectedInstallRevision`、`confirmed:true` |
| POST | `/plugins/dbx/uninstall` | `expectedInstallRevision`、`confirmed:true` |
| POST | `/plugins/dbx/launch` | 空 JSON `{}` |
| POST | `/plugins/dbx/open-directory` | 空 JSON `{}` |
| POST | `/plugins/dbx/connect` | 以下连接字段；成功只表示 `CONNECTION_REQUESTED` |

```json
{
  "type": "MYSQL",
  "host": "127.0.0.1",
  "port": 3306,
  "username": "example_user",
  "database": "example_db",
  "connectionName": "本次连接",
  "ssl": false
}
```

- `type` 仅 `MYSQL` / `POSTGRESQL`；界面默认端口分别 `3306` / `5432`。
- `host` 支持 IPv4、IPv6 字面量或 ASCII DNS 名，最多 253 字符；端口为 1～65535 的整数，不支持 IPv6 zone ID。
- 用户名必填；用户名、数据库名、连接名最多 256 字符，密码最多 2048 字符；拒绝控制字符及无效 Unicode，编码后总命令长度也有限制。
- 密码默认不包含在请求中。用户勾选“本次传递密码”才增加 `password` 字符串，空串与不传不同；发起即清空表单，失败不自动重放，离开页面清空。
- Java 使用固定受管 EXE 加单个逐字段编码的 `dbx://connection/new?...&one_time=true` 参数，不使用 shell 或系统 URL handler。**显式传入的密码会进入进程命令行；有权限的本机程序可能读取，URI 编码不是加密。**
- 含密码请求仅在进程内用随机密钥 HMAC 比较幂等；任务 JSON 保存 `EPHEMERAL`，不保存密码、完整 URI 或密码摘要。重启后相同敏感幂等键返回 `REQUEST_OUTCOME_UNKNOWN`，不重新发起连接。

不传密码时 DBX 可能弹出认证对话框，属于预期行为。`one_time` 用于本次连接；本次实测普通连接表和凭据表记录均为 0，但这不是对所有版本、缓存、恢复状态或第三方行为的“完全无痕”保证。TLS 开关传入上游，握手与证书行为仍需实际目标验收。

### 当前验证结果与使用方式

```powershell
npm test
npm run build
mvn -B -ntp -f backend-java/pom.xml `
  "-Dtoolhelper.dbx.archive=D:\DevlopProject\ToolHelper_Web\.runtime\DBX_0.6.72_x64-portable.zip" test
```

不指定 `toolhelper.dbx.archive` 时跳过可选 DBX 实包测试。2026-11-23 本轮前端 **17 项通过**；后端 **66 项中 65 项通过、1 项 electerm 可选实包测试跳过**，DBX 实包测试已运行。Vue 生产构建与 Java 可执行 JAR 打包通过。

自动测试覆盖发行/缓存隔离、共享根锁与任务、老任务兼容、密码不落任务与重启不重放、URI 编码和原生 Windows 参数、完整 data/密钥保留、未知文件与外部修改拒绝、更新下载失败及切换失败恢复、HTTP 字段校验，以及阶段 1 回归。

真实验收在独立的 `18082` 服务、项目内 `.runtime/phase2-acceptance` 数据根进行：通过 Java 官方下载链完成 DBX 安装；在隔离 MySQL 8.0.34（`127.0.0.1:23306`）和 PostgreSQL 18.6（`127.0.0.1:25432`）上，用低权限测试角色验证 MySQL 冷启动、运行中转交 PostgreSQL、中文连接名和带中文/特殊字符的密码，无需二次输入；GUI 与两个数据库的服务端会话均核对成功。一次性连接未进入本次普通连接/凭据表。

测试数据库文件位于 `.runtime/phase2-db`，未更改原有 MySQL 业务服务或启动原有 PostgreSQL 系统服务。按用户要求保留 DBX 窗口及支撑它的隔离数据库。最后一次默认不传密码测试停留在 DBX 认证对话框，未自动取消。

**尚待验收：**TLS 真实握手、错误/空密码的真实服务行为、IPv6 真实数据库、缺失或受损 WebView2、快速连续/跨安装转交、重启后一次性会话恢复行为，以及两个真实发行版之间的数据迁移。更新/卸载已验证隔离文件事务，不等于真实跨版本 GUI 迁移验收；数据库页面本轮未补做浏览器视觉验收。

本轮未主动停止原有 `18081` 服务；收尾只读检查时该端口未监听，日常使用需启动新 Java 后端，再刷新前端。验收安装不在默认 `.runtime/local-data` 中；默认页面仍需下载一次 DBX。Windows 下构建前先退出正在运行目标 JAR 的对应 Java 实例，避免 Maven 替换文件失败，不要结束其他 Java 进程。

最终新 JAR 检查中，数据库页面及生产资源、DBX 状态接口通过；版本查询返回 `GITHUB_RATE_LIMITED`，日志显示匿名额度 `60`、剩余 `0`，预计可重试时间为北京时间 `2026-11-23 22:45:43`。该时间不是配额恢复保证，之后仍以上游响应为准，本轮未继续重试。

## 8. 阶段 3：极早期接口验证

页面 `/tools/api` 已接入六项操作：开始验证、获取设备 ID、MQTT 主题、自动检测、清空结果（仅日志）、当前表格导出。另提供登录/退出、取消任务、状态刷新和 Cron 预览。MQTT 操作只从设备 HTTP API 读取主题字符串，不建立 broker 会话。

### 分层与生命周期

```text
ApiValidationTool.vue → useApiValidation.js → apiValidation.js
  → LocalRequestFilter → ApiValidationController → ApiValidationService
    ├─ TargetAddressPolicy：显式origin校验与HTTP确认
    ├─ LegacyApiCatalog：旧版16项固定接口、设备ID占位与POST限制
    ├─ TargetApiClient：直连目标、登录、AES兼容、有界HTTP响应和分页解析
    ├─ ValidationCron：现有Spring CronExpression的5/6字段子集
    └─ ValidationExport：JDK ZIP/XML生成真正的xlsx/docx表格
```

未新增第三方依赖。目标连接、Token、结果、最多 20 个任务及最近 10 轮统计仅保留在进程内存；不使用外挂的磁盘 TaskCoordinator，也不保存密码用于续登。浏览器只持有本机 session 和 connectionId；目标 Token 不返回浏览器。密码发起即清空，失败不自动重放登录。

同一进程同时只有一个 API 验证目标、一个执行批次；API 验证和外挂磁盘操作分开管理。所有目标变更、设备查询、批次和自动检测受同一验证服务互斥约束。旧窗口的 connectionId 不能操作新连接。页面离开后自动检测继续，重新进入可接续状态；Java 退出后全部清除。

### 登录与目标网络

登录体字段：`host`、整数 `port`、`scheme`（http/https）、`username`、`password`、`credentialMode`（PLAIN/AES_CBC）、`loginFormat`（JSON/LEGACY_QUERY）、`allowInsecureHttp`。主机只允许 IPv4/IPv6 或 ASCII DNS，不接收完整 URL、路径、shell、额外请求头等参数。默认 HTTPS、8088、AES_CBC、LEGACY_QUERY；HTTP 必须显式确认可信网络。

JSON 格式向固定 `/sys/login` POST `{userName,password}`；旧格式将相同字段编码到 query，POST 空 body。不会在失败后自动切换或重试。AES 参数按旧源码兼容，仅为上游格式，不保护 HTTP 链路或访问日志中的 query。用户名最多 256 字符，密码最多 2048 字符；登录响应仅适配 `data.token`、根 `token`、字符串 `data`。

Java 直连本次指定的目标，不使用外挂下载的系统代理；正常校验证书，不跟随 HTTP 重定向。后续固定请求同时发送 `Authorization: Bearer ...` 和 `token` Header。HTTP/业务码 401/403 表示需要重新登录；另兼容已实测目标的 `code=402`、`success=false`、`msg=请登录系统再操作！` 组合，普通 402 不当作登录失效。

Token 失效停止自动检测、清除 Token，不保存密码后台续登。仍可导出同一连接已保留的结果；手动重新登录、切换目标或失败登录会清除旧结果。

### 执行、分页和 Cron

- 目录与顺序对照旧 `EarlyWarningApiView.cs`；默认 13 个 GET。三个复位/写入 POST 默认不选，手动确认后才允许发送旧版 `{}`；自动检测始终拒绝 POST。测试未调用真实副作用接口。
- 只在选中项依赖设备 ID 时预取设备；无 ID 或预取失败则相关项 `SKIPPED`，不回退设备 1。登录失效则停止整个批次。
- 结果区分 `BUSINESS_OK`、`HTTP_OK`（业务未确认）、`BUSINESS_ERROR`、`HTTP_ERROR`、`INVALID_RESPONSE`、`AUTH_REQUIRED`、`SKIPPED`、`TIMEOUT`、`NETWORK_ERROR`。收到 4xx/5xx 仍表示 HTTP 可达，不表示业务成功。只保存静态路径和通用错误摘要，不保留原始响应体。
- 获取设备/MQTT 时按 `pageSize=100` 顺序读取，兼容数组和 `data.list/records/rows`，总数兼容根或 data 的 `totalCount/total/count`。有总数读至准确条数，无总数继续到空页。总数冲突/变化、重复页/ID、提前空页和配额超限均明确失败，保留上一份完整成功快照。
- 默认每次整体 HTTP 超时 15 秒、响应体 2 MiB、最多 1000 页/100000 条。可通过 `toolhelper.api-validation.timeout-seconds/max-response-bytes/max-pages/max-rows` 配置。白名单字段每项最多 4096 字符、一次设备与主题总文本最多 8 Mi 个 UTF-16 字符；超过上限报错，不静默截断。重复页只保留 SHA-256 指纹。
- Cron 使用现有 Spring 实现，只接受数字、`* ? , - /`，5 字段补秒 0，6 字段原样解析，7 字段含年份直接拒绝。时区为 Java 默认时区，页面显示时区及下次触发时间。不立即执行；上一轮未结束则跳过触发点，不并行、不堆积。最近 10 个正常完成批次按接口条目汇总通过率，接口错误会降低该轮通过率。
- 取消/停止会中止本机等待与后续请求，已到达目标的请求不能撤回。POST/DELETE 的断线或无法解析响应显示结果不确定，前端先刷新核对，不自动重放。

### HTTP 契约

沿用现有 loopback、Host/Origin、本机 session、16 KiB 请求体和严格 JSON 校验。下面路径以 `/api/v1/api-validation` 为前缀，除二进制导出外返回 `{requestId,data}` 或 `{requestId,error}`。本功能不使用外挂安装的 Idempotency-Key 磁盘去重，不能宣称断线时已知执行结果。

| 方法 | 相对路径 | 请求/用途 |
| --- | --- | --- |
| GET | `/session` | 登录状态、目标、表格、任务与调度；不含目标Token |
| GET | `/endpoints` | 固定16项与sideEffect标识 |
| POST | `/login` | 上述登录字段 |
| POST | `/logout` | `{connectionId}` |
| POST | `/verify` | `{connectionId,endpointIds,confirmedSideEffects}`，202返回任务 |
| POST | `/device-ids`、`/mqtt-topics` | `{connectionId}`，202返回任务 |
| GET / DELETE | `/tasks/{taskId}` | 查询/取消；DELETE需connectionId query |
| POST | `/auto-detection` | `{connectionId,endpointIds,cron}` |
| GET / DELETE | `/auto-detection` | 查询/停止；DELETE需connectionId query |
| GET | `/cron-preview?cron=...` | 下一次执行时间与zone |
| GET | `/export?connectionId=...&view=...&format=...` | view=results/devices/topics，format=xlsx/docx |

清空结果按用户确认只清日志，不发送清表或取消请求。导出包含当前 Tab 全部记录，页面每页 50 条只是展示分页。XLSX 使用 inlineStr，保留长数字和 `= + - @` 开头字符串，不创建公式；DOCX 使用可编辑原生表格、重复表头和固定列宽。二者只包含白名单字段，不包含密码、Token、原始业务响应或请求头。导出由浏览器下载，不提供服务端任意文件路径接口。

### 2026-11-24 验证记录

- 前端 26 项通过；Java 87 项中 86 项通过、1 项 electerm 可选实包跳过，DBX 实包运行；Vue 构建和 Java 可执行 JAR 打包通过。新增测试使用真实回环 HttpServer，覆盖两种登录格式、AES固定向量、token shape、超时/大小、重定向、分页、错误分类、取消、互斥、10轮统计、Token失效停止、OOXML ZIP/XML和HTTP契约；未新增第三方依赖。
- 隔离服务使用项目内 `.runtime/phase3-acceptance` 数据根和 18083 端口。经用户明确授权，在可信局域网 HTTP 8088 登录真实目标。JSON 登录返回 400；显式选择 AES_CBC + LEGACY_QUERY 登录成功，不自动降级。443拒绝连接、8088 TLS握手失败，因此本次不宣称HTTPS实测成功。
- Java读取全量设备4条、主题4条，13个GET全部HTTP200；5项有已识别成功业务码、8项仅确认HTTP成功。六类xlsx/docx二进制导出成功。当前真实样本只有一页，多页完整性由回环服务测试覆盖。
- 浏览器检查实际设备表格、13/16默认勾选、自动POST禁用、Cron时间预览、Excel实际下载，以及清空日志后表格保留。导出包可解压且XML解析通过；当前环境无打包文档渲染器，WPS窗口读取不稳定，**Office实际排版仍待视觉验收**。
- 未调用真实复位/写入POST，未修改目标服务配置、系统代理、原有数据库或外挂窗口。真实Token自然到期、长期Cron、真实大数据多页和Office多页排版尚待验收；这些场景的夹具测试不等于真实目标验收。

## 9. 阶段4：设备 MAC 查询与台账

Vue `/tools/mac` → `useDeviceMac` / `deviceMac.js` → `DeviceMacController` / `DeviceMacService` → `WindowsMacResolver` / `DeviceMacStore` / `DeviceMacExport`。新增模块独立管理内存任务，不使用外挂 TaskCoordinator，不改变插件生命周期。`ValidationExport` 与 MAC 导出复用提取后的 `support/TableExport`，阶段3列宽和接口保持不变。

### 查询与环境

仅支持 Windows 本机 IPv4。`NetworkInterface` 处理本机地址；远端查询通过系统目录中的 Windows PowerShell（NoProfile、NonInteractive、Hidden）运行内置固定脚本，不更改执行策略。目标仅作为校验后的环境参数传入，不拼接用户脚本。路由和适配器通过 NetTCPIP 读取，当前实现接受已启用 Ethernet/WiFi 接口（InterfaceType 6/71）；经网关转发、隧道及不支持接口明确返回失败。

探测前按实际网卡前缀拒绝子网广播，发出一次有界 Ping；无 ICMP 响应仍按精确 IP 和出站接口读取 Get-NetNeighbor。查询前后比较路由/源地址/前缀，变化返回 NETWORK_CHANGED。Reachable 显示已观察映射；Stale/Delay/Probe/Permanent 显示缓存映射；Incomplete/Unreachable/空映射不算成功。MAC 必须是有效六字节单播地址，统一大写冒号格式。代理 ARP、本机缓存和观察时间不构成设备身份或当前在线证明。

进程同时有界读取 stdout/stderr（各64 KiB），UTF-8解析JSON，检查退出码和错误输出。超时或取消终止进程与已识别后代并等待清理，清理完成前不释放任务槽位。实际命令或 CIM 权限不足明确失败，不自动提升权限。capabilities 的 supported 表示平台和 PowerShell 文件可用，NetTCPIP/权限在实际执行时校验。

### 台账与任务

- 数据保存在 `LocalDataRoot/device-mac/records.json`；默认项目内 `.runtime/local-data/device-mac/records.json`，服从 toolhelper.data-root。schemaVersion=1，记录使用稳定 UUID，台账有 revision/savedAt，lastObservation 与行结果分离。
- 页面草稿新增/编辑/删除/查询后须手动保存，保存携带 expectedRevision。版本冲突返回 LEDGER_VERSION_CONFLICT；文件损坏、未知版本、读取或写入失败不会显示为空台账再覆盖。复用 JsonFiles 原子替换和 SecurePaths；不安装驱动、不读写 Access、不自动迁移旧台账。
- 台账允许保留待修订的空/非法 IP 文本，查询时逐行严格校验；批量空 IP 为 SKIPPED，非法 IP 为 INVALID_IPV4，同一 IP 合并查询。观察值绑定原 IP，页面不把旧值应用到新 IP；本轮失败可保留明确标注的历史观察。
- 每个 Java 进程同时一个 MAC 批次，与接口验证、外挂任务分开。进度按台账行统计，COMPLETED 表示所有行处理完成，不代表全部成功。公共权限/命令故障使整批 FAILED；目标级无映射继续其他行。
- 任务状态 QUEUED/RUNNING/CANCELLING/COMPLETED/CANCELLED/FAILED；取消幂等，等待运行中的查询清理。内存任务结束后保留30分钟，最多20个任务；重启不恢复、不重发。
- requestKey 为 UUID，仅本进程保留期内去重：相同输入返回原任务，不同输入冲突。前端仅自动重试安全GET，不自动重放POST/DELETE。离开工具可继续执行，返回恢复任务；浏览器刷新会丢弃未保存草稿。

### 配额与 API

`toolhelper.device-mac` 配置：max-rows=1000、concurrency=4、timeout-seconds=10、max-field-characters=256、max-file-bytes=2097152、max-request-bytes=4194304。启动时校验范围。任务保留30分钟/20个为本阶段固定限制。

继续使用现有 loopback、Host/Origin、本机会话、严格 JSON 校验。仅下表的三个 POST 路径允许专用请求体上限（同时检查 Content-Length 与实际流字节），其他接口仍为16 KiB。

统一前缀 `/api/v1/device-mac`；二进制以外返回 `{requestId,data}` 或 `{requestId,error}`。

| 方法 | 路径 | 内容 |
| --- | --- | --- |
| GET | /capabilities | 平台支持状态和配额，不发起网络探测 |
| GET | /ledger | 持久化台账、版本与记录 |
| POST | /ledger/save | `{expectedRevision,records}`，返回新台账；专用请求体上限 |
| POST | /queries | `{requestKey,items:[{recordId,ipAddress}]}`，202返回任务；专用请求体上限 |
| GET | /queries/active | 活跃任务或null |
| GET | /queries/{taskId} | 进度和逐行结果 |
| DELETE | /queries/{taskId} | 取消，返回当前/最终状态 |
| POST | /export | `{format,columns,records}`，返回xlsx/docx；专用请求体上限 |

columns 允许 index（必选）、stationName、ipAddress、deviceName、deviceModel、serialNumber、macAddress、location、status、checkedAt。records 是页面固定草稿快照，全部或所选行由页面选择。Excel使用文本单元格，Word为原生横向表格；数据通过校验并转义XML，客户端不传服务器文件路径。

### 2026-11-25 验证与限制

已完成前端32项、后端全量98项（96通过/2个可选外挂实包跳过，包含新增HTTP契约及进程后代清理测试），Vue生产构建和可执行JAR打包成功。隔离服务使用18084端口、`.runtime/phase4-acceptance`数据根，真实HTTP验收1000行保存、版本冲突、重复请求、取消和两种导出；隔离重启后台账版本与观察值恢复、内存任务清空。

授权目标 `192.168.31.1 → 04:67:61:C6:82:F4` 与 `192.168.31.126 → F4:6A:DD:69:D5:77` 均匹配用户对照；本轮分别观察到Reachable和Probe（缓存映射）。导出可被openpyxl/python-docx读取，XML完整，MAC和长序列号保真。

用户授权后，浏览器已检查两条已保存台账、历史观察与邻居状态、草稿编辑后的未保存标记/保存按钮、横向表格操作区及导出弹窗的Word/Excel和列选择。恢复草稿时浏览器控制超时，未完成重新加载交互验收，测试编辑未保存。Office实际排版、禁ICMP设备、真实跨网段/VPN变化、普通用户权限及1000目标真实并发网络场景未完成真实验收。夹具测试与1000行保存不等于这些网络场景已通过。不修改用户原有服务/网络设置，不新增依赖。

## 10. 阶段5：Druid 监控暴露与访问控制检测

### 分层与检测范围

`DruidScanTool.vue` → `useDruidScan` / `druidScan.js` → `DruidScanController` / `DruidScanService` → `druid` 包中的目标策略、受限 HTTP 客户端、规则、证据判定、执行器和导出。模块独立管理内存任务，不改变外挂生命周期、阶段3登录或MAC台账；导出复用现有 `TableExport`，原模块调用无附录时保留原布局。未新增第三方依赖。

规则版本固定为 `toolhelper-1/druid-1.2.27`，依据Alibaba Druid 1.2.27源码维护，随应用升级，不提供在线更新或脚本执行。对象是数据库连接池的StatViewServlet监控，不是Apache Druid，也不是完整CVE扫描器。

固定13项GET：`index.html`、`basic.json`、`datasource.json`、`sql.json`、`websession.json`、`weburi.json`、`webapp.json`、`spring.json`及五个对应HTML（sql/websession/weburi/webapp/spring）。分页JSON只取 `page=1&perPageCount=10` 样本，不遍历全部统计、明细或重置接口。

### 目标与网络

- 输入完整HTTP/HTTPS URL，允许IPv4/ASCII DNS、应用上下文和自定义监控根；输入主机根时使用 `/druid/`，输入 `index.html` 时移除文件名。规范化后去重，保留监控路径，不猜其他目录；拒绝IPv6字面量、URL凭据、查询串、片段、控制字符、编码路径和路径穿越。
- 默认直连，独立于插件下载的系统代理；不关闭TLS校验。禁止自动跳转，只手动跟随同源监控根、首页或固定登录页，最多3跳，不跨源、不越界、不从HTTPS降级HTTP。
- 解析前检查地址，拒绝未指定、多播、链路本地及已知metadata地址；允许用户明确填写的本机/内网目标。JDK HttpClient未固定DNS解析到连接地址，不能宣称完全防御DNS重绑定；本机服务仍只允许受控loopback请求，禁止向网络暴露。
- HTTP状态与业务内容分开：只识别已核实的完整业务拦截签名（HTTP402、`code=402`、`success=false`、指定登录提示）。结果为 `BUSINESS_AUTH_REQUIRED`，表示本来源未取得匿名数据、Druid自身鉴权未验证；普通402为HTTP异常。不会自动登录业务系统、复用阶段3Token或将业务登录态当作匿名结果。

### 证据与指定凭据

HTML仅证明页面指纹。JSON要求 `ResultCode=1`、合法Content结构和规则字段签名；空样本需要先识别组件指纹，不因空记录而视为受保护。不同JSON规则返回相同非空正文时降为通用响应、无法判断。原始SQL、Session、数据库连接串、Cookie及密码均不进入结果或报告，只保留固定字段名、类别、样本条数和说明。风险是本项目规则等级，不等于CVSS；未知、路径未发现及未完成均不能宣称安全。

为复测业主表格中的历史未授权漏洞，目标摘要、详情和每条证据新增 `retest: {status, conclusion}`，由 `DruidRetest` 统一判定，页面与xlsx/docx复用同一结论。`DATA_EXPOSED`表示匿名监控接口暴露；`PAGE_EXPOSED`表示HTML监控页面匿名暴露，不能推断数据泄露；JSON路径返回HTML时仍为 `INCONCLUSIVE`。任一暴露优先报告；全部13项明确认证/来源/业务登录拦截才为 `BLOCKED`（本次未复现、当前来源匿名访问已拦截）；全部404为 `PATH_NOT_FOUND`；混合未知、未完成、失败为 `INCONCLUSIVE`。不会把部分拦截汇总成已修复，也不以指定凭据登录成功覆盖匿名基线。导出可选 `retest` 列（历史漏洞复测结论），附录逐端点始终附复测结论。

凭据验证是独立单目标任务：先运行完整匿名基线，再对已识别且受保护的JSON规则尝试一组用户指定的Druid凭据。只适配Druid固定 `submitLogin` 表单（`loginUsername` / `loginPassword`），不使用字典、不重试、不替换匿名证据。登录 `success`、有效Cookie与受保护JSON复查都通过才标记VERIFIED；业务平台拦截不触发盲发账号。HTTP发送凭据必须传 `allowInsecureHttp:true`，页面每次确认。凭据只在运行闭包中短暂持有，结束清除引用，不进入公开任务、不持久化；这不等于保证JVM内存立即擦除。

### 任务、配额与API

`toolhelper.druid` 初值：max-targets=100、concurrency=4、request-seconds=5、target-seconds=30、max-requests=16、max-response-bytes=1048576、max-request-bytes=262144。启动校验范围，网页显示实际配额。深度64/单字符串64KiB限制在JSON解析前执行；每任务结果预算2MiB，最多保留20任务/结束后30分钟。结果与Cookie不落盘，服务重启清空，不恢复或重发。

每进程只运行一个Druid任务，最多4个不同origin并发，同origin不同监控根串行。取消停止后续请求派发，并等待底层HTTP清理；无法立即中断的DNS/IO仍占用槽位，超时不保证操作系统底层立刻退出。任务COMPLETED表示目标已处理，不代表每个目标全部规则成功；逐目标有执行状态、完成规则数和失败详情。requestKey为UUID，仅当前进程保留期去重；凭据不保留密码副本供比较，重新验证必须使用新key。

继续使用本机session、Host/Origin及严格JSON规则。统一前缀 `/api/v1/druid`；二进制外返回 `{requestId,data}` 或 `{requestId,error}`。

| 方法 | 相对路径 | 请求与用途 |
| --- | --- | --- |
| GET | `/capabilities` | 配额、规则版本、固定目录、整改建议 |
| POST | `/scans` | `{requestKey,targets}`，202返回任务；专用256KiB上限 |
| POST | `/credential-checks` | `{requestKey,target,username,password,allowInsecureHttp}`，202；仍为16KiB上限 |
| GET | `/scans`、`/scans/active` | 已保留任务与当前任务；不自动发起检测 |
| GET / DELETE | `/scans/{id}` | 查询进度 / 取消 |
| GET | `/scans/{id}/results?page=1&size=50` | 脱敏摘要，最多50条/页 |
| GET | `/scans/{id}/results/{targetId}` | 已完成目标的固定端点证据 |
| DELETE | `/results` | 清空本模块已结束结果；有活跃任务时拒绝，不重置目标 |
| POST | `/export` | `{taskId,targetIds,columns,format,details}`，返回xlsx/docx；仍为16KiB上限 |

导出按当前任务选择目标及列，序号必选，支持脱敏明细；XLSX为摘要/端点详情/整改说明工作表，所有单元格按文本写入、不产生公式；DOCX为原生摘要表格及详情、整改段落。浏览器下载，不接受服务端文件路径。GET会话失效可刷新后重试一次，POST/DELETE不自动重放。页面离开继续执行，返回时接续任务；仅URL草稿在应用内存保留，凭据离开即清空。

### 2026-11-25 验证与限制

- 前端39项通过、Vue构建成功。后端在业务402分类修正前全量111项无失败（109通过/2项可选外挂实包跳过）。修正后最新全量112项为109通过/1错误/2跳过：原有electerm恢复测试的Windows原子目录移动发生 `AccessDeniedException`；定向重测时原失败用例通过、同类另一移动用例报相同异常，根因尚未确定。未改动插件安装或恢复模块，不把最新全量记作通过。
- 阶段5覆盖页面外壳、通用JSON、空记录、字段脱敏、深度/响应限制、13规则只读、Cookie隔离、指定凭据、业务402与普通402区分、首页受限但JSON公开、限流/超时/TLS、同源串行、4并发和取消；HTTP契约及原模块导出保留回归。
- 最终阶段5/请求过滤/HTTP契约/MAC/原表格导出的31项定向测试全部通过。随后使用 `mvn -f backend-java/pom.xml -DskipTests package` 生成可执行JAR用于隔离验收；打包成功不代表前述全量异常已解决。日志保存在项目 `.runtime/phase5-final-targeted.log`、`phase5-package.log`、`phase5-recovery-retest.log` 和 `phase5-package-final.log`。
- 历史漏洞复测结论补充后，最新同范围32项定向回归通过；覆盖全部拦截/404/普通402、页面与数据暴露优先级、部分失败不得判修复、JSON返回HTML、空样本、凭据基线隔离、HTTP结果字段及两类导出的结论。前端39项、构建、显式-DskipTests打包通过，日志为 `.runtime/phase5-retest-{java,frontend,build,package}.log`；没有重跑或宣称原electerm全量问题解决。
- 获授权的真实目标 `http://192.168.31.126:8088/druid/index.html` 的13个端点均返回HTTP402。已只读核对完整业务登录拦截签名；未发送任何目标凭据、未复用业务Token、未复现匿名数据暴露。Druid组件与自身鉴权未验证，不能称目标安全。
- 使用更新后的本功能再次匿名复测该目标，13/13项HTTP402并匹配业务登录拦截，任务 `c7ef3116-d22f-49dc-8568-2b06bb57982a`；API、页面汇总和13条详情及xlsx/docx均为 `BLOCKED`，结论“本次未复现：全部检查端点的匿名访问已拦截”。报告ZIP/XML与openpyxl/python-docx读回通过，隔离18085服务验收后已退出。
- 报告ZIP/XML及openpyxl/python-docx读回通过，摘要、13条脱敏详情和整改说明齐全。打包渲染器报 `LibreOffice soffice.exe was not found on PATH`，实际Office排版仍未视觉验收；未安装软件替代该验收。
- 用户授权后，在18085隔离页面检查了13项业务拦截结果、端点详情、Word/Excel/所选目标及列选择；模式切换清空测试凭据，刷新接续同一任务。未在浏览器实际下载或清空结果，二进制导出和清空行为由HTTP/回环测试覆盖。验收服务结束后关闭，不替换用户18081服务。
- 真实Druid独立登录、不同Druid版本/反向代理、真实HTTPS受保护目标、100目标长期并发与DNS重绑定风险仍需专门验收。回环夹具不等于这些真实场景通过。本轮无新增依赖、未改变系统网络、未提交或推送Git。

## 11. 阶段6：KylinOS运维策略

### 实现与依赖

`KylinOpsTool.vue` → `useKylinOps` / `kylinOps.js` → `KylinOpsController` / `KylinOpsService` → `kylin`包。保持既有分层，独立管理SSH连接和策略任务，不复用插件生命周期或业务平台凭据。用户批准后新增Apache MINA SSHD `sshd-core`与`sshd-sftp` 2.20.1，使用现有Java21与默认NIO2传输，无额外Provider。

七项策略及边界：

| 策略 | 已接入能力 | 限制 |
| --- | --- | --- |
| 激活 | 中英文状态识别、按状态显示到期时间；阶段7增加二维码密钥激活和xlsx导出 | 不根据日期推断激活；真实微信扫码及许可激活验收待完成，详见第12节 |
| 定时重启 | cron、固定root脚本、独立LightDM自动登录片段、清理服务、备份恢复 | 部署不立即重启；默认带自动登录，最多等待指定用户X11会话60秒后清理；真实启动时序待验收 |
| 日志 | 固定归档与/tmp保留期，journal vacuum；当前数量/容量统计；部署与立即清理分开 | 不截断活跃日志；立即清理只安装脚本并执行、不写cron；已删除内容不可恢复，数量仅预览快照 |
| VNC | x86_64资产摘要、X11/LightDM预检、服务部署/启停/恢复，stdin之外单独生成DES兼容口令文件 | 默认loopback；LAN地址显式填写；8字符ASCII是传统格式限制，不代表强加密；没有aarch64版，原资产上游签名未取得 |
| openGauss | 检查 gsql 6.0.1，重载前额外检查 gs_ctl 6.0.1，按授权来源生成配置，部署、重载和重启各自确认 | 模板其他参数也整体替换；重启将中断连接；sha256需要已有用户具备相应口令摘要；真实配置语义/认证生效待验收 |
| 组件漏洞 | 固定用户补丁的版本扫描、确认后SFTP上传/dpkg安装、安装后独立验证 | Kylin V10 amd64，健康且未hold的旧版本已安装组件；无独立CVE映射，不提供软件包回滚 |
| 系统优化 | 14类状态扫描，逐项选择、停用mask或移除执行位、后置验证与原状态恢复 | 全部14项可选择；服务disable --now及mask，会话项重命名XDG/DBus入口、移除程序执行位并结束固定残留进程，其余执行位策略不自动结束进程 |

### 连接、计划和数据

“重启数据库服务”使用独立的 `opengauss / RESTART` 计划。预览与执行前核对两份配置、运行中 `opengauss.service` 的 MainPID、数据目录的 postmaster.pid、进程工作目录及 gaussdb 路径。确认后执行一次 `systemctl restart opengauss.service`，核对新主进程并检查原先运行的 StationServerService 是否恢复运行。该操作只使用磁盘上的配置，不生成文件备份。连接中断、事务回滚及站端服务中断均需在维护窗口考虑。测试机已通过只读预览，重启执行和失败路径由本机隔离 SSH 测试覆盖。

openGauss 预览与重载使用固定安装目录 `/data/usershare/firestation/db/opengauss`。后端切换到 `data/single_node` 的属主后，通过绝对路径调用 `bin/gsql`、`bin/gs_ctl`，仅在该次调用中指定 `LD_LIBRARY_PATH` 为安装目录的 `lib`。这解决了非交互登录找不到程序以及动态库加载失败的问题。测试机已通过部署和重载的只读预览。实际重载的参数与失败退出码已在隔离 Bash 测试中验证，真机生效情况仍需在维护操作后核对。

2026-11-26激活检测修正：SSH执行层为分类sudo错误设置`LC_ALL=C`，激活命令继承该环境后实际返回`System is not activated.`；旧解析仅支持中文，因此退出0仍显示UNKNOWN。现兼容目标命令中已核对的英文完整行`System is activated.`和`System is not activated.`，保留`系统未被激活`、`系统未激活`、`系统已激活`和`系统激活`中文输出。仍要求退出0且已激活/未激活标记不矛盾；试用到期时间、技术服务到期时间均不作为激活状态依据。UNKNOWN日志仅记录退出码和状态标记，不记录原始输出。

本次先用回归测试复现英文未激活输出误判，修复后Kylin相关24项测试通过，包含用户两张截图对应中文输出、两种英文状态、非零退出、混合语言矛盾及只有日期的输出；日志为`.runtime/activation-regression-before.log`和`.runtime/activation-regression-after.log`。使用已有信任指纹对授权测试机`192.168.31.126`只读复测，相同命令退出0，结果由UNKNOWN变为NOT_ACTIVATED；未执行激活或系统变更。已激活目标的中文输出由截图回归覆盖，未连接该已激活目标实测。测试夹具关闭时仍可见已记录的Windows NIO2线程池关闭告警，测试断言无失败。

同日补充到期时间展示：沿用`Finding.detail`，未激活显示`试用期到期时间：YYYY-MM-DD`，已激活显示`技术服务到期时间：YYYY-MM-DD`；结果表将“证据 / 说明”简化为“说明”，“activation”显示为“系统激活”。日期兼容中文`试用到期时间`/`试用期到期时间`/`技术服务到期时间`及在目标命令中核对的英文`Expiration date of trial`/`Expiration date of technical service`。仅展示对应状态的明确有效日期；缺失、无效或多个日期互相冲突时显示“未获取”，不混用另一类日期，不改变已识别的激活状态；UNKNOWN显示“未获取明确激活状态”。Java相关25项、前端53项测试通过，前端构建成功；日志为`.runtime/activation-expiration-{java,frontend,build}.log`。授权未激活测试机只读复测返回NOT_ACTIVATED及试用期到期时间`2026-07-29`，记录为`.runtime/activation-expiration-readonly.log`；已激活日期展示由截图及英文夹具覆盖。

2026-11-25交互简化：七项功能直接切换，使用扫描/部署/卸载/验证等独立按钮。变更按钮自动请求计划并打开集中确认弹窗，内容/摘要默认折叠；最终确认仍由用户点击。sudo密码在成功扫描或生成计划后仅保留于前端组件闭包，绑定当前SSH连接；后续扫描与部署直接复用。15分钟未成功扫描或生成计划、断开/更换连接、sudo失败、刷新或离开页面后清除，提供手动清除按钮。取消计划不清除已验证的连接凭据；部署仍由用户确认。指定历史备份恢复移到高级折叠区。

`UNINSTALL`沿用`POST /plans`和`POST /executions`，无需提供备份ID；恢复本工具首次变更前的状态。按主机、端口、指纹及功能聚合历史记录，为每个文件/服务保留首次状态与对应远程备份来源，按最新回执检查外部冲突。多次部署、不同操作范围都不会只恢复最近版本。明确未派发变更的失败记录保存`.unchanged`标记并跳过；缺少回执且没有该标记时拒绝自动卸载。该行为不恢复已删除日志或已发生的重启，系统优化对应恢复所有本功能已管理项。

首次密钥探测拒绝进入认证，仅返回公开SHA256指纹。经可信渠道核对后显式保存host:port信任；认证严格固定该指纹，密钥变化拒绝连接。不读取本地私钥、不修改全局known_hosts。SSH密码认证后移除identity，不保存；sudo密码仅经stdin传入`sudo -k -S`。日志只记录目标、任务/计划ID、功能、状态和错误码，不保留远程原始stderr或秘密。

2026-11-25状态读取故障修正：原实现将所有非零退出都转成`KYLIN_STATE_PROBE_FAILED`且丢弃stderr，历史日志无法确认该次失败的具体原因。现将有界stderr仅用于内存中的白名单分类；sudo诊断使用`LC_ALL=C`，缺少密码、认证失败、sudo授权不足、TTY限制分别返回`KYLIN_SUDO_PASSWORD_REQUIRED`、`KYLIN_SUDO_AUTH_FAILED`、`KYLIN_SUDO_FORBIDDEN`、`KYLIN_SUDO_TTY_REQUIRED`。状态读取工具缺失、动态库、systemd及访问权限错误也分别提示；无法识别时保留通用错误和退出码，日志不回显原始远程输出。sudo默认使用当前SSH用户的密码，前端明确标注用户名，输入框提交后清空，验证过的sudo凭据在当前连接内临时复用；不自动复用SSH密码或放宽远程授权。

本轮使用项目中已有的主机信任记录固定指纹，在指定`192.168.31.126`测试机以`jzq`只读验证：sudo后UID为0；重启、日志、VNC、openGauss、系统优化的状态脚本退出0，并通过完整性与格式验证（状态项分别8/3/4/2/36）。正确凭据下未复现旧故障，不能从历史通用错误断言用户当时输入错误。本次未执行部署、卸载、清理、服务启停或重启；不修改目标sudo或动态库配置。后端更新需重启原服务使新错误分类生效，再从页面重新连接并扫描。

本次增量验证：前端48项、Java定向回归47项（其中Kylin15项）通过，Vue构建及JAR打包成功。覆盖sudo输入为空、错误密码、sudo授权/TTY拒绝、远程stderr不回显、普通命令失败分类，以及前端预检失败后清空密码且不执行。记录位于`.runtime/phase6-probe-frontend.log`、`.runtime/phase6-probe-build.log`、`.runtime/phase6-probe-package.log`、`.runtime/phase6-probe-readonly.log`。SSH夹具关闭期间仍可见已记录的Windows NIO2线程池关闭告警，本轮未修复，不等同全量环境无异常。

一个连接、一个写任务；空闲15分钟断开，页面后台轮询不续期；计划5分钟一次有效，任务摘要保留30分钟/最多20项。连接/认证各15秒，普通命令30秒；立即清理300秒。每个stdout/stderr各256KiB。SFTP逐块检查取消，单请求30秒，上传60秒加当前在途请求等待；不是瞬时强制取消。SSH连接底层读超时16分钟，命令期限独立。

所有POST不自动重放，只有GET可恢复一次401。刷新只读取当前连接和任务，不发起新写操作。计划在提交时消耗，执行前及上传后核对状态；断线/超时区分FAILED、PARTIAL和UNKNOWN_REMOTE_STATE，取消不能承诺撤销已派发操作。

本机`<toolhelper.data-root>/kylin/known-hosts/`保存信任，`operations/`保存原状态和变更后状态索引，不含密码。默认数据根仍在项目`.runtime/local-data`。远程备份固定`/var/lib/toolhelper/operations/<UUID>/`，root所属0700目录/0600文件；临时SFTP目录`/tmp/toolhelper-<UUID>/`为0700，只清理本任务固定文件。未取得变更后状态回执时不盲目生成恢复计划，外部修改冲突拒绝覆盖。恢复原文件内容、属主/权限、服务启用和运行状态，不固定恢复成enable；异常/瞬态服务状态会拒绝变更。

### 用户提供补丁：扫描、修复与验证

`KylinPatch`使用内置`kylin-offline-upgrade_1.0.0.33-0k1.11_amd64.deb`，178172字节，SHA256=`92fbdd5421a9a0783c123a30005f87f007feff0f3a5b45424ebcb32823e7fdc8`。来源为用户本轮指定目录，未新增下载源或第三方依赖；包内元数据与摘要均已核对。摘要证明本次分发字节与提供文件一致，不代替厂商签名验证，尚无独立厂商公告/CVE映射。

扫描与验证均重新通过SSH读取状态，无需sudo，使用目标`dpkg --compare-versions`排序版本。查询错误不会当作未安装；验证要求目标为Kylin V10 amd64、组件完整配置且包审计正常、版本达到提供基线、`kylin-offline-upgrade.service`为loaded/active/enabled。`PATCH_REQUIRED`只表示低于提供的补丁版本，`PATCH_VERIFIED`只表示上述检查通过，不代表所有漏洞已修复。未安装、包异常、管理员hold、系统/架构不匹配以及版本已达到或更高时拒绝修复，避免全新安装或降级。

点击“修复”生成`REPAIR`一次性计划，展示当前/目标版本、固定摘要、服务影响及限制；用户确认后才派发。执行前复查计划状态，经SFTP上传到随机0700暂存目录，再复制到root所属0700目录中的0600快照。对root副本核对SHA256及`dpkg-deb`实际Package/Version/Architecture，再运行`dpkg --no-act --install`。预检或状态复查失败不派发安装。通过后执行`DEBIAN_FRONTEND=noninteractive dpkg --force-confold --install`，命令期限300秒；保留现有conffile，不自动安装依赖、运行apt修复或重启系统。

补丁维护脚本会更新桌面/MIME关联、启用并重启离线升级服务，可能中断正在执行的离线升级，须安排维护窗口。维护脚本也可能修改conffile之外的文件；退出0后仍重新检查包和服务。失败/断线/超时可能部分生效，不自动重试或宣称回滚；“验证”可在之后重新读取当前状态。

本机`kylin/operations/<UUID>.patch-before.json`、`.patch-after.json`及失败时的`.patch-failed.json`记录目标/指纹、时间、补丁摘要和包/服务状态，不含密码；它们是安装记录，不进入普通文件备份恢复列表。软件包升级不提供一键卸载/降级。只清理本任务固定临时文件；安装命令超时、断线或取消且未返回时，保留root副本，避免删除仍被dpkg读取的文件。此时可在`/var/lib/toolhelper/operations/<安装记录ID>/patch.deb`人工核对，不应盲目重装。

2026-11-25增量验证：Java定向回归54项（Kylin原15项、补丁7项及HTTP/过滤/MAC/Druid/导出32项）、前端53项通过，Vue生产构建与JAR打包成功。补丁测试通过内嵌SSH/SFTP实际上传固定字节，覆盖确认/重放、状态漂移、hold/新版本拒绝、预检失败不安装、安装部分失败不重试、安装后版本未变化/服务异常不能判成功；Bash夹具实际执行状态与校验脚本，检查摘要、包元数据及预检分支。日志为`.runtime/phase6-patch-{package,frontend,build}.log`。这些隔离测试不代表真实维护脚本安装已验收；Windows NIO2关闭告警仍保留。

使用已有固定主机指纹，只读检查授权目标`192.168.31.126`：Kylin Desktop V10SP1/amd64，组件`install ok installed`、版本`1.0.0.33-0k1.9`、dpkg审计CLEAN，服务loaded/active/enabled；扫描返回PATCH_REQUIRED/PATCH_NOT_VERIFIED。已确认目标dpkg支持no-act、audit、confold，记录位于`.runtime/phase6-patch-readonly.log`。本轮未向真实目标上传、安装补丁或执行清理，真实修复仍由用户在页面确认后实施。

18086隔离页面已检查扫描/修复/验证按钮、旧版本结果、验证重新读取时间、修复确认弹窗中的服务影响/版本/摘要以及取消返回。页面夹具没有SSH或安装能力；截图为`.runtime/phase6-patch-confirm.jpg`。验收临时标签与夹具服务已关闭，未替换用户18081后端服务。

### HTTP接口

均以`/api/v1/kylin`开头，沿用本机会话、Host/Origin、16KiB请求体及严格JSON字段校验。

| 方法 | 路径 | 用途 |
| --- | --- | --- |
| GET | `/capabilities` | 七项策略、14类优化、资产摘要/状态和限制 |
| POST | `/host-key-probes`、`/host-key-trust` | 无凭据探测、明确确认信任 |
| POST | `/connections` | 认证建立连接 |
| GET | `/connections/current` | 当前连接和系统信息 |
| DELETE | `/connections/{id}` | 空闲时断开 |
| GET | `/connections/{id}/backups` | 当前目标与密钥匹配的备份索引 |
| POST | `/scans`、`/plans` | 固定策略只读检测、变更预览 |
| POST | `/executions` | 一次性计划与confirmed确认，202创建任务 |
| GET | `/tasks/active`、`/tasks/{id}` | 当前任务及结果 |
| DELETE | `/tasks/{id}` | 请求停止后续步骤 |

### 2026-11-25验证与待办

- 交互简化增量验证：前端47项通过；Kylin13项及相关模块合计45项Java定向回归通过，生产构建/JAR打包通过。覆盖直接操作只准备预览、取消/失败不执行、同次sudo免二次输入、重复部署后首次状态恢复、跨范围备份来源与外部冲突。浏览器通过18086本地夹具检查定时重启直接按钮、部署/卸载确认及取消返回，夹具没有SSH能力；页面截图为`.runtime/phase6-simple-operations.jpg`。夹具及临时标签已关闭。本轮未操作真实目标。

- 阶段6测试11项、HTTP/请求过滤/MAC/Druid/导出合计43项定向回归通过；前端44项、Vue生产构建和JAR打包通过，日志在`.runtime/phase6-*`。
- 内嵌真实SSH/SFTP覆盖主机密钥错误前不发凭据、错误密码、sudo stdin、实际文件上传、退出7、输出上限、超时和派发前取消。执行夹具覆盖状态变化拒绝写、确认门槛、计划重放拒绝、应用失败PARTIAL、回执、恢复冲突和原执行位恢复。执行夹具不代表真实Linux策略命令已验收。
- 已安装Git Bash对生成的重启/清理/状态/优化应用及恢复脚本执行`bash -n`，未运行这些脚本的远程副作用。真实`systemd-analyze verify`、LightDM生效时序、openGauss语义/认证与reload、VNC实际画面和日志删除均待真机验收。
- Bash夹具实际执行只读状态脚本，覆盖systemd服务不存在且查询退出非零、其他查询失败中止；后台读取备份不续期SSH的断言通过。夹具不访问宿主机systemd或目标服务。
- Windows NIO2在密钥拒绝/错误认证的连接关闭测试中仍偶发后台`IllegalStateException: Executor has been shut down`，等待关闭后仍有复现。测试断言、后续连接与进程退出正常；根因和长期连接稳定性尚未确认，不隐藏该诊断。
- 初版历史页面验收：用户授权后在18086隔离页面检查七项功能、重启默认自动登录、日志保留期/独立立即清理、VNC默认回环、openGauss独立reload、当时的补丁基线限制及14项优化的只读禁用状态；未连接时变更按钮禁用，底部显示“KylinOS：SSH未连接”。初版仅覆盖未连接状态和表单交互，未在浏览器执行远程策略；后续补丁增量验收见上文。
- 初版按用户要求未连接真机，后续已使用项目固定指纹进行上述只读检查，未执行目标写入、服务启停、日志清理或重启。原electerm全量Windows目录移动异常仍是前阶段待办，本轮没有宣称全量已解决。

## 12. 阶段7：KylinOS密钥激活

更新日期：2026-11-26。

### 实现范围

- 页面按钮统一为“激活检测”。结果六列为检查对象、结果、说明、服务序列号、激活密钥、主机SN码；说明按状态展示试用期或技术服务到期时间。密钥按用户回复明文展示。
- 独立安全提取 `/etc/.kyinfo` 的 KEY/key，不执行文件内容；缺失、无法读取或重复/无效字段显示未获取，不影响独立激活状态判断。
- 激活前重新检测，只有明确未激活才继续；已激活目标不提供再次激活、续期或取消激活。
- 表单要求变电站名称、服务序列号、原始激活密钥；主机SN由目标系统自动绑定，无须手工输入。序列号预填目标KEY；用户确认：**差异提示后允许明确确认继续**。
- Java沿用Apache MINA SSHD，固定PTY运行 `sudo kylin-system-verify`。原始激活密钥、变电站名称和SN留在当前页面，不发送给激活终端；激活时只传服务序列号和微信生成的激活码。
- 在固定bash子进程设置 `QRCODE_TYPE=XPM`，严格解析目标qrencode产生的两色XPM像素，由JDK ImageIO转换PNG供页面显示、放大；不自行生成注册载荷，无新依赖。
- 二维码出现后保持原进程/通道，最长等待10分钟。用户微信扫码并输入原始密钥取得激活码，回填后明确提交，服务才发送回车继续。任务互斥、一次提交，响应丢失只查询原任务，不重放POST。
- 新版按提示分别输入序列号和激活码。已核对的旧版命令自动带内置序列号，不提示输入序列号；仅与表单值一致时提交激活码，不一致即停止，避免向激活码提示误送序列号。
- 只有已核实成功标记 `[system_real]11, ret=0`、退出0且后置检测已激活才判成功。拒绝、未知提示、断线或超时不自动重试。提交后取消不能保证撤销许可变更。
- sudo沿用同一页面缓存，验证成功后当前连接内复用；清除、到期、失败、连接改变和离页释放引用。
- XLSX固定五列：变电站名称、服务序列号、激活密钥、激活码、主机SN码。复用TableExport、按文本写入；允许检测后补录，主机SN列注明“由目标系统自动绑定”，不要求手工填写。只保留当前页面当前连接一条记录，离页/断开清除，不写历史台账或浏览器存储。

### 分层与接口

`KylinOpsTool.vue` / `KylinActivationDialog.vue` → `useKylinOps.js` / `kylinOps.js` → `KylinOpsController` / `KylinOpsService` → `KylinActivationExecutor` / `KylinActivation` / `KylinSshClient`。

均位于 `/api/v1/kylin`，沿用本机会话、Host/Origin、严格JSON和禁止缓存策略：

| 方法 | 路径 | 用途 |
| --- | --- | --- |
| POST | `/scans`，feature=activation | 状态、到期说明及KEY |
| POST | `/activation-tasks` | confirmed确认后启动任务；serialDifferenceConfirmed表示差异已确认 |
| GET | `/activation-tasks/current`、`/activation-tasks/{id}` | 查询原任务，不触发激活 |
| GET | `/activation-tasks/{id}/qr` | 当前任务PNG，失效后拒绝读取 |
| POST | `/activation-tasks/{id}/continue` | 一次性提交生成的激活码 |
| DELETE | `/activation-tasks/{id}` | 停止后续步骤，关闭专用通道 |
| POST | `/activation-export` | 内存生成五列xlsx，不执行目标命令 |

二维码和终端输出不落盘，DTO默认字符串脱敏，日志仅记录任务ID、状态和错误码。明文导出由用户明确点击确认。

### 本次验证

- 前端 `npm test`：58项通过，其中Kylin相关19项；覆盖二维码前不继续、只发送生成激活码、丢失响应不重发、序列号差异拒绝/确认、取消原任务及连接变更清除记录。
- Java定向33项通过：KylinActivationTest 7项、KylinOpsTest 18项、KylinPatchTest 7项、HttpContractTest 1项；覆盖内嵌真实SSH交互、中文分片提示、免密sudo、错误密码、等待/取消、重复提交、旧版内置序列号差异、无效二维码、未知远程结果、文本XLSX及HTTP保护。
- Vue生产构建、JAR打包通过。打包结果见项目 `.runtime/phase7-package-final.log`；测试日志为 `.runtime/phase7-{frontend-suite,java-final,build-final}.log`。
- 只读核对目标系统新旧激活脚本及qrencode 4.0.2，使用公共示例URL验证目标XPM格式；未运行真实 `kylin-system-verify`，未生成真实注册二维码，未提交真实序列号或激活码，不改变目标许可状态。
- Windows NIO2测试夹具关闭时仍会出现历史 `Executor has been shut down` 后台告警，断言及进程退出正常，本轮未修复该已有问题；不能据此宣称长期连接稳定性已验收。

### 待真实验收

1. 启动真实激活程序至二维码后取消的测试授权仍待回复；尚未验证该版本完整PTY流程。
2. 微信实际扫描Web显示的真实注册二维码、获取生成激活码及真正激活，均未执行；隔离测试不替代许可变更验收。
3. 浏览器页面验收访问 `http://127.0.0.1:18087/tools/kylin` 曾被自动审批拒绝，理由是该本机来源尚未授权；已发起授权问题，未收到回复前不绕过访问。页面视觉/交互仍待验收。
4. 目标版本或输出不受支持时返回明确错误，不自行跳过二维码，也不降级为盲目输入。

### 使用

更新后重启Java后端；开发环境继续 `npm run dev`，同页重新连接SSH。进入系统激活功能，先激活检测，再按弹窗完成扫码及提交。导出应在断开或离开页面前完成。当前实现未提交或推送Git。

## 13. 阶段10：群 Ping

群 Ping 使用 Java 本机服务执行系统 Ping，不经浏览器或远程服务器。页面先解析用户明确输入的目标；只有点击“开始 Ping”才创建探测任务。支持单个 IPv4、CIDR、同网段末段范围、多行地址及 UTF-8 TXT（每行一个目标，空行与 `#` 注释忽略），不支持 IPv6、主机名或跨网段范围。解析错误会给出行号，输入顺序去重；任意目标错误或超出4096个上限时整体拒绝。

系统 Ping 由 `ProcessBuilder` 以固定参数数组调用 Windows、Linux 或 macOS 自带命令，不拼接 shell 命令。每个目标默认4次、单次超时1000ms；并发默认50，上限200。服务再次校验参数，单个 Java 服务实例只运行一个任务。系统输出不匹配适配器时按“探测错误/无法判断”处理；接收不到 ICMP Echo 仅显示“无响应”，不推断主机离线。延迟只按系统 Ping 报告的成功 Echo 计算；Windows `<1ms` 保留为 `<1 ms` 显示，不伪造精确小数。

结果按输入顺序返回，完成任务可排序显示；统计中的“成功目标平均 RTT 的平均值”按每个成功目标的平均 RTT 等权计算。取消时停止创建后续进程并终止运行中的 Ping 子进程；清理完成后才释放唯一任务槽，已完成结果保留，未启动目标不生成结果行。CSV 与 XLSX 导出当前任务的已完成行；CSV 对公式前缀作文本保护，XLSX 使用既有 `TableExport` 内联文本单元格。任务与结果仅保存在服务内存，最多保留20项、30分钟；服务重启会清空，页面不自动重放任务。

API 位于 `/api/v1/ping` 并沿用本机会话与 Host/Origin 校验：

| 方法 | 路径 | 用途 |
| --- | --- | --- |
| GET | `/capabilities` | 平台、Ping 工具可用性、输入类型和服务配额 |
| POST | `/targets/parse` | 纯校验、展开、去重；不发网络探测 |
| POST | `/tasks` | 提交用户显式确认的目标与探测参数，返回202及任务 |
| GET | `/tasks/active`、`/tasks/{id}` | 接回当前任务或查看已保留任务 |
| DELETE | `/tasks/{id}` | 停止后续探测并清理运行中的系统进程 |
| POST | `/export` | 导出该任务已完成结果为 CSV 或 XLSX |

POST/DELETE 失败时不自动重放；刷新后页面只查询活动任务，不自动再次提交。无需额外依赖，不访问目标网络的定向 Java 测试覆盖输入边界、Windows中英文及Unix统计解析、任务幂等、停止和部分结果导出。

## 14. 阶段11：Cron 表达式

`/tools/cron` 使用现有 Spring `CronExpression` 与 JDK `java.time`，不新增依赖。独立于阶段3 `ValidationCron` 和 Kylin 定时策略，不改变这两个模块的语法和调度行为。该工具仅计算时间，不执行命令、不创建调度器、不保存历史。

- 默认 `SPRING_6`：秒、分、时、日、月、周；支持基础规则、月/周英文别名及合法 `L/W/#` 组合。`#` 限1–5；日中的 `W` 限1–31。拒绝年份、宏和命令整行。
- `FIVE_FIELD_SUBSET`：分、时、日、月、周；仅数字及 `* , - /`，内部补0秒计算。不自动猜测模式或删除秒字段。
- 星期0/7为周日、1为周一；两个模式均拒绝日与周同时具体约束，以免与Unix Cron语义混淆。只有字面 `*` 或六段日/周的 `?` 算未限制。
- 生成器支持所有值、固定值、列表、范围、起点/步长，日周互斥；高级表达式保留在手动编辑区，显式生成才替换。
- 默认 `Asia/Shanghai`、服务端当前时间、预览10次；支持IANA时区、UTC、自定义本地起点。下一时刻严格晚于起点，最多100次、向后8年。返回 `COMPLETE`、`NO_FUTURE_TIME` 或 `WINDOW_END`，语法合法但无日期不伪装成执行成功。
- 夏令时缺口起点拒绝，重复起点要求明确偏移；后续运行跳过缺口，回拨可能出现本地时间相同但偏移不同的两行。响应同时提供本地时间、偏移、星期和UTC瞬间。
- 预览默认每页5条，可切换5/10/20/50。修改输入使旧结果立即失效，迟到响应不能覆盖新输入；复制全部预览包含所有分页。剪贴板失败提供可选中文本。草稿仅保留在前端模块内存，刷新清空。

| 方法 | API | 用途 |
| --- | --- | --- |
| GET | `/api/v1/cron/capabilities` | 模式、模板、时区及上限 |
| POST | `/api/v1/cron/analyze` | 校验表达式、字段解释和未来时间 |
| POST | `/api/v1/cron/generate` | 结构化规则生成并执行同一分析流程 |

所有接口沿用本机来源和会话保护；JSON请求体最多16 KiB、表达式最多128字符，POST不自动重放。`analyze`接受 `mode/expression/zoneId/startLocal/startOffset/count`；`generate`用 `fields` 替代 `expression`，字段名为 `second/minute/hour/day/month/week`（五段不含second），每项为 `kind/values/start/end/step`。

计算使用HTTP异步响应、专用有界线程池（`toolhelper.cron.threads: 2`）、等待队列（`queue-capacity: 8`）及响应预算（`timeout-ms: 2000`）；配置只能下调。队满返回 `CRON_BUSY`，超时返回 `CRON_CALCULATION_TIMEOUT`，不返回不完整的成功预览。中断不保证强制终止单次引擎计算，未退出的计算仍占原线程，不会创建替代线程突破配额。

定向测试覆盖字段和方言、模板与生成一致性、闰年/月末/高级修饰符、混合规则说明、无有效日期与窗口、夏令时缺口/回拨、并发排队/超时/回收、真实HTTP会话与错误契约，以及前端分页、复制和请求生命周期。

## 15. 阶段12：SQL 语句生成与格式化

页面 `/tools/sql` 使用 `SqlTool.vue`、`SqlConditions.vue`、`SqlValueInput.vue`，通过 `useSql.js` / `api/sql.js` 调用 `SqlController`。后端 `sql` 包封装请求模型、方言、生成器、词法保护、格式化器与计算服务；`SqlProperties` 负责启动配置校验。SQL仅在内存中处理，不连接数据库、不执行SQL、不写历史或SQL原文日志。

### 使用范围

- 方言为 MySQL / PostgreSQL，默认 MySQL；不自动转换方言、不宣称兼容 openGauss。MySQL 可选 `BACKSLASH` / `NO_BACKSLASH_ESCAPES`，须与目标库一致；PostgreSQL 使用 `STANDARD`，生成字符串明确采用 E 字符串。
- 五类生成：SELECT（列、条件、排序、LIMIT）、单行 INSERT、UPDATE、DELETE、CREATE TABLE。UPDATE / DELETE 必须有有效条件；条件为单组 AND / OR，不接受任意 SQL 片段。
- STRING / NUMBER / BOOLEAN / NULL 明确分开，NUMBER 传十进制字符串，避免 JavaScript 数值精度丢失。STRING 空输入是空字符串；NULL 不携带文本。名称按原样引用，MySQL 名称限64字符、PostgreSQL限63 UTF-8字节；允许字母、数字、下划线，不能以数字开头。
- LIKE 的 `CONTAINS` 自动处理 `%`、`_`、`!` 并使用 `ESCAPE '!'`；`PATTERN` 保留用户通配符。NULL判断使用 IS NULL / IS NOT NULL。
- 建表支持常用字段类型、长度/精度、主键、唯一、可空、单个整数自增/Identity、字面量默认值和表注释。默认值校验类型、整数范围、DECIMAL精度和字符长度。MySQL固定 InnoDB / utf8mb4，TEXT的主键、唯一及字面量默认值首版拒绝；DATETIME仅MySQL支持。PostgreSQL表注释独立生成 COMMENT ON TABLE。版本差异、日期内容有效性及表结构须由使用者核对。

格式化用锁定的 `com.alibaba:druid:1.2.28`（Apache 2.0），只调用 SQL parser / formatter；未引入 starter、未启用连接池或监控。固定版本许可、发行POM来源保存在 `src/main/resources/META-INF/NOTICE-druid.txt`，许可全文为 `LICENSE-druid.txt`，会随JAR发布。

格式化先有界扫描原文，屏蔽字面量/引号名称、去除普通注释交给引擎解析排版；通过上/小写两份引擎输出识别关键字，再按原token回放受保护内容和注释，并独立比较输出token。只允许关键字大小写和空白排版变化。支持关键字大/小写、2/4空格缩进；保留行注释结束换行、字符串内连续空格/换行、PostgreSQL E/dollar字符串及引号名称。引擎若规范化结构、无法保真，返回 `SQL_FORMAT_NOT_PRESERVED`，不发布部分结果。

首版限 SELECT / INSERT / UPDATE / DELETE / CREATE TABLE / COMMENT 及其中受支持的 WITH 查询；拒绝存储过程、触发器、DELIMITER/psql命令、模板/参数占位符、hint/MySQL可执行注释、MySQL双引号。并非所有合法SQL都能格式化；引擎改写别名、运算符或DDL等价结构时也可能拒绝。

### 接口与资源限制

全部接口沿用回环地址、Host/Origin、本机会话与JSON结构保护，响应不缓存。GET可在会话失效后恢复一次，POST不自动重放。

| 方法 | API | 主要字段 |
| --- | --- | --- |
| GET | `/api/v1/sql/capabilities` | 返回方言、类型、选项、配额及不支持清单 |
| POST | `/api/v1/sql/generate` | `dialect/escapeMode/statementType/schema/table`及对应的`select/insert/update/delete/create`之一 |
| POST | `/api/v1/sql/format` | `dialect/escapeMode/sql/keywordCase/indentSize` |

生成示例：

```json
{
  "dialect": "MYSQL", "escapeMode": "BACKSLASH", "statementType": "SELECT",
  "table": "devices",
  "select": {
    "allColumns": true, "columns": [], "junction": "AND",
    "conditions": [{"column": "sn", "operator": "=", "value": {"type": "STRING", "value": "00123"}}],
    "orders": [], "limit": "10"
  }
}
```

响应 `data` 包含 `sql/dialect/statementCount/warnings`。业务错误包括 `SQL_INVALID_INPUT`、`SQL_WHERE_REQUIRED`、`SQL_UNSUPPORTED_DIALECT`、`SQL_UNSUPPORTED_SYNTAX`、`SQL_FORMAT_NOT_PRESERVED`、`SQL_TOO_LARGE`、`SQL_TOO_COMPLEX`、`SQL_BUSY`、`SQL_TIMEOUT`；解析器异常不原样泄漏SQL片段。

原始SQL/UTF-8导入限256 KiB，生成请求256 KiB、格式化JSON请求2 MiB（兼顾转义膨胀）。请求过滤器仅对这两个POST精确路径设置额度；其他路径不放宽。生成最多100字段、50条件、10排序；格式化最多50语句、50000 token、64层括号，输出限1 MiB。

`toolhelper.sql` 默认 `threads: 2`、`queue-capacity: 4`、`timeout-ms: 3000`，配置只能下调。使用专用有界线程池和HTTP异步响应，队满快速拒绝，超时丢弃迟到结果并移除等待任务。Future取消/中断不保证强制终止解析；未退出的计算继续占原线程，不新增替代线程。

前端双页签和五类草稿只保留模块内存，刷新清空；修改输入使结果失效，取消和版本号防止迟到覆盖。支持严格UTF-8/BOM导入、复制和`.sql`下载；导入失败保留原文。生成结果送入格式化时，已有不同输入需要确认替换。

### 本轮验证与限制（2026-11-27）

- `npm test`：83项全部通过；`npm run build`通过。
- Java最终全量196项中192通过、1失败、1错误、2项官方插件实包可选测试跳过。SQL定向15项全部通过。全量未通过的是既有Modbus停止轮询用例和electerm目录恢复用例，后者日志为Windows移动临时目录的AccessDeniedException；两类随后单独重跑8项全部通过，不能据此宣称全量稳定通过。日志为`.runtime/sql-prototype/full-test-final.log`和`existing-retest-final.log`。
- 隔离JAR在18092启动，能力接口、PostgreSQL精确数值/字符串生成并送入格式化、无WHERE拒绝通过HTTP实测；真实HTTP测试也覆盖会话保护和未知字段拒绝。未执行真实数据库SQL。
- 标准 `backend-java/target` 打包在Spring Boot重命名 `.jar.original` 时失败，权限提升后仍失败，原因未确认，未停止用户Java进程。使用项目内临时POM指向相同源码、资源和dist，以独立输出目录成功生成并启动可执行包：`.runtime/sql-prototype/target/toolhelper-local-service-0.1.0.jar`。标准target中约3.6 MB的普通JAR不可当成此次可运行Boot包。
- 浏览器访问新来源 `http://127.0.0.1:18092` 被自动审批拒绝，原因是该来源尚无明确授权；已提交授权请求。页面目视、窄屏和浏览器复制/下载验收待完成。

后续页面样式移植：采用用户确认的浅色参数区/深色代码区，保留显式Java生成和格式化、五类表单、转义选项、导入/复制/下载及结果失效机制；预览增加行号和辅助着色，大文本只显示原文。独立demo及路由已移除。用户随后明确授权浏览器访问 `http://127.0.0.1:5173/tools/sql`，已通过该正式页面验证生成、格式化、送入格式化、复制成功提示、`.sql`下载及窄屏上下布局；下载内容与服务结果一致，含HTML样式内容的字符串仅作为文本显示。83项前端测试及生产构建通过。该次授权只用于此次页面验收，不更改先前18092来源的授权状态。

开发使用原启动方式：在项目根目录分别运行 `npm run dev` 和 `mvn -f backend-java/pom.xml spring-boot:run`。已有Java实例需由用户重启以载入新增API。验收可运行包也可从项目根目录运行 `java -jar .runtime/sql-prototype/target/toolhelper-local-service-0.1.0.jar`；默认18081端口须空闲，不能与现有服务冲突。


## 本阶段验证记录（2026-11-28）

- 前端：npm test 98 项全部通过，npm run build 通过。
- Java 全量：mvn -o -f backend-java/pom.xml package 成功，211 项中 206 项通过、5 项按条件跳过；默认不连接外部 MQTT Broker。
- 最终定向复验：EarlyModbusCodecTest、MqttModbusHttpTest、MqttModbusIntegrationTest 在显式指定隔离 EMQX 后共 11 项全部通过，含新增断线/游标窗口与连接握手中停止清理测试。
- 浏览器实测：连接 RUNNING，烟雾值 777 应用后版本 2，独立客户端查询得到 01 04 02 03 09 79 C6，界面收到 1、发布 1，停止恢复未连接。临时服务与 Broker 测试结束后关闭。
- 认证拒绝、订阅拒绝、发布超时及不同 Broker 实例未做真实故障注入；目标虚拟机监测软件的解析、在线及报警验收未执行。协议 ASCII 和线圈示例矛盾保留待现场确认。

日志位于工程 .runtime/mqtt-frontend-tests.log、mqtt-frontend-build.log、mqtt-java-all.log、mqtt-integration.log 和 mqtt-package.log。


## 16. 模拟电表后端（2026-11-29）

入口：MQTT 测试工具 → 电表与 I/O 模拟 → 电表页签（/tools/meter-io-mqtt）。已支持 DJSU2108 直流表（固定从站 1）与 DDSU2108 单相交流表（固定从站 2）的 MQTT 查询应答，不新增依赖。

先填写网关 Broker，为电表绑定网关，再点击连接。两表可共用一个网关或分绑两个网关；绑定电表自动解除该网关的探测器绑定并保留其草稿。修改数值后点击“应用当前网关电表数据”，更新绑定网关的全部电表运行快照，等待监测服务下一轮查询。顶部查看网关不改变应用目标。运行期间锁定增删网关、设备拓扑和绑定；停止全部网关后可编辑拓扑。

模拟器 SUB 为 firetopic/__meterTopicKey/down，PUB 为 firetopic/__meterTopicKey/up；payload 是含 CRC 的 RTU 原始二进制，不是 HEX 文本或 Modbus TCP。仅支持 FC03，直流范围 0x0000–0x0010（17 字），交流 0x0000–0x000D（14 字）。同 Broker 两电表会话使用普通订阅，仅在从站地址互斥时允许共用固定主题；各会话过滤其他地址查询，filtered 与 dropped 分开统计。

### 编码与接口

当前显式采用 firesys-legacy-v1：适配已核对旧监测程序的 signed16(first) × 256 + signed16(second) 算法，不宣称为厂家标准 32 位字序。双寄存器原始整数范围 -8388608..8388607，仅交流组合总电能、有功功率及功率因数允许负值；直流非负。倍率、字段及单寄存器上限由 MeterProfile 校验。

测量值通过 measurements 的十进制字符串传输，JSON 数字、科学计数法、超精度及溢出拒绝，不做静默取整。直流 baudRateRaw 必填 0–65535，默认 0 是未确认枚举的占位，不标注为 9600；交流不接受该字段，0x000D 固定补零，不开放远端通信参数寄存器 0x01FB/0x0226。

继续使用 /api/v1/mqtt-modbus：

- capabilities.meter 声明 types、encodingProfile、downTopic/upTopic、functions、addresses、readRanges、maxPerGateway；旧后端不声明时前端禁用电表连接并提示升级。
- 创建会话增加 kind: meter 和 meters（devices 为空）；旧请求缺省 kind 仍为 early。每块 Meter 含 id/gatewayKey/type/address/encodingProfile/baudRateRaw/measurements。
- profile 提交 expectedVersion + meters，校验完整快照后原子替换并增加版本；禁止运行时改变 ID、类型、绑定或地址。
- 会话返回 kind/meters/filtered，原连接、停止、事件、心跳和 60 秒租约机制复用。每网关一客户端，最多 8 个会话，有界队列 64、事件 200。
- 前端共享草稿，切换工具保留；刷新从仍活动快照恢复两表绑定与已应用值，不恢复未应用修改。轮询不覆盖草稿；电表固定运行主题不覆盖原探测器自定义主题。

### 本轮验证

前端 npm test 111 项全部通过，生产构建通过。Java 全量 package 为 219 项、0 失败、0 错误、10 项条件跳过（其中 8 项需显式 Broker）；另对 tcp://127.0.0.1:21883 的隔离 EMQX 执行电表/极早期协议、HTTP 和集成测试 17 项全部通过。最终前端调整后重新 build，并以 -DskipTests package 成功打包，无新增 Java 改动。

已连接用户 VM 192.168.31.126:1883，核对实际运行 JAR 的三个关键 class 哈希与离线包一致。通过其真实查询、spring.log 的保存成功记录及 GET /index/getMeterLastData 验证：

| 数据 | 直流 | 交流 |
| --- | --- | --- |
| 电压/电流/功率 | 350 V / 10 A / 3.5 kW | 220 V / 5 A / -1.045 kW |
| 总电能 | 1250 kWh | 1250 kWh |
| 分项电能 | 尖100/峰350/平500/谷300 kWh | 正向1200/反向50 kWh |
| 功率因数/频率 | 不适用 | 0.95 / 50 Hz |

页面验证一网关双表及同 Broker 分绑各一表；分绑后只应答自身地址，无重复发布。停止直流后交流继续响应（接口时间分别为 00:49:00/00:50:00），刷新恢复、负功率应用及越界拒绝通过，控制台无错误。未目视验收原生监测界面、逐项变化或告警；不同 Broker 实例路由及认证/订阅拒绝、发布超时真实故障注入未执行。

测试未直接修改 VM 配置/程序/数据库，模拟测量由监测服务原有流程保存。测试会话和临时 18085 Java/21883 Broker 已停止，原 18081 Java/5173 Vite 保留。请重启常用 Java 后端以加载新增能力；最终包为 backend-java/target/toolhelper-local-service-0.1.0.jar，前端静态资源已打入其中。

日志：.runtime/meter-frontend-tests-final.log、meter-build-final.log、meter-package.log、meter-integration.log、meter-package-final.log。详细实施与协议限制见 D:/DevlopProject/Knowledge_Base/ToolHelper_Web_Base/模拟电表-后端实施方案.md。

## 17. 阶段15：Node-RED 可视化编排

Java新增 `nodered/NodeRedStore`、`nodered/NodeRedProcess`、`service/NodeRedService` 和 `controller/NodeRedController`。独立宿主及官方编辑器扩展在项目 `runtime-nodered/`；仅为共享 `TaskCoordinator` 增加 `nodered` 任务归属，未改变electerm/DBX的公开接口。

### 启动与组件准备

首版Windows x64，Java21。独立组件由本项目构建，最终使用者不需要全局Node/npm。开发者在项目根目录执行 `pwsh -File runtime-nodered/build-runtime.ps1`（PowerShell 7），或接收已经验收的完整ZIP及release.json，放入 `.runtime/nodered-artifacts/`。构建、许可证和来源详见 `../runtime-nodered/README.md`。

Node-RED 用户选择初始化/更新时，后端查询 npm 官方 `node-red` 包的 latest 正式版本，调用随应用发布的 `install-runtime.ps1` 在本机私有目录下载 SHA-256 固定的 Node.js 运行时，并以 npm 官方 registry 安装精确 Node-RED 版本及固定外挂节点依赖。候选 ZIP 进入既有大小/SHA-256校验、安全解压、快照和事务切换；不读取 ToolHelper GitHub Release 的组件资产。npm 下载遵循用户当前 npm/环境代理配置；Java 官方 GitHub 下载由 Java 下载客户端管理。

升级后重启Java，进入 `/tools/nodered`，点击初始化/打开工作台；已有流程启动前确认。已有健康实例只签发编辑器会话。程序在 `<dataRoot>/plugins/nodered/current/`，实际流程在 `<dataRoot>/nodered/user-data/`。数据根继续沿用项目配置，默认 `.runtime/local-data`。

### 接口

全部地址以 `/api/v1/nodered` 为前缀，响应采用现有 `{requestId,data}` / `{requestId,error}`，沿用本机会话、Host/Origin和JSON体积限制。

| 方法 | 地址 | 行为 |
| --- | --- | --- |
| GET | `/status` | 安装、版本、engine、instanceId、端口、hasFlows、实际目录和活动任务 |
| POST | `/prepare` | 校验安装、启动及实例握手；已有流程需confirmed |
| POST | `/editor-session` | `{parentOrigin}`换单次编辑器票据；不写任务文件 |
| GET | `/update-check` | 比较 npm 官方 latest 版本，返回source=NPM_REGISTRY |
| POST | `/stop` | confirmed及expectedInstanceId校验后停止受管实例 |
| POST | `/update` | 已停止、confirmed、expectedRevision及expectedBuildId匹配后快照与切换 |
| POST | `/remove-environment` | 已停止、confirmed、expectedRevision匹配后移除已识别程序，保留数据 |
| POST | `/open-directory` | 打开固定user-data目录，不接受任意路径 |
| GET | `/logs` | 最多200条内存生命周期日志；当前实现为有界全量读取 |
| GET | `/tasks/{id}` | 读取本工具任务；拒绝其他插件任务 |
| POST | `/http-credentials` | `{confirmed:true}`显式查看独立HTTP In调用密钥 |

生命周期操作体为 `{port,confirmed,expectedRevision,expectedBuildId,expectedInstanceId}`，不适用字段可省略。port为下次启动的1024–65535端口，null则自动分配。生命周期任务必须提供 `Idempotency-Key`；相同键与参数返回原任务，不重放。部署、导入、导出及Debug由编辑器桥接触发原生动作，Java不代理任意Admin请求。

### 生命周期、认证及数据保护

运行环境内含固定Node.js 22.23.5、Node-RED 5.0.10、Express 4.22.3、串口节点2.0.3及Modbus节点5.62.1。Java验证ZIP大小、SHA-256、安全路径、布局和安装清单；启动固定node.exe和server.cjs，秘密经stdin传递。健康状态必须同时匹配受管进程、启动时间、执行文件、PID、实例ID及端口；本机控制HTTP固定HTTP/1.1和直连。

宿主显式监听127.0.0.1。一次性票据30秒，独立编辑器会话30分钟，HTML/Admin/WebSocket均有认证，WebSocket到期断开；Java token不进入iframe。官方编辑器消费入口token并清理URL，短期编辑器token可能留在其本地认证存储，到期及宿主重启失效。Origin/source/实例/结构校验限制消息桥，部署只有真实原生deploy事件才报告成功；409、断线或超时不自动重放。

HTTP In挂在 `/http`，需独立 `X-ToolHelper-Flow-Key`。自建TCP/UDP/WebSocket监听不受此HTTP密钥保护，应由流程作者配置。Function/Exec/文件节点使用进程账户权限，不构成不可信代码沙箱。关闭在线palette安装、更新、上传及Function外部模块自动安装；新依赖需另行确认。

稳定credentialSecret与HTTP调用密钥保存在 `nodered/managed/secrets.json`，不随更新重建；发现已有flows_cred但密钥丢失则拒绝启动。更新与移除前完整快照含user-data（包括点文件）、managed及安装版本。候选组件不运行，因此不会在切换时改写真实流程；更新后保持停止。未知安装文件、快照超限、摘要/布局失败均阻止变更。事务恢复异常保留journal与备份并阻断后续修改，不自动覆盖后来编辑的数据。

普通JSON导出不是完整凭据备份。完整恢复须同时保留user-data及managed密钥，并人工核对对应程序版本和快照；本阶段没有自动覆盖数据的恢复按钮。

页面刷新/关闭不停止引擎，Java正常关闭调用 `RED.stop()`，期限内未完成会报告并处理受管进程树。Java被强制结束或断电后可能留下进程；Windows JDK无法读取arguments时，重启后的Java不凭PID/同名node.exe认领，显示OWNERSHIP_UNKNOWN并阻止启动/替换/误杀。人工核对process.json的PID、启动时间与路径，停止确认为本工具的残留实例后再刷新。

### 验收与限制（2026-11-29）

前端114项通过、生产构建通过。Java全量 `test package` 汇总226项、0失败、0错误、11项条件跳过（含1项需显式开启的真实Node-RED产物测试）；该真实产物测试另行显式运行通过。独立Node宿主与认证测试4项通过，覆盖真实HTTP、MQTT 3.1.1/QoS0及Modbus TCP寄存器4242收发、Admin revision冲突和正常停止。真实Java管理集成另验证更新/完整快照/运行中更新拒绝/移除/重装及数据与secret保留。

浏览器18088隔离页面验证官方节点面板与画布、导入待部署、部署校验提示与确认、真实成功事件、Debug输出phase15-ok、有效JSON导出、刷新重连和页面停止。受浏览器工具嵌入页鼠标定位限制，导入确认使用原生键盘；画布拖线、鼠标放置和实际文件下载未全部逐项验收。

串口仅完成原生绑定加载和节点注册，尚无真实串口硬件收发证据；MQTT/Modbus为回环报文夹具，未连接生产设备。30分钟浏览器会话自然到期、崩溃故障注入及正式远程组件分发仍待后续验证。隔离数据在 `.runtime/nodered-acceptance`，不与正常18081服务数据混用。最终JAR已包含最新Vue静态资源。

### 2026-12-16 系统优化选项增量

参照原 ToolHelper 的14项策略，开放激活校验、自动更新、安全审计、LVM监控和会话自启动选择。更新项补齐 `kylin-source-update-timer.service`。会话项沿用原项目固定程序、20个XDG入口、3个DBus入口及12组进程模式，`.desktop`/DBus `.service` 重命名为 `.disabled`，不以移除执行位替代入口禁用。扫描同时检查入口、程序权限与残留进程。原文件和.disabled文件都纳入原状态备份及恢复，二者同时存在时拒绝覆盖；缺失文件跳过，进程探测/终止错误及后置校验失败不报成功。保持原有确认、冲突检查和首次部署前状态恢复；恢复不能重建进程内存，重新登录后生效。停止激活校验不等于改变实际许可状态；更新停用后需手动维护补丁，审计停用失去追踪，使用LVM的系统应保留监控。

本轮验证：Java Kylin定向回归35项全部通过（含真实Bash临时文件重命名、原有.disabled保留/冲突、进程错误中止与SSH/SFTP夹具），前端146项通过，生产构建通过。未连接真实目标、未停止目标服务或进程。Windows SSH夹具关闭时仍出现既有异步线程退出日志，测试断言及退出成功。重启Java后端并刷新页面后，新能力目录生效。


### 站端参数接口

`GET /api/v1/api-validation/station/{module}?connectionId=…` 按已登录目标读取，`POST` 同路径接收 `connectionId/action/id/values/original/confirmed`，校验原值后提交并回读。`module` 取 station、gateways、equipment、io、settings；后端决定站端路径。MQTT 密码和复位验证码仅返回是否设置。站端账号密码复核使用表单登录，凭据不进入日志。业务接口响应中的 `verified` 表示本轮回读是否一致。

现场部署的当前位置列表和位置树返回 HTTP 500；站点资料使用 122/123 编辑当前站点，设备位置选择保留既有位置并提供当前站点。采集任务从实际 Quartz 任务列表按采集任务类识别；目标版本无法唯一定位时显示错误。设备硬件寄存器下发和软件维护另有独立流程。
