package com.grabpic.backend.controller;

import com.grabpic.backend.dto.response.SearchResultDto;
import com.grabpic.backend.service.SearchService;
import com.grabpic.backend.service.SearchService.SearchPageResult;
import com.grabpic.backend.util.FileValidationUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@RestController
@RequestMapping("/api/public/event/{publicToken}/search")
@RequiredArgsConstructor
@Slf4j
public class PublicSearchController {

    private final SearchService searchService;

    @PostMapping
    public ResponseEntity<List<SearchResultDto>> searchByFace(
            @PathVariable String publicToken,
            @RequestParam("selfie") MultipartFile selfieFile,
            @RequestParam(value = "page", required = false) Integer page,
            @RequestParam(value = "size", required = false) Integer size) {

        if (selfieFile.isEmpty()) {
            return ResponseEntity.badRequest().build();
        }

        if (!FileValidationUtil.isValidImageFile(selfieFile)) {
            return ResponseEntity.badRequest().build();
        }

        SearchPageResult result = searchService.searchByFacePaginated(publicToken, selfieFile, page, size);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore().mustRevalidate())
                .header("X-Total-Count", String.valueOf(result.totalCount()))
                .header("X-Has-More", String.valueOf(result.hasMore()))
                .header("X-Page", String.valueOf(result.page()))
                .header("X-Page-Size", String.valueOf(result.size()))
                .body(result.results());
    }
}
