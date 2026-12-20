import { useEffect, useMemo, useRef, useState } from 'react';
import type { FormEvent, ReactNode } from 'react';
import { ApiError, api, asList, localDate, money, newIdempotencyKey } from './api';
import type { Json } from './api';
import { translate, type Language } from './i18n';

type Section = 'sports' | 'live' | 'slip' | 'bets' | 'wallet' | 'notifications' | 'account' | 'help';
type EventRecord = Json & { id?: number; homeName?: string; awayName?: string; scheduledAtUtc?: string; status?: string; competitionName?: string; sportKey?: string };

function useRemote<T>(path: string | null, refresh: number) {
  const [data, setData] = useState<T | null>(null);
  const [error, setError] = useState('');
  const [loading, setLoading] = useState(false);
  useEffect(() => {
    let active = true;
    if (!path) { setData(null); setError(''); return () => { active = false; }; }
    setLoading(true); setError('');
    api.get<T>(path).then(value => { if (active) setData(value); })
      .catch(reason => { if (active) setError(reason instanceof Error ? reason.message : 'Unable to load data.'); })
      .finally(() => { if (active) setLoading(false); });
    return () => { active = false; };
  }, [path, refresh]);
  return { data, error, loading };
}

function useOnlineStatus() {
  const [online, setOnline] = useState(() => navigator.onLine);
  useEffect(() => {
    const onlineChanged = () => setOnline(navigator.onLine);
    window.addEventListener('online', onlineChanged);
    window.addEventListener('offline', onlineChanged);
    return () => {
      window.removeEventListener('online', onlineChanged);
      window.removeEventListener('offline', onlineChanged);
    };
  }, []);
  return online;
}

function ErrorBox({ message, retry }: { message: string; retry?: () => void }) {
  return <div className="error-box" role="alert"><span>{message}</span>{retry && <button className="button secondary small" onClick={retry}>Try again</button>}</div>;
}

function Notice({ children, tone = 'info' }: { children: ReactNode; tone?: 'info' | 'warning' }) {
  return <div className={`notice ${tone}`} role="note">{children}</div>;
}

