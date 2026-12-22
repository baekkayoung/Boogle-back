package com.boogle.boogle.search.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;

// DB 검색 모드의 동의어 규칙 하나 (ES 모드에서는 ES 동의어 세트에 저장한다)
// 운영 DB 테이블은 db/search/02-search-synonym.sql로 만든다
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "search_synonym")
public class SearchSynonym {

    public static final int MAX_SYNONYMS_LENGTH = 1000;

    @Id
    @Column(name = "rule_id", length = 50)
    private String ruleId;

    // 예) "react, 리액트, 리엑트" 또는 "리엑트 => 리액트"
    @Column(nullable = false, length = MAX_SYNONYMS_LENGTH)
    private String synonyms;

    @Column(nullable = false)
    private Instant updatedAt;

    public SearchSynonym(String ruleId, String synonyms) {
        this.ruleId = ruleId;
        this.synonyms = synonyms;
        this.updatedAt = Instant.now();
    }

    public void change(String synonyms) {
        this.synonyms = synonyms;
        this.updatedAt = Instant.now();
    }
}
