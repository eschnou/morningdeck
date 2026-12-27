import type { Page, Route } from '@playwright/test';
import type { DailyReportDTO, DayBriefDTO, NewsItemDTO, SourceDTO } from '../src/types';

const NOW = '2026-01-15T08:00:00Z';

const user = {
  id: 'user-1',
  username: 'alice',
  name: 'Alice Martin',
  email: 'alice@example.com',
  language: 'ENGLISH',
  emailVerified: true,
  role: 'ADMIN',
};

const page = <T>(content: T[]) => ({
  content,
  totalElements: content.length,
  totalPages: 1,
  number: 0,
  size: 20,
  first: true,
  last: true,
});

export function makeBrief(overrides: Partial<DayBriefDTO> = {}): DayBriefDTO {
  return {
    id: 'brief-1',
    title: 'Tech News',
    description: 'What matters in tech',
    briefing: 'AI and developer tools',
    frequency: 'DAILY',
    scheduleDayOfWeek: null,
    scheduleTime: '08:00:00',
    timezone: 'Europe/Brussels',
    status: 'ACTIVE',
    lastExecutedAt: NOW,
    sourceCount: 1,
    createdAt: NOW,
    emailDeliveryEnabled: false,
    position: 0,
    ...overrides,
  };
}

const source: SourceDTO = {
  id: 'source-1',
  briefingId: 'brief-1',
  briefingTitle: 'Tech News',
  url: 'https://example.com/feed.xml',
  extractionPrompt: null,
  name: 'Example Feed',
  emailAddress: null,
  type: 'RSS',
  status: 'ACTIVE',
  tags: ['tech'],
  lastFetchedAt: NOW,
  lastError: null,
  itemCount: 1,
  unreadCount: 1,
  createdAt: NOW,
};

const item: NewsItemDTO = {
  id: 'item-1',
  title: 'A new compiler lands',
  link: 'https://example.com/compiler',
  author: 'Bob',
  publishedAt: NOW,
  content: 'The compiler is **much faster** than before.',
  summary: 'A faster compiler was released.',
  tags: { topics: ['Compilers'], sentiment: 'positive' },
  sourceId: 'source-1',
  sourceName: 'Example Feed',
  readAt: null,
  saved: false,
  score: 87,
  scoreReasoning: 'Directly about developer tools',
  createdAt: NOW,
};

const report: DailyReportDTO = {
  id: 'report-1',
  dayBriefId: 'brief-1',
  dayBriefTitle: 'Tech News',
  dayBriefDescription: null,
  generatedAt: NOW,
  status: 'GENERATED',
  items: [
    {
      id: 'report-item-1',
      newsItemId: 'item-1',
      title: item.title,
      link: item.link,
      sourceName: item.sourceName,
      summary: item.summary,
      score: 87,
      position: 1,
    },
  ],
  itemCount: 1,
};

const subscription = {
  plan: 'FREE',
  creditsBalance: 800,
  monthlyCredits: 1000,
  nextRenewalDate: '2026-02-15T00:00:00Z',
  autoRenew: true,
};

const adminUser = {
  ...user,
  enabled: true,
  createdAt: NOW,
  subscriptionPlan: 'FREE',
  creditsBalance: 800,
};

export interface MockApi {
  briefs: DayBriefDTO[];
  /** Every write request received, as "METHOD /path" with its JSON body */
  writes: { request: string; body: unknown }[];
}

/** Serves the REST API from memory, so the tests need no backend. */
export async function mockApi(target: Page, { briefs = [makeBrief()], selfHosted = false, mcpEnabled = false } = {}): Promise<MockApi> {
  const api: MockApi = { briefs, writes: [] };

  await target.route('**/api/**', async (route: Route) => {
    const request = route.request();
    const path = new URL(request.url()).pathname.replace(/^\/api/, '');
    const key = `${request.method()} ${path}`;
    const body = request.postData() ? request.postDataJSON() : undefined;
    const json = (data: unknown, status = 200) => route.fulfill({ status, json: data });

    if (request.method() !== 'GET') api.writes.push({ request: key, body });

    if (key === 'GET /public/config') return json({ emailVerificationEnabled: false, selfHostedMode: selfHosted, mcpEnabled });
    if (key === 'POST /auth/login') {
      return body.password === 'correct-password'
        ? json({ token: 'test-token', user })
        : json({ status: 401, message: 'Invalid username or password' }, 401);
    }
    if (key === 'GET /users/me') return json(user);
    if (key === 'GET /users/me/connected-apps') {
      return json({
        mcpUrl: 'https://api.example.com/mcp',
        apps: [{ id: 'app-1', name: 'Claude (claude.ai)', connectedAt: NOW, lastUsedAt: NOW }],
      });
    }
    if (key === 'DELETE /users/me/connected-apps/app-1') return route.fulfill({ status: 204 });
    if (key === 'GET /subscription') return json(subscription);
    if (key === 'GET /waitlist/stats') return json({ count: 12 });
    if (key === 'GET /admin/users') return json(page([adminUser]));

    if (key === 'GET /daybriefs') return json(page(api.briefs));
    if (key === 'POST /daybriefs') {
      const brief = makeBrief({ ...body, id: `brief-${api.briefs.length + 1}`, position: api.briefs.length });
      api.briefs.push(brief);
      return json(brief);
    }
    if (key === 'POST /daybriefs/reorder') return json(null);

    const scoped = path.match(/^\/daybriefs\/([^/]+)(?:\/(.+))?$/);
    if (scoped) {
      const brief = api.briefs.find((candidate) => candidate.id === scoped[1]);
      if (!brief) return json({ status: 404, message: 'Brief not found' }, 404);
      if (request.method() === 'POST' && scoped[2] === 'sources') {
        return json({ ...source, ...body, id: 'source-2', briefingId: brief.id });
      }
      if (!scoped[2]) return json(brief);
      if (scoped[2] === 'sources') return json(page([source]));
      if (scoped[2] === 'items') return json(page([item]));
      if (scoped[2] === 'reports') return json(page([report]));
      if (scoped[2].startsWith('reports/')) return json(report);
    }

    if (key === 'GET /sources') return json(page([source]));
    if (key.startsWith('GET /sources/')) return json({ ...source, id: path.split('/')[2] });
    if (key === 'GET /news') return json(page([item]));
    if (key.startsWith('GET /news/')) return json(item);
    if (/^PATCH \/news\/[^/]+\/read$/.test(key)) return json({ ...item, readAt: NOW });
    if (/^PATCH \/news\/[^/]+\/saved$/.test(key)) return json({ ...item, saved: true });

    return json({ status: 501, message: `Not mocked: ${key}` }, 501);
  });

  return api;
}

/** Starts the test as an already authenticated user. */
export async function signIn(target: Page) {
  await target.addInitScript(() => localStorage.setItem('auth_token', 'test-token'));
}
