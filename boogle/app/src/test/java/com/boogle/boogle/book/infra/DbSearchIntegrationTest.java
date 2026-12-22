package com.boogle.boogle.book.infra;

import com.boogle.boogle.TestcontainersConfiguration;
import com.boogle.boogle.book.api.dto.BookSearchRequest;
import com.boogle.boogle.book.api.dto.SuggestionResponse;
import com.boogle.boogle.book.api.dto.BookSearchListResponse;
import com.boogle.boogle.book.application.BookSearchService;
import com.boogle.boogle.search.domain.JamoUtil;
import com.boogle.boogle.search.infra.LowQualityKeywordDailyRepository;
import com.boogle.boogle.search.infra.SearchTitleWordRepository;
import com.boogle.boogle.book.domain.Book;
import com.boogle.boogle.book.domain.Category;
import com.boogle.boogle.book.application.SynonymDbImpl;
import com.boogle.boogle.search.domain.SynonymDictionary;
import org.hibernate.resource.jdbc.spi.StatementInspector;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

/**
 * DB 검색을 실제 PostgreSQL(+pg_bigm)에서 확인한다.
 * 테이블은 Hibernate가 만들고, 그 뒤에 db/search/*.sql(확장, 인덱스)이 적용된다.
 */
@SpringBootTest(properties = {
        "search.es.enabled=false",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.defer-datasource-initialization=true",
        "spring.sql.init.mode=always",
        "spring.sql.init.data-locations=file:../db/search/*.sql",
        "spring.jpa.properties.hibernate.session_factory.statement_inspector="
                + "com.boogle.boogle.book.infra.DbSearchIntegrationTest$SqlCapture"
})
@Import(TestcontainersConfiguration.class)
class DbSearchIntegrationTest {

    @Autowired
    private BookRepository bookRepository;

    @Autowired
    private CategoryRepository categoryRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private SynonymDbImpl synonymDb;

    @Autowired
    private BookSearchService bookSearchService;

    @Autowired
    private SearchTitleWordRepository titleWords;

    @Autowired
    private LowQualityKeywordDailyRepository lowQualityKeywords;

    @BeforeEach
    void setUp() {
        Category category = categoryRepository.save(
                Category.createCategory(1, "국내도서>여행>국내여행>제주"));
        bookRepository.save(book(category, "제주 걷기 좋은 길", "김작가", "길출판",
                "올레길을 따라 걷는 여행 안내서"));
        bookRepository.save(book(category, "자바의 정석", "남궁성", "도우출판",
                "객체지향 프로그래밍 입문"));
        bookRepository.save(new Book(category, "소년이 온다", "9788936434120", "한강", "창비",
                "2026-01-01", "1980년 5월 광주를 그린 장편소설", 20000, "DOMESTIC", null, null, null));
        bookRepository.save(book(category, "해리 포터와 마법사의 돌", "J.K. 롤링", "문학수첩",
                "마법 학교 이야기"));
        bookRepository.save(book(category, "어린 왕자", "앙투안 드 생텍쥐페리", "열린책들",
                "사막에 불시착한 비행사"));
        bookRepository.save(book(category, "노인과\u00a0바다", "어니스트 헤밍웨이", "민음사",
                "늙은 어부의 사투"));
        bookRepository.save(book(category, "사막의 비행사", "김작가", "문학 동네",
                "어린 왕자를 닮은 소년의 이야기"));
        bookRepository.save(book(category, "100% 리얼 영어", "박작가", "영어사",
                "회화 표현 모음"));
        bookRepository.save(book(category, "1000개의 질문", "최작가", "질문사",
                "생각을 여는 질문 모음"));
        SqlCapture.clear();
    }

    @AfterEach
    void tearDown() {
        bookRepository.deleteAll();
        categoryRepository.deleteAll();
        lowQualityKeywords.deleteAll();
        for (String ruleId : List.of("jeju", "dou", "hp")) {
            if (synonymDb.findAll().stream().anyMatch(rule -> rule.id().equals(ruleId))) synonymDb.delete(ruleId);
        }
    }

