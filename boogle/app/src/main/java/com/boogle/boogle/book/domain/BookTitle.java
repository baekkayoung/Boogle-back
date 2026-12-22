package com.boogle.boogle.book.domain;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;

/**
 * 알라딘 상품명을 본제목과 부제로 나눈다.
 * - 알라딘 API의 title은 "상품명"이고, 상품 페이지는 본제목과 부제를 따로 보여 주며 상품명은 둘을 " - "로 이은 모양이다
 * - 본제목에 " - "가 들어가는 경우가 있어("○○ 세트 - 전2권 - 부제") 마지막 " - "에서 나눈다
 * - 따옴표·괄호 안의 " - "는 부제 안의 글이므로 건너뛴다 ("- 『불안 세대 - 디지털 세계는 …』원서")
 * - 실제 도서를 알라딘 상품 페이지의 본제목·부제와 비교해 정한 규칙이다 (" - "가 2개 이상인 18권 중 17권 일치)
 */
public record BookTitle(String main, String subtitle) {

    private static final String SEPARATOR = " - ";

    // 여는 괄호·따옴표 → 닫는 것
    private static final Map<Character, Character> BRACKETS = Map.of(
            '『', '』', '「', '」', '《', '》', '〈', '〉', '“', '”', '‘', '’');

    public static BookTitle split(String title) {
        if (title == null) return new BookTitle(null, null);

        Deque<Character> closers = new ArrayDeque<>();
        int cut = -1;
        for (int i = 0; i < title.length(); i++) {
            char c = title.charAt(i);
            if (!closers.isEmpty() && c == closers.peek()) {
                closers.pop();
                continue;
            }
            if (BRACKETS.containsKey(c)) {
                closers.push(BRACKETS.get(c));
                continue;
            }
            // ' "는 여닫는 모양이 같으므로, 공백 뒤에서 시작하고 뒤에 짝이 있을 때만 따옴표로 본다 (Philosopher's 같은 아포스트로피 제외)
            if ((c == '\'' || c == '"') && (i == 0 || isSpace(title.charAt(i - 1))) && title.indexOf(c, i + 1) > 0) {
                closers.push(c);
                continue;
            }
            if (closers.isEmpty() && title.startsWith(SEPARATOR, i)) {
                cut = i;
            }
        }

        if (cut < 0) return new BookTitle(title.trim(), null);
        return new BookTitle(title.substring(0, cut).trim(), title.substring(cut + SEPARATOR.length()).trim());
    }

    private static boolean isSpace(char c) {
        return Character.isWhitespace(c) || Character.isSpaceChar(c);
    }
}
