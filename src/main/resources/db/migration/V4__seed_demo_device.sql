INSERT INTO asset_device (asset_no, category, brand, model, sn, dept_id, status)
SELECT 'IT-LP-DEMO-001', 'LAPTOP', 'Lenovo', 'ThinkPad T14', 'ITXIA-DEMO-001', id, 'IN_USE'
FROM sys_dept WHERE dept_code = 'FIN';