    @Test
    @DisplayName("검색 조건을 고르지 않으면 설명에만 검색어가 있는 책도 찾는다")
    void search_includes_description_by_default() {
        List<Book> result = search("여행", null);

        assertThat(result).extracting(Book::getTitle).containsExactly("제주 걷기 좋은 길");
    }

    @Test
    @DisplayName("제목만 고르면 설명에만 검색어가 있는 책은 찾지 않는다")
    void search_title_only_excludes_description() {
        List<Book> result = search("여행", List.of("title"));

        assertThat(result).isEmpty();
    }

    @Test
    @DisplayName("여러 단어는 각 단어가 어느 컬럼에든 있으면 찾는다 (저자 + 제목)")
    void search_words_across_columns() {
        assertThat(search("한강 소년이 온다", null)).extracting(Book::getTitle).containsExactly("소년이 온다");
        assertThat(search("온다 한강", null)).extracting(Book::getTitle).containsExactly("소년이 온다");
    }

    @Test
    @DisplayName("여러 단어가 떨어져 있어도 모두 있으면 찾고, 하나라도 없으면 찾지 않는다")
    void search_words_all_required() {
        assertThat(search("해리 포터 돌", null)).extracting(Book::getTitle).containsExactly("해리 포터와 마법사의 돌");
        assertThat(search("해리 포터 반지", null)).isEmpty();
    }

    @Test
    @DisplayName("앞뒤 공백과 여러 칸 공백은 무시한다")
    void search_words_ignores_extra_spaces() {
        assertThat(search("  한강    소년이  ", null)).extracting(Book::getTitle).containsExactly("소년이 온다");
    }

    @Test
    @DisplayName("제목만 고르면 모든 단어가 제목에 있어야 한다")
    void search_words_title_only() {
        assertThat(search("소년이 온다", List.of("title"))).extracting(Book::getTitle).containsExactly("소년이 온다");
        assertThat(search("한강 소년이", List.of("title"))).isEmpty();
    }

    @Test
    @DisplayName("제목·저자·출판사는 띄어쓰기를 무시하고 찾는다")
    void search_ignores_spaces() {
        assertThat(search("해리포터", null)).extracting(Book::getTitle).containsExactly("해리 포터와 마법사의 돌");
        assertThat(search("어린왕자", List.of("title"))).extracting(Book::getTitle).containsExactly("어린 왕자");
        assertThat(search("어니스트헤밍웨이", List.of("author"))).extracting(Book::getTitle).containsExactly("노인과\u00a0바다");
        assertThat(search("문학동네", List.of("publisher"))).extracting(Book::getTitle).containsExactly("사막의 비행사");
    }

    @Test
    @DisplayName("줄바꿈 없는 공백(\\u00a0)이 든 제목도 띄어쓰기를 무시하고 찾는다")
    void search_ignores_non_breaking_space() {
        assertThat(search("노인과바다", null)).extracting(Book::getTitle).containsExactly("노인과\u00a0바다");
    }

    @Test
    @DisplayName("설명은 띄어쓰기를 무시하지 않는다")
    void search_does_not_ignore_spaces_in_description() {
        // "사막의 비행사"는 설명에만 "어린 왕자"가 있으므로 "어린왕자"로는 찾지 않는다
        assertThat(search("어린왕자", null)).extracting(Book::getTitle).containsExactly("어린 왕자");
        assertThat(search("어린 왕자", null)).extracting(Book::getTitle)
                .containsExactlyInAnyOrder("어린 왕자", "사막의 비행사");
    }

    @Test
    @DisplayName("검색어의 %와 _는 글자 그대로 찾는다")
    void search_escapes_like_wildcards() {
        assertThat(search("100%", null)).extracting(Book::getTitle).containsExactly("100% 리얼 영어");
        assertThat(search("1_0", null)).isEmpty();
    }

