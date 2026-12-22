package com.boogle.boogle.book.infra;

import com.boogle.boogle.book.api.dto.BookSearchRequest;
import com.boogle.boogle.book.domain.Book;
import com.boogle.boogle.book.domain.IsbnKeyword;
import com.boogle.boogle.book.domain.ProductType;
import com.boogle.boogle.search.domain.SynonymDictionary;
import com.querydsl.core.types.dsl.BooleanExpression;
import com.querydsl.core.types.dsl.CaseBuilder;
import com.querydsl.core.types.dsl.Expressions;
import com.querydsl.core.types.dsl.StringExpression;
import com.querydsl.core.types.dsl.StringPath;
import com.querydsl.jpa.impl.JPAQuery;
import com.querydsl.jpa.impl.JPAQueryFactory;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.support.PageableExecutionUtils;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Function;
import java.util.regex.Pattern;

import com.querydsl.core.types.OrderSpecifier;

import static com.boogle.boogle.book.domain.QBook.book;
import static com.boogle.boogle.book.domain.QCategory.category;


@RequiredArgsConstructor
public class BookRepositoryImpl implements BookRepositoryCustom { // DB전용 구현체

    private final JPAQueryFactory  queryFactory;

    // like 이스케이프 문자. QueryDSL containsIgnoreCase와 같은 문자를 쓴다
    private static final char LIKE_ESCAPE = '!';

    // search_compact가 지우는 문자 (db/search/01-book-indexes.sql: 공백, 줄바꿈 없는 공백, 전각 공백, 탭, 줄바꿈)
    private static final Pattern COMPACT_BLANKS = Pattern.compile("[ \u00a0\u3000\t\n\r]");

    // 초성으로만 된 검색어 단어 (호환 자모 ㄱ~ㅎ, 예: "ㅎㄹ", "ㅍㅇㅆ")
    private static final Pattern CHOSUNG_WORD = Pattern.compile("^[\u3131-\u314e]+$");

    // search_words SQL 함수가 단어를 나누는 기준: 글자·숫자가 아닌 것
    private static final Pattern NON_WORD = Pattern.compile("[^\\p{L}\\p{N}]+");

    @Override
    public Page<Book> searchBooks(BookSearchRequest request, Pageable pageable, SynonymDictionary synonyms) {

        // 실제 데이터 조회 쿼리 (N+1 방지를 위해 Category fetchJoin)
        List<Book> content = queryFactory
                .selectFrom(book)
                .leftJoin(book.category, category).fetchJoin()
                .where(
                        keywordCondition(request.keyword(), request.searchConditions(), synonyms),
                        priceCondition(request.priceRange()),
                        dateCondition(request.dateRange()),
                        categoryCondition(request.categoryDepth2()),
                        productTypeCondition(request.productType())
                )
                .orderBy(sortCondition(request.sort()))
                .offset(pageable.getOffset())
                .limit(pageable.getPageSize())
                .fetch();

        // 카운트 쿼리 (페이징 처리를 위해 필요)
        JPAQuery<Long> countQuery = queryFactory
                .select(book.count())
                .from(book)
                // 카운트 쿼리에서는 데이터 패치가 불필요하므로 fetchJoin()을 쓰지 않습니다.
                .leftJoin(book.category, category)
                .where(
                        keywordCondition(request.keyword(), request.searchConditions(), synonyms),
                        priceCondition(request.priceRange()),
                        dateCondition(request.dateRange()),
                        categoryCondition(request.categoryDepth2()),
                        productTypeCondition(request.productType())
                );

        return PageableExecutionUtils.getPage(content, pageable, countQuery::fetchOne);
    }

