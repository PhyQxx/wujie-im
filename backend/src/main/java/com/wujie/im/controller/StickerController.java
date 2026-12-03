package com.wujie.im.controller;

import com.wujie.im.common.RateLimit;
import com.wujie.im.common.Result;
import com.wujie.im.exception.BusinessException;
import com.wujie.im.service.ConversationService;
import com.wujie.im.service.MessageService;
import com.wujie.im.service.sticker.*;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;

import static com.wujie.im.controller.DesktopController.user;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/stickers")
public class StickerController {
    private final StickerCatalog catalog;
    private final StickerMedia media;
    private final StickerWorks works;
    private final StickerModeration moderation;
    private final StickerMessages messages;
    private final StickerReports reports;
    private final StickerImport imports;
    private final ConversationService conversations;
    private final MessageService chat;

    public record Availability(boolean enabled, boolean submissions, boolean sending, StickerModeration.Access moderation) {}
    public record Personal(long assetId, String label) {}
    public record Revision(long revision) {}
    public record ReportInput(String reason, String detail) {}
    public record Asset(long id) {}

    @GetMapping("/available")
    public Result<Availability> availability(HttpServletRequest request) {
        return Result.success(new Availability(catalog.isEnabled(), catalog.openForSubmissions(), catalog.sendingEnabled(),
                moderation.access(user(request))));
    }

    @GetMapping("/market")
    public Result<StickerCatalog.Page> market(HttpServletRequest request, @RequestParam(required=false) String category,
            @RequestParam(required=false) String q, @RequestParam(defaultValue="FEATURED") String sort,
            @RequestParam(required=false) String cursor) {
        return Result.success(catalog.market(user(request), category, q, sort, cursor));
    }

    @GetMapping("/market/{id}")
    public Result<StickerCatalog.PackView> detail(HttpServletRequest request, @PathVariable long id) {
        return Result.success(catalog.detail(user(request), id));
    }