    @Test
    @DisplayName("여러 단어 검색 쿼리도 네 컬럼의 2글자 인덱스를 쓴다")
    void search_words_query_uses_bigm_indexes() {
        // 전체 건수 쿼리는 결과가 한 페이지보다 많아야 나간다.
        // 길출판·도우출판 두 권에 모두 있는 "출판"을 두 번 넣어, 단어 2개(like 8개)짜리 쿼리를 만든다
        search("출판 출판", null, 1);
        String countSql = SqlCapture.find("select count(");

        assertThat(countSql.split("like", -1)).hasSize(9);
        assertThat(explainWithoutSeqScan(countSql, "%출판%")).contains(
                "idx_books_title_compact_bigm",
                "idx_books_author_compact_bigm",
                "idx_books_publisher_compact_bigm",
                "idx_books_description_bigm");
    }

    @Test
    @DisplayName("ISBN은 하이픈을 넣거나 10자리로 쳐도 찾고, 제목만 골라도 ISBN으로 찾는다")
    void search_by_isbn() {
        assertThat(search("9788936434120", null)).extracting(Book::getTitle).containsExactly("소년이 온다");
        assertThat(search("978-89-364-3412-0", null)).extracting(Book::getTitle).containsExactly("소년이 온다");
        assertThat(search("8936434128", null)).extracting(Book::getTitle).containsExactly("소년이 온다");
        assertThat(search("9788936434120", List.of("title"))).extracting(Book::getTitle).containsExactly("소년이 온다");
        assertThat(search("9780000000002", null)).isEmpty();
    }

    @Test
    @DisplayName("ISBN 검색 쿼리는 standard_id 유니크 인덱스를 쓴다")
    void search_by_isbn_uses_unique_index() {
        // 한 페이지에 1권만 가져오고 결과도 1권이면 전체 건수 쿼리가 나간다
        search("9788936434120", null, 1);
        String countSql = SqlCapture.find("select count(");

        assertThat(explainWithoutSeqScan(countSql, "9788936434120")).contains("uq_standard_id");
    }

    @Test
    @DisplayName("앱이 보내는 검색 쿼리가 네 컬럼의 2글자 인덱스를 모두 쓴다")
    void search_query_uses_bigm_indexes() {
        // 두 권 모두 출판사에 "출판"이 있고 한 페이지에 1권만 가져오므로, 전체 건수 쿼리가 실제로 나간다
        search("출판", null, 1);
        String countSql = SqlCapture.find("select count(");

        String plan = explainWithoutSeqScan(countSql, "%출판%");

        assertThat(plan).contains(
                "idx_books_title_compact_bigm",
                "idx_books_author_compact_bigm",
                "idx_books_publisher_compact_bigm",
                "idx_books_description_bigm");
    }

    @Test
    @DisplayName("동의어: 초기값 규칙(java, 자바, 쟈바 …)으로 쟈바·JAVA를 검색해도 자바 책을 찾는다")
    void search_with_seed_synonyms() {
        assertThat(search("쟈바", null)).isEmpty();
        assertThat(searchWithSynonyms("쟈바")).extracting(Book::getTitle).containsExactly("자바의 정석");
        assertThat(searchWithSynonyms("JAVA")).extracting(Book::getTitle).containsExactly("자바의 정석");
    }

    @Test
    @DisplayName("동의어: 다른 단어와 함께 쓰면 각 단어 조건을 모두 만족해야 한다")
    void search_with_synonyms_and_other_words() {
        assertThat(searchWithSynonyms("쟈바 정석")).extracting(Book::getTitle).containsExactly("자바의 정석");
        assertThat(searchWithSynonyms("쟈바 제주")).isEmpty();
    }

