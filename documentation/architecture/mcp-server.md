# MCP Server

Morning Deck has a read-only [MCP](https://modelcontextprotocol.io) server, so that users can connect remote AI agents (Claude, Claude Code, Cursor, …) that list, search and filter their news. It is optional, and off by default.

## Connecting an Agent

The address is `MCP_BASE_URL` followed by `/mcp`, for example `https://api.morningdeck.com/mcp`. Users find it in **Settings → Connected apps**.

- **Claude (web, desktop, mobile)**: add a custom connector with this address
- **Claude Code**: `claude mcp add --transport http morningdeck https://api.morningdeck.com/mcp`, then `/mcp` to sign in
- **Other agents**: add it as a remote MCP server (Streamable HTTP). No client ID or secret is needed

The agent opens a browser page where the user signs in with their Morning Deck account and approves the access. Agents that run in the cloud, such as Claude on the web, need an address that is reachable from the internet, with https.

## Tools

| Tool | Description |
|------|-------------|
| `list_briefs` | The briefs of the user, with their criteria |
| `list_sources` | The sources, optionally of one brief |
| `search_news` | List, search and filter news items. All parameters are optional and can be combined |
| `get_news_item` | One item with its full content |

`search_news` parameters:

| Parameter | Description |
|-----------|-------------|
| `query` | Words that must all appear in the title, summary or content |
| `briefId`, `sourceId` | Only news of this brief or source |
| `from`, `to` | Publication date (`2026-01-31`, in UTC) or time (`2026-01-31T08:00:00Z`) |
| `read`, `saved` | `true` or `false` |
| `minScore` | Minimum relevance score, from 0 to 100 |
| `sort` | `DATE` (default) or `SCORE` |
| `page`, `pageSize` | Starting at 1; 20 items by default, 50 at most |

- Nothing can be created, changed or deleted. Reading an item does not mark it as read
- The content of an item is cut after 50,000 characters, which `contentTruncated` tells
- The address of email sources is not shown: anyone who knows it can add news
- The search uses PostgreSQL, whether or not Meilisearch is enabled

## Authorization

The backend is also the OAuth 2.1 authorization server, built on Spring Authorization Server.

```
Agent    POST /mcp                                      → 401 with the address of the metadata
Agent    GET  /.well-known/oauth-protected-resource/mcp
Agent    GET  /.well-known/oauth-authorization-server
Agent    POST /oauth2/register                          (or uses a client metadata document)
Browser  GET  /oauth2/authorize → sign-in → approval    → back to the agent with a code
Agent    POST /oauth2/token                             → access token and refresh token
Agent    POST /mcp with the access token
```

| Endpoint | Purpose |
|----------|---------|
| `/oauth2/register` | Dynamic client registration (RFC 7591), open to any app |
| `/oauth2/authorize`, `/oauth2/login`, `/oauth2/consent` | Sign-in and approval pages |
| `/oauth2/token` | Exchanges codes and refresh tokens |
| `/oauth2/revoke` | Lets an app disconnect itself (RFC 7009) |

### Apps

Apps identify themselves in one of two ways:

- **Dynamic client registration**, which most agents support
- **Client ID metadata document**: the client ID is an https URL, where the server reads the name and redirect addresses of the app. The current MCP specification prefers it. Claude and Claude Code publish such documents

Neither gives access to anything. The user is asked for approval each time an app connects, and sees where the access goes.

### Credentials

| Credential | Lifetime |
|------------|----------|
| Access token | 1 hour |
| Refresh token | 90 days, replaced at each use |

An app therefore stays connected as long as it is used at least once in 90 days. A replaced refresh token still works for one minute, for apps that lost the response. When it is used later, someone else may have it, so the connection is deleted and the user has to connect the app again.

Disconnecting an app or disabling a user takes effect on the next request. Changing the password does not disconnect apps.

### Protections

- PKCE (S256) is required, and redirect addresses must match those of the app. Only the port on `localhost` can differ
- Tokens are stored as SHA-256 hashes
- MCP tokens do not work on the REST API, and login tokens of the web app do not work on `/mcp`
- Metadata documents are only read from public addresses, without following redirects, with limits on size and time
- At most 1000 apps can be registered without being connected. A daily job at 3:30 removes those older than a day, and expired connections
- `/mcp` and `/oauth2/**` send no CORS headers. The `Origin` header is not checked, because each request needs a token

## Configuration

| Variable | Description | Default |
|----------|-------------|---------|
| `MCP_ENABLED` | Enables the MCP server, its authorization server and the section in Settings | `false` |
| `MCP_BASE_URL` | Public address of the backend: scheme and host, without path | Docker: `APP_URL` |

All addresses must be at the root of the domain. A proxy that serves the frontend and the backend on one domain must send `/mcp`, `/oauth2/` and `/.well-known/oauth-*` to the backend, without changing the path. `frontend/nginx.conf` does so.

Changing `MCP_BASE_URL` disconnects nobody by itself, but agents must be set up again with the new address.

Sign-in sessions are kept in memory. With several backend instances, the load balancer needs sticky sessions for `/oauth2/`.

## Troubleshooting

| Problem | Cause |
|---------|-------|
| `application.mcp.base-url must be an http(s) address without path` at startup | Remove `/mcp` or any other path from `MCP_BASE_URL` |
| The agent cannot find the authorization server | The proxy does not send `/.well-known/oauth-*` to the backend. `curl $MCP_BASE_URL/.well-known/oauth-authorization-server` must return JSON |
| "This app cannot be connected" | The request expired, or the redirect address is not one of those the app registered. Connect again from the app |
| `Cannot use the client metadata document` in the logs | The backend cannot reach the site of the app |
| `Refusing new OAuth clients` in the logs | Too many apps were registered without being connected. Unused ones are removed after an hour |

## Data Model

Migration `V4__Add_mcp_oauth.sql`:

| Table | Content |
|-------|---------|
| `oauth2_registered_client` | Apps |
| `oauth2_authorization` | One row per connection between an app and a user |
| `oauth2_replaced_refresh_token` | Replaced refresh tokens, to detect stolen ones |

## Key Files Reference

| Component | File Path |
|-----------|-----------|
| McpConfig | `backend/.../mcp/McpConfig.java` |
| NewsTools, NewsQuery | `backend/.../mcp/news/` |
| AuthorizationServerConfig | `backend/.../mcp/oauth/AuthorizationServerConfig.java` |
| AuthorizationStore | `backend/.../mcp/oauth/AuthorizationStore.java` |
| ClientRepository | `backend/.../mcp/oauth/ClientRepository.java` |
| ConnectedAppController | `backend/.../mcp/oauth/ConnectedAppController.java` |
| Sign-in and approval pages | `backend/src/main/resources/templates/oauth/` |
| Settings section | `frontend/src/components/settings/ConnectedAppsCard.tsx` |

## Related Documentation

- [Security](./security.md) - Authentication of the web app
- [Configuration](../operations/configuration.md) - Configuration options
- [Specification](../../specs/018-mcp-server/design.md) - Design decisions
