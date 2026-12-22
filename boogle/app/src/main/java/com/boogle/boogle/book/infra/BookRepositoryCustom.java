package com.boogle.boogle.book.infra;

import com.boogle.boogle.book.api.dto.BookSearchRequest;
import com.boogle.boogle.book.domain.Book;
import com.boogle.boogle.search.domain.SynonymDictionary;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.List;

public interface BookRepositoryCustom {

    // synonyms: 검색어 단어를 같이 찾을 단어들로 넓히는 동의어 사전 (동의어를 쓰지 않으면 SynonymDictionary.empty())
    Page<Book> searchBooks(BookSearchRequest request, Pageable pageable, SynonymDictionary synonyms);

    // 자동완성 후보: 제목·저자 단어의 앞부분으로 찾아, 보여 줄 순서대로 최대 limit권
    List<Book> findSuggestionCandidates(String keyword, int limit);
}
