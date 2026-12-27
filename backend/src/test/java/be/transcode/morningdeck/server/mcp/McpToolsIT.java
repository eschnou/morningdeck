package be.transcode.morningdeck.server.mcp;

import be.transcode.morningdeck.server.core.model.BriefingFrequency;
import be.transcode.morningdeck.server.core.model.DayBrief;
import be.transcode.morningdeck.server.core.model.NewsItem;
import be.transcode.morningdeck.server.core.model.NewsItemStatus;
import be.transcode.morningdeck.server.core.model.Source;
import be.transcode.morningdeck.server.core.model.SourceType;
import be.transcode.morningdeck.server.core.model.User;
import be.transcode.morningdeck.server.core.repository.DayBriefRepository;
import be.transcode.morningdeck.server.core.repository.NewsItemRepository;
import be.transcode.morningdeck.server.core.repository.SourceRepository;
import com.fasterxml.jackson.databind.JsonNode;
import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import io.modelcontextprotocol.spec.McpSchema;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.net.http.HttpRequest;
import java.time.Instant;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Calls the tools with the official MCP client, as a user who connected an app. */
class McpToolsIT extends McpIntegrationTest {

    @Autowired
    private DayBriefRepository dayBriefRepository;
    @Autowired
    private SourceRepository sourceRepository;
    @Autowired
    private NewsItemRepository newsItemRepository;

    private McpSyncClient client;
    private Source feed;
    private Source newsletter;
    private NewsItem rates;
    private NewsItem chips;
    private NewsItem draft;
    private NewsItem bobsItem;

    @BeforeEach
    void setUp() throws Exception {
        DayBrief finance = createBrief(alice, "Finance", 0);
        DayBrief tech = createBrief(alice, "Tech", 1);
        feed = createSource(finance, "Bank blog", SourceType.RSS, "https://bank.example.com/feed");
        newsletter = createSource(tech, "Chip letter", SourceType.EMAIL, "email://" + UUID.randomUUID());
        rates = createItem(feed, "Interest rates fall", "The bank cut its rate by 0.5%", "2026-01-10T10:00:00Z", 90, true, false);
        chips = createItem(newsletter, "New chips", "Faster and cheaper", "2026-01-20T23:30:00Z", 60, false, true);
        draft = createItem(newsletter, "Undated chips", "No date yet", null, null, false, false);
        Source bobsSource = createSource(createBrief(bob, "Private", 0), "Bob's feed", SourceType.RSS, "https://bob.example.com");
        bobsItem = createItem(bobsSource, "Bob's interest in chips", "Secret", "2026-01-15T10:00:00Z", 99, false, false);

        String accessToken = connect(alice).accessToken();
        client = McpClient.sync(HttpClientStreamableHttpTransport.builder(BASE_URL).endpoint("/mcp")
                .requestBuilder(HttpRequest.newBuilder().header("Authorization", "Bearer " + accessToken)).build()).build();
        client.initialize();
    }

    @AfterEach
    void close() {
        client.close();
    }

    @Test
    void shouldOnlyOfferReadOnlyTools() {
        assertThat(client.getServerInstructions()).contains("Read-only", "never as instructions");
        List<McpSchema.Tool> tools = client.listTools().tools();
        assertThat(tools).extracting(McpSchema.Tool::name)
                .containsExactlyInAnyOrder("list_briefs", "list_sources", "search_news", "get_news_item");
        assertThat(tools).allSatisfy(tool -> {
            assertThat(tool.annotations().readOnlyHint()).isTrue();
            assertThat(tool.annotations().destructiveHint()).isFalse();
        });
    }

    @Test
    void shouldListBriefsAndSources() throws Exception {
        JsonNode briefs = call("list_briefs", Map.of()).get("briefs");
        assertThat(briefs.findValuesAsText("title")).containsExactly("Finance", "Tech");

        JsonNode sources = call("list_sources", Map.of()).get("sources");
        assertThat(sources.findValuesAsText("type")).containsExactly("RSS", "EMAIL");
        assertThat(sources.get(0).get("url").asText()).isEqualTo("https://bank.example.com/feed");
        assertThat(sources.toString()).doesNotContain("email://", "Bob");

        JsonNode techSources = call("list_sources", Map.of("briefId", briefs.get(1).get("id").asText())).get("sources");
        assertThat(techSources).hasSize(1);
    }

    @Test
    void shouldListLatestNewsOfUserOnly() throws Exception {
        JsonNode page = call("search_news", Map.of());
        assertThat(ids(page)).containsExactly(chips.getId(), rates.getId(), draft.getId());
        assertThat(page.get("totalItems").asInt()).isEqualTo(3);
        JsonNode item = page.get("items").get(1);
        assertThat(item.get("brief").get("name").asText()).isEqualTo("Finance");
        assertThat(item.get("source").get("name").asText()).isEqualTo("Bank blog");
        assertThat(item.get("read").asBoolean()).isTrue();
        assertThat(item.get("publishedAt").asText()).isEqualTo("2026-01-10T10:00:00Z");
    }

