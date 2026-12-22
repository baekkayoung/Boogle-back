package com.boogle.boogle.search.domain;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

// Elasticsearch 오타 교정(term suggester) 결과로 교정어를 만든다
// - title.spell은 제목을 자모로 풀어(NFD) 색인하므로, 제안과 원래 단어 모두 자모로 온다. 음절로 다시 붙인다(NFC)
// - 단어마다 긴 단어용 제안(자모 5개 이상, 2개 틀림까지) → 없으면 짧은 제안(1개 틀림까지) → 없으면 원래 단어
// - 바뀐 단어가 없거나 결과가 검색어와 같으면 교정어가 없다
public final class SpellCorrection {

    private SpellCorrection() {
    }

    // 검색어 단어 하나에 대한 제안 (없으면 null)
    public record Word(String text, String shortFix, String longFix) {
    }

    public static Optional<String> correct(String keyword, List<Word> words) {
        List<String> result = new ArrayList<>();
        boolean changed = false;
        for (Word word : words) {
            String fix = word.longFix() != null ? word.longFix() : word.shortFix();
            result.add(toSyllables(fix != null ? fix : word.text()));
            changed |= fix != null;
        }
        String corrected = String.join(" ", result);
        return changed && !corrected.equals(keyword) ? Optional.of(corrected) : Optional.empty();
    }

    // 자모로 풀린 글을 음절로 붙인다 (유니코드 NFC)
    static String toSyllables(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFC);
    }
}
