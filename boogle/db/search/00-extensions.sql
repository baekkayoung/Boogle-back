-- DB 검색에 쓰는 PostgreSQL 확장
-- 여러 번 실행해도 안전하다.

-- 2글자 조각 인덱스. 1글자 이상 부분 검색(LIKE '%검색어%')과 한국어 유사 단어 찾기에 쓴다.
CREATE EXTENSION IF NOT EXISTS pg_bigm;

-- 글자 차이 계산(levenshtein). 오타 교정 후보를 고를 때 쓴다.
CREATE EXTENSION IF NOT EXISTS fuzzystrmatch;