function App() {
  const [section, setSection] = useState<Section>('sports');
  const [menuOpen, setMenuOpen] = useState(false);
  const [refresh, setRefresh] = useState(0);
  const [loggedIn, setLoggedIn] = useState(api.authenticated);
  const [language, setLanguage] = useState<Language>(() => localStorage.getItem('sunset-player-language') === 'am' ? 'am' : 'en');
  const [calendar, setCalendar] = useState(() => localStorage.getItem('sunset-player-calendar') ?? 'GREGORIAN');
  const [timeZone, setTimeZone] = useState(() => localStorage.getItem('sunset-player-timezone') || Intl.DateTimeFormat().resolvedOptions().timeZone || 'Africa/Addis_Ababa');
  useEffect(() => {
    if (!loggedIn) return;
    api.get<{ language?: string; calendar?: string; timeZone?: string }>('/api/v1/preferences/player').then(pref => {
      if (pref.language === 'en' || pref.language === 'am') { setLanguage(pref.language); localStorage.setItem('sunset-player-language', pref.language); }
      if (pref.calendar === 'GREGORIAN' || pref.calendar === 'ETHIOPIAN') { setCalendar(pref.calendar); localStorage.setItem('sunset-player-calendar', pref.calendar); }
      if (pref.timeZone) { setTimeZone(pref.timeZone); localStorage.setItem('sunset-player-timezone', pref.timeZone); }
    }).catch(() => { /* Keep device preferences when profile preferences are unavailable. */ });
  }, [loggedIn]);
  const [authMode, setAuthMode] = useState<'login' | 'register'>('login');
  const [toast, setToast] = useState('');
  const ping = (message: string) => { setToast(message); window.setTimeout(() => setToast(''), 4500); };
  const go = (next: Section) => { setSection(next); setMenuOpen(false); };
  const reload = () => setRefresh(value => value + 1);
  const savePreferences = async (next: { language?: Language; calendar?: string; timeZone?: string }) => {
    const nextLanguage = next.language ?? language; const nextCalendar = next.calendar ?? calendar; const nextTimeZone = next.timeZone ?? timeZone;
    setLanguage(nextLanguage); setCalendar(nextCalendar); setTimeZone(nextTimeZone);
    localStorage.setItem('sunset-player-language', nextLanguage); localStorage.setItem('sunset-player-calendar', nextCalendar); localStorage.setItem('sunset-player-timezone', nextTimeZone);
    if (api.authenticated) { try { await api.put('/api/v1/preferences/player', { language: nextLanguage, calendar: nextCalendar, timeZone: nextTimeZone }); } catch { ping('Display preferences could not be synchronized.'); } }
  };
  const signOut = async () => {
    try { await api.post('/api/v1/auth/logout'); } catch { /* Local logout still clears the in-memory session. */ }
    api.clear(); setLoggedIn(false); setSection('sports'); ping('You have signed out.');
  };

  return <div className="app-shell">
    <a className="skip-link" href="#main-content">{translate(language, 'skip')}</a>
    <header className="topbar">
      <a className="brand" href="#sports" onClick={event => { event.preventDefault(); go('sports'); }} aria-label="Sunset Bet home">SUNSET <b>BET</b></a>
      <button className="menu-toggle" aria-label={menuOpen ? 'Close navigation' : 'Open navigation'} aria-expanded={menuOpen} onClick={() => setMenuOpen(value => !value)}>{menuOpen ? 'Close' : 'Menu'}</button>
      <nav className={menuOpen ? 'nav open' : 'nav'} aria-label="Main navigation">
        <NavItem current={section} id="sports" onClick={go}>{translate(language, 'sports')}</NavItem>
        <NavItem current={section} id="live" onClick={go}>{translate(language, 'live')}</NavItem>
        <NavItem current={section} id="slip" onClick={go}>{translate(language, 'slip')}</NavItem>
        {loggedIn && <>
          <NavItem current={section} id="bets" onClick={go}>{translate(language, 'bets')}</NavItem>
          <NavItem current={section} id="wallet" onClick={go}>{translate(language, 'wallet')}</NavItem>
          <NavItem current={section} id="notifications" onClick={go}>{translate(language, 'notifications')}</NavItem>
          <NavItem current={section} id="account" onClick={go}>{translate(language, 'account')}</NavItem>
        </>}
        <NavItem current={section} id="help" onClick={go}>{translate(language, 'help')}</NavItem>
      </nav>
      <details className="display-preferences"><summary>{translate(language, 'language')}</summary><label>Language<select aria-label="Language" value={language} onChange={event => void savePreferences({ language: event.target.value as Language })}><option value="en">English</option><option value="am">አማርኛ</option></select></label><label>Calendar<select aria-label="Calendar preference" value={calendar} onChange={event => void savePreferences({ calendar: event.target.value })}><option value="GREGORIAN">Gregorian</option><option value="ETHIOPIAN">Ethiopian</option></select></label><label>Timezone<select aria-label="Timezone preference" value={timeZone} onChange={event => void savePreferences({ timeZone: event.target.value })}><option value={Intl.DateTimeFormat().resolvedOptions().timeZone}>Device local</option><option value="Africa/Addis_Ababa">Africa/Addis_Ababa</option><option value="UTC">UTC</option></select></label></details>
      {loggedIn ? <button className="button outline sign-in" onClick={signOut}>{translate(language, 'signOut')}</button> : <button className="button primary sign-in" onClick={() => { setAuthMode('login'); setSection('account'); }}>{translate(language, 'signIn')}</button>}
    </header>
    <main id="main-content">
      {!loggedIn && <Notice tone="warning">Development preview · ETB balances and payments are simulated. Real-money functionality is disabled.</Notice>}
      {section === 'sports' && <SportsPage key="sports" refresh={refresh} authenticated={loggedIn} selectSlip={() => go('slip')} onAuth={() => { setAuthMode('login'); go('account'); }} />}
      {section === 'live' && <SportsPage key="live" refresh={refresh} liveOnly authenticated={loggedIn} selectSlip={() => go('slip')} onAuth={() => { setAuthMode('login'); go('account'); }} />}
      {section === 'slip' && (loggedIn ? <BetSlipPage refresh={refresh} reload={reload} onReceipt={message => { ping(message); reload(); }} /> : <AuthGate onSignIn={() => { setAuthMode('login'); go('account'); }} />)}
      {section === 'bets' && loggedIn && <BetsPage refresh={refresh} />}
      {section === 'wallet' && loggedIn && <WalletPage refresh={refresh} reload={reload} />}
      {section === 'notifications' && loggedIn && <NotificationsPage refresh={refresh} />}
      {section === 'account' && (loggedIn ? <AccountPage refresh={refresh} signOut={signOut} /> : <AuthPage mode={authMode} setMode={setAuthMode} onLogin={() => { setLoggedIn(true); setSection('sports'); ping('Welcome to Sunset Bet.'); }} />)}
      {section === 'help' && <HelpPage />}
    </main>
    <footer className="footer"><span>© Sunset Bet · Ethiopia · ETB</span><span>Times shown in your local timezone · UTC timestamps are used by our services</span><button className="text-button" onClick={() => go('help')}>Responsible gambling</button></footer>
    <button className="refresh-fab" aria-label="Refresh current page" onClick={reload}>↻</button>
    {toast && <div className="toast" role="status">{toast}</div>}
  </div>;
}

