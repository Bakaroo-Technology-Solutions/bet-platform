import { expect, test, type Page } from '@playwright/test';

function accessToken(permissions: string[]) {
  const payload = btoa(JSON.stringify({ sub: 'admin-e2e', permissions }))
    .replace(/=/g, '').replace(/\+/g, '-').replace(/\//g, '_');
  return `test.${payload}.signature`;
}

async function connect(page: Page, permissions: string[]) {
  await page.goto('/admin/dashboard');
  await page.getByLabel('Admin access token').fill(accessToken(permissions));
  await page.getByRole('button', { name: 'Connect' }).click();
}

test('finance navigation and data remain hidden without finance permission', async ({ page }) => {
  await page.route('**/api/v1/admin/dashboard**', route => route.fulfill({
    json: { refreshedAtUtc: '2026-12-19T12:00:00Z', range: { from: '2026-12-19', to: '2026-12-19' }, metrics: {} },
  }));
  await connect(page, ['BETTING_READ']);

  expect(await page.evaluate(() => sessionStorage.getItem('sunset-admin-token'))).toBeNull();
  await expect(page.getByRole('button', { name: 'All Bets' })).toBeVisible();
  await expect(page.getByRole('button', { name: 'Financial Ledger' })).toHaveCount(0);
  await expect(page.getByRole('button', { name: 'Deposits' })).toHaveCount(0);
});

test('finance navigation is available to a ledger reader and loads server data', async ({ page }) => {
  let ledgerRequested = false;
  await page.route('**/api/v1/admin/finance/ledger**', route => {
    ledgerRequested = true;
    return route.fulfill({ json: { content: [], page: 0, size: 20, totalElements: 0, totalPages: 0 } });
  });
  await connect(page, ['FINANCE_LEDGER_READ']);

  await page.getByRole('button', { name: 'Financial Ledger' }).click();
  await expect(page.getByRole('heading', { name: 'Financial Ledger' })).toBeVisible();
  await expect.poll(() => ledgerRequested).toBe(true);
});
