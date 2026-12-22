package com.boogle.boogle.book.application;

import com.boogle.boogle.admin.api.dto.SynonymRuleResponse;
import com.boogle.boogle.search.domain.SearchSynonym;
import com.boogle.boogle.search.domain.SynonymDictionary;
import com.boogle.boogle.search.domain.SynonymRuleFormat;
import com.boogle.boogle.search.infra.SearchSynonymRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.util.List;

/**
 * 검색 동의어 관리 (DB 검색 모드, search_synonym 테이블)
 * - 규칙 형식·관리자 API·초기값 파일은 ES 모드와 같다.
 * - DB 검색은 검색할 때마다 규칙을 읽으므로, 저장하면 서버가 여러 대여도 바로 반영된다.
 */
@Service
@RequiredArgsConstructor
@ConditionalOnProperty(name = "search.es.enabled", havingValue = "false", matchIfMissing = true)
public class SynonymDbImpl implements SynonymService {

    private final SearchSynonymRepository repository;

    // 규칙이 하나도 없을 때만 초기값 파일로 채운다(운영 중 바꾼 동의어를 덮어쓰지 않음).
    @Override
    @Transactional
    public boolean createIfAbsent() throws IOException {
        if (repository.count() > 0) return false;
        List<SearchSynonym> seed = SynonymEsImpl.readSeed(SynonymEsImpl.SEED_PATH).stream()
                .map(rule -> new SearchSynonym(rule.id(), rule.synonyms()))
                .toList();
        repository.saveAll(seed);
        return true;
    }

    @Override
    @Transactional(readOnly = true)
    public List<SynonymRuleResponse> findAll() {
        return repository.findAll(Sort.by("ruleId")).stream()
                .map(rule -> new SynonymRuleResponse(rule.getRuleId(), rule.getSynonyms()))
                .toList();
    }

    @Override
    @Transactional
    public void save(String ruleId, String synonyms) {
        SynonymRuleFormat.validateRuleId(ruleId);
        SynonymRuleFormat.validateSynonyms(synonyms);
        String trimmed = synonyms.trim();
        if (trimmed.length() > SearchSynonym.MAX_SYNONYMS_LENGTH) {
            throw new IllegalArgumentException("동의어는 " + SearchSynonym.MAX_SYNONYMS_LENGTH + "자 이하로 입력해 주세요.");
        }
        repository.findById(ruleId).ifPresentOrElse(
                rule -> rule.change(trimmed),
                () -> repository.save(new SearchSynonym(ruleId, trimmed)));
    }

    @Override
    @Transactional
    public void delete(String ruleId) {
        SynonymRuleFormat.validateRuleId(ruleId);
        if (!repository.existsById(ruleId)) {
            throw new IllegalArgumentException("동의어 규칙을 처리할 수 없습니다: 없는 규칙입니다: " + ruleId);
        }
        repository.deleteById(ruleId);
    }

    // DB 검색에 쓰는 동의어 사전 (검색할 때마다 새로 읽는다)
    @Transactional(readOnly = true)
    public SynonymDictionary dictionary() {
        return SynonymDictionary.of(repository.findAll().stream().map(SearchSynonym::getSynonyms).toList());
    }
}