    @Test
    @DisplayName("동의어: 저장한 규칙이 다음 검색부터 바로 쓰인다")
    void search_uses_saved_rule_immediately() {
        assertThat(searchWithSynonyms("젯쥬")).isEmpty();

        synonymDb.save("jeju", "젯쥬, 제주");

        assertThat(searchWithSynonyms("젯쥬")).extracting(Book::getTitle).containsExactly("제주 걷기 좋은 길");
    }

    @Test
    @DisplayName("동의어: 한쪽 규칙(a => b)은 a를 b로 바꿔 찾고 a로는 찾지 않는다 (ES와 같음)")
    void search_with_explicit_rule_replaces_word() {
        // "도우"는 원래 자바의 정석(도우출판)에 걸리지만, 규칙으로 "창비"로 바뀌어 소년이 온다(창비)만 찾는다
        assertThat(search("도우", null)).extracting(Book::getTitle).containsExactly("자바의 정석");

        synonymDb.save("dou", "도우 => 창비");

        assertThat(searchWithSynonyms("도우")).extracting(Book::getTitle).containsExactly("소년이 온다");
        assertThat(searchWithSynonyms("창비")).extracting(Book::getTitle).containsExactly("소년이 온다");
    }

    @Test
    @DisplayName("동의어: 띄어쓰기가 있는 동의어도 제목의 띄어쓰기를 무시하고 찾는다")
    void search_with_multi_word_synonym() {
        synonymDb.save("hp", "hp => 해리포터");

        assertThat(searchWithSynonyms("hp")).extracting(Book::getTitle).containsExactly("해리 포터와 마법사의 돌");

        synonymDb.save("hp", "hp => 해리 포터");

        assertThat(searchWithSynonyms("hp")).extracting(Book::getTitle).containsExactly("해리 포터와 마법사의 돌");
    }

    @Test
    @DisplayName("초성: 검색어 단어가 제목 단어의 초성 앞부분이면 찾는다 (ES titleChosung과 같은 규칙)")
    void search_by_title_chosung() {
        assertThat(search("ㅎㄹ ㅍㅌ", null)).extracting(Book::getTitle).containsExactly("해리 포터와 마법사의 돌");
        assertThat(search("ㅇㄹ ㅇㅈ", null)).extracting(Book::getTitle).containsExactly("어린 왕자");
        // 줄바꿈 없는 공백도 단어 구분이다 ("노인과\u00a0바다")
        assertThat(search("ㄴㅇㄱ ㅂㄷ", null)).extracting(Book::getTitle).containsExactly("노인과\u00a0바다");
    }

    @Test
    @DisplayName("초성: 단어 중간이나 단어를 넘어 이어지는 초성으로는 찾지 않는다 (ES와 같음)")
    void search_by_title_chosung_matches_word_start_only() {
        // "해리 포터" → ㅎㄹ ㅍㅌ: "ㄹㅍ"는 두 단어에 걸치고, "ㅌㅇ"는 "포터와"(ㅍㅌㅇ)의 중간이다
        assertThat(search("ㄹㅍ", null)).isEmpty();
        assertThat(search("ㅌㅇ", null)).isEmpty();
        // 띄어 쓴 제목은 붙인 초성으로 찾지 않는다 (ES도 같음, 두 방식 공통의 알려진 한계)
        assertThat(search("ㅎㄹㅍㅌ", null)).isEmpty();
    }

    @Test
    @DisplayName("초성: 제목을 검색 대상으로 고르지 않으면 초성으로 찾지 않는다")
    void search_by_title_chosung_only_when_title_selected() {
        assertThat(search("ㅎㄹ ㅍㅌ", List.of("title"))).extracting(Book::getTitle).containsExactly("해리 포터와 마법사의 돌");
        assertThat(search("ㅎㄹ ㅍㅌ", List.of("author"))).isEmpty();
    }

