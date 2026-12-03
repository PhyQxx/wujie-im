package com.wujie.im.controller;

import com.wujie.im.common.Result;
import com.wujie.im.service.sticker.*;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.util.List;

import static com.wujie.im.controller.DesktopController.user;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/stickers/moderation")
public class StickerModerationController {
    private final StickerModeration moderation;
    private final StickerWorks works;
    private final StickerImport imports;
    private final StickerReports reports;

    public record Note(String note) {}
    public record Permission(String permission, boolean enabled) {}
    public record AssetDecision(boolean blocked, String note) {}

    @GetMapping("/packs")
    public Result<List<StickerWorks.Work>> queue(HttpServletRequest request, @RequestParam String state,
            @RequestParam(required=false) String q, @RequestParam(defaultValue="9223372036854775807") long before) {
        return Result.success(moderation.list(user(request), state, q, before));
    }

    @GetMapping("/packs/{pack}")
    public Result<StickerWorks.Work> release(HttpServletRequest request, @PathVariable long pack) {
        return Result.success(moderation.released(user(request), pack));
    }

    @PostMapping("/packs/{pack}/revise")
    public Result<StickerWorks.Work> reviseOfficial(HttpServletRequest request, @PathVariable long pack, @RequestBody StickerController.Revision input) {
        return Result.success(works.reviseOfficial(user(request), pack, input.revision()));
    }

    @GetMapping("/packs/{pack}/versions")
    public Result<List<StickerStore.Version>> versions(HttpServletRequest request, @PathVariable long pack) {
        return Result.success(moderation.versions(user(request), pack));
    }

    @GetMapping("/packs/{pack}/versions/{version}")
    public Result<StickerWorks.Work> detail(HttpServletRequest request, @PathVariable long pack, @PathVariable long version) {
        return Result.success(moderation.detail(user(request), pack, version));
    }

    @GetMapping("/packs/{pack}/versions/{version}/assets/{asset}")
    public ResponseEntity<byte[]> image(HttpServletRequest request, @PathVariable long pack, @PathVariable long version,
            @PathVariable long asset, @RequestParam(defaultValue="true") boolean thumb) {
        return StickerController.png(moderation.reviewAsset(user(request), pack, version, asset, thumb));
    }

    @PostMapping("/packs/{pack}/commands")
    public Result<Void> action(HttpServletRequest request, @PathVariable long pack, @RequestBody StickerModeration.Command input) {
        moderation.execute(user(request), pack, input);
        return Result.success();
    }

    @PostMapping("/official")
    public Result<StickerWorks.Work> createOfficial(HttpServletRequest request) {
        moderation.require(user(request), StickerModeration.PUBLISH);
        return Result.success(works.create(user(request), "OFFICIAL"));
    }

    @GetMapping("/imports")
    public Result<List<StickerImport.Source>> importOptions(HttpServletRequest request) {
        return Result.success(imports.sources(user(request)));
    }

    @PostMapping("/imports/{key}")
    public Result<StickerWorks.Work> importSource(HttpServletRequest request, @PathVariable String key) throws IOException {
        return Result.success(imports.importDraft(user(request), key));
    }

    @GetMapping("/reports")
    public Result<List<StickerReports.Report>> listReports(HttpServletRequest request,
            @RequestParam(defaultValue="false") boolean closed, @RequestParam(defaultValue="9223372036854775807") long before) {
        return Result.success(reports.list(user(request), closed, before));
    }

    @GetMapping("/reports/{id}/image")
    public ResponseEntity<byte[]> evidence(HttpServletRequest request, @PathVariable long id) {
        return StickerController.png(reports.evidence(user(request), id));
    }

    @PostMapping("/reports/{id}/resolve")
    public Result<Void> resolve(HttpServletRequest request, @PathVariable long id, @RequestBody Note input) {
        reports.resolve(user(request), id, input.note());
        return Result.success();
    }

    @PutMapping("/assets/{id}/moderation")
    public Result<Void> blockAsset(HttpServletRequest request, @PathVariable long id, @RequestBody AssetDecision input) {
        reports.setAssetBlocked(user(request), id, input.blocked(), input.note());
        return Result.success();
    }

    @GetMapping("/audit")
    public Result<List<StickerModeration.Event>> audit(HttpServletRequest request, @RequestParam(required=false) Long pack,
            @RequestParam(defaultValue="9223372036854775807") long before) {
        return Result.success(moderation.audit(user(request), pack, before));
    }

    @GetMapping("/grants/{id}")
    public Result<List<String>> grants(HttpServletRequest request, @PathVariable long id) {
        return Result.success(moderation.grants(user(request), id));
    }

    @PutMapping("/grants/{id}")
    public Result<Void> grant(HttpServletRequest request, @PathVariable long id, @RequestBody Permission input) {
        moderation.grant(user(request), id, input.permission(), input.enabled());
        return Result.success();
    }
}