    @GetMapping("/open-source-license")
    public ResponseEntity<String> license() throws IOException {
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("text/plain;charset=UTF-8")).body(imports.license());
    }

    @GetMapping("/me")
    public Result<StickerCatalog.Library> library(HttpServletRequest request) {
        return Result.success(catalog.library(user(request)));
    }

    @PutMapping("/me/packs/{id}")
    public Result<Void> install(HttpServletRequest request, @PathVariable long id) {
        catalog.install(user(request), id);
        return Result.success();
    }

    @DeleteMapping("/me/packs/{id}")
    public Result<Void> remove(HttpServletRequest request, @PathVariable long id) {
        catalog.removePack(user(request), id);
        return Result.success();
    }

    @PatchMapping("/me/packs/order")
    public Result<Void> order(HttpServletRequest request, @RequestBody StickerCatalog.Ordering input) {
        catalog.order(user(request), input);
        return Result.success();
    }

    @PostMapping("/assets")
    @RateLimit(permits=120)
    public Result<Asset> upload(HttpServletRequest request, @RequestParam MultipartFile file) throws IOException {
        return Result.success(new Asset(media.upload(user(request), file)));
    }

    @GetMapping("/assets/{id}/image")
    public ResponseEntity<byte[]> ownedImage(HttpServletRequest request, @PathVariable long id,
            @RequestParam(defaultValue="false") boolean thumb) {
        return png(media.ownedImage(user(request), id, thumb));
    }

    @PostMapping("/me/items")
    public Result<StickerCatalog.Tile> personal(HttpServletRequest request, @RequestBody Personal input) {
        return Result.success(catalog.savePersonal(user(request), null, input.assetId(), input.label()));
    }

    @PutMapping("/me/items/{id}")
    public Result<StickerCatalog.Tile> editPersonal(HttpServletRequest request, @PathVariable long id, @RequestBody Personal input) {
        return Result.success(catalog.savePersonal(user(request), id, input.assetId(), input.label()));
    }

    @DeleteMapping("/me/items/{id}")
    public Result<Void> removePersonal(HttpServletRequest request, @PathVariable long id) {
        catalog.removePersonal(user(request), id);
        return Result.success();
    }

    @GetMapping("/items/{id}/image")
    public ResponseEntity<byte[]> tileImage(HttpServletRequest request, @PathVariable long id,
            @RequestParam(defaultValue="true") boolean thumb) {
        return png(catalog.tileImage(user(request), id, thumb));
    }

    @GetMapping("/messages/{conversation}/{message}/asset")
    public ResponseEntity<byte[]> history(HttpServletRequest request, @PathVariable long conversation, @PathVariable long message,
            @RequestParam(defaultValue="0") int ordinal) {
        var visible = chat.requireMessageInConversation(conversations.requireAccess(user(request), conversation), message);
        return png(messages.historyImage(visible, ordinal));
    }

    @GetMapping("/works")
    public Result<List<StickerWorks.Work>> works(HttpServletRequest request, @RequestParam(defaultValue="9223372036854775807") long before) {
        return Result.success(works.works(user(request), before));
    }

    @PostMapping("/works")
    public Result<StickerWorks.Work> create(HttpServletRequest request) {
        return Result.success(works.create(user(request), "COMMUNITY"));
    }

    @GetMapping("/works/{id}")
    public Result<StickerWorks.Work> work(HttpServletRequest request, @PathVariable long id) {
        return Result.success(works.detail(user(request), id));
    }

    @PatchMapping("/works/{id}")
    public Result<StickerWorks.Work> save(HttpServletRequest request, @PathVariable long id, @RequestBody StickerWorks.Draft input) {
        return Result.success(works.save(user(request), id, input));
    }

    @PostMapping("/works/{id}/submit")
    public Result<StickerWorks.Work> submit(HttpServletRequest request, @PathVariable long id, @RequestBody Revision input) {
        return Result.success(works.submit(user(request), id, input.revision()));
    }

    @PostMapping("/works/{id}/withdraw")
    public Result<StickerWorks.Work> withdraw(HttpServletRequest request, @PathVariable long id, @RequestBody Revision input) {
        return Result.success(works.withdraw(user(request), id, input.revision()));
    }

    @PostMapping("/works/{id}/revise")
    public Result<StickerWorks.Work> revise(HttpServletRequest request, @PathVariable long id, @RequestBody Revision input) {
        return Result.success(works.revise(user(request), id, input.revision()));
    }

    @GetMapping("/works/{pack}/assets/{asset}/image")
    public ResponseEntity<byte[]> workImage(HttpServletRequest request, @PathVariable long pack, @PathVariable long asset,
            @RequestParam(defaultValue="true") boolean thumb) {
        return png(works.previewAsset(user(request), pack, asset, thumb));
    }

    @GetMapping("/me/items/{id}/source")
    public Result<Asset> personalSource(HttpServletRequest request, @PathVariable long id) {
        return Result.success(new Asset(catalog.personalAsset(user(request), id)));
    }

    @PostMapping("/market/{id}/reports")
    public Result<Void> reportPack(HttpServletRequest request, @PathVariable long id, @RequestBody ReportInput input) {
        reports.reportPack(user(request), id, input.reason(), input.detail());
        return Result.success();
    }

    @PostMapping("/messages/{conversation}/{message}/reports")
    public Result<Void> reportMessage(HttpServletRequest request, @PathVariable long conversation, @PathVariable long message,
            @RequestParam(defaultValue="0") int ordinal, @RequestBody ReportInput input) {
        if (ordinal < 0 || ordinal >= 30) throw BusinessException.badRequest("贴纸位置无效");
        var visible = chat.requireMessageInConversation(conversations.requireAccess(user(request), conversation), message);
        reports.reportMessage(user(request), visible, ordinal, input.reason(), input.detail());
        return Result.success();
    }

    static ResponseEntity<byte[]> png(byte[] bytes) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.IMAGE_PNG)
                .header("X-Content-Type-Options", "nosniff").contentLength(bytes.length).body(bytes);
    }
}