    @Test
    @DisplayName("초성: 일반 단어와 섞어 쓰면 단어마다 조건을 모두 만족해야 한다")
    void search_by_title_chosung_with_other_words() {
        assertThat(search("롤링 ㅎㄹ", null)).extracting(Book::getTitle).containsExactly("해리 포터와 마법사의 돌");
        assertThat(search("한강 ㅎㄹ", null)).isEmpty();
    }

    @Test
    @DisplayName("초성 검색은 제목 초성 2글자 인덱스를 쓸 수 있는 쿼리 모양이다")
    void search_by_title_chosung_uses_bigm_index() {
        search("ㅎㄹ", null, 1);
        String countSql = SqlCapture.find("select count(");

        String plan = explainWithoutSeqScan(countSql, "% ㅎㄹ%");

        assertThat(plan).contains("idx_books_title_chosung_bigm");
    }

    @Test
    @DisplayName("자동완성: 단어마다 제목 단어의 앞부분이면 찾는다 (두 번째 단어를 끝까지 쳐도, 순서가 바뀌어도)")
    void suggest_by_title_word_starts() {
        for (String keyword : List.of("해리", "해리 포", "해리 포터", "해리 포터와", "포터 해리", "마법사의 돌")) {
            assertThat(suggestTitles(keyword)).as(keyword).containsExactly("해리 포터와 마법사의 돌");
        }
        // 기호는 단어 구분이다 ("100% 리얼 영어" → 100 리얼 영어)
        assertThat(suggestTitles("100% 리")).containsExactly("100% 리얼 영어");
    }

    @Test
    @DisplayName("자동완성: 단어 중간으로는 찾지 않는다")
    void suggest_matches_word_start_only() {
        assertThat(suggestTitles("리 포")).isEmpty();
        assertThat(suggestTitles("터와")).isEmpty();
    }

    @Test
    @DisplayName("자동완성: 초성으로만 된 검색어는 제목 초성 단어의 앞부분으로 찾는다 (띄어 써도)")
    void suggest_by_title_chosung() {
        assertThat(suggestTitles("ㅎㄹ ㅍㅌ")).containsExactly("해리 포터와 마법사의 돌");
        assertThat(suggestTitles("ㅇㄹ")).containsExactly("어린 왕자");
        assertThat(suggestTitles("ㄹㅍ")).isEmpty();
    }

    @Test
    @DisplayName("자동완성: 저자는 이어진 단어의 앞부분으로 찾고, 저자에서만 찾은 책은 AUTHOR로 표시한다")
    void suggest_by_author() {
        assertThat(bookSearchService.getSuggestions("어니스트 헤"))
                .containsExactly(new SuggestionResponse("노인과\u00a0바다", "어니스트 헤밍웨이", "AUTHOR"));
        assertThat(suggestTitles("헤 어니스트")).isEmpty();
    }

    @Test
    @DisplayName("자동완성: 제목이 같은 책 → 제목이 검색어로 시작 → 제목에서 찾음 → 저자에서 찾음 순서이고 최대 10개다")
    void suggest_order_and_limit() {
        Category category = categoryRepository.findAll().get(0);
        bookRepository.save(book(category, "모던 자바 입문", "박작가", "자바사", "설명"));
        bookRepository.save(book(category, "여행 수첩", "자바라", "수첩사", "설명"));
        bookRepository.save(book(category, "자바", "이작가", "기본사", "설명"));

        assertThat(bookSearchService.getSuggestions("자바"))
                .extracting(SuggestionResponse::title, SuggestionResponse::type)
                .containsExactly(
                        tuple("자바", "TITLE"),
                        tuple("자바의 정석", "TITLE"),
                        tuple("모던 자바 입문", "TITLE"),
                        tuple("여행 수첩", "AUTHOR"));

        for (int i = 1; i <= 12; i++) {
            bookRepository.save(book(category, "테스트 책 " + i, "작가", "출판사", "설명"));
        }
        assertThat(bookSearchService.getSuggestions("테스트")).hasSize(10);
    }

