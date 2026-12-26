export const tools = [
  { id: 'remote', group: '连接与接口', name: '远程外挂连接', keywords: 'SSH SFTP RDP VNC electerm', lead: '选择协议，填写连接参数并通过 electerm 发起连接。' },
  { id: 'database', group: '连接与接口', name: '数据库外挂连接', keywords: 'MySQL PostgreSQL DBX', lead: '选择数据库类型，填写连接参数并通过 DBX 发起连接。' },
  { id: 'api', group: '连接与接口', name: '极早期接口验证', keywords: 'API MQTT', lead: '登录目标后验证固定接口、读取设备与MQTT主题，支持定时检测和表格导出。', action: '查看操作区' },
  { id: 'mac', group: '连接与接口', name: '获取设备 MAC 地址', keywords: 'ARP', lead: '查询本机局域网 IPv4 / MAC 映射，支持设备台账保存与导出。', action: '查看台账' },
  { id: 'nodered', group: 'MQTT 测试工具', name: 'Node-RED 可视化编排', keywords: 'MQTT Modbus HTTP', lead: '拖拽节点编排流程，部署后通过 Debug 查看运行结果。', action: '刷新状态' },
  { id: 'early-modbus-mqtt', group: 'MQTT 测试工具', name: '极早期协议模拟', keywords: 'MQTT Modbus RTU 设备模拟', lead: '管理多网关与设备绑定，通过 Java 服务接收 MQTT 中的 Modbus RTU 查询，按编辑的数据返回设备响应。' },
  { id: 'meter-io-mqtt', group: 'MQTT 测试工具', name: '电表与 I/O 模拟', keywords: 'MQTT Modbus 电表 DJSU2108 DDSU2108 JY-DAM0404 干接点', lead: '独立管理电表数据与 I/O 通道，通过 MQTT 接收查询与控制并返回设备运行数据。' },
  { id: 'software-environment', group: '软件安装与卸载', name: '环境检测', keywords: '环境监测 SSH 主机 现场准备 root', lead: '核对目标主机、连接状态和安装前准备。' },
  { id: 'software', group: '软件安装与卸载', name: '软件安装', keywords: '麒麟 站端 ZIP 部署 版本匹配 firestation', lead: '选择安装包后自动识别版本、匹配内容并预览安装配置。' },
  { id: 'software-uninstall', group: '软件安装与卸载', name: '软件卸载', keywords: '备份 保留数据 清理', lead: '选择卸载模式并预览数据处理范围。' },
  { id: 'software-verify', group: '软件安装与卸载', name: '安装验证', keywords: '服务 组件 端口 自启动', lead: '查看站端组件及服务验证项。' },
  { id: 'software-history', group: '软件安装与卸载', name: '操作记录', keywords: '部署 日志 历史', lead: '查看本次软件管理操作记录。' },
  { id: 'druid', group: '安全与运维', name: 'Druid 漏洞检测', keywords: '安全扫描 监控 未授权', lead: '检查固定监控端点的匿名访问与数据暴露，提供脱敏证据及整改建议。', action: '查看检测区' },
  { id: 'kylin', group: '安全与运维', name: 'KylinOS 运维策略', keywords: 'SSH 自动登录 VNC openGauss 系统优化', lead: '通过 Java SSH 检测系统与策略，预览、确认后部署，保留备份与验证结果。', action: '查看策略' },
  { id: 'serial', group: '调试工具', name: '基本串口调试', keywords: 'COM', lead: '配置串口并以文本或十六进制收发数据。', action: '刷新串口' },
  { id: 'modbus', group: '调试工具', name: '极早期 Modbus 调试', keywords: 'RTU', lead: '连接 Modbus 设备，读取解析结果并核对原始报文。', action: '扫描设备' },
  { id: 'ping', group: '调试工具', name: '群 Ping', keywords: '网络检测', lead: '批量检测网段可达性、延迟与丢包。', action: '导入目标' },
  { id: 'cron', group: '调试工具', name: 'Cron 表达式', keywords: '日期', lead: '生成表达式并预览未来执行时间。', action: '复制表达式' },
  { id: 'sql', group: '调试工具', name: 'SQL 语句生成与格式化', keywords: 'SELECT INSERT UPDATE', lead: '同屏完成 SQL 生成、格式化、复制与下载。', action: '加载 SQL' },
  { id: 'aes', group: '调试工具', name: 'AES 加密/解密', keywords: 'AES CBC ECB CTR GCM 加密 解密', lead: '在本机执行AES加密与解密，支持CBC、ECB、CTR、GCM模式。', action: '重置参数' }
]

export const toolGroups = [...new Set(tools.map((tool) => tool.group))]
export const softwareTools = tools.filter(tool => tool.group === '软件安装与卸载')
