package com.boogle.boogle.search.infra;

import com.boogle.boogle.search.domain.TypoCorrector;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;

// 제목 단어 목록 (구체화 뷰 search_title_word, db/search/05-typo-words.sql). DB 검색 모드에서만 쓴다
@Repository
@RequiredArgsConstructor
@ConditionalOnProperty(name = "search.es.enabled", havingValue = "false", matchIfMissing = true)
public class SearchTitleWordRepository implements TypoCorrector.WordSource {

    // 자모가 비슷한 단어 (jamo =% ?: pg_bigm 유사도, idx_search_title_word_jamo_bigm 인덱스 사용)
    public static final String SIMILAR_SQL = """
            select word, jamo, book_count
              from search_title_word
             where jamo =% ?
             order by bigm_similarity(jamo, ?) desc, book_count desc, word
             limit ?""";

    private final JdbcTemplate jdbcTemplate;

    @Override
    public boolean contains(String word) {
        return Boolean.TRUE.equals(jdbcTemplate.queryForObject(
                "select exists(select 1 from search_title_word where word = ?)", Boolean.class, word));
    }

    @Override
    public List<TypoCorrector.Candidate> similar(String jamo, int limit) {
        return jdbcTemplate.query(SIMILAR_SQL,
                (rs, rowNum) -> new TypoCorrector.Candidate(rs.getString("word"), rs.getString("jamo"), rs.getLong("book_count")),
                jamo, jamo, limit);
    }

    // 책이 바뀐 뒤 단어 목록을 다시 만든다. 새로 고치는 동안에도 예전 목록으로 조회할 수 있다
    public void refresh() {
        jdbcTemplate.execute("refresh materialized view concurrently search_title_word");
    }
}
