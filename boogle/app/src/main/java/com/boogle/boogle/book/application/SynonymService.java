package com.boogle.boogle.book.application;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.ElasticsearchException;
import co.elastic.clients.elasticsearch.synonyms.SynonymRule;
import com.boogle.boogle.admin.api.dto.SynonymRuleResponse;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * 검색 동의어 관리 (Elasticsearch 동의어 세트)
 * - 동의어는 파일이 아니라 ES 안의 동의어 세트에 저장한다.
 * - 규칙을 바꾸면 ES가 이 세트를 쓰는 검색 분석기를 자동으로 다시 읽어, 재시작·재색인 없이 바로 반영된다.
 * - 세트가 없을 때만 elasticsearch/synonyms.txt로 초기값을 만든다.
 */
@Service
@RequiredArgsConstructor
@ConditionalOnProperty(name = "search.es.enabled", havingValue = "true")
public class SynonymService {

    public static final String SET_ID = "boogle-synonyms";   // settings.json의 synonyms_set과 같아야 함
    private static final String SEED_PATH = "elasticsearch/synonyms.txt";
    private static final String INDEX = "books";
    private static final int MAX_RULES = 10_000;
    private static final Pattern RULE_ID = Pattern.compile("^[a-z0-9_-]{1,50}$");

    private static final Logger errorLogger = LoggerFactory.getLogger("ERROR_LOG");

    private final ElasticsearchClient client;

    // 세트가 없으면 초기값 파일로 만든다. 있으면 그대로 둔다(운영 중 바꾼 동의어를 덮어쓰지 않음).
    public boolean createIfAbsent() throws IOException {
        if (exists()) return false;
        List<SynonymRule> seed = readSeed();
        client.synonyms().putSynonym(p -> p.id(SET_ID).synonymsSet(seed));
        return true;
    }

    public List<SynonymRuleResponse> findAll() throws IOException {
        return client.synonyms().getSynonym(g -> g.id(SET_ID).size(MAX_RULES))
                .synonymsSet().stream()
                .map(rule -> new SynonymRuleResponse(rule.id(), rule.synonyms()))
                .toList();
    }

    // 규칙 추가·수정. 예) ruleId "react", synonyms "react, 리액트, 리엑트"
    public void save(String ruleId, String synonyms) throws IOException {
        validateRuleId(ruleId);
        validateSynonyms(synonyms);
        try {
            client.synonyms().putSynonymRule(p -> p.setId(SET_ID).ruleId(ruleId).synonyms(synonyms.trim()));
        } catch (ElasticsearchException e) {
            throw rejected(e);   // 예) 동의어 문법 오류
        }
        clearRequestCache();
    }

    public void delete(String ruleId) throws IOException {
        validateRuleId(ruleId);
        try {
            client.synonyms().deleteSynonymRule(d -> d.setId(SET_ID).ruleId(ruleId));
        } catch (ElasticsearchException e) {
            throw rejected(e);   // 예) 없는 규칙
        }
        clearRequestCache();
    }

    private boolean exists() throws IOException {
        try {
            client.synonyms().getSynonym(g -> g.id(SET_ID).size(1));
            return true;
        } catch (ElasticsearchException e) {
            if (e.status() == 404) return false;
            throw e;
        }
    }

    // 한 줄이 규칙 하나. 규칙 ID는 첫 단어(예: "java, 자바, 쟈바" → java)
    private List<SynonymRule> readSeed() throws IOException {
        List<SynonymRule> rules = new ArrayList<>();
        try (InputStream in = new ClassPathResource(SEED_PATH).getInputStream()) {
            for (String line : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\\R")) {
                String synonyms = line.strip();
                if (synonyms.isEmpty() || synonyms.startsWith("#")) continue;
                String ruleId = synonyms.split("[,=]")[0].strip().toLowerCase(Locale.ROOT);
                validateRuleId(ruleId);
                rules.add(SynonymRule.of(r -> r.id(ruleId).synonyms(synonyms)));
            }
        }
        return rules;
    }

    // 건수만 세는 검색(size 0)은 결과가 캐시되어, 동의어를 바꿔도 다음 refresh 전까지 이전 결과가 나올 수 있음
    private void clearRequestCache() {
        try {
            client.indices().clearCache(c -> c.index(INDEX).request(true));
        } catch (IOException | ElasticsearchException e) {
            errorLogger.error("event=SYNONYM_CACHE_CLEAR_FAIL message={}", e.getMessage());
        }
    }

    // ES가 요청을 거절한 경우(4xx)는 잘못된 입력(400)으로, 나머지는 그대로 서버 오류로
    private RuntimeException rejected(ElasticsearchException e) {
        if (e.status() >= 400 && e.status() < 500) {
            return new IllegalArgumentException("동의어 규칙을 처리할 수 없습니다: " + e.error().reason());
        }
        return e;
    }

    // ES는 "a =>" 같은 의미 없는 규칙도 받아들이므로 직접 확인한다
    // - "a, b, c": 쉼표로 나눈 단어가 2개 이상
    // - "a, b => c": 화살표 양쪽에 단어가 있어야 함
    private void validateSynonyms(String synonyms) {
        if (synonyms == null || synonyms.isBlank()) {
            throw new IllegalArgumentException("동의어를 입력해 주세요.");
        }
        String[] sides = synonyms.split("=>", -1);
        boolean valid = sides.length == 1
                ? countTerms(sides[0]) >= 2
                : sides.length == 2 && countTerms(sides[0]) >= 1 && countTerms(sides[1]) >= 1;
        if (!valid) {
            throw new IllegalArgumentException("동의어는 \"a, b\" 또는 \"a => b\" 형식으로 입력해 주세요: " + synonyms);
        }
    }

    private long countTerms(String side) {
        return Arrays.stream(side.split(",")).map(String::strip).filter(s -> !s.isEmpty()).count();
    }

    private void validateRuleId(String ruleId) {
        if (ruleId == null || !RULE_ID.matcher(ruleId).matches()) {
            throw new IllegalArgumentException("규칙 ID는 영문 소문자·숫자·-·_ 1~50자여야 합니다: " + ruleId);
        }
    }
}
