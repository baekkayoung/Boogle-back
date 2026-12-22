package com.boogle.boogle.book.infra;

import com.boogle.boogle.book.api.dto.BookSearchRequest;
import com.boogle.boogle.book.domain.Book;
import com.boogle.boogle.book.domain.IsbnKeyword;
import com.boogle.boogle.book.domain.ProductType;
import com.querydsl.core.types.dsl.BooleanExpression;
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
import java.util.List;
import java.util.Optional;

import com.querydsl.core.types.OrderSpecifier;

import static com.boogle.boogle.book.domain.QBook.book;
import static com.boogle.boogle.book.domain.QCategory.category;


@RequiredArgsConstructor
public class BookRepositoryImpl implements BookRepositoryCustom { // DB전용 구현체

    private final JPAQueryFactory  queryFactory;

    @Override
    public Page<Book> searchBooks(BookSearchRequest request, Pageable pageable) {

        // 실제 데이터 조회 쿼리 (N+1 방지를 위해 Category fetchJoin)
        List<Book> content = queryFactory
                .selectFrom(book)
                .leftJoin(book.category, category).fetchJoin()
                .where(
                        keywordCondition(request.keyword(), request.searchConditions()),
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
                        keywordCondition(request.keyword(), request.searchConditions()),
                        priceCondition(request.priceRange()),
                        dateCondition(request.dateRange()),
                        categoryCondition(request.categoryDepth2()),
                        productTypeCondition(request.productType())
                );

        return PageableExecutionUtils.getPage(content, pageable, countQuery::fetchOne);
    }

    // 1. 키워드 조건
    // - 체크박스를 고르지 않으면 Elasticsearch와 같이 제목·저자·출판사·설명을 검색한다
    // - 검색어를 띄어쓰기로 나눠, 각 단어가 검색 대상 컬럼 중 어디에든 있으면 일치한다
    //   예) "한강 소년이 온다" → 한강(저자) + 소년이·온다(제목)
    // - lower(컬럼) like 모양은 db/search/01-book-indexes.sql의 2글자 인덱스와 맞춰야 인덱스를 쓴다
    // - 검색어가 ISBN이면 ISBN으로만 찾는다 (standard_id 유니크 인덱스 사용)
    private BooleanExpression keywordCondition(String keyword, List<String> conditions) {

        if (!StringUtils.hasText(keyword)) return null;
        Optional<String> isbn = IsbnKeyword.parse(keyword);
        if (isbn.isPresent()) return book.standardId.eq(isbn.get());

        List<StringPath> fields = searchFields(conditions);

        BooleanExpression result = null;
        for (String word : keyword.trim().split("\\s+")) {
            BooleanExpression wordMatch = null;
            for (StringPath field : fields) {
                BooleanExpression exp = field.containsIgnoreCase(word);
                wordMatch = (wordMatch == null) ? exp : wordMatch.or(exp);
            }
            result = (result == null) ? wordMatch : result.and(wordMatch);
        }
        return result;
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
