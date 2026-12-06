package com.grabpic.backend.service;

import com.grabpic.backend.dto.response.SearchResultDto;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

public interface SearchService {

    record SearchPageResult(
            List<SearchResultDto> results,
            long totalCount,
            boolean hasMore,
            int page,
            int size
    ) {
    }

    List<SearchResultDto> searchByFace(String publicToken, MultipartFile selfieFile);

    SearchPageResult searchByFacePaginated(String publicToken, MultipartFile selfieFile, Integer page, Integer size);
}
