package com.boogle.boogle.book.domain;

import java.util.Optional;

/**
 * 검색어가 ISBN인지 판단해 13자리 ISBN으로 바꾼다. (Elasticsearch·DB 검색이 같이 쓴다)
 * - 하이픈과 공백은 지운다. 예) "978-89-364-3412-0" → "9788936434120"
 * - 숫자 13자리는 그대로 쓴다. 책 ISBN(978/979)과 잡지·음반 바코드 모두 알라딘 isbn13 값과 같은 모양이다
 * - 10자리 ISBN(마지막 글자는 숫자 또는 X)은 검증 숫자가 맞을 때만 978을 붙인 13자리로 바꾼다
 * - 그 밖의 검색어는 ISBN이 아니므로 일반 검색을 한다
 */
public final class IsbnKeyword {

    private IsbnKeyword() {
    }

    public static Optional<String> parse(String keyword) {
        if (keyword == null) return Optional.empty();
        String value = keyword.replaceAll("[\\s-]", "").toUpperCase();

        if (value.matches("\\d{13}")) return Optional.of(value);
        if (value.matches("\\d{9}[\\dX]") && isValidIsbn10(value)) return Optional.of(toIsbn13(value));
        return Optional.empty();
    }

    // 10자리 ISBN 검증: 각 자리에 10~1을 곱한 합이 11로 나누어떨어져야 한다 (X는 10)
    private static boolean isValidIsbn10(String isbn10) {
        int sum = 0;
        for (int i = 0; i < 10; i++) {
            char c = isbn10.charAt(i);
            int digit = (c == 'X') ? 10 : c - '0';
            sum += digit * (10 - i);
        }
        return sum % 11 == 0;
    }

    // 978 + 앞 9자리 뒤에 13자리 검증 숫자를 붙인다 (자리마다 1, 3을 번갈아 곱한다)
    private static String toIsbn13(String isbn10) {
        String body = "978" + isbn10.substring(0, 9);
        int sum = 0;
        for (int i = 0; i < 12; i++) {
            sum += (body.charAt(i) - '0') * (i % 2 == 0 ? 1 : 3);
        }
        return body + (10 - sum % 10) % 10;
    }
}