function NavItem({ current, id, onClick, children }: { current: Section; id: Section; onClick: (id: Section) => void; children: ReactNode }) {
  return <button className={current === id ? 'nav-item active' : 'nav-item'} aria-current={current === id ? 'page' : undefined} onClick={() => onClick(id)}>{children}</button>;
}

function AuthGate({ onSignIn }: { onSignIn: () => void }) {
  return <section className="panel narrow"><h1>Sign in to continue</h1><p>Your bet slip is linked to your player account. Sign in to view selections and request a server quote.</p><button className="button primary" onClick={onSignIn}>Sign in</button></section>;
}

function SportsPage({ refresh, liveOnly = false, authenticated, selectSlip, onAuth }: { refresh: number; liveOnly?: boolean; authenticated: boolean; selectSlip: () => void; onAuth: () => void }) {
  const [query, setQuery] = useState('');
  const [status, setStatus] = useState(liveOnly ? 'LIVE' : 'SCHEDULED');
  const [selected, setSelected] = useState<EventRecord | null>(null);
  const endpoint = authenticated ? `/api/v1/player/sports/events?status=${encodeURIComponent(status)}&q=${encodeURIComponent(query)}&page=0&size=25` : null;
  const { data, error, loading } = useRemote<unknown>(endpoint, refresh);
  const events = useMemo(() => asList(data) as EventRecord[], [data]);
  useEffect(() => { setStatus(liveOnly ? 'LIVE' : 'SCHEDULED'); }, [liveOnly]);
  return <>
    <section className="hero-strip"><div><p className="kicker">ETHIOPIA · ETB</p><h1>Follow the game.<br /><em>Play on your terms.</em></h1><p>Sports and markets from authorized data feeds. No bet is guaranteed to return winnings.</p></div><div className="hero-mark" aria-hidden="true">SB</div></section>
    <section className="content-section">
      <div className="section-heading"><div><p className="kicker">SPORTS CENTRE</p><h2>{liveOnly ? 'Live scores' : 'Upcoming events'}</h2></div><div className="event-tools"><label className="sr-only" htmlFor="event-search">Search sports and competitions</label><input id="event-search" value={query} onChange={event => setQuery(event.target.value)} placeholder="Search teams or competitions" />{!liveOnly && <select aria-label="Event timing" value={status} onChange={event => setStatus(event.target.value)}><option value="SCHEDULED">Upcoming</option><option value="LIVE">Live</option></select>}</div></div>
      {!authenticated && <div className="panel public-panel"><h3>Browse sports</h3><p>Event browsing is available after sign in under the current player API access policy.</p><button className="button primary" onClick={onAuth}>Sign in to view events</button></div>}
      {authenticated && loading && <div className="loading" role="status">Loading events…</div>}
      {authenticated && error && <ErrorBox message={error} />}
      {authenticated && !loading && !error && events.length === 0 && <div className="empty">No {status === 'LIVE' ? 'live' : 'upcoming'} events are available right now.</div>}
      {authenticated && <div className="event-grid">{events.map((event, index) => <article className="event-card" key={String(event.id ?? index)}>
        <div className="event-meta"><span>{String(event.competitionName ?? event.sportKey ?? 'Football')}</span><span className={event.status === 'LIVE' ? 'live-pill' : 'status-pill'}>{String(event.status ?? 'SCHEDULED')}</span></div>
        <div className="teams"><strong>{String(event.homeName ?? 'Home')}</strong><span>vs</span><strong>{String(event.awayName ?? 'Away')}</strong></div>
        {event.status === 'LIVE' && <p className="score">{event.homeScore !== undefined && event.awayScore !== undefined ? `${String(event.homeScore)} – ${String(event.awayScore)}` : 'Live · score not available from the current event API'}</p>}
        <div className="event-meta"><time>{localDate(event.scheduledAtUtc)}</time><button className="text-button" onClick={() => setSelected(event)}>View markets →</button></div>
      </article>)}</div>}
    </section>
    {selected && <MarketDialog event={selected} onClose={() => setSelected(null)} onSelection={() => { setSelected(null); selectSlip(); }} />}
  </>;
}

