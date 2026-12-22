-- 오타 교정 (DB 검색 모드). 제목 단어 목록에서 자모가 비슷한 단어를 찾는다. 여러 번 실행해도 안전하다.
-- 04-suggest-words.sql의 search_words 함수를 쓰므로 그 뒤에 실행한다.

-- 한글 음절을 자모로 푸는 함수 (예: '여행' → 'ㅇㅕㅎㅐㅇ', '닭' → 'ㄷㅏㄺ'). 한글이 아닌 글자는 소문자로 그대로 둔다
-- 앱의 JamoUtil.decompose와 결과가 같아야 한다
-- 주의: 세미콜론 없는 SQL 한 문장으로 쓴다 (앱 테스트의 SQL 실행기가 세미콜론으로 문장을 나눈다)
CREATE OR REPLACE FUNCTION search_jamo(t text) RETURNS text
    LANGUAGE sql IMMUTABLE PARALLEL SAFE
AS $$
SELECT string_agg(CASE WHEN ascii(c) BETWEEN 44032 AND 55203
                       THEN substr('ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ', (ascii(c) - 44032) / 588 + 1, 1)
                         || substr('ㅏㅐㅑㅒㅓㅔㅕㅖㅗㅘㅙㅚㅛㅜㅝㅞㅟㅠㅡㅢㅣ', ((ascii(c) - 44032) % 588) / 28 + 1, 1)
                         || btrim(substr(' ㄱㄲㄳㄴㄵㄶㄷㄹㄺㄻㄼㄽㄾㄿㅀㅁㅂㅄㅅㅆㅇㅈㅊㅋㅌㅍㅎ', (ascii(c) - 44032) % 28 + 1, 1))
                       ELSE c END, '' ORDER BY n)
  FROM regexp_split_to_table(lower(t), '') WITH ORDINALITY AS x(c, n)
$$;

-- 제목 단어 목록: 단어(2글자 이상), 자모, 그 단어가 제목에 있는 책 수
-- 책이 바뀌면 새로 고쳐야 한다: REFRESH MATERIALIZED VIEW CONCURRENTLY search_title_word
-- (DB 검색 모드 앱은 시작할 때 백그라운드에서 한 번 새로 고친다)
CREATE MATERIALIZED VIEW IF NOT EXISTS search_title_word AS
SELECT w.word, search_jamo(w.word) AS jamo, count(DISTINCT b.book_id) AS book_count
  FROM books b
 CROSS JOIN LATERAL regexp_split_to_table(btrim(search_words(b.title)), ' ') AS w(word)
 WHERE length(w.word) >= 2
 GROUP BY w.word;

-- CONCURRENTLY 새로 고침에 필요한 유일 인덱스
CREATE UNIQUE INDEX IF NOT EXISTS uq_search_title_word ON search_title_word (word);

-- 자모가 비슷한 단어 찾기 (jamo =% '자모', pg_bigm 유사도)
CREATE INDEX IF NOT EXISTS idx_search_title_word_jamo_bigm ON search_title_word USING gin (jamo gin_bigm_ops);
