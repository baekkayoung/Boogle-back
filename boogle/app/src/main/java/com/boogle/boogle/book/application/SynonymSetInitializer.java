package com.boogle.boogle.book.application;

import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * 앱 시작 시 동의어 세트가 없으면 만든다.
 * - 인덱스가 먼저 만들어져 있어도, 세트가 생기면 ES가 그 인덱스의 검색 분석기를 다시 읽는다.
 * - ES가 꺼져 있어도 앱은 뜨도록 실패는 로그만 남긴다.
 */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "search.es.enabled", havingValue = "true")
public class SynonymSetInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(SynonymSetInitializer.class);
    private static final Logger errorLogger = LoggerFactory.getLogger("ERROR_LOG");

    private final SynonymService synonymService;

    @Override
    public void run(ApplicationArguments args) {
        try {
            if (synonymService.createIfAbsent()) {
                log.info("event=SYNONYM_SET_CREATED set={}", SynonymService.SET_ID);
            }
        } catch (Exception e) {
            errorLogger.error("event=SYNONYM_SET_INIT_FAIL set={} message={}", SynonymService.SET_ID, e.getMessage());
        }
    }
}