function MarketDialog({ event, onClose, onSelection }: { event: EventRecord; onClose: () => void; onSelection: () => void }) {
  const online = useOnlineStatus();
  const { data, loading, error } = useRemote<unknown>(`/api/v1/player/events/${event.id}/odds`, 0);
  const markets = asList(data);
  useEffect(() => {
    const handleEscape = (keyEvent: KeyboardEvent) => { if (keyEvent.key === 'Escape') onClose(); };
    window.addEventListener('keydown', handleEscape);
    return () => window.removeEventListener('keydown', handleEscape);
  }, [onClose]);
  return <div className="modal-backdrop" role="presentation" onMouseDown={event => { if (event.target === event.currentTarget) onClose(); }}><section className="modal" role="dialog" aria-modal="true" aria-labelledby="market-title">
    <div className="modal-head"><div><p className="kicker">{String(event.competitionName ?? 'Football')}</p><h2 id="market-title">{String(event.homeName)} vs {String(event.awayName)}</h2></div><button className="icon-button" aria-label="Close markets" onClick={onClose}>×</button></div>
    {loading && <div className="loading">Loading current odds…</div>}{error && <ErrorBox message={error} />}
    {markets.map(market => <section className="market" key={String(market.marketId)}><div className="market-heading"><h3>{String(market.marketKey ?? market.marketType ?? 'Market')}</h3><span>{String(market.status ?? '')}</span></div><div className="outcome-grid">{asList(market.outcomes).map(outcome => {
      const expires = typeof outcome.expiresAt === 'string' ? Date.parse(outcome.expiresAt) : 0;
      const valid = online && Number(outcome.decimalOdds) > 1 && Number.isFinite(expires) && expires > Date.now() && market.status === 'OPEN';
      return <button className="outcome" key={String(outcome.outcomeId)} disabled={!valid} onClick={async () => {
        try { await api.post('/api/v1/player/bet-slip/selections', { outcomeId: outcome.outcomeId as number }); onSelection(); }
        catch (reason) { window.alert(reason instanceof Error ? reason.message : 'Could not add selection.'); }
      }}><span>{String(outcome.label ?? outcome.outcomeKey)}</span><b>{valid ? String(outcome.decimalOdds) : 'Unavailable'}</b></button>;
    })}</div><p className="fine-print">Prices can change. The backend validates current odds and market availability when you submit a bet.</p></section>)}
    {!loading && !error && markets.length === 0 && <div className="empty">No markets are available for this event.</div>}
  </section></div>;
}

function AuthPage({ mode, setMode, onLogin }: { mode: 'login' | 'register'; setMode: (mode: 'login' | 'register') => void; onLogin: () => void }) {
  const [error, setError] = useState(''); const [busy, setBusy] = useState(false); const [done, setDone] = useState('');
  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault(); setError(''); setDone(''); setBusy(true);
    const form = new FormData(event.currentTarget);
    try {
      if (mode === 'register') {
        await api.post('/api/v1/players/registration', {
          firstName: form.get('firstName'), lastName: form.get('lastName'), phoneNumber: form.get('phoneNumber'),
          email: form.get('email') || null, dateOfBirth: form.get('dateOfBirth'), password: form.get('password'),
          countryCode: form.get('countryCode') || 'ET', address: form.get('address'), preferredLanguage: form.get('preferredLanguage') || 'en',
          termsVersion: '1.0', privacyVersion: '1.0', termsAccepted: form.get('termsAccepted') === 'on', privacyAccepted: form.get('privacyAccepted') === 'on',
        });
        setDone('Registration received. Sign in after account setup. Identity checks must pass before betting.'); setMode('login');
      } else {
        const response = await api.post<{ accessToken: string; refreshToken: string }>('/api/v1/auth/login', { username: form.get('username'), password: form.get('password'), deviceName: 'Sunset Bet Web' });
        api.setTokens(response.accessToken, response.refreshToken); onLogin();
      }
    } catch (reason) { setError(reason instanceof Error ? reason.message : 'Unable to continue.'); }
    finally { setBusy(false); }
  }
  return <section className="panel auth-panel"><p className="kicker">PLAYER ACCOUNT</p><h1>{mode === 'login' ? 'Welcome back' : 'Create your account'}</h1>
    {done && <Notice>{done}</Notice>}{error && <ErrorBox message={error} />}
    <form className="form-grid" onSubmit={submit}>
      {mode === 'register' ? <>
        <label>First name<input name="firstName" autoComplete="given-name" required /></label><label>Last name<input name="lastName" autoComplete="family-name" required /></label>
        <label>Phone number<input name="phoneNumber" type="tel" placeholder="+251…" pattern="\+[1-9][0-9]{7,14}" autoComplete="tel" required /></label><label>Email (optional)<input name="email" type="email" autoComplete="email" /></label>
        <label>Date of birth<input name="dateOfBirth" type="date" autoComplete="bday" required /></label><label>Password<input name="password" type="password" autoComplete="new-password" minLength={12} required /></label>
        <label>Country<input name="countryCode" defaultValue="ET" maxLength={2} required /></label><label>Preferred language<select name="preferredLanguage" defaultValue="en"><option value="en">English</option><option value="am">አማርኛ</option></select></label>
        <label className="span-two">Address<textarea name="address" autoComplete="street-address" required rows={2} /></label>
        <label className="check span-two"><input name="termsAccepted" type="checkbox" required /> I accept the Terms and Conditions.</label>
        <label className="check span-two"><input name="privacyAccepted" type="checkbox" required /> I accept the Privacy Policy.</label>
        <p className="fine-print span-two">Phone verification alone does not establish identity. The compliance team reviews identity verification and eligibility.</p>
      </> : <>
        <label className="span-two">Phone or email<input name="username" autoComplete="username" required /></label>
        <label className="span-two">Password<input name="password" type="password" autoComplete="current-password" required /></label>
      </>}
      <button className="button primary span-two" disabled={busy}>{busy ? 'Please wait…' : mode === 'login' ? 'Sign in' : 'Create account'}</button>
    </form>
    <button className="text-button auth-switch" onClick={() => { setMode(mode === 'login' ? 'register' : 'login'); setError(''); setDone(''); }}>{mode === 'login' ? 'New to Sunset Bet? Create an account' : 'Already registered? Sign in'}</button>
  </section>;
}

