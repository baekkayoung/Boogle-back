-- 자동완성 (DB 검색 모드). 제목·저자 "단어의 앞부분"으로 찾는다. 여러 번 실행해도 안전하다.

-- 글을 단어로 나눈 모양으로 바꾸는 함수
-- 소문자로 바꾸고, 글자·숫자가 아닌 것(공백·기호)은 단어 구분(공백 하나)으로 바꾸고, 맨 앞에 공백을 붙인다
-- 예) 'Do it! 점프 투 파이썬' → ' do it 점프 투 파이썬'
-- 앱은 search_words(title) like '% 포터%' (공백 + 검색어)로 "어떤 단어의 앞부분"을 찾는다
-- 주의
-- - 세미콜론 없는 SQL 한 문장으로 쓴다 (앱 테스트의 SQL 실행기가 세미콜론으로 문장을 나눈다)
-- - 함수 내용을 바꾸면 이 함수로 만든 인덱스를 다시 만들어야 한다 (REINDEX)
CREATE OR REPLACE FUNCTION search_words(t text) RETURNS text
    LANGUAGE sql IMMUTABLE PARALLEL SAFE
AS $$
SELECT ' ' || btrim(regexp_replace(lower(t), '[^[:alnum:]]+', ' ', 'g'))
$$;

CREATE INDEX IF NOT EXISTS idx_books_title_words_bigm ON books USING gin (search_words(title) gin_bigm_ops);
CREATE INDEX IF NOT EXISTS idx_books_author_words_bigm ON books USING gin (search_words(author) gin_bigm_ops);
