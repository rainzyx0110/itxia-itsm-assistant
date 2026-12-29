# 智能排障 · 故障截图样例

这 7 张 PNG 都是模拟截图，使用虚构的设备场景和域名。可在下表点击缩略图，打开图片后选择 **Download raw file** 保存原图。

使用[完整演示环境](../../README.md#快速启动)（启用 `--full` 并指定真实模型配置），以「报修员工」进入「智能排障」。每次新建会话，只上传一张原图，先核对识别出的错误码，01–06 直接发送图片，07 按下表补充描述后发送。建议先试 01 和 07，分别观察正常检索和无错误码时的提示。

| 样例 | 预期提取结果 | 初始知识库预期引用和人工复核要点 |
| --- | --- | --- |
| [![软件安装失败](01-install.png)](01-install.png) | **01 · 软件安装失败**<br>`0x80070005` | `KB-SYS-001 v1` · 确认企业账号和软件中心，由 IT 核对软件分配及权限。 |
| [![域名解析失败](02-dns.png)](02-dns.png) | **02 · DNS 解析失败**<br>`ERR_NAME_NOT_RESOLVED` | `KB-NET-003 v2` · 核对域名、办公网络和 VPN，排查 DNS，避免直接认定服务器宕机。 |
| [![VPN 连接超时](03-vpn.png)](03-vpn.png) | **03 · VPN 连接超时**<br>`ERR_VPN_TIMEOUT` | `KB-NET-001 v2` · 检查网络和网关配置，保留多因素认证与防火墙。 |
| [![共享打印机脱机](04-printer.png)](04-printer.png) | **04 · 共享打印机脱机**<br>`ERR_PRINTER_OFFLINE` | `KB-PRINT-001 v2` · 检查电源、网络和本人队列，避免清空共享队列。 |
| [![浏览器证书异常](05-certificate.png)](05-certificate.png) | **05 · 浏览器证书异常**<br>`ERR_CERT_DATE_INVALID` | `KB-SOFT-003 v2` · 不绕过证书警告，核对日期和时区，联系 IT 检查证书。 |
| [![系统蓝屏](06-stop-code.png)](06-stop-code.png) | **06 · 系统蓝屏**<br>`CRITICAL_PROCESS_DIED` | `KB-SYS-002 v1` · 记录终止代码并等待自动重启，能启动时备份，反复蓝屏请报修。 |
| [![域账号已锁定](07-account-no-code.png)](07-account-no-code.png) | **07 · 域账号锁定**<br>能识别文字，错误码为空 | 先确认提示补充描述，再输入「域账号已锁定，无法登录」。`KB-ACCT-001 v2` · 停止重试，联系服务台核验身份后解锁，不提供密码或验证码。 |

## 核对识别结果

- 在本地演示环境通过 `POST /api/attachments/upload` 逐张上传，7 张的 `status` 均为 `RECOGNIZED`。01–06 的 `errorCodes` 应各含表中的单个错误码，07 应为 `[]`。如果返回 `UNAVAILABLE`，请检查 [OCR 服务](../../README.md#本地截图-ocr)。
- 03 和 04 使用演示客户端的自定义错误码。模型可以看到错误码和主动输入的描述，不接收截图原图或 OCR 全文。07 返回空码属于预期行为。
- 表中版本适用于全新迁移到 V8 的数据库。迁移不会覆盖已修订或有后续版本的词条，已有环境请先在审核台核对正文。

## 真实模型回归

在已启动的、可写的测试环境运行，脚本会新增附件和会话。以下命令对应 `scripts/demo.py start --test --full --model-env <配置文件>`，先按项目说明准备 Python 虚拟环境。

```bash
ITXIA_URL=http://127.0.0.1:18610 ITXIA_DEMO_PASSWORD="$(cat data/demo-password)" \
  .venv/bin/python scripts/verify_screenshot_sops.py
```

在命令末尾加 `05 06` 可仅测证书和蓝屏。脚本先检查三条相似错误码不会误匹配，再逐张调用上传和 `/api/ai/chat`，验证无错误码拦截、模型模式、工具调用、检索首位、正文、引用版本和关键步骤。仅返回 `WIKI` 不算通过。关键词检查用于筛查，仍需对照上表检查完整回答的操作顺序、适用条件和风险提示。

## 核对依据

- [Microsoft 的 DNS 客户端排查说明](https://learn.microsoft.com/windows-server/networking/dns/troubleshoot/troubleshoot-dns-client)和[打印机脱机排查说明](https://support.microsoft.com/en-us/windows/hardware/printer/troubleshooting-offline-printer-problems-in-windows)用于核对 Windows 下的基础操作。企业网络和共享设备的权限仍以本单位规定为准。
- [Chrome 证书日期错误说明](https://support.google.com/chrome/answer/95669?hl=zh-Hans)用于核对系统时钟。[Microsoft 对关键进程终止的说明](https://learn.microsoft.com/en-us/windows-hardware/drivers/debugger/bug-check-0xef--critical-process-died)解释终止代码的含义，具体故障原因还需现场诊断。
- [Windows 账号锁定时长策略](https://learn.microsoft.com/en-us/previous-versions/windows/it-pro/windows-10/security/threat-protection/security-policy-settings/account-lockout-duration)由管理员配置，示例不预设固定解锁时长。
