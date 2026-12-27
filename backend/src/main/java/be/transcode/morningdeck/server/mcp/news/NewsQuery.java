package be.transcode.morningdeck.server.mcp.news;

import be.transcode.morningdeck.server.core.model.DayBrief;
import be.transcode.morningdeck.server.core.model.NewsItem;
import be.transcode.morningdeck.server.core.model.Source;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import org.springframework.data.jpa.domain.Specification;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Filters on the news items of a user. All filters except the user are optional, and can be combined.
 *
 * @param text words that must all appear in the title, summary or content
 * @param from earliest publication time
 * @param to   publication time before which items must be published
 */
record NewsQuery(UUID userId, String text, UUID briefId, UUID sourceId, Instant from, Instant to,
                 Boolean read, Boolean saved, Integer minScore) {

    Specification<NewsItem> toSpecification() {
        return (item, query, builder) -> {
            Join<NewsItem, Source> source = item.join("source");
            Join<Source, DayBrief> brief = source.join("dayBrief");
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(builder.equal(brief.get("userId"), userId));
            if (briefId != null) {
                predicates.add(builder.equal(brief.get("id"), briefId));
            }
            if (sourceId != null) {
                predicates.add(builder.equal(source.get("id"), sourceId));
            }
            if (from != null) {
                predicates.add(builder.greaterThanOrEqualTo(item.get("publishedAt"), from));
            }
            if (to != null) {
                predicates.add(builder.lessThan(item.get("publishedAt"), to));
            }
            if (read != null) {
                predicates.add(read ? builder.isNotNull(item.get("readAt")) : builder.isNull(item.get("readAt")));
            }
            if (saved != null) {
                predicates.add(builder.equal(item.get("saved"), saved));
            }
            if (minScore != null) {
                predicates.add(builder.greaterThanOrEqualTo(item.get("score"), minScore));
            }
            words().forEach(word -> predicates.add(contains(item, builder, word)));
            return builder.and(predicates.toArray(Predicate[]::new));
        };
    }

    private Stream<String> words() {
        return text == null || text.isBlank() ? Stream.empty() : Stream.of(text.trim().split("\\s+")).distinct();
    }

    private static Predicate contains(Root<NewsItem> item, CriteriaBuilder builder, String word) {
        String pattern = "%" + word.toLowerCase().replaceAll("([\\\\%_])", "\\\\$1") + "%";
        return builder.or(Stream.of("title", "summary", "cleanContent", "webContent")
                .map(field -> {
                    Expression<String> value = builder.lower(item.get(field));
                    return builder.like(value, pattern, '\\');
                })
                .toArray(Predicate[]::new));
    }
}
