package com.wujie.im.service.sticker;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wujie.im.exception.BusinessException;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
public class StickerImport {
    private static final String ATTRIBUTION = "无界表情 · Fluent Emoji";
    private final ObjectMapper json;
    private final StickerStore store;
    private final StickerMedia media;
    private final StickerWorks works;
    private final StickerModeration moderation;
    private Manifest manifest;

    record Manifest(String repository, String revision, String license, List<Template> packs) {}
    record Template(String key, String title, String category, String description, int rank, List<Image> items) {}
    record Image(String file, String label, String upstreamPath, String sha256) {}
    public record Source(String key, String title, int count) {}

    @PostConstruct
    public void loadManifest() throws IOException {
        try (var input = new ClassPathResource("stickers/fluent-catalog.json").getInputStream()) {
            manifest = json.readValue(input, Manifest.class);
        }
    }

    public List<String> keys() { return manifest.packs().stream().map(Template::key).toList(); }

    public List<Source> sources(long actor) {
        moderation.require(actor, StickerModeration.PUBLISH);
        return manifest.packs().stream().map(t -> new Source(t.key(), t.title(), t.items().size())).toList();
    }

    @Transactional(rollbackFor = IOException.class)
    public StickerWorks.Work importDraft(long actor, String key) throws IOException {
        moderation.require(actor, StickerModeration.PUBLISH);
        return create(actor, template(key), null);
    }

    @Transactional(rollbackFor = IOException.class)
    public void seed(String key) throws IOException {
        if (!store.enabled() || !store.publishing) return;
        String seed = manifest.revision() + "/" + key;
        if (!store.db.queryForList("SELECT id FROM sticker_pack WHERE seed_key=?", Long.class, seed).isEmpty()) return;
        Template template = template(key);
        var work = create(null, template, seed);
        works.validateReady(work.version());
        store.db.update("UPDATE sticker_pack_version SET review_state='APPROVED' WHERE id=?", work.version().id());
        store.db.update("""
                UPDATE sticker_pack SET visibility='LIVE',current_version_id=?,featured_rank=?,published_at=NOW(6),revision=revision+1 WHERE id=?
                """, work.version().id(), template.rank(), work.pack().id());
        store.audit(null, work.pack().id(), work.version().id(), "SEED", "HIDDEN", "LIVE", credits(), null);
    }

    public String license() throws IOException {
        try (var file = new ClassPathResource("stickers/fluent/LICENSE-Fluent-Emoji.txt").getInputStream()) {
            return new String(file.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
    }

    private Template template(String key) {
        return manifest.packs().stream().filter(t -> t.key().equals(key)).findFirst()
                .orElseThrow(() -> BusinessException.badRequest("未找到内置开源套装"));
    }
    private StickerWorks.Work create(Long actor, Template template, String seed) throws IOException {
        var items = new ArrayList<StickerWorks.ItemInput>();
        for (Image image : template.items()) {
            try (var file = new ClassPathResource("stickers/fluent/" + image.file()).getInputStream()) {
                byte[] bytes = file.readAllBytes();
                if (!image.sha256().equals(StickerMedia.digest(bytes))) throw new IOException("Bundled sticker digest mismatch: " + image.file());
                items.add(new StickerWorks.ItemInput(media.importImage(bytes), image.label()));
            }
        }
        return works.newWork(actor, "OPEN_SOURCE", seed, template.title(), template.description(), template.category(),
                ATTRIBUTION, "OPEN_SOURCE", credits(), true, null, items, 0);
    }
    private String credits() {
        return "© Microsoft · Fluent Emoji · " + manifest.license() + " · " + manifest.repository() + "/tree/" + manifest.revision();
    }
}
