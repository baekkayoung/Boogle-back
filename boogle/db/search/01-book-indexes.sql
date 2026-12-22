-- 도서 검색용 2글자 조각 인덱스 (pg_bigm)
-- 앱 쿼리와 같은 식에 인덱스를 걸어야 인덱스를 쓴다. 여러 번 실행해도 안전하다.

-- 띄어쓰기를 무시하고 비교하기 위한 함수: 소문자로 바꾸고 공백·특수 빈칸(줄바꿈 없는 공백, 전각 공백, 탭, 줄바꿈)을 지운다
-- 예) '해리 포터와 마법사의 돌' → '해리포터와마법사의돌' 이라서 검색어 '해리포터'로 찾을 수 있다
-- 주의: 함수 내용을 바꾸면 이 함수로 만든 인덱스를 다시 만들어야 한다 (REINDEX)
CREATE OR REPLACE FUNCTION search_compact(t text) RETURNS text
    LANGUAGE sql IMMUTABLE PARALLEL SAFE
AS $$ SELECT translate(lower(t), E' \u00a0\u3000\t\n\r', '') $$;

-- 제목·저자·출판사: 앱이 search_compact(컬럼) like '%검색어%' escape '!'를 보낸다 (띄어쓰기 무시)
-- 예전의 lower(컬럼) 인덱스는 앱이 더 이상 쓰지 않으므로 지운다
DROP INDEX IF EXISTS idx_books_title_bigm;
DROP INDEX IF EXISTS idx_books_author_bigm;
DROP INDEX IF EXISTS idx_books_publisher_bigm;
CREATE INDEX IF NOT EXISTS idx_books_title_compact_bigm ON books USING gin (search_compact(title) gin_bigm_ops);
CREATE INDEX IF NOT EXISTS idx_books_author_compact_bigm ON books USING gin (search_compact(author) gin_bigm_ops);
CREATE INDEX IF NOT EXISTS idx_books_publisher_compact_bigm ON books USING gin (search_compact(publisher) gin_bigm_ops);

-- 설명: 글이 길어 띄어쓰기를 무시하면 서로 다른 단어가 붙어 엉뚱한 책이 많이 걸리므로 그대로 비교한다
-- 앱이 lower(description) like '%검색어%' escape '!'를 보낸다
CREATE INDEX IF NOT EXISTS idx_books_description_bigm ON books USING gin (lower(description) gin_bigm_ops);
