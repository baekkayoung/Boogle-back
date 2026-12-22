package com.boogle.boogle.search.infra;

import com.boogle.boogle.search.domain.SearchSynonym;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SearchSynonymRepository extends JpaRepository<SearchSynonym, String> {
}
