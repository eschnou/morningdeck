package be.transcode.morningdeck.server.mcp.news;

import be.transcode.morningdeck.server.core.exception.BadRequestException;
import be.transcode.morningdeck.server.core.exception.ResourceNotFoundException;
import be.transcode.morningdeck.server.core.model.DayBrief;
import be.transcode.morningdeck.server.core.model.NewsItem;
import be.transcode.morningdeck.server.core.model.NewsItemTags;
import be.transcode.morningdeck.server.core.model.Source;
import be.transcode.morningdeck.server.core.model.SourceType;
import be.transcode.morningdeck.server.core.repository.DayBriefRepository;
import be.transcode.morningdeck.server.core.repository.NewsItemRepository;
import be.transcode.morningdeck.server.core.repository.SourceRepository;
import be.transcode.morningdeck.server.mcp.ConditionalOnMcpEnabled;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;

/**
 * The MCP tools. They only read, and only return data of the user who connected the app.
 */
@Slf4j
@Component
@ConditionalOnMcpEnabled
@RequiredArgsConstructor
public class NewsTools {

    private static final int DEFAULT_PAGE_SIZE = 20;
    private static final int MAX_PAGE_SIZE = 50;
    private static final int MAX_QUERY_LENGTH = 200;
    static final int MAX_CONTENT_LENGTH = 50_000;

    private final DayBriefRepository dayBriefRepository;
    private final SourceRepository sourceRepository;
    private final NewsItemRepository newsItemRepository;
    private final PlatformTransactionManager transactionManager;

    @McpTool(name = "list_briefs", title = "List briefs",
            description = "List the briefs of the user. A brief is a topic they follow, with the criteria used to score its news.",
            annotations = @McpTool.McpAnnotations(title = "List briefs", readOnlyHint = true, destructiveHint = false,
                    idempotentHint = true, openWorldHint = false))
    public BriefList listBriefs() {
        return read(userId -> new BriefList(
                dayBriefRepository.findByUserIdOrderByPositionAsc(userId, Pageable.unpaged()).stream()
                        .map(BriefResult::of).toList()));
    }

    @McpTool(name = "list_sources", title = "List sources",
            description = "List the sources the news comes from, such as RSS feeds, web pages, newsletters and subreddits.",
            annotations = @McpTool.McpAnnotations(title = "List sources", readOnlyHint = true, destructiveHint = false,
                    idempotentHint = true, openWorldHint = false))
    public SourceList listSources(
            @McpToolParam(required = false, description = "Only the sources of this brief") UUID briefId) {
        return read(userId -> new SourceList(
                sourceRepository.findByUserId(userId, Pageable.unpaged(Sort.by("name"))).stream()
                        .filter(source -> briefId == null || source.getDayBrief().getId().equals(briefId))
                        .map(SourceResult::of).toList()));
    }

    @McpTool(name = "search_news", title = "Search news",
            description = """
                    List, search and filter the news items of the user. All parameters are optional and can be combined. \
                    Without parameters, returns the latest news. Items come with a summary: \
                    use get_news_item for the full content.""",
            annotations = @McpTool.McpAnnotations(title = "Search news", readOnlyHint = true, destructiveHint = false,
                    idempotentHint = true, openWorldHint = false))
    public NewsPage searchNews(
            @McpToolParam(required = false, description = "Words that must all appear in the title, summary or content") String query,
            @McpToolParam(required = false, description = "Only news of this brief") UUID briefId,
            @McpToolParam(required = false, description = "Only news of this source") UUID sourceId,
            @McpToolParam(required = false, description = "Published on or after this date (2026-01-31) or time (2026-01-31T08:00:00Z). Dates are in UTC") String from,
            @McpToolParam(required = false, description = "Published on or before this date (2026-01-31), or before this time (2026-01-31T08:00:00Z). Dates are in UTC") String to,
            @McpToolParam(required = false, description = "true for items the user has read, false for unread items") Boolean read,
            @McpToolParam(required = false, description = "true for items the user saved, false for the others") Boolean saved,
            @McpToolParam(required = false, description = "Minimum relevance score, from 0 to 100") Integer minScore,
            @McpToolParam(required = false, description = "DATE for the latest first (default), SCORE for the most relevant first") SortOrder sort,
            @McpToolParam(required = false, description = "Page number, starting at 1") Integer page,
            @McpToolParam(required = false, description = "Items per page, 50 at most. The default is 20") Integer pageSize) {
        return read(userId -> {
            if (query != null && query.length() > MAX_QUERY_LENGTH) {
                throw new BadRequestException("query is limited to " + MAX_QUERY_LENGTH + " characters");
            }
            int number = page == null ? 1 : page;
            int size = pageSize == null ? DEFAULT_PAGE_SIZE : pageSize;
            if (number < 1 || size < 1 || size > MAX_PAGE_SIZE) {
                throw new BadRequestException("page starts at 1, and pageSize is between 1 and " + MAX_PAGE_SIZE);
            }
            NewsQuery filters = new NewsQuery(userId, query, briefId, sourceId,
                    parseTime("from", from, 0), parseTime("to", to, 1), read, saved, minScore);
            Page<NewsItem> items = newsItemRepository.findAll(filters.toSpecification(),
                    PageRequest.of(number - 1, size, (sort == null ? SortOrder.DATE : sort).order));
            return new NewsPage(items.stream().map(NewsResult::of).toList(),
                    number, items.getTotalPages(), items.getTotalElements());
        });
    }

