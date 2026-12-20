package com.wisdom.wbs.dto;

import java.util.List;

public record ChatSummaryResponse(
        String overview,
        List<SummaryItem> decisions,
        List<SummaryItem> actionItems,
        List<SummaryItem> openIssues,
        int messageCount
) {
    public record SummaryItem(String text, List<SourceRef> sources) {}
    public record SourceRef(String id, String sender, String timestamp) {}
}