function BetSlipPage({ refresh, reload, onReceipt }: { refresh: number; reload: () => void; onReceipt: (message: string) => void }) {
  const online = useOnlineStatus();
  const { data, loading, error } = useRemote<Json>('/api/v1/player/bet-slip', refresh);
  const [stake, setStake] = useState(''); const [quote, setQuote] = useState<Json | null>(null); const [message, setMessage] = useState(''); const [pendingKey, setPendingKey] = useState(''); const [busy, setBusy] = useState(false);
  const slip = quote ?? data ?? {}; const selections = asList(slip.selections);
  const getQuote = async () => { setMessage(''); try { setQuote(await api.post<Json>('/api/v1/player/bet-slip/quote', { stake })); } catch (reason) { setMessage(reason instanceof Error ? reason.message : 'Quote unavailable.'); } };
  const placeBet = async () => {
    setMessage(''); if (!online) { setMessage('Reconnect before placing a bet.'); return; }
    if (!quote || selections.length === 0) { setMessage('Request a fresh server quote before placing your bet.'); return; }
    const expired = selections.some(item => { const expires = typeof item.oddsExpireAt === 'string' ? Date.parse(item.oddsExpireAt) : 0; return !Number.isFinite(expires) || expires <= Date.now(); });
    if (expired) { setMessage('The quoted odds have expired. Request a new server quote.'); setQuote(null); return; }
    const changed = selections.some(item => String(item.quotedOdds) !== String(item.currentOdds));
    if (changed && !window.confirm('One or more odds have changed. Review and accept the updated prices to continue.')) return;
    const key = pendingKey || newIdempotencyKey('bet'); setPendingKey(key); setBusy(true);
    try {
      const receipt = await api.post<Json>('/api/v1/player/bet-slip/submit', {
        stake, confirmChangedOdds: changed, acceptedOdds: selections.map(item => ({ outcomeId: item.outcomeId, version: item.oddsVersion })), idempotencyKey: key,
      });
      setPendingKey(''); setQuote(null); setStake(''); onReceipt(`Bet accepted · ${String(receipt.receiptId)} · potential gross return ${money(receipt.potentialGrossReturns)}`);
    } catch (reason) { setMessage(reason instanceof Error ? reason.message : 'Bet was not accepted.'); if (reason instanceof ApiError && reason.status) setPendingKey(''); }
    finally { setBusy(false); }
  };
  const remove = async (id: unknown) => { try { await api.delete(`/api/v1/player/bet-slip/selections/${String(id)}`); setQuote(null); reload(); } catch (reason) { setMessage(reason instanceof Error ? reason.message : 'Unable to remove selection.'); } };
  const { data: eligibility } = useRemote<Json>('/api/v1/player/eligibility', refresh);
  return <section className="content-section"><div className="section-heading"><div><p className="kicker">YOUR BET</p><h1>Bet slip</h1></div></div>
    {loading && <div className="loading">Loading your slip…</div>}{error && <ErrorBox message={error} />}{message && <ErrorBox message={message} />}
    {eligibility && eligibility.eligibleToBet !== true && <Notice tone="warning">Your account is not currently eligible to bet. Review identity verification and account status.</Notice>}
    {!selections.length && !loading && <div className="empty">Choose an event and add an outcome to start a bet slip.</div>}
    <div className="slip-layout"><div>{selections.map(item => <article className="selection" key={String(item.outcomeId)}><div><strong>{String(item.event ?? item.market ?? 'Selection')}</strong><p>{String(item.outcome ?? '')} · Current price {String(item.currentOdds ?? item.quotedOdds ?? '—')}</p></div><button className="text-button danger-text" onClick={() => remove(item.outcomeId)}>Remove</button></article>)}</div>
      {selections.length > 0 && <aside className="quote-card"><label>Stake amount (ETB)<input inputMode="decimal" value={stake} onChange={event => { setStake(event.target.value); setPendingKey(''); }} placeholder="0.00" /></label><button className="button secondary full" disabled={!stake || !online || busy} onClick={getQuote}>Get server quote</button>
        {slip.potentialGrossReturns !== undefined && <div className="quote-values"><p><span>Combined odds</span><b>{String(slip.combinedOdds ?? '—')}</b></p><p><span>Potential gross return</span><b>{money(slip.potentialGrossReturns)}</b></p><p><span>Potential net winnings</span><b>{money(slip.potentialNetWinnings)}</b></p><small>Potential returns are not guaranteed. Actual settled returns may differ.</small></div>}
        <button className="button primary full" disabled={!quote || busy || !online || eligibility?.eligibleToBet !== true} onClick={placeBet}>{busy ? 'Submitting…' : 'Place bet'}</button>
        {!online && <p className="fine-print">Betting is disabled while offline.</p>}
      </aside>}
    </div>
  </section>;
}