    // 자동완성 후보
    // - 초성으로만 된 검색어("ㅎㄹ ㅍㅌ"): 단어마다 제목 초성 단어의 앞부분 (검색의 초성 규칙과 같음)
    // - 그 밖: 단어마다 제목 단어의 앞부분이거나(순서 무관), 저자에서 이어진 단어의 앞부분("히가시노 게")
    //   예) "해리 포터" → 해리 포터와 마법사의 돌
    // - 순서: 제목이 검색어와 같음 → 제목이 검색어로 시작 → 제목에서 찾음 → 저자에서 찾음 → 짧은 제목
    // - 비교 식 모양은 db/search/03-title-chosung.sql, 04-suggest-words.sql의 인덱스와 맞춰야 인덱스를 쓴다
    @Override
    public List<Book> findSuggestionCandidates(String keyword, int limit) {
        if (!StringUtils.hasText(keyword)) return List.of();
        String lowered = keyword.trim().toLowerCase(Locale.ROOT);

        BooleanExpression where;
        List<OrderSpecifier<?>> orders = new ArrayList<>();
        orders.add(firstWhen(compactTitle().eq(compact(lowered))));

        String[] chosungWords = lowered.split("\\s+");
        if (Arrays.stream(chosungWords).allMatch(word -> CHOSUNG_WORD.matcher(word).matches())) {
            where = allOf(Arrays.asList(chosungWords), this::titleChosungStartsWith);
            orders.add(firstWhen(titleChosung().like(" " + escapeLike(String.join(" ", chosungWords)) + "%", LIKE_ESCAPE)));
        } else {
            List<String> words = Arrays.stream(NON_WORD.split(lowered)).filter(word -> !word.isEmpty()).toList();
            if (words.isEmpty()) return List.of();
            String phrase = escapeLike(String.join(" ", words));
            BooleanExpression titleMatch = allOf(words, word -> words(book.title).like("% " + escapeLike(word) + "%", LIKE_ESCAPE));
            BooleanExpression authorMatch = words(book.author).like("% " + phrase + "%", LIKE_ESCAPE);
            where = titleMatch.or(authorMatch);
            orders.add(firstWhen(words(book.title).like(" " + phrase + "%", LIKE_ESCAPE)));
            orders.add(firstWhen(titleMatch));
        }
        orders.add(book.title.length().asc());
        orders.add(book.id.asc());

        return queryFactory
                .selectFrom(book)
                .where(where)
                .orderBy(orders.toArray(OrderSpecifier[]::new))
                .limit(limit)
                .fetch();
    }

    // 조건을 만족하는 책을 앞에 둔다
    private static OrderSpecifier<Integer> firstWhen(BooleanExpression condition) {
        return new CaseBuilder().when(condition).then(0).otherwise(1).asc();
    }

    private static BooleanExpression allOf(List<String> words, Function<String, BooleanExpression> condition) {
        return words.stream().map(condition).reduce(BooleanExpression::and).orElseThrow();
    }

    private StringExpression words(StringPath field) {
        return Expressions.stringTemplate("function('search_words' as String, {0})", field);
    }

    private StringExpression compactTitle() {
        return Expressions.stringTemplate("function('search_compact' as String, {0})", book.title);
    }

    private StringExpression titleChosung() {
        return Expressions.stringTemplate("function('search_chosung' as String, {0})", book.title);
    }

    // 1. 키워드 조건
    // - 체크박스를 고르지 않으면 Elasticsearch와 같이 제목·저자·출판사·설명을 검색한다
    // - 검색어를 띄어쓰기로 나눠, 각 단어가 검색 대상 컬럼 중 어디에든 있으면 일치한다
    //   예) "한강 소년이 온다" → 한강(저자) + 소년이·온다(제목)
    // - 제목·저자·출판사는 띄어쓰기를 무시하고 비교한다 ("해리포터" → "해리 포터와 마법사의 돌")
    // - 비교 식 모양은 db/search/01-book-indexes.sql의 2글자 인덱스와 맞춰야 인덱스를 쓴다
    // - 검색어가 ISBN이면 ISBN으로만 찾는다 (standard_id 유니크 인덱스 사용)
    // - 단어에 동의어 규칙이 있으면 그 단어들 중 하나라도 있으면 일치한다 ("쟈바" → 쟈바·자바·java …)
    // - 초성으로만 된 단어는 제목 초성 단어의 앞부분과도 비교한다 ("ㅎㄹ ㅍㅌ" → 해리 포터와 마법사의 돌)
    private BooleanExpression keywordCondition(String keyword, List<String> conditions, SynonymDictionary synonyms) {

        if (!StringUtils.hasText(keyword)) return null;
        Optional<String> isbn = IsbnKeyword.parse(keyword);
        if (isbn.isPresent()) return book.standardId.eq(isbn.get());

        List<StringPath> fields = searchFields(conditions);

        BooleanExpression result = null;
        for (String word : keyword.trim().split("\\s+")) {
            BooleanExpression wordMatch = null;
            for (String term : synonyms.expand(word)) {
                for (StringPath field : fields) {
                    BooleanExpression exp = contains(field, term);
                    wordMatch = (wordMatch == null) ? exp : wordMatch.or(exp);
                }
            }
            if (fields.contains(book.title) && CHOSUNG_WORD.matcher(word).matches()) {
                wordMatch = wordMatch.or(titleChosungStartsWith(word));
            }
            result = (result == null) ? wordMatch : result.and(wordMatch);
        }
        return result;
    }

