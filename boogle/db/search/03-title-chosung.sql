-- 제목 초성 검색 (DB 검색 모드). Elasticsearch titleChosung 필드와 같은 규칙으로 찾는다. 여러 번 실행해도 안전하다.

-- 제목을 초성 단어로 바꾸는 함수
-- 소문자로 바꾸고, 한글 음절은 초성으로, 글자·숫자가 아닌 것(공백·기호)은 단어 구분(공백 하나)으로 바꾸고, 맨 앞에 공백을 붙인다
-- 예) '해리 포터와 마법사의 돌 2 (무선)' → ' ㅎㄹ ㅍㅌㅇ ㅁㅂㅅㅇ ㄷ 2 ㅁㅅ'
-- 앱은 search_chosung(title) like '% ㅎㄹ%' (공백 + 검색어)로 "제목 어떤 단어의 앞부분"을 찾는다. ES edge n-gram과 같은 뜻
-- 주의
-- - 세미콜론 없는 SQL 한 문장으로 쓴다 (앱 테스트의 SQL 실행기가 세미콜론으로 문장을 나눈다)
-- - translate()로 11,172개 음절을 한 번에 바꾸면 매우 느려서(1만 4천 권 전체 읽기 11.6초) 한 글자씩 바꾼다(0.2초)
-- - 함수 내용을 바꾸면 이 함수로 만든 인덱스를 다시 만들어야 한다 (REINDEX)
CREATE OR REPLACE FUNCTION search_chosung(t text) RETURNS text
    LANGUAGE sql IMMUTABLE PARALLEL SAFE
AS $$
SELECT ' ' || btrim(regexp_replace(
    (SELECT string_agg(CASE WHEN ascii(c) BETWEEN 44032 AND 55203
                            THEN substr('ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ', (ascii(c) - 44032) / 588 + 1, 1)
                            ELSE c END, '' ORDER BY n)
       FROM regexp_split_to_table(lower(t), '') WITH ORDINALITY AS x(c, n)),
    '[^[:alnum:]]+', ' ', 'g'))
$$;

CREATE INDEX IF NOT EXISTS idx_books_title_chosung_bigm ON books USING gin (search_chosung(title) gin_bigm_ops);