function BetsPage({ refresh }: { refresh: number }) {
  const { data, error, loading } = useRemote<unknown>('/api/v1/player/bets?page=0&size=25', refresh);
  const bets = asList(data);
  return <section className="content-section"><p className="kicker">BETTING HISTORY</p><h1>My bets</h1>{loading && <div className="loading">Loading bets…</div>}{error && <ErrorBox message={error} />}
    {!loading && !error && !bets.length && <div className="empty">Your bet history will appear here after you place a bet.</div>}
    <div className="record-list">{bets.map((bet, index) => <article className="record" key={String(bet.id ?? index)}><div><strong>{String(bet.receiptId ?? 'Bet')}</strong><p>{String(bet.status ?? '')} · Stake {money(bet.stake, String(bet.currency ?? 'ETB'))}</p><small>{localDate(bet.placedAtUtc)}</small></div><div className="record-return">{bet.actualReturn !== null && bet.actualReturn !== undefined ? <><small>Settled return</small><b>{money(bet.actualReturn, String(bet.currency ?? 'ETB'))}</b></> : <><small>Potential gross return</small><b>{money(bet.potentialGrossReturns, String(bet.currency ?? 'ETB'))}</b><small>Not guaranteed</small></>}</div></article>)}</div>
  </section>;
}