    @Test
    @DisplayName("자동완성은 제목·저자 단어 2글자 인덱스와 제목 초성 인덱스를 쓸 수 있는 쿼리 모양이다")
    void suggest_uses_bigm_indexes() {
        bookSearchService.getSuggestions("해리 포");
        String plan = explainWithoutSeqScan(SqlCapture.find("select"), "% 해리%");
        assertThat(plan).contains("idx_books_title_words_bigm", "idx_books_author_words_bigm");

        SqlCapture.clear();
        bookSearchService.getSuggestions("ㅎㄹ");
        assertThat(explainWithoutSeqScan(SqlCapture.find("select"), "% ㅎㄹ%")).contains("idx_books_title_chosung_bigm");
    }

    @Test
    @DisplayName("오타 교정: 결과가 적으면 제목 단어 목록에서 자모가 비슷한 단어로 교정어를 만들고 실패어 기록에도 남긴다")
    void typo_correction_with_title_words() {
        titleWords.refresh();

        BookSearchListResponse response = searchResponse("어린 왕쟈");

        assertThat(response.totalCount()).isZero();
        assertThat(response.correctedKeyword()).isEqualTo("어린 왕자");
        assertThat(searchResponse("마범사의 돌").correctedKeyword()).isEqualTo("마법사의 돌");
        assertThat(lowQualityKeywords.findAll())
                .anySatisfy(row -> {
                    assertThat(row.getSearchKeyword()).isEqualTo("어린 왕쟈");
                    assertThat(row.getSuggestedKeyword()).isEqualTo("어린 왕자");
                });
    }

    @Test
    @DisplayName("오타 교정: 맞게 쓴 검색어는 결과가 적어도 교정어가 없다")
    void typo_correction_keeps_known_words() {
        titleWords.refresh();

        BookSearchListResponse response = searchResponse("어린 왕자");

        // 제목(어린 왕자) + 설명(사막의 비행사) 2권
        assertThat(response.totalCount()).isEqualTo(2);
        assertThat(response.correctedKeyword()).isNull();
    }

    @Test
    @DisplayName("오타 교정: 결과가 3건 이상이면 교정어를 만들지 않는다")
    void typo_correction_only_when_few_results() {
        Category category = categoryRepository.findAll().get(0);
        bookRepository.save(book(category, "마음 수업", "정작가", "마음사", "하루 한 장"));
        titleWords.refresh();
        // "모음"은 설명에만 있다(2권). 제목 단어 "마음"과 자모 하나 차이
        assertThat(searchResponse("모음").correctedKeyword()).isEqualTo("마음");

        bookRepository.save(book(category, "명언집", "한작가", "명언사", "짧은 명언 모음"));

        BookSearchListResponse response = searchResponse("모음");
        assertThat(response.totalCount()).isEqualTo(3);
        assertThat(response.correctedKeyword()).isNull();
    }

    @Test
    @DisplayName("오타 교정: 단어 목록은 새로 고쳐야 새 책의 제목 단어가 들어간다")
    void typo_correction_uses_refreshed_words() {
        titleWords.refresh();
        assertThat(titleWords.contains("마법사의")).isTrue();
        assertThat(titleWords.contains("데미안")).isFalse();

        bookRepository.save(book(categoryRepository.findAll().get(0), "데미안", "헤르만 헤세", "민음사", "성장 소설"));
        assertThat(titleWords.contains("데미안")).isFalse();

        titleWords.refresh();
        assertThat(titleWords.contains("데미안")).isTrue();
    }

    @Test
    @DisplayName("오타 교정: SQL search_jamo와 자바 JamoUtil의 자모 풀기 결과가 같다")
    void search_jamo_matches_java() {
        for (String text : List.of("여행", "닭", "Java2", "해리포터", "ㅎㄹ", "쀍", "100%")) {
            assertThat(jdbcTemplate.queryForObject("select search_jamo(?)", String.class, text))
                    .as(text).isEqualTo(JamoUtil.decompose(text));
        }
    }

