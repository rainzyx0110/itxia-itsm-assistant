package com.itxia.asset;

import com.itxia.common.AuthUser;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AssetService {
    private final JdbcClient jdbc;

    public AssetService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<AssetView> list(AuthUser actor) {
        if (actor.is("SUPERVISOR")) {
            return allAssets();
        }
        return jdbc.sql("""
                SELECT a.id, a.asset_no, a.category, a.brand, a.model, a.sn, a.owner_user_id, u.real_name AS owner_name,
                       a.dept_id, d.dept_name, a.location, a.purchase_date, a.warranty_expire_date, a.status,
                       (a.warranty_expire_date IS NOT NULL AND a.warranty_expire_date < CURRENT_DATE) AS warranty_expired,
                       (SELECT COUNT(*) FROM ticket_order t WHERE t.asset_id = a.id AND t.deleted = FALSE) AS ticket_count
                FROM asset_device a
                LEFT JOIN sys_user u ON u.id = a.owner_user_id
                JOIN sys_dept d ON d.id = a.dept_id
                WHERE a.deleted = FALSE AND a.owner_user_id = :user
                ORDER BY a.asset_no LIMIT 200
                """).param("user", actor.id()).query(AssetView.class).list();
    }

    public List<AssetView> allAssets() {
        return jdbc.sql("""
                SELECT a.id, a.asset_no, a.category, a.brand, a.model, a.sn, a.owner_user_id, u.real_name AS owner_name,
                       a.dept_id, d.dept_name, a.location, a.purchase_date, a.warranty_expire_date, a.status,
                       (a.warranty_expire_date IS NOT NULL AND a.warranty_expire_date < CURRENT_DATE) AS warranty_expired,
                       (SELECT COUNT(*) FROM ticket_order t WHERE t.asset_id = a.id AND t.deleted = FALSE) AS ticket_count
                FROM asset_device a
                LEFT JOIN sys_user u ON u.id = a.owner_user_id
                JOIN sys_dept d ON d.id = a.dept_id
                WHERE a.deleted = FALSE ORDER BY a.asset_no LIMIT 500
                """).query(AssetView.class).list();
    }

    public AssetView get(long id, AuthUser actor) {
        AssetView asset = jdbc.sql("""
                SELECT a.id, a.asset_no, a.category, a.brand, a.model, a.sn, a.owner_user_id, u.real_name AS owner_name,
                       a.dept_id, d.dept_name, a.location, a.purchase_date, a.warranty_expire_date, a.status,
                       (a.warranty_expire_date IS NOT NULL AND a.warranty_expire_date < CURRENT_DATE) AS warranty_expired,
                       (SELECT COUNT(*) FROM ticket_order t WHERE t.asset_id = a.id AND t.deleted = FALSE) AS ticket_count
                FROM asset_device a
                LEFT JOIN sys_user u ON u.id = a.owner_user_id
                JOIN sys_dept d ON d.id = a.dept_id
                WHERE a.id = :id AND a.deleted = FALSE
                """).param("id", id).query(AssetView.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "设备不存在"));
        if (actor.is("SUPERVISOR") || (asset.ownerUserId() != null && asset.ownerUserId() == actor.id())) {
            return asset;
        }
        if (actor.is("ENGINEER")) {
            boolean assigned = jdbc.sql("""
                    SELECT EXISTS(SELECT 1 FROM ticket_order
                        WHERE asset_id = :asset AND assignee_id = :user AND deleted = FALSE)
                    """).param("asset", id).param("user", actor.id()).query(Boolean.class).single();
            if (assigned) {
                return asset;
            }
        }
        throw new ResponseStatusException(HttpStatus.NOT_FOUND, "设备不存在");
    }

    public List<AssetTicket> history(long id, AuthUser actor) {
        get(id, actor);
        return jdbc.sql("""
                SELECT t.ticket_no, t.title, t.status, t.priority, t.category, t.created_at, t.resolved_at,
                       t.resolution_root_cause, u.real_name AS assignee_name
                FROM ticket_order t LEFT JOIN sys_user u ON u.id = t.assignee_id
                WHERE t.asset_id = :id AND t.deleted = FALSE
                ORDER BY t.created_at DESC, t.id DESC LIMIT 100
                """).param("id", id).query(AssetTicket.class).list();
    }

    @Transactional
    public AssetView create(Input input) {
        validate(input, null);
        var key = new GeneratedKeyHolder();
        jdbc.sql("""
                INSERT INTO asset_device (asset_no, category, brand, model, sn, owner_user_id, dept_id, location,
                                          purchase_date, warranty_expire_date, status)
                VALUES (:no, :category, :brand, :model, :sn, :owner, :dept, :location, :purchase, :warranty, :status)
                """).param("no", input.assetNo().strip()).param("category", input.category().strip())
                .param("brand", blankToNull(input.brand())).param("model", blankToNull(input.model()))
                .param("sn", blankToNull(input.sn())).param("owner", input.ownerUserId())
                .param("dept", input.deptId()).param("location", blankToNull(input.location()))
                .param("purchase", input.purchaseDate()).param("warranty", input.warrantyExpireDate())
                .param("status", input.status().strip()).update(key, "id");
        return get(key.getKey().longValue(), new AuthUser(0, "system", "", "SUPERVISOR"));
    }

    @Transactional
    public AssetView update(long id, Input input) {
        validate(input, id);
        int changed = jdbc.sql("""
                UPDATE asset_device SET asset_no = :no, category = :category, brand = :brand, model = :model,
                    sn = :sn, owner_user_id = :owner, dept_id = :dept, location = :location,
                    purchase_date = :purchase, warranty_expire_date = :warranty, status = :status
                WHERE id = :id AND deleted = FALSE
                """).param("id", id).param("no", input.assetNo().strip()).param("category", input.category().strip())
                .param("brand", blankToNull(input.brand())).param("model", blankToNull(input.model()))
                .param("sn", blankToNull(input.sn())).param("owner", input.ownerUserId())
                .param("dept", input.deptId()).param("location", blankToNull(input.location()))
                .param("purchase", input.purchaseDate()).param("warranty", input.warrantyExpireDate())
                .param("status", input.status().strip()).update();
        if (changed != 1) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "设备不存在");
        }
        return get(id, new AuthUser(0, "system", "", "SUPERVISOR"));
    }

    @Transactional
    public void delete(long id) {
        if (jdbc.sql("""
                SELECT EXISTS(SELECT 1 FROM ticket_order WHERE asset_id = :id AND deleted = FALSE
                    AND status NOT IN ('CLOSED', 'CANCELLED'))
                """).param("id", id).query(Boolean.class).single()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "该设备仍有未关闭工单，不能删除");
        }
        int changed = jdbc.sql("UPDATE asset_device SET deleted = TRUE WHERE id = :id AND deleted = FALSE")
                .param("id", id).update();
        if (changed != 1) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "设备不存在");
        }
    }

    @Transactional
    public ImportResult importCsv(MultipartFile file) throws IOException {
        if (file.isEmpty() || file.getSize() > 2 * 1024 * 1024) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请上传 2 MB 以内的 CSV 文件");
        }
        int created = 0;
        int updated = 0;
        List<String> errors = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(file.getInputStream(),
                StandardCharsets.UTF_8))) {
            String line;
            int row = 0;
            while ((line = reader.readLine()) != null && row < 501) {
                row++;
                if (row == 1 && line.toLowerCase().startsWith("assetno")) {
                    continue;
                }
                if (line.isBlank()) {
                    continue;
                }
                String[] cells = line.split(",", -1);
                if (cells.length < 5) {
                    errors.add("第 " + row + " 行字段不足");
                    continue;
                }
                try {
                    String assetNo = cells[0].trim();
                    boolean exists = jdbc.sql("SELECT EXISTS(SELECT 1 FROM asset_device WHERE asset_no = :no)")
                            .param("no", assetNo).query(Boolean.class).single();
                    Input input = new Input(assetNo, cell(cells, 1), cell(cells, 2), cell(cells, 3), cell(cells, 4),
                            parseLong(cell(cells, 5)), parseLong(cell(cells, 6)), cell(cells, 7),
                            parseDate(cell(cells, 8)), parseDate(cell(cells, 9)), cellOr(cells, 10, "IN_USE"));
                    if (exists) {
                        Long id = jdbc.sql("SELECT id FROM asset_device WHERE asset_no = :no")
                                .param("no", assetNo).query(Long.class).single();
                        update(id, input);
                        updated++;
                    } else {
                        create(input);
                        created++;
                    }
                } catch (RuntimeException invalid) {
                    errors.add("第 " + row + " 行：" + invalid.getMessage());
                }
            }
        }
        return new ImportResult(created, updated, errors);
    }

    private void validate(Input input, Long currentId) {
        if (input.assetNo() == null || input.assetNo().isBlank() || input.assetNo().length() > 40) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "资产编号不能为空且不得超过 40 字符");
        }
        if (input.category() == null || input.category().isBlank() || input.status() == null
                || input.status().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "设备类别与状态不能为空");
        }
        if (!List.of("IN_USE", "REPAIRING", "IDLE", "SCRAPPED").contains(input.status())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "设备状态无效");
        }
        boolean duplicate = jdbc.sql("""
                SELECT EXISTS(SELECT 1 FROM asset_device WHERE asset_no = :no AND id <> :id)
                """).param("no", input.assetNo().strip()).param("id", currentId == null ? 0 : currentId)
                .query(Boolean.class).single();
        if (duplicate) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "资产编号已存在");
        }
        if (input.deptId() == null || !jdbc.sql("SELECT EXISTS(SELECT 1 FROM sys_dept WHERE id = :id)")
                .param("id", input.deptId()).query(Boolean.class).single()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "所属部门不存在");
        }
        if (input.ownerUserId() != null && !jdbc.sql("""
                SELECT EXISTS(SELECT 1 FROM sys_user WHERE id = :id AND deleted = FALSE)
                """).param("id", input.ownerUserId()).query(Boolean.class).single()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "领用人不存在");
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    private static String cell(String[] cells, int index) {
        return index < cells.length ? cells[index].trim() : "";
    }

    private static String cellOr(String[] cells, int index, String fallback) {
        String value = cell(cells, index);
        return value.isEmpty() ? fallback : value;
    }

    private static Long parseLong(String value) {
        return value == null || value.isBlank() ? null : Long.parseLong(value);
    }

    private static LocalDate parseDate(String value) {
        return value == null || value.isBlank() ? null : LocalDate.parse(value);
    }

    public record Input(String assetNo, String category, String brand, String model, String sn, Long ownerUserId,
                        Long deptId, String location, LocalDate purchaseDate, LocalDate warrantyExpireDate,
                        String status) {
    }

    public record AssetView(long id, String assetNo, String category, String brand, String model, String sn,
                            Long ownerUserId, String ownerName, long deptId, String deptName, String location,
                            LocalDate purchaseDate, LocalDate warrantyExpireDate, String status,
                            boolean warrantyExpired, long ticketCount) {
    }

    public record AssetTicket(String ticketNo, String title, String status, String priority, String category,
                              java.time.LocalDateTime createdAt, java.time.LocalDateTime resolvedAt,
                              String resolutionRootCause, String assigneeName) {
    }

    public record ImportResult(int created, int updated, List<String> errors) {
    }
}
