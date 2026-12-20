import { expect, test, type Page } from '@playwright/test';

const login = { accessToken: 'test-access', refreshToken: 'test-refresh', tokenType: 'Bearer', expiresIn: 900 };

async function signIn(page: Page) {
  await page.route('**/api/v1/auth/login', route => route.fulfill({ json: login }));
  await page.route('**/api/v1/player/sports/events**', route => route.fulfill({ json: [] }));
  await page.goto('/');
  await page.getByRole('button', { name: 'Sign in' }).click();
  await page.getByLabel('Phone or email').fill('+251911111111');
  await page.getByLabel('Password', { exact: true }).fill('StrongPassphrase!25');
  await page.getByRole('button', { name: 'Sign in', exact: true }).last().click();
  await expect(page.getByRole('heading', { name: /Follow the game/i })).toBeVisible();
}

test('registration collects required details and legal acceptance', async ({ page }) => {
  await page.route('**/api/v1/players/registration', async route => {
    const body = route.request().postDataJSON();
    expect(body.countryCode).toBe('ET');
    expect(body.termsAccepted).toBe(true);
    expect(body.privacyAccepted).toBe(true);
    await route.fulfill({ status: 201, json: { playerId: 14, status: 'PENDING_VERIFICATION', identityStatus: 'PENDING' } });
  });
  await page.goto('/');
  await page.getByRole('button', { name: 'Sign in' }).click();
  await page.getByRole('button', { name: /create an account/i }).click();
  await page.getByLabel('First name').fill('Aster');
  await page.getByLabel('Last name').fill('Bekele');
  await page.getByLabel('Phone number').fill('+251911111111');
  await page.getByLabel('Date of birth').fill('1995-05-11');
  await page.getByLabel('Password').fill('StrongPassphrase!25');
  await page.getByLabel('Address').fill('Addis Ababa');
  await page.getByLabel('I accept the Terms and Conditions.').check();
  await page.getByLabel('I accept the Privacy Policy.').check();
  await page.getByRole('button', { name: 'Create account', exact: true }).click();
  await expect(page.getByText(/Registration received/)).toBeVisible();
  await expect(page.getByText(/Phone verification alone does not establish identity/)).toBeVisible();
});

test('server quote and changed-price confirmation are required before acceptance', async ({ page }) => {
  await signIn(page);
  const expiry = new Date(Date.now() + 60_000).toISOString();
  const selection = { outcomeId: 51, event: 'Saint George vs Fasil Kenema', market: 'Full-time result', outcome: 'Home', quotedOdds: 1.8, currentOdds: 2, oddsVersion: 8, oddsExpireAt: expiry };
  let quoted = false;
  await page.route('**/api/v1/player/sports/events**', route => route.fulfill({ json: [{ id: 9, homeName: 'Saint George', awayName: 'Fasil Kenema', scheduledAtUtc: expiry, status: 'SCHEDULED', competitionName: 'Ethiopian Premier League' }] }));
  await page.route('**/api/v1/player/events/9/odds', route => route.fulfill({ json: [{ marketId: 5, marketKey: 'Full-time result', status: 'OPEN', outcomes: [{ outcomeId: 51, label: 'Home', decimalOdds: 2, expiresAt: expiry }] }] }));
  await page.route('**/api/v1/player/bet-slip/selections', route => route.fulfill({ json: { selections: [selection] } }));
  await page.route('**/api/v1/player/bet-slip', route => route.fulfill({ json: { selections: [selection] } }));
  await page.route('**/api/v1/player/eligibility', route => route.fulfill({ json: { eligibleToBet: true, eligibleForRealMoney: false, playerStatus: 'ACTIVE', identityStatus: 'VERIFIED', reasons: [] } }));
  await page.route('**/api/v1/player/bet-slip/quote', route => { quoted = true; return route.fulfill({ json: { selections: [selection], combinedOdds: 2, potentialGrossReturns: 200, potentialNetWinnings: 100, currency: 'ETB' } }); });
  await page.route('**/api/v1/player/bet-slip/submit', route => {
    expect(quoted).toBe(true);
    const body = route.request().postDataJSON();
    expect(body.confirmChangedOdds).toBe(true);
    expect(body.acceptedOdds[0].version).toBe(8);
    return route.fulfill({ json: { receiptId: 'SB-0000000001', stake: 100, currency: 'ETB', potentialGrossReturns: 200, potentialNetWinnings: 100 } });
  });
  await page.getByRole('button', { name: 'View markets' }).click();
  await page.getByRole('button', { name: /Home\s+2/ }).click();
  await page.getByRole('button', { name: 'Bet slip', exact: true }).click();
  await page.getByLabel('Stake amount (ETB)').fill('100');
  await page.getByRole('button', { name: 'Get server quote' }).click();
  await expect(page.getByText(/Potential gross return/)).toBeVisible();
  page.on('dialog', dialog => dialog.accept());
  await page.getByRole('button', { name: 'Place bet' }).click();
  await expect(page.getByRole('status')).toContainText('Bet accepted');
});

test('expired prices and disconnection disable market selection', async ({ page }) => {
  await signIn(page);
  await page.route('**/api/v1/player/sports/events**', route => route.fulfill({ json: [{ id: 10, homeName: 'Live Home', awayName: 'Live Away', scheduledAtUtc: new Date().toISOString(), status: 'LIVE' }] }));
  await page.route('**/api/v1/player/events/10/odds', route => route.fulfill({ json: [{ marketId: 5, marketKey: 'Full-time result', status: 'OPEN', outcomes: [
    { outcomeId: 61, label: 'Home', decimalOdds: 2, expiresAt: new Date(Date.now() + 60_000).toISOString() },
    { outcomeId: 62, label: 'Away', decimalOdds: 2.4, expiresAt: new Date(Date.now() - 1000).toISOString() },
  ] }] }));
  await page.getByRole('button', { name: 'Live', exact: true }).click();
  await expect(page.getByText(/score not available from the current event API/i)).toBeVisible();
  await page.getByRole('button', { name: 'View markets' }).click();
  const currentPrice = page.getByRole('button', { name: /Home\s+2/ });
  await expect(currentPrice).toBeEnabled();
  await expect(page.getByRole('button', { name: /Away\s+Unavailable/ })).toBeDisabled();
  await page.setOffline(true);
  await expect(currentPrice).toBeDisabled();
});
