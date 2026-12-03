package com.wujie.im.config;

import com.wujie.im.service.sticker.StickerImport;
import com.wujie.im.service.sticker.StickerMedia;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.io.IOException;

@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name="wujie.stickers.enabled", havingValue="true")
public class StickerJobs {
    private final StickerImport imports;
    private final StickerMedia media;
    @Value("${wujie.stickers.seed:true}") private boolean seed;

    @EventListener(ApplicationReadyEvent.class)
    public void seed() throws IOException {
        if (!seed) return;
        for (String key : imports.keys()) {
            try { imports.seed(key); }
            catch (DuplicateKeyException alreadySeeded) { log.debug("Sticker seed {} was imported by another node", key); }
        }
    }

    @Scheduled(initialDelay=60000, fixedDelay=300000)
    public void cleanup() {
        media.cleanOrphans();
    }
}
