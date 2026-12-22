package com.boogle.boogle.search.domain;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * 동의어 규칙 형식 (Elasticsearch·DB 동의어가 같이 쓴다)
 * - "a, b, c": 셋 중 무엇으로 검색해도 셋 다 찾는다
 * - "a, b => c": a나 b로 검색하면 c로 바꿔서 찾는다
 */
public final class SynonymRuleFormat {

    private static final Pattern RULE_ID = Pattern.compile("^[a-z0-9_-]{1,50}$");

    private SynonymRuleFormat() {
    }

    public record Rule(String id, String synonyms) {
    }

    public static void validateRuleId(String ruleId) {
        if (ruleId == null || !RULE_ID.matcher(ruleId).matches()) {
            throw new IllegalArgumentException("규칙 ID는 영문 소문자·숫자·-·_ 1~50자여야 합니다: " + ruleId);
        }
    }

    // ES는 "a =>" 같은 의미 없는 규칙도 받아들이므로 직접 확인한다
    // - "a, b, c": 쉼표로 나눈 단어가 2개 이상
    // - "a, b => c": 화살표 양쪽에 단어가 있어야 함
    public static void validateSynonyms(String synonyms) {
        if (synonyms == null || synonyms.isBlank()) {
            throw new IllegalArgumentException("동의어를 입력해 주세요.");
        }
        String[] sides = synonyms.split("=>", -1);
        boolean valid = sides.length == 1
                ? terms(sides[0]).size() >= 2
                : sides.length == 2 && !terms(sides[0]).isEmpty() && !terms(sides[1]).isEmpty();
        if (!valid) {
            throw new IllegalArgumentException("동의어는 \"a, b\" 또는 \"a => b\" 형식으로 입력해 주세요: " + synonyms);
        }
    }

    // 초기값 파일: 한 줄이 규칙 하나, # 줄은 주석. 규칙 ID는 첫 단어(예: "java, 자바, 쟈바" → java)
    public static List<Rule> parseSeed(String text) {
        List<Rule> rules = new ArrayList<>();
        for (String line : text.split("\\R")) {
            String synonyms = line.strip();
            if (synonyms.isEmpty() || synonyms.startsWith("#")) continue;
            String ruleId = synonyms.split("[,=]")[0].strip().toLowerCase(Locale.ROOT);
            validateRuleId(ruleId);
            validateSynonyms(synonyms);
            rules.add(new Rule(ruleId, synonyms));
        }
        return rules;
    }

    // 쉼표로 나눈 단어들 (앞뒤 공백 제거, 빈 단어 제외)
    static List<String> terms(String side) {
        return Arrays.stream(side.split(",")).map(String::strip).filter(s -> !s.isEmpty()).toList();
    }
}
