package com.boogle.boogle.search.application;

import com.boogle.boogle.search.infra.SearchTitleWordRepository;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.concurrent.CompletableFuture;

// DB 검색 모드 앱이 시작하면 제목 단어 목록(오타 교정용)을 백그라운드에서 한 번 새로 고친다
// - 알라딘 API 종료로 배치가 새 책을 받지 않아, 책이 바뀌는 때는 데이터를 다시 넣고 앱을 시작할 때뿐이다
// - 책이 계속 늘어나게 되면 정기 새로 고침을 추가해야 한다
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "search.es.enabled", havingValue = "false", matchIfMissing = true)
public class SearchTitleWordRefresher {

    private static final Logger log = LoggerFactory.getLogger(SearchTitleWordRefresher.class);

    private final SearchTitleWordRepository titleWords;

    @EventListener(ApplicationReadyEvent.class)
    public void refreshOnStartup() {
        CompletableFuture.runAsync(this::refresh);
    }

    void refresh() {
        long start = System.currentTimeMillis();
        try {
            titleWords.refresh();
            log.info("event=TITLE_WORD_REFRESHED durationMs={}", System.currentTimeMillis() - start);
        } catch (Exception e) {
            // 단어 목록이 없거나 예전 것이어도 검색은 되므로 경고만 남긴다
            log.warn("event=TITLE_WORD_REFRESH_FAILED message={}", e.getMessage());
        }
    }
}
