# MCP Server: Requirements

## Goal

Let a user connect a remote AI agent (Claude, Claude Code, Cursor, …) to Morning Deck, so that the agent can list, search and filter their news. Access is read-only.

## User stories

1. As a user, I add the Morning Deck MCP URL to my agent, sign in, approve access, and the agent can read my news.
2. As a user, I stay connected for as long as I use the agent, without signing in again.
3. As a user, I see which apps are connected to my account and can disconnect any of them at once.
4. As a self-hoster, I can use MCP on my own instance, or turn it off.

## Functional requirements

### Tools

| Tool | Purpose |
|------|---------|
| `list_briefs` | The user's briefs, with their criteria |
| `list_sources` | The user's sources, optionally for one brief |
| `search_news` | List, search and filter news items. All filters can be combined: text, brief, source, dates, read status, saved, minimum score. Sorted by date or score, paginated |
| `get_news_item` | One item with its full content |

- No tool creates, updates or deletes anything. Reading an item through MCP does not mark it as read.
- All tools carry the `readOnlyHint` annotation.
- A tool only ever returns data of the user who approved the connection.
- Private ingestion addresses of email sources are not returned: whoever has one can inject news.

### Authorization

- OAuth 2.1 authorization code flow with PKCE (S256 only).
- Discovery: protected resource metadata (RFC 9728) and authorization server metadata (RFC 8414).
- Client registration: Dynamic Client Registration (RFC 7591) and Client ID Metadata Documents (CIMD).
- The user signs in with their Morning Deck account, then always sees a consent page. It shows where the access goes, and warns when the app cannot be verified.
- Access tokens last 1 hour. Refresh tokens last 90 days, are renewed at each use, and can be used once. A replaced token still works for one minute, for apps that lost the response.
- Disconnecting an app or disabling a user takes effect on the next request.

### Management

- Settings has a "Connected apps" section: the MCP URL to copy, the connected apps, and a button to disconnect each.

## Security requirements

- No access without an explicit approval by the user, whatever the client requests.
- MCP tokens do not work on the REST API, and web app tokens do not work on the MCP endpoint.
- Tokens are stored hashed.
- Fetching a client metadata document cannot reach internal addresses (SSRF).
- Open registration cannot fill the database.

## Out of scope

- Any write operation
- Reports, as a separate tool
- MCP protocol 2026-07-28 (see design)
