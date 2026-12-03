package com.cantte.cetus.api.batches;

import com.cantte.cetus.domain.model.DocumentStatus;
import com.cantte.cetus.persistence.entity.DocumentEntity;
import java.util.List;
import java.util.UUID;

/** A batch's documents by position, a page at a time. */
final class BatchDocuments {

    static final int PAGE_MAX = 100;

    private BatchDocuments() {}

    /** {@code nextAfter} is the last position of the page when more documents follow it. */
    record Page(List<DocumentEntity> documents, Integer nextAfter) {}

    static Page page(UUID batchId, DocumentStatus status, Integer after, int limit) {
        int size = Math.clamp(limit, 1, PAGE_MAX);
        String query = "batchId = ?1 and batchPosition > ?2" + (status == null ? "" : " and status = ?3")
                + " order by batchPosition";
        int from = after == null ? -1 : after;
        List<DocumentEntity> rows = (status == null
                        ? DocumentEntity.<DocumentEntity>find(query, batchId, from)
                        : DocumentEntity.<DocumentEntity>find(query, batchId, from, status))
                .page(0, size + 1)
                .list();
        List<DocumentEntity> page = rows.subList(0, Math.min(size, rows.size()));
        return new Page(page, rows.size() > size ? page.getLast().batchPosition : null);
    }
}
