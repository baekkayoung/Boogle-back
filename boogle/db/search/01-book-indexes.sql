-- 도서 검색용 2글자 조각 인덱스 (pg_bigm)
-- 앱은 QueryDSL containsIgnoreCase로 lower(컬럼) like '%검색어%' escape '!'를 보내므로, 같은 lower(컬럼)에 인덱스를 건다.
-- 여러 번 실행해도 안전하다.

CREATE INDEX IF NOT EXISTS idx_books_title_bigm ON books USING gin (lower(title) gin_bigm_ops);
CREATE INDEX IF NOT EXISTS idx_books_author_bigm ON books USING gin (lower(author) gin_bigm_ops);
CREATE INDEX IF NOT EXISTS idx_books_publisher_bigm ON books USING gin (lower(publisher) gin_bigm_ops);
CREATE INDEX IF NOT EXISTS idx_books_description_bigm ON books USING gin (lower(description) gin_bigm_ops);
