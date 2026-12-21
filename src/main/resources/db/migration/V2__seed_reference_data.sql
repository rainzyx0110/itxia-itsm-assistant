INSERT INTO sys_dept (dept_code, dept_name) VALUES ('FIN', '财务部'), ('IT', '信息技术部'), ('OPS', '运营部');

INSERT INTO sla_policy (priority, response_minutes, resolve_minutes) VALUES
    ('P1', 15, 120), ('P2', 30, 240), ('P3', 120, 720), ('P4', 240, 1440);

INSERT INTO kb_article
    (article_code, title, category, symptom_summary, content_md, status, current_version, source_type)
VALUES
    ('KB-NET-001', '企业 VPN 无法连接', 'NETWORK', '更换电脑后 VPN 连不上、无法访问公司内网。',
     '1. 确认普通网页可正常打开。\n2. 使用公司自助软件中心安装批准的 VPN 客户端。\n3. 检查系统时间并重新登录，按提示完成多因素认证。\n4. 仍失败时记录报错和设备编号，在服务台提交工单。', 'PUBLISHED', 1, 'SEED'),
    ('KB-NET-002', '办公 Wi-Fi 提示无法验证服务器证书', 'NETWORK', '办公 Wi-Fi 无法验证服务器证书，设备提示证书无效。',
     '1. 核对接入点名称和设备时间。\n2. 断开连接并通过企业设备管理入口重新安装批准的 Wi-Fi 配置。\n3. 若仍有证书警告，保留报错截图并联系网络支持。', 'PUBLISHED', 1, 'SEED'),
    ('KB-PRINT-001', '共享打印机显示脱机', 'HARDWARE', '打印任务排队、共享打印机离线。',
     '1. 查看打印机是否开机，是否有卡纸提示。\n2. 确认设备连接办公网络。\n3. 使用公司打印管理工具重新添加打印机。', 'PUBLISHED', 1, 'SEED');

INSERT INTO kb_article_version (article_id, version_no, content_md, review_status)
SELECT id, current_version, content_md, 'PUBLISHED' FROM kb_article;