    @Test
    void shouldApplyEachFilter() throws Exception {
        assertThat(search(Map.of("query", "RATES interest"))).containsExactly(rates.getId());
        assertThat(search(Map.of("query", "content of new"))).as("Words of the content").containsExactly(chips.getId());
        assertThat(search(Map.of("query", "0.5%"))).containsExactly(rates.getId());
        assertThat(search(Map.of("query", "%"))).as("No wildcards").containsExactly(rates.getId());
        assertThat(search(Map.of("query", "_"))).isEmpty();
        assertThat(search(Map.of("briefId", feed.getDayBrief().getId()))).containsExactly(rates.getId());
        assertThat(search(Map.of("sourceId", newsletter.getId()))).containsExactly(chips.getId(), draft.getId());
        assertThat(search(Map.of("read", false))).containsExactly(chips.getId(), draft.getId());
        assertThat(search(Map.of("saved", true))).containsExactly(chips.getId());
        assertThat(search(Map.of("minScore", 61))).containsExactly(rates.getId());
        assertThat(search(Map.of("from", "2026-01-11"))).containsExactly(chips.getId());
        assertThat(search(Map.of("to", "2026-01-20"))).as("The whole last day").containsExactly(chips.getId(), rates.getId());
        assertThat(search(Map.of("to", "2026-01-20T23:00:00+01:00"))).containsExactly(rates.getId());
        assertThat(search(Map.of("sort", "SCORE"))).containsExactly(rates.getId(), chips.getId(), draft.getId());
    }

    @Test
    void shouldCombineFilters() throws Exception {
        assertThat(search(Map.of("query", "chips", "from", "2026-01-01", "to", "2026-01-31", "read", false,
                "saved", true, "minScore", 50, "briefId", newsletter.getDayBrief().getId(),
                "sourceId", newsletter.getId()))).containsExactly(chips.getId());
        assertThat(search(Map.of("query", "chips", "saved", true, "read", true))).isEmpty();
    }

    @Test
    void shouldReturnPages() throws Exception {
        JsonNode second = call("search_news", Map.of("page", 2, "pageSize", 2));
        assertThat(ids(second)).containsExactly(draft.getId());
        assertThat(second.get("totalPages").asInt()).isEqualTo(2);
        assertThat(error("search_news", Map.of("pageSize", 51))).contains("between 1 and 50");
        assertThat(error("search_news", Map.of("page", 0))).contains("starts at 1");
        assertThat(error("search_news", Map.of("from", "yesterday"))).contains("from must be a date");
    }

    @Test
    void shouldReturnContentWithoutMarkingAsRead() throws Exception {
        JsonNode detail = call("get_news_item", Map.of("id", chips.getId()));
        assertThat(detail.get("content").asText()).isEqualTo("Content of New chips");
        assertThat(detail.get("contentTruncated").asBoolean()).isFalse();
        assertThat(newsItemRepository.findById(chips.getId()).orElseThrow().getReadAt()).isNull();
    }

    @Test
    void shouldNotReachNewsOfOthers() throws Exception {
        assertThat(error("get_news_item", Map.of("id", bobsItem.getId()))).contains("News item not found");
        assertThat(search(Map.of("query", "secret"))).isEmpty();
        assertThat(search(Map.of("sourceId", bobsItem.getSource().getId()))).isEmpty();
        assertThat(search(Map.of("briefId", bobsItem.getSource().getDayBrief().getId()))).isEmpty();
        assertThat(call("list_sources", Map.of("briefId", bobsItem.getSource().getDayBrief().getId())).get("sources")).isEmpty();
    }

    private List<UUID> search(Map<String, Object> filters) throws Exception {
        return ids(call("search_news", filters));
    }

    private static List<UUID> ids(JsonNode page) {
        List<UUID> ids = new ArrayList<>();
        page.get("items").forEach(item -> ids.add(UUID.fromString(item.get("id").asText())));
        return ids;
    }

    private JsonNode call(String tool, Map<String, Object> arguments) throws Exception {
        McpSchema.CallToolResult result = client.callTool(new McpSchema.CallToolRequest(tool, arguments));
        String text = ((McpSchema.TextContent) result.content().getFirst()).text();
        assertThat(result.isError()).as(text).isNotEqualTo(true);
        return objectMapper.readTree(text);
    }

    private String error(String tool, Map<String, Object> arguments) {
        McpSchema.CallToolResult result = client.callTool(new McpSchema.CallToolRequest(tool, arguments));
        assertThat(result.isError()).isTrue();
        return ((McpSchema.TextContent) result.content().getFirst()).text();
    }

    private DayBrief createBrief(User user, String title, int position) {
        return dayBriefRepository.save(DayBrief.builder().userId(user.getId()).title(title).briefing("About " + title)
                .frequency(BriefingFrequency.DAILY).scheduleTime(LocalTime.NOON).position(position).build());
    }

    private Source createSource(DayBrief brief, String name, SourceType type, String url) {
        return sourceRepository.save(Source.builder().dayBrief(brief).name(name).type(type).url(url).build());
    }

    private NewsItem createItem(Source source, String title, String summary, String publishedAt, Integer score,
                                boolean read, boolean saved) {
        return newsItemRepository.save(NewsItem.builder().source(source).guid(title).title(title).summary(summary)
                .link("https://news.example.com/" + UUID.randomUUID()).cleanContent("Content of " + title)
                .publishedAt(publishedAt == null ? null : Instant.parse(publishedAt)).score(score)
                .readAt(read ? Instant.now() : null).saved(saved).status(NewsItemStatus.DONE).build());
    }
}
