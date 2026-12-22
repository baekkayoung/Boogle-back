-- DB 검색 모드의 검색 동의어 규칙 (ES 모드는 ES 동의어 세트를 쓴다)
-- 관리자 API(/api/admin/search/synonyms)로 바꾸고, 비어 있으면 앱이 시작할 때 elasticsearch/synonyms.txt로 채운다.
-- 앱 엔티티 SearchSynonym과 같은 모양이어야 한다. 여러 번 실행해도 안전하다.
CREATE TABLE IF NOT EXISTS search_synonym (
    rule_id    varchar(50)   NOT NULL PRIMARY KEY,
    synonyms   varchar(1000) NOT NULL,
    updated_at timestamp(6) with time zone NOT NULL
);