    @McpTool(name = "get_news_item", title = "Get news item",
            description = "Get one news item with its full content. This does not mark it as read.",
            annotations = @McpTool.McpAnnotations(title = "Get news item", readOnlyHint = true, destructiveHint = false,
                    idempotentHint = true, openWorldHint = false))
    public NewsDetail getNewsItem(@McpToolParam(description = "ID of the news item") UUID id) {
        return read(userId -> newsItemRepository.findById(id)
                .filter(item -> userId.equals(item.getSource().getUserId()))
                .map(NewsDetail::of)
                .orElseThrow(() -> new ResourceNotFoundException("News item not found")));
    }

    /** Runs a tool for the current user, in a transaction that cannot write. */
    private <T> T read(Function<UUID, T> tool) {
        UUID userId = UUID.fromString(SecurityContextHolder.getContext().getAuthentication().getName());
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        transaction.setReadOnly(true);
        try {
            return transaction.execute(status -> tool.apply(userId));
        } catch (BadRequestException | ResourceNotFoundException e) {
            throw e;
        } catch (RuntimeException e) {
            // The message goes to the app: keep the details here
            log.error("MCP tool failed for user {}", userId, e);
            throw new IllegalStateException("Unexpected error, try again later");
        }
    }

    private static Instant parseTime(String name, String value, int daysToAdd) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return value.contains("T")
                    ? OffsetDateTime.parse(value).toInstant()
                    : LocalDate.parse(value).plusDays(daysToAdd).atStartOfDay(ZoneOffset.UTC).toInstant();
        } catch (DateTimeParseException e) {
            throw new BadRequestException(name + " must be a date such as 2026-01-31, or a time such as 2026-01-31T08:00:00Z");
        }
    }

    public enum SortOrder {
        DATE(latestFirst()),
        SCORE(Sort.by(Sort.Order.desc("score").nullsLast()).and(latestFirst()));

        private final Sort order;

        SortOrder(Sort order) {
            this.order = order;
        }

        private static Sort latestFirst() {
            return Sort.by(Sort.Order.desc("publishedAt").nullsLast(), Sort.Order.asc("id"));
        }
    }

    public record BriefList(List<BriefResult> briefs) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record BriefResult(UUID id, String title, String description, String criteria, String status) {
        static BriefResult of(DayBrief brief) {
            return new BriefResult(brief.getId(), brief.getTitle(), brief.getDescription(), brief.getBriefing(),
                    brief.getStatus().name());
        }
    }

    public record SourceList(List<SourceResult> sources) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record SourceResult(UUID id, String name, String type, String url, String status, Reference brief) {
        static SourceResult of(Source source) {
            // The URL of an email source contains its private address: anyone who knows it can add news
            String url = source.getType() == SourceType.EMAIL ? null : source.getUrl();
            return new SourceResult(source.getId(), source.getName(), source.getType().name(), url,
                    source.getStatus().name(), Reference.of(source.getDayBrief()));
        }
    }

    public record Reference(UUID id, String name) {
        static Reference of(DayBrief brief) {
            return new Reference(brief.getId(), brief.getTitle());
        }

        static Reference of(Source source) {
            return new Reference(source.getId(), source.getName());
        }
    }

    public record NewsPage(List<NewsResult> items, int page, int totalPages, long totalItems) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record NewsResult(UUID id, String title, String link, String author, String publishedAt, Reference brief,
                             Reference source, Integer score, String scoreReasoning, String summary, NewsItemTags tags,
                             boolean read, boolean saved) {
        static NewsResult of(NewsItem item) {
            return new NewsResult(item.getId(), item.getTitle(), item.getLink(), item.getAuthor(),
                    item.getPublishedAt() == null ? null : item.getPublishedAt().toString(),
                    Reference.of(item.getSource().getDayBrief()), Reference.of(item.getSource()),
                    item.getScore(), item.getScoreReasoning(), item.getSummary(), item.getTags(),
                    item.getReadAt() != null, Boolean.TRUE.equals(item.getSaved()));
        }
    }

    /** @param contentTruncated whether the content is longer than what is returned */
    public record NewsDetail(NewsResult item, String content, boolean contentTruncated) {
        static NewsDetail of(NewsItem item) {
            String content = item.getWebContent() != null && !item.getWebContent().isBlank()
                    ? item.getWebContent() : item.getCleanContent();
            boolean truncated = content != null && content.length() > MAX_CONTENT_LENGTH;
            return new NewsDetail(NewsResult.of(item),
                    truncated ? content.substring(0, MAX_CONTENT_LENGTH) : content, truncated);
        }
    }
}