    @Test
    @DisplayName("오타 교정 후보 찾기는 자모 2글자 인덱스를 쓸 수 있는 쿼리 모양이다")
    void typo_candidates_use_bigm_index() {
        String plan = explainWithoutSeqScan(SearchTitleWordRepository.SIMILAR_SQL, JamoUtil.decompose("왕쟈"));

        assertThat(plan).contains("idx_search_title_word_jamo_bigm");
    }

    private BookSearchListResponse searchResponse(String keyword) {
        return bookSearchService.search(new BookSearchRequest(
                keyword, null, null, null, null, null, null, 0, 15, null));
    }

    private List<String> suggestTitles(String keyword) {
        return bookSearchService.getSuggestions(keyword).stream().map(SuggestionResponse::title).toList();
    }

    private List<Book> search(String keyword, List<String> conditions) {
        return search(keyword, conditions, 15);
    }

    private List<Book> search(String keyword, List<String> conditions, int size) {
        return search(keyword, conditions, size, SynonymDictionary.empty());
    }

    // 앱 시작 때 synonyms.txt로 채운 규칙과 테스트에서 저장한 규칙을 DB에서 읽어 검색한다 (BookSearchDbImpl과 같은 흐름)
    private List<Book> searchWithSynonyms(String keyword) {
        return search(keyword, null, 15, synonymDb.dictionary());
    }

    private List<Book> search(String keyword, List<String> conditions, int size, SynonymDictionary synonyms) {
        BookSearchRequest request = new BookSearchRequest(
                keyword, null, null, conditions, null, null, null, 0, size, null);
        return bookRepository.searchBooks(request, PageRequest.of(0, size), synonyms).getContent();
    }

    // 데이터가 적으면 PostgreSQL이 표 전체 읽기를 고르므로, 그것을 끈 상태에서 인덱스를 쓸 수 있는 쿼리인지 본다
    private String explainWithoutSeqScan(String sql, String likeValue) {
        return jdbcTemplate.execute((ConnectionCallback<String>) con -> {
            try (Statement off = con.createStatement()) {
                off.execute("set enable_seqscan = off");
            }
            try (PreparedStatement ps = con.prepareStatement("explain " + sql)) {
                for (int i = 1; i <= ps.getParameterMetaData().getParameterCount(); i++) {
                    int type = ps.getParameterMetaData().getParameterType(i);
                    // 문자열 자리에는 like 값을, 숫자 자리(limit 등)에는 작은 수를 넣는다
                    if (type == Types.INTEGER || type == Types.BIGINT) ps.setInt(i, 10);
                    else ps.setString(i, likeValue);
                }
                StringBuilder plan = new StringBuilder();
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        plan.append(rs.getString(1)).append('\n');
                    }
                }
                return plan.toString();
            } finally {
                try (Statement on = con.createStatement()) {
                    on.execute("reset enable_seqscan");
                }
            }
        });
    }

    private Book book(Category category, String title, String author, String publisher, String description) {
        return new Book(category, title, "979" + Math.abs(title.hashCode()), author, publisher,
                "2026-01-01", description, 20000, "DOMESTIC", null, null, null);
    }

    /** Hibernate가 실제로 보내는 SQL을 모은다. */
    public static class SqlCapture implements StatementInspector {

        private static final List<String> SQLS = new ArrayList<>();

        @Override
        public String inspect(String sql) {
            synchronized (SQLS) {
                SQLS.add(sql);
            }
            return sql;
        }

        static void clear() {
            synchronized (SQLS) {
                SQLS.clear();
            }
        }

        static String find(String prefix) {
            synchronized (SQLS) {
                return SQLS.stream()
                        .filter(sql -> sql.toLowerCase().startsWith(prefix))
                        .reduce((first, second) -> second)
                        .orElseThrow(() -> new AssertionError("SQL을 찾지 못함: " + prefix + " / " + SQLS));
            }
        }
    }
}