function WalletPage({ refresh, reload }: { refresh: number; reload: () => void }) {
  const { data: wallet, error, loading } = useRemote<Json>('/api/v1/player/wallet', refresh);
  const { data: transactions } = useRemote<unknown>('/api/v1/player/wallet/transactions?page=0&size=25', refresh);
  const [message, setMessage] = useState(''); const [busy, setBusy] = useState(false); const [mode, setMode] = useState<'deposit' | 'withdraw' | null>(null);
  const [beneficiary, setBeneficiary] = useState(''); const [provider, setProvider] = useState(''); const [destination, setDestination] = useState(''); const [label, setLabel] = useState('');
  const pendingKey = useRef('');
  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault(); if (!mode) return; setBusy(true); setMessage('');
    const values = new FormData(event.currentTarget); const amount = values.get('amount');
    try {
      let beneficiaryId = beneficiary;
      if (mode === 'withdraw' && !beneficiaryId) {
        const created = await api.post<Json>('/api/v1/player/wallet/withdrawal-beneficiaries', { providerKey: provider, destinationToken: destination, label });
        beneficiaryId = String(created.id ?? created.beneficiaryId ?? ''); setBeneficiary(beneficiaryId);
        if (created.verified !== true && beneficiaryId) await api.post(`/api/v1/player/wallet/withdrawal-beneficiaries/${beneficiaryId}/verify`);
      }
      if (!pendingKey.current) pendingKey.current = newIdempotencyKey(mode);
      const result = mode === 'deposit'
        ? await api.post<Json>('/api/v1/player/wallet/deposits', { amount, idempotencyKey: pendingKey.current })
        : await api.post<Json>('/api/v1/player/wallet/withdrawals', { amount, beneficiaryId: Number(beneficiaryId), idempotencyKey: pendingKey.current });
      pendingKey.current = '';
      setMessage(`${mode === 'deposit' ? 'Deposit' : 'Withdrawal'} request created. Status: ${String(result.status ?? 'PENDING')}. Funds update only after required confirmation and review.`);
      setMode(null); setDestination(''); reload();
    } catch (reason) { if (reason instanceof ApiError && reason.status) pendingKey.current = ''; setMessage(reason instanceof Error ? reason.message : 'The request could not be submitted.'); }
    finally { setBusy(false); }
  }
  return <section className="content-section"><p className="kicker">ACCOUNT FUNDS</p><h1>Wallet</h1>
    <Notice tone="warning">Development preview · simulated ETB only. Deposits and withdrawals are not connected to live payment providers.</Notice>
    {loading && <div className="loading">Loading wallet…</div>}{error && <ErrorBox message={error} />}
    {wallet && <div className="balance-grid"><article className="balance-card"><span>Available balance</span><strong>{money(wallet.available, String(wallet.currency ?? 'ETB'))}</strong><small>Backend account balance</small></article><article className="balance-card"><span>Reserved funds</span><strong>{money(wallet.reserved, String(wallet.currency ?? 'ETB'))}</strong><small>Funds reserved for outstanding obligations</small></article></div>}
    <div className="button-row"><button className="button primary" onClick={() => setMode('deposit')}>Request deposit</button><button className="button secondary" onClick={() => setMode('withdraw')}>Request withdrawal</button></div>
    {message && <Notice>{message}</Notice>}
    {mode && <form className="panel form-grid transaction-form" onSubmit={submit}><div className="span-two"><h2>{mode === 'deposit' ? 'Deposit request' : 'Withdrawal request'}</h2></div><label>Amount (ETB)<input name="amount" inputMode="decimal" min="0.01" step="0.01" required /></label>
      {mode === 'withdraw' && !beneficiary && <><label>Payment provider<input value={provider} onChange={event => setProvider(event.target.value)} required /></label><label className="span-two">Verified destination token<input value={destination} onChange={event => setDestination(event.target.value)} autoComplete="off" required /><small>Use the token issued by your payment provider. Do not enter a password or card PIN.</small></label><label className="span-two">Beneficiary label<input value={label} onChange={event => setLabel(event.target.value)} required /></label></>}
      {mode === 'withdraw' && beneficiary && <label className="span-two">Verified beneficiary ID<input value={beneficiary} onChange={event => setBeneficiary(event.target.value)} required /></label>}
      <p className="fine-print span-two">Withdrawals require identity verification and backend approval. You never need to place additional bets to withdraw.</p><div className="button-row span-two"><button className="button primary" disabled={busy}>{busy ? 'Submitting…' : 'Submit request'}</button><button className="button outline" type="button" onClick={() => setMode(null)}>Cancel</button></div>
    </form>}
    <h2 className="subheading">Recent transactions</h2><div className="record-list">{asList(transactions).map((item, index) => <article className="record" key={String(item.id ?? index)}><div><strong>{String(item.transactionType ?? 'Transaction')}</strong><p>{String(item.sourceType ?? '')} · {localDate(item.createdAtUtc)}</p></div><b>{money(item.amount, String(item.currency ?? 'ETB'))}</b></article>)}</div>
  </section>;
}

function NotificationsPage({ refresh }: { refresh: number }) {
  const { data, error, loading } = useRemote<unknown>('/api/v1/player/notifications', refresh);
  return <section className="content-section"><p className="kicker">ACCOUNT UPDATES</p><h1>Notifications</h1>{loading && <div className="loading">Loading notifications…</div>}{error && <ErrorBox message={error} />}{!loading && !error && asList(data).length === 0 && <div className="empty">You have no notifications.</div>}{asList(data).map((item, index) => <article className="record" key={String(item.id ?? index)}><div><strong>{String(item.title ?? item.type ?? 'Update')}</strong><p>{String(item.message ?? '')}</p><small>{localDate(item.createdAtUtc)}</small></div></article>)}</section>;
}

