# MCP Server: Design

## Overview

The backend is both the OAuth authorization server and the MCP server. Everything is served from one public base URL, `MCP_BASE_URL` (for example `https://api.morningdeck.com`). It is enabled with `MCP_ENABLED=true`. Otherwise none of the endpoints exist.

```
Agent ──1── POST /mcp ──────────────────────► 401 + WWW-Authenticate: resource_metadata
      ──2── GET /.well-known/oauth-protected-resource/mcp
      ──3── GET /.well-known/oauth-authorization-server
      ──4── POST /oauth2/register (or a metadata document URL as client_id)
Browser ─5─ GET /oauth2/authorize ► /oauth2/login ► /oauth2/consent ► redirect with code
Agent ──6── POST /oauth2/token ─────────────► access token + refresh token
      ──7── POST /mcp with the access token
```

## Security filter chains

| Order | Paths | Authentication | State |
|-------|-------|----------------|-------|
| 1 | `/mcp`, `/.well-known/oauth-protected-resource/**` | MCP access token | Stateless |
| 2 | `/oauth2/**`, `/.well-known/**` | Login form | Session, CSRF protection |
| last | Everything else (existing) | Web app JWT | Stateless |

The session only serves the sign-in and consent pages. The existing chain ignores it.

## Decisions

**Spring Authorization Server, without the community `mcp-security` library.** Its released version (0.1.15) skips the consent page when a client requests no scope. Combined with open registration, any website could obtain access to the news of a signed-in user without their approval. The fix (0.2.0) is not published.

**Opaque access tokens.** The server that issues the tokens is the one that checks them, so JWTs would bring key management without any benefit. A database lookup per request makes disconnecting immediate.

**Hashed tokens.** Spring stores tokens in plain text. A decorator of `JdbcOAuth2AuthorizationService` replaces them with their SHA-256 hash.

**Refresh tokens for public clients.** Spring does not issue them, but MCP clients are public clients. OAuth 2.1 allows it when the tokens are rotated, which they are. This needs a token generator, and client authentication for refresh requests without a secret.

**Both registration methods.** The current MCP specification deprecates Dynamic Client Registration in favour of CIMD, but many clients only support the former. The registration endpoint is our own controller, because the one of Spring requires JWTs on the whole filter chain. CIMD clients are stored in the same table, so that a refresh still works when the document cannot be fetched.

**Grace period for refresh tokens.** A replaced token works for one more minute. Without it, an app that loses a response, or refreshes from two processes, is disconnected. Later use of a replaced token deletes the connection.

**One scope.** Everything is read-only, so there is only `news:read`. Any scopes an app requests are replaced by it, which OAuth allows when the response says so.

**No `Origin` check.** The MCP specification requires it against DNS rebinding, which targets servers without authentication on local networks. Here each request needs a token, and there are no CORS headers. Checking would only break agents that send an origin.

**One CORS configuration.** `WebConfig` duplicated the rules of `SecurityConfig` with a fixed list of localhost addresses, and refused the forms of the sign-in pages. It is removed.

**Consent every time.** The authorization flow only runs when an app connects, so asking each time costs little and avoids reusing a consent for another redirect address.

**Legacy MCP protocol, stateless.** Spring AI serves either the 2026-07-28 protocol or the earlier ones, and clients of one cannot call the other. Earlier versions are what the current clients support. The tools do not depend on the protocol, so changing it later is a configuration change.

**PostgreSQL for search.** The Meilisearch index requires a brief and has no dates, so it cannot combine all filters. The search uses one query built from the filters, in which every word must appear in the title, summary or content.

## Data model

Migration `V4__Add_mcp_oauth.sql`, adapted from the Spring schema for PostgreSQL:

- `oauth2_registered_client`: apps that registered themselves
- `oauth2_authorization`: one row per connection, with token hashes
- `oauth2_replaced_refresh_token`: hashes of replaced refresh tokens, to detect stolen ones

## Limits

- Registration is refused when too many clients are registered but unused. A daily job removes unused clients and expired connections.
- `search_news` returns at most 50 items, without their content. `get_news_item` truncates the content at 50,000 characters.
