package com.itxia.asset;

import com.itxia.common.AuthUser;
import com.itxia.common.CurrentUser;
import com.itxia.common.Result;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.time.LocalDate;
import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/assets")
class AssetController {
    private final AssetService assets;

    AssetController(AssetService assets) {
        this.assets = assets;
    }

    @GetMapping
    Result<List<AssetService.AssetView>> list(@AuthenticationPrincipal Jwt jwt) {
        return Result.ok(assets.list(CurrentUser.from(jwt)));
    }

    @GetMapping("/all")
    Result<List<AssetService.AssetView>> all(@AuthenticationPrincipal Jwt jwt) {
        AuthUser actor = CurrentUser.from(jwt);
        requireSupervisor(actor);
        return Result.ok(assets.allAssets());
    }

    @GetMapping("/{id}")
    Result<AssetService.AssetView> get(@PathVariable long id, @AuthenticationPrincipal Jwt jwt) {
        return Result.ok(assets.get(id, CurrentUser.from(jwt)));
    }

    @GetMapping("/{id}/tickets")
    Result<List<AssetService.AssetTicket>> history(@PathVariable long id, @AuthenticationPrincipal Jwt jwt) {
        return Result.ok(assets.history(id, CurrentUser.from(jwt)));
    }

    @PostMapping
    Result<AssetService.AssetView> create(@Valid @RequestBody AssetInput input, @AuthenticationPrincipal Jwt jwt) {
        requireSupervisor(CurrentUser.from(jwt));
        return Result.ok(assets.create(input.toInput()));
    }

    @PutMapping("/{id}")
    Result<AssetService.AssetView> update(@PathVariable long id, @Valid @RequestBody AssetInput input,
                                          @AuthenticationPrincipal Jwt jwt) {
        requireSupervisor(CurrentUser.from(jwt));
        return Result.ok(assets.update(id, input.toInput()));
    }

    @DeleteMapping("/{id}")
    Result<Void> delete(@PathVariable long id, @AuthenticationPrincipal Jwt jwt) {
        requireSupervisor(CurrentUser.from(jwt));
        assets.delete(id);
        return Result.ok(null);
    }

    @PostMapping("/import")
    Result<AssetService.ImportResult> importCsv(@RequestParam MultipartFile file,
                                                @AuthenticationPrincipal Jwt jwt) throws IOException {
        requireSupervisor(CurrentUser.from(jwt));
        return Result.ok(assets.importCsv(file));
    }

    private static void requireSupervisor(AuthUser actor) {
        if (!actor.is("SUPERVISOR")) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.FORBIDDEN, "仅运维主管可管理设备台账");
        }
    }

    record AssetInput(@NotBlank @Size(max = 40) String assetNo,
                      @NotBlank @Size(max = 40) String category,
                      @Size(max = 80) String brand, @Size(max = 120) String model,
                      @Size(max = 80) String sn,
                      Long ownerUserId, @NotNull Long deptId,
                      @Size(max = 160) String location,
                      LocalDate purchaseDate, LocalDate warrantyExpireDate,
                      @NotBlank String status) {
        AssetService.Input toInput() {
            return new AssetService.Input(assetNo, category, brand, model, sn, ownerUserId, deptId, location,
                    purchaseDate, warrantyExpireDate, status);
        }
    }
}
