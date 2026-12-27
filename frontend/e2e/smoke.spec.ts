import { expect, test as base } from '@playwright/test';
import { makeBrief, mockApi, signIn } from './mock-api';

// Fails any test during which the page throws or logs an error, whatever it was checking
const test = base.extend<{ failOnPageErrors: void }>({
  failOnPageErrors: [
    async ({ page }, use) => {
      const problems: string[] = [];
      page.on('pageerror', (error) => problems.push(error.message));
      page.on('console', (message) => {
        // Rejected requests and unknown pages are part of some scenarios
        const isExpected = /^(Failed to load resource|404 Error: User attempted)/.test(message.text());
        if (message.type() === 'error' && !isExpected) problems.push(message.text());
      });
      await use();
      expect(problems).toEqual([]);
    },
    { auto: true },
  ],
});

test('shows the landing page', async ({ page }) => {
  await mockApi(page);
  await page.goto('/');
  await expect(page.getByRole('heading', { level: 1 }).first()).toBeVisible();
  await page.mouse.wheel(0, 4000);
  await expect(page.getByRole('heading', { level: 2 }).first()).toBeVisible();
});

test('validates and signs in', async ({ page }) => {
  await mockApi(page, { selfHosted: true });
  await page.goto('/');

  await page.getByRole('button', { name: 'Sign in' }).click();
  await expect(page.getByText('Username must be at least 3 characters')).toBeVisible();

  await page.getByLabel('Username').fill('alice');
  await page.getByLabel('Password').fill('wrong-password');
  await page.getByRole('button', { name: 'Sign in' }).click();
  await expect(page.getByText('Login failed', { exact: true })).toBeVisible();

  await page.getByLabel('Password').fill('correct-password');
  await page.getByRole('button', { name: 'Sign in' }).click();
  await expect(page).toHaveURL(/\/briefs\/brief-1$/);
  await expect(page.getByText('A new compiler lands')).toBeVisible();
});

test('redirects anonymous visitors to the login page', async ({ page }) => {
  await mockApi(page);
  await page.goto('/sources');
  await expect(page).toHaveURL(/\/login\/$/);
});

test('creates the first brief', async ({ page }) => {
  const api = await mockApi(page, { briefs: [] });
  await signIn(page);
  await page.goto('/briefs');

  await page.getByRole('main').getByRole('button', { name: 'Create Brief' }).click();
  const dialog = page.getByRole('dialog');
  await dialog.getByRole('button', { name: 'Create Brief' }).click();
  await expect(dialog.getByText('Title is required')).toBeVisible();

  await dialog.getByLabel('Title *').fill('Morning AI');
  await dialog.getByLabel('Briefing Criteria *').fill('Artificial intelligence');
  await dialog.getByRole('combobox').first().click();
  await page.getByRole('option', { name: 'Weekly' }).click();
  await dialog.getByRole('button', { name: 'Create Brief' }).click();

  await expect(page).toHaveURL(/\/briefs\/brief-1$/);
  expect(api.briefs[0]).toMatchObject({ title: 'Morning AI', frequency: 'WEEKLY' });
});

test('adds a source to a chosen brief from the sources page', async ({ page }) => {
  const api = await mockApi(page, {
    briefs: [makeBrief(), makeBrief({ id: 'brief-2', title: 'Science', position: 1 })],
  });
  await signIn(page);
  await page.goto('/sources');

  await page.getByRole('button', { name: 'Add Source' }).click();
  const dialog = page.getByRole('dialog');
  await dialog.getByLabel('Feed URL *').fill('https://example.com/new.xml');
  await dialog.getByRole('button', { name: 'Add Source' }).click();
  await expect(dialog.getByText('Please choose a brief')).toBeVisible();

  await dialog.getByLabel('Brief *').click();
  await page.getByRole('option', { name: 'Science' }).click();
  await dialog.getByRole('button', { name: 'Add Source' }).click();

  await expect(page).toHaveURL(/\/sources\/source-2$/);
  expect(api.writes).toContainEqual({
    request: 'POST /daybriefs/brief-2/sources',
    body: expect.objectContaining({ url: 'https://example.com/new.xml', type: 'RSS' }),
  });
});

test('opens a news item with rendered markdown', async ({ page }) => {
  await mockApi(page);
  await signIn(page);
  await page.goto('/briefs/brief-1');

  await page.getByText('A new compiler lands').click();
  const panel = page.getByRole('dialog');
  await expect(panel.getByText('A faster compiler was released.')).toBeVisible();
  await expect(panel.locator('strong', { hasText: 'much faster' })).toBeVisible();
});

test('reorders briefs by drag and drop', async ({ page }) => {
  const api = await mockApi(page, {
    briefs: [makeBrief(), makeBrief({ id: 'brief-2', title: 'Science', position: 1 })],
  });
  await signIn(page);
  await page.goto('/briefs/brief-1');

  const first = page.getByRole('button', { name: 'Tech News' }).first();
  const second = page.getByRole('button', { name: 'Science' }).first();
  await expect(second).toBeVisible();
  const from = (await first.boundingBox())!;
  const to = (await second.boundingBox())!;
  await page.mouse.move(from.x + 60, from.y + from.height / 2);
  await page.mouse.down();
  await page.mouse.move(from.x + 60, from.y + from.height / 2 + 12, { steps: 4 });
  await page.mouse.move(to.x + 60, to.y + to.height / 2 + 6, { steps: 8 });
  await page.mouse.up();

  await expect
    .poll(() => api.writes.find((write) => write.request === 'POST /daybriefs/reorder')?.body)
    .toEqual({ briefIds: ['brief-2', 'brief-1'] });
});

test('shows reports, settings, admin and unknown pages', async ({ page }) => {
  await mockApi(page);
  await signIn(page);

  await page.goto('/briefs/brief-1/reports');
  await expect(page.getByRole('main').getByText(/2026/).first()).toBeVisible();
  await page.goto('/briefs/brief-1/reports/report-1');
  await expect(page.getByText('A new compiler lands')).toBeVisible();

  await page.goto('/settings');
  await expect(page.getByText('alice@example.com').first()).toBeVisible();

  await page.goto('/admin');
  await expect(page.getByText('alice@example.com').first()).toBeVisible();

  await page.goto('/does-not-exist');
  await expect(page.getByText('404')).toBeVisible();
});

test('connects and disconnects apps', async ({ page }) => {
  const api = await mockApi(page, { mcpEnabled: true });
  await signIn(page);

  await page.goto('/settings');
  await expect(page.getByLabel('MCP server address')).toHaveValue('https://api.example.com/mcp');
  await page.getByRole('button', { name: 'Disconnect Claude (claude.ai)' }).click();
  await page.getByRole('alertdialog').getByRole('button', { name: 'Disconnect' }).click();

  await expect(page.getByText('No app is connected.')).toBeVisible();
  expect(api.writes.map((write) => write.request)).toEqual(['DELETE /users/me/connected-apps/app-1']);
});
