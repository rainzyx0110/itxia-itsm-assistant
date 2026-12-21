INSERT INTO kb_article
    (article_code, title, category, symptom_summary, content_md, status, current_version, source_type)
VALUES
    ('KB-SYS-001', '0x80070005 软件安装访问被拒绝', 'SOFTWARE',
     '使用企业软件中心安装应用时出现 Windows 错误码 0x80070005 或 Access is denied。',
     '1. 确认当前使用企业账号登录，并从公司软件中心重试安装。\n2. 若仍提示访问被拒绝，请记录应用名称、设备编号及报错时间。\n3. 将错误码 0x80070005 和上述信息发给 IT 服务台，由支持人员核对软件分配和安装权限。', 'PUBLISHED', 1, 'SEED');

INSERT INTO kb_article_version (article_id, version_no, content_md, review_status)
SELECT id, current_version, content_md, 'PUBLISHED' FROM kb_article WHERE article_code = 'KB-SYS-001';
