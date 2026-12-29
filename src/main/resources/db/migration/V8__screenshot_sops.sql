-- Only revise untouched seed articles. Preserve existing revisions and pending reviews.
CREATE TEMPORARY TABLE screenshot_sops (
    article_code VARCHAR(40) PRIMARY KEY, summary TEXT NOT NULL, body TEXT NOT NULL
) DEFAULT CHARSET=utf8mb4;

INSERT INTO screenshot_sops VALUES
('KB-NET-003', 'ERR_NAME_NOT_RESOLVED：浏览器找不到服务器 IP 地址，内网域名解析失败。',
 'ERR_NAME_NOT_RESOLVED 表示无法解析域名，不能单凭此码判断服务器宕机。\n1. 核对网址拼写，比较其他网站是否正常。若是内网站点，确认已接入办公网络或企业 VPN。\n2. 请同事在同一网络验证该域名。仅本机异常时，Windows 用户可在权限允许时执行 ipconfig /flushdns 清理 DNS 缓存后重试。不要改用公共 DNS。\n3. 仍失败或多人受影响时，将域名、发生时间、网络环境和影响范围提交给网络支持。'),
('KB-NET-001', 'ERR_VPN_TIMEOUT：企业 VPN 连接超时，远程网关未响应或换机后无法访问内网。',
 'ERR_VPN_TIMEOUT 是本演示客户端的网关连接超时提示，不能据此判定密码错误。\n1. 先确认普通网页能正常打开，检查当前网络是否需要门户认证。\n2. 使用公司批准的 VPN 客户端，核对 IT 下发的网关配置和系统时间。网络恢复后重连一次，按提示完成多因素认证。不要关闭防火墙或跳过验证。\n3. 仍超时请记录发生时间、网络类型、客户端版本和设备编号，联系网络支持核查网关。'),
('KB-PRINT-001', 'ERR_PRINTER_OFFLINE：共享打印机显示脱机，文档排队等待打印。',
 'ERR_PRINTER_OFFLINE 是本演示打印客户端的脱机提示。\n1. 确认选中正确的共享打印机，检查电源、面板告警、缺纸或卡纸，确认打印机和电脑已接入办公网络。\n2. 查看本人打印队列，如已勾选“脱机使用打印机”或暂停打印，在权限允许时取消相应选项。请勿清空共享队列或重复发送文档。\n3. 若多人受影响或仍脱机，提交打印机编号、楼层、面板状态和发生时间，请 IT 核查打印服务。'),
('KB-SOFT-003', 'ERR_CERT_DATE_INVALID：浏览器提示证书日期无效、连接不安全，或主页异常。',
 'ERR_CERT_DATE_INVALID 可能与本机时间不准、站点证书过期或尚未生效有关。\n1. 停止访问，不要绕过证书警告或输入账号密码。不要自行安装或删除证书。\n2. 核对系统日期、时间和时区，按公司策略同步时间。确认是单站异常还是多个站点都受影响。\n3. 时间正确仍报错或主页异常时，记录域名、发生时间、错误码及证书有效期，联系 IT 核查站点证书和设备配置。'),
('KB-ACCT-001', '域账号已锁定，连续输错密码后无法登录，或收到密码过期提示。',
 '1. 提示域账号已锁定时，立即停止反复登录，联系企业 IT 服务台核验身份并申请解锁。解锁时长以组织策略为准，不承诺固定等待时间。\n2. 不要发送密码、验证码或恢复密钥。提供报错时间和受影响的应用；若并非本人操作，立即告知安全团队。\n3. 解锁后检查手机、旧电脑和邮件客户端是否保存了旧凭据，避免再次锁定。只有明确提示密码过期时才通过官方入口按公司策略修改。');

INSERT INTO kb_article_version (article_id, version_no, content_md, review_status, review_comment)
SELECT a.id, 2, s.body, 'PUBLISHED', 'V8 screenshot SOP'
FROM kb_article a JOIN screenshot_sops s ON s.article_code = a.article_code
JOIN kb_article_version v ON v.article_id = a.id AND v.version_no = 1
WHERE a.source_type = 'SEED' AND a.status = 'PUBLISHED' AND a.current_version = 1 AND NOT a.deleted
  AND v.review_status = 'PUBLISHED' AND NOT v.deleted AND CAST(a.content_md AS BINARY) = CAST(v.content_md AS BINARY)
  AND NOT EXISTS (SELECT 1 FROM kb_article_version newer WHERE newer.article_id = a.id AND newer.version_no > 1);

UPDATE kb_article a JOIN screenshot_sops s ON s.article_code = a.article_code
JOIN kb_article_version v ON v.article_id = a.id AND v.version_no = 2 AND v.review_comment = 'V8 screenshot SOP'
SET a.symptom_summary = s.summary, a.content_md = v.content_md, a.current_version = 2
WHERE a.current_version = 1 AND a.source_type = 'SEED' AND a.status = 'PUBLISHED' AND NOT a.deleted;
DROP TEMPORARY TABLE screenshot_sops;

INSERT INTO kb_article (article_code, title, category, symptom_summary, content_md, status, current_version, source_type)
SELECT 'KB-SYS-002', 'Windows 蓝屏与关键进程终止', 'SOFTWARE',
       'CRITICAL_PROCESS_DIED：系统蓝屏，提示设备需要重新启动，正在收集错误信息。',
       'CRITICAL_PROCESS_DIED 表示关键系统进程终止，单凭终止代码无法定位具体驱动或硬件。\n1. 拍下终止代码，记下发生时间，等待系统完成错误信息收集并自动重启。不要反复强制关机。\n2. 若能进入系统，先按公司规定备份重要文件，记录近期更新、驱动变动或新接入的外设。\n3. 若反复蓝屏、无法启动或影响工作，停止自行操作，提供设备编号、终止代码和近期变动给 IT 报修。不要自行重装系统或清空磁盘。',
       'PUBLISHED', 1, 'SEED'
WHERE NOT EXISTS (SELECT 1 FROM kb_article WHERE article_code = 'KB-SYS-002');

INSERT INTO kb_article_version (article_id, version_no, content_md, review_status)
SELECT id, 1, content_md, 'PUBLISHED' FROM kb_article a
WHERE article_code = 'KB-SYS-002' AND source_type = 'SEED' AND current_version = 1 AND status = 'PUBLISHED'
  AND NOT deleted AND NOT EXISTS (SELECT 1 FROM kb_article_version v WHERE v.article_id = a.id);