    // 컬럼에 검색어 단어가 들어 있는지 (동의어 규칙의 단어에는 공백이 있을 수 있다. 예: "해리 포터")
    // - 제목·저자·출판사: search_compact(컬럼) like '%단어%' (소문자로 바꾸고 공백을 지운 값과 비교하므로 단어의 공백도 지운다)
    // - 설명: lower(description) like '%단어%' (글이 길어 공백을 지우면 엉뚱한 책이 많이 걸리므로 그대로 비교)
    private BooleanExpression contains(StringPath field, String word) {
        if (field == book.description) {
            return field.containsIgnoreCase(word);
        }
        String pattern = "%" + escapeLike(compact(word)) + "%";
        return Expressions.stringTemplate("function('search_compact' as String, {0})", field)
                .like(pattern, LIKE_ESCAPE);
    }

    // 제목의 초성 단어 중 하나가 이 초성으로 시작하는지 (Elasticsearch titleChosung 필드와 같은 규칙)
    // - search_chosung(title)은 " ㅎㄹ ㅍㅌㅇ ㅁㅂㅅㅇ ㄷ"처럼 단어마다 앞에 공백이 있어, "% ㅎㄹ%"가 단어 앞부분 비교가 된다
    // - 비교 식 모양은 db/search/03-title-chosung.sql의 인덱스와 맞춰야 인덱스를 쓴다
    private BooleanExpression titleChosungStartsWith(String chosung) {
        return titleChosung().like("% " + escapeLike(chosung) + "%", LIKE_ESCAPE);
    }

    // search_compact SQL 함수와 같은 일: 소문자로 바꾸고 공백·특수 빈칸을 지운다
    private static String compact(String value) {
        return COMPACT_BLANKS.matcher(value.toLowerCase(Locale.ROOT)).replaceAll("");
    }

    // like 특수문자(%, _)와 이스케이프 문자를 글자 그대로 찾도록 바꾼다
    private static String escapeLike(String value) {
        return value.replace("!", "!!").replace("%", "!%").replace("_", "!_");
    }

    // 검색 대상 컬럼: 체크박스가 없으면 전체, 있으면 고른 것만 (알 수 없는 값만 왔으면 제목)
    private List<StringPath> searchFields(List<String> conditions) {
        if (conditions == null || conditions.isEmpty()) {
            return List.of(book.title, book.author, book.publisher, book.description);
        }
        List<StringPath> fields = new ArrayList<>();
        if (conditions.contains("title")) fields.add(book.title);
        if (conditions.contains("author")) fields.add(book.author);
        if (conditions.contains("publisher")) fields.add(book.publisher);
        return fields.isEmpty() ? List.of(book.title) : fields;
    }

    // 2. 가격 필터 (예: "10000-30000" 또는 "~10000")
    private BooleanExpression priceCondition(String priceRange) {
        if (!StringUtils.hasText(priceRange)) return null;
        try {
            String[] prices = priceRange.split("-");
            int min = Integer.parseInt(prices[0]);
            int max = (prices.length > 1 && !prices[1].equals("0")) ? Integer.parseInt(prices[1]) : Integer.MAX_VALUE;
            return book.price.between(min, max);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    // 3. 출간일 필터 (LocalDate 타입에 맞게 파싱)
    private BooleanExpression dateCondition(String dateRange) {
        if (!StringUtils.hasText(dateRange)) return null;
        try {
            // 프론트에서 "YYYY-MM-DD" 형태로 온다고 가정
            LocalDate fromDate = LocalDate.parse(dateRange);
            return book.publishedDate.goe(fromDate);
        } catch (Exception e) {
            return null;
        }
    }

    // 4. 카테고리 필터 (Category 엔티티 조인)
    private BooleanExpression categoryCondition(String categoryDepth2) {
        return StringUtils.hasText(categoryDepth2) ? category.categoryDepth2.eq(categoryDepth2) : null;
    }

    // 5. 상품 종류 필터 (Enum 타입 안전 변환)
    private BooleanExpression productTypeCondition(String productType) {
        if (!StringUtils.hasText(productType)) return null;
        try {
            return book.productType.eq(ProductType.valueOf(productType.toUpperCase()));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    // 6. 정렬 조건
    private OrderSpecifier<?>[] sortCondition(String sort) {
        if (!StringUtils.hasText(sort)) return new OrderSpecifier[]{book.id.desc()};

        switch (sort) {
            case "title":
                return new OrderSpecifier[]{book.title.asc()};
            case "price_asc":
                return new OrderSpecifier[]{book.price.asc()};
            case "latest":
                return new OrderSpecifier[]{book.publishedDate.desc()};
            case "accuracy":
            default:
                // DB는 ES처럼 유사도(Score)가 없으므로 최신 등록순으로 타협
                return new OrderSpecifier[]{book.id.desc()};
        }
    }
}
