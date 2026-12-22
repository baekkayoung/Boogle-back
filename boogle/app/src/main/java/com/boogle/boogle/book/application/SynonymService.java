package com.boogle.boogle.book.application;

import com.boogle.boogle.admin.api.dto.SynonymRuleResponse;

import java.io.IOException;
import java.util.List;

/**
 * 검색 동의어 관리. 검색 방식에 따라 저장하는 곳이 다르다.
 * - ES 모드: Elasticsearch 동의어 세트 (SynonymEsImpl)
 * - DB 모드: search_synonym 테이블 (SynonymDbImpl)
 * 규칙 형식과 관리자 API는 같다. 예) "react, 리액트, 리엑트", "리엑트 => 리액트"
 */
public interface SynonymService {

    // 저장된 규칙이 하나도 없으면 elasticsearch/synonyms.txt로 초기값을 만든다. 만들었으면 true
    boolean createIfAbsent() throws IOException;

    List<SynonymRuleResponse> findAll() throws IOException;

    // 규칙 추가·수정. 저장 즉시 검색에 반영된다
    void save(String ruleId, String synonyms) throws IOException;

    void delete(String ruleId) throws IOException;
}