function AccountPage({ refresh, signOut }: { refresh: number; signOut: () => void }) {
  const { data: eligibility, error: eligibilityError, loading } = useRemote<Json>('/api/v1/player/eligibility', refresh);
  const { data: sessions, error: sessionsError } = useRemote<unknown>('/api/v1/auth/sessions', refresh);
  const [message, setMessage] = useState(''); const [resetNotice, setResetNotice] = useState('');
  const resetRequest = async (event: FormEvent<HTMLFormElement>) => { event.preventDefault(); const values = new FormData(event.currentTarget); try { const result = await api.post<Json>('/api/v1/auth/password-reset', { usernameOrEmail: values.get('usernameOrEmail') }); setResetNotice(String(result.message ?? 'If your account can be verified, reset instructions will be sent.')); } catch (reason) { setResetNotice(reason instanceof Error ? reason.message : 'Unable to request password reset.'); } };
  const revoke = async (id: unknown) => { try { await api.delete(`/api/v1/auth/sessions/${String(id)}`); setMessage('Session revoked.'); } catch (reason) { setMessage(reason instanceof Error ? reason.message : 'Unable to revoke session.'); } };
  return <section className="content-section"><p className="kicker">YOUR ACCOUNT</p><h1>Account management</h1>
    {loading && <div className="loading">Checking account status…</div>}{eligibilityError && <ErrorBox message={eligibilityError} />}
    {eligibility && <article className="panel"><h2>Identity and eligibility</h2><p><b>Account:</b> {String(eligibility.playerStatus ?? '—')} · <b>Identity:</b> {String(eligibility.identityStatus ?? '—')}</p><p>{eligibility.eligibleToBet === true ? 'Eligible to bet under current rules.' : 'Betting is unavailable until identity, age, and account checks pass.'}</p>{Array.isArray(eligibility.reasons) && <ul>{eligibility.reasons.map(reason => <li key={String(reason)}>{String(reason)}</li>)}</ul>}<small>Phone verification alone does not establish identity. Identity document submission is not available through the current player API.</small></article>}
    <article className="panel"><h2>Password reset</h2><form className="inline-form" onSubmit={resetRequest}><label>Email or phone<input name="usernameOrEmail" required autoComplete="username" /></label><button className="button secondary">Request reset instructions</button></form>{resetNotice && <p role="status">{resetNotice}</p>}</article>
    <article className="panel"><h2>Active sessions</h2>{sessionsError && <ErrorBox message={sessionsError} />}{asList(sessions).map((session, index) => <div className="record" key={String(session.sessionId ?? index)}><div><strong>{String(session.deviceName ?? 'Signed-in device')}</strong><p>{String(session.createdAt ?? session.issuedAt ?? '')}</p></div><button className="button outline small" onClick={() => revoke(session.sessionId)}>Revoke</button></div>)}<button className="button danger" onClick={async () => { try { await api.post('/api/v1/auth/logout-all'); api.clear(); signOut(); } catch (reason) { setMessage(reason instanceof Error ? reason.message : 'Unable to revoke sessions.'); } }}>Sign out all sessions</button></article>
    <article className="panel"><h2>Profile</h2><p>Profile editing is not available from the current backend API. Contact support through the official Sunset Bet channel to correct account details.</p></article>
    {message && <Notice>{message}</Notice>}
  </section>;
}

function HelpPage() {
  return <section className="content-section help-grid"><article className="panel"><p className="kicker">PLAY ON YOUR TERMS</p><h1>Help &amp; responsible gambling</h1><p>Betting should be entertainment, not a way to make money. Take a break when you need one. No bet is guaranteed to return winnings.</p><h2>Account safety</h2><p>Use the official Sunset Bet support channel for account help, self-exclusion, or help with betting-related harm. Responsible-gambling controls must be enforced by the backend before betting can continue.</p><Notice tone="warning">Responsible-gambling limit settings and self-exclusion requests are not exposed by the current player API. Contact the operator’s official support channel for help.</Notice></article><article className="panel"><h2>How returns work</h2><p>Potential returns shown before settlement are estimates based on the server quote. They are not guaranteed. Settled returns appear in bet history after the official result and settlement are processed.</p><h2>Payments</h2><p>Wallet balances come from the server. A deposit is credited only after provider confirmation or required review. A withdrawal is not complete until reliable payment confirmation is received.</p></article></section>;
}

export default App;
