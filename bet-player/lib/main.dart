import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:flutter/material.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'l10n/sunset_localizations.dart';

const _navy = Color(0xFF101D33);
const _orange = Color(0xFFE87532);
const _apiRoot = String.fromEnvironment(
  'API_BASE_URL',
  defaultValue: 'http://10.0.2.2:8080',
);

String _formatEtb(dynamic value) {
  final raw = value?.toString() ?? '';
  if (!RegExp(r'^-?\d+(\.\d+)?$').hasMatch(raw)) return '— ETB';
  final parts = raw.split('.');
  final grouped = parts.first.replaceAllMapped(RegExp(r'\B(?=(\d{3})+(?!\d))'), (m) => ',');
  final fraction = parts.length > 1 ? parts[1].padRight(2, '0') : '00';
  return '$grouped.${fraction.substring(0, fraction.length < 2 ? fraction.length : 2)} ETB';
}

void main() => runApp(const SunsetBetApp());

class ApiFailure implements Exception {
  ApiFailure(this.message, {this.statusCode});
  final String message;
  final int? statusCode;
  @override
  String toString() => message;
}

class PlayerApi {
  PlayerApi()
    : _client = HttpClient()..connectionTimeout = const Duration(seconds: 8);
  final HttpClient _client;
  String? accessToken;
  String? refreshToken;
  String language = 'en';
  String calendar = 'GREGORIAN';
  bool online = true;

  Future<dynamic> get(String path) => _send('GET', path);
  Future<dynamic> post(String path, [Map<String, dynamic>? body]) =>
      _send('POST', path, body: body);
  Future<dynamic> put(String path, [Map<String, dynamic>? body]) =>
      _send('PUT', path, body: body);
  Future<dynamic> delete(String path) => _send('DELETE', path);

  Future<dynamic> _send(
    String method,
    String path, {
    Map<String, dynamic>? body,
    String? idempotencyKey,
    bool retry = true,
  }) async {
    try {
      final uri = Uri.parse('$_apiRoot$path');
      final request = await _client
          .openUrl(method, uri)
          .timeout(const Duration(seconds: 12));
      request.headers.set(HttpHeaders.acceptHeader, 'application/json');
      request.headers.set(HttpHeaders.acceptLanguageHeader, language);
      request.headers.set(HttpHeaders.contentTypeHeader, 'application/json');
      if (accessToken != null)
        request.headers.set(
          HttpHeaders.authorizationHeader,
          'Bearer $accessToken',
        );
      if (idempotencyKey != null)
        request.headers.set('Idempotency-Key', idempotencyKey);
      if (body != null) request.write(jsonEncode(body));
      final response = await request.close().timeout(
        const Duration(seconds: 15),
      );
      final text = await response
          .transform(utf8.decoder)
          .join()
          .timeout(const Duration(seconds: 10));
      if (response.statusCode == 401 &&
          retry &&
          refreshToken != null &&
          path != '/api/v1/auth/refresh') {
        await _refresh();
        return _send(
          method,
          path,
          body: body,
          idempotencyKey: idempotencyKey,
          retry: false,
        );
      }
      if (response.statusCode < 200 || response.statusCode >= 300) {
        online = true;
        String message = 'Request failed (${response.statusCode}).';
        try {
          final parsed = jsonDecode(text);
          if (parsed is Map && parsed['message'] is String)
            message = parsed['message'] as String;
          if (parsed is Map && parsed['detail'] is String)
            message = parsed['detail'] as String;
        } catch (_) {}
        throw ApiFailure(message, statusCode: response.statusCode);
      }
      online = true;
      if (text.isEmpty) return null;
      return jsonDecode(text);
    } on SocketException {
      online = false;
      throw ApiFailure(
        'You are offline. Reconnect to refresh data or place a bet.',
      );
    } on TimeoutException {
      online = false;
      throw ApiFailure(
        'The network is taking too long. Check your connection and retry.',
      );
    } on HttpException {
      online = false;
      throw ApiFailure(
        'Could not reach Sunset Bet. Check your connection and retry.',
      );
    }
  }

  Future<void> _refresh() async {
    final response = await _send(
      'POST',
      '/api/v1/auth/refresh',
      body: {'refreshToken': refreshToken, 'deviceName': 'Sunset Bet Android'},
      retry: false,
    );
    if (response is Map) {
      accessToken = response['accessToken'] as String?;
      refreshToken = response['refreshToken'] as String?;
    }
  }

  void clearSession() {
    accessToken = null;
    refreshToken = null;
  }

  void close() => _client.close(force: true);
}

class SunsetBetApp extends StatefulWidget {
  const SunsetBetApp({super.key});
  @override
  State<SunsetBetApp> createState() => _SunsetBetAppState();
}

class _SunsetBetAppState extends State<SunsetBetApp> {
  final PlayerApi api = PlayerApi();
  int tab = 0;
  bool loggedIn = false;
  bool registering = false;
  String language = 'en';
  String calendar = 'GREGORIAN';
  String timeZone = 'Africa/Addis_Ababa';
  String notice = '';
  @override
  void dispose() {
    api.close();
    super.dispose();
  }

  void connected() {
    if (mounted)
      setState(() {
        loggedIn = true;
        notice = '';
        tab = 0;
      });
      api.get('/api/v1/preferences/player').then((value) {
      if (!mounted || value is! Map) return;
      final savedLanguage = value['language'];
      final savedCalendar = value['calendar'];
      final savedTimeZone = value['timeZone'];
      setState(() {
        if (savedLanguage == 'en' || savedLanguage == 'am') language = savedLanguage as String;
        if (savedCalendar == 'GREGORIAN' || savedCalendar == 'ETHIOPIAN') calendar = savedCalendar as String;
        if (savedTimeZone is String) timeZone = savedTimeZone;
        api.language = language;
        api.calendar = calendar;
      });
    }).catchError((_) {});
  }

  void showMessage(String text) {
    if (mounted) setState(() => notice = text);
  }

  Future<void> updateDisplayPreferences({String? nextLanguage, String? nextCalendar, String? nextTimeZone}) async {
    setState(() {
      language = nextLanguage ?? language;
      calendar = nextCalendar ?? calendar;
      timeZone = nextTimeZone ?? timeZone;
      api.language = language;
      api.calendar = calendar;
    });
    if (loggedIn) {
      try { await api.put('/api/v1/preferences/player', {'language': language, 'calendar': calendar, 'timeZone': timeZone}); }
      catch (_) { showMessage('Could not synchronize display preferences.'); }
    }
  }

  Future<void> logout() async {
    try {
      await api.post('/api/v1/auth/logout');
    } catch (_) {}
    api.clearSession();
    if (mounted)
      setState(() {
        loggedIn = false;
        tab = 0;
      });
  }

  @override
  Widget build(BuildContext context) => MaterialApp(
    title: 'Sunset Bet',
    locale: Locale(language),
    supportedLocales: const [Locale('en'), Locale('am')],
    localizationsDelegates: GlobalMaterialLocalizations.delegates,
    debugShowCheckedModeBanner: false,
    theme: ThemeData(
      colorScheme: ColorScheme.fromSeed(
        seedColor: _orange,
        primary: _orange,
        secondary: _navy,
      ),
      scaffoldBackgroundColor: const Color(0xFFF4F6F8),
      useMaterial3: true,
      appBarTheme: const AppBarTheme(
        backgroundColor: _navy,
        foregroundColor: Colors.white,
      ),
      cardTheme: CardThemeData(
        elevation: 0,
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.circular(14),
          side: const BorderSide(color: Color(0xFFE3E7ED)),
        ),
      ),
      inputDecorationTheme: const InputDecorationTheme(
        border: OutlineInputBorder(),
        filled: true,
        fillColor: Colors.white,
      ),
    ),
    home: loggedIn
        ? PlayerShell(
            api: api,
            language: language,
            onLanguage: (value) => updateDisplayPreferences(nextLanguage: value),
            calendar: calendar,
            timeZone: timeZone,
            onCalendar: (value) => updateDisplayPreferences(nextCalendar: value),
            onTimeZone: (value) => updateDisplayPreferences(nextTimeZone: value),
            tab: tab,
            onTab: (value) => setState(() => tab = value),
            onLogout: logout,
          )
        : AuthScreen(
            api: api,
            registering: registering,
            onMode: (value) => setState(() => registering = value),
            onSuccess: connected,
          ),
  );
}

class AuthScreen extends StatefulWidget {
  const AuthScreen({
    super.key,
    required this.api,
    required this.registering,
    required this.onMode,
    required this.onSuccess,
  });
  final PlayerApi api;
  final bool registering;
  final ValueChanged<bool> onMode;
  final VoidCallback onSuccess;
  @override
  State<AuthScreen> createState() => _AuthScreenState();
}

class _AuthScreenState extends State<AuthScreen> {
  final form = GlobalKey<FormState>();
  final fields = List.generate(12, (_) => TextEditingController());
  bool busy = false;
  bool terms = false;
  bool privacy = false;
  String? error;
  @override
  void dispose() {
    for (final c in fields) {
      c.dispose();
    }
    super.dispose();
  }

  Future<void> submit() async {
    if (!(form.currentState?.validate() ?? false)) return;
    if (widget.registering && (!terms || !privacy)) {
      setState(
        () => error = 'Accept the terms and privacy notice to continue.',
      );
      return;
    }
    setState(() {
      busy = true;
      error = null;
    });
    try {
      if (widget.registering) {
        await widget.api.post('/api/v1/players/registration', {
          'firstName': fields[0].text.trim(),
          'lastName': fields[1].text.trim(),
          'phoneNumber': fields[2].text.trim(),
          'email': fields[3].text.trim().isEmpty ? null : fields[3].text.trim(),
          'dateOfBirth': fields[4].text,
          'password': fields[5].text,
          'countryCode': 'ET',
          'address': fields[6].text.trim(),
          'preferredLanguage': fields[7].text.trim().isEmpty
              ? 'en'
              : fields[7].text.trim(),
          'termsVersion': '1.0',
          'privacyVersion': '1.0',
          'termsAccepted': terms,
          'privacyAccepted': privacy,
        });
        if (mounted) {
          widget.onMode(false);
          setState(
            () => error = 'Registration received. Sign in after account setup; identity checks are required before betting.',
          );
        }
      } else {
        final result = await widget.api.post('/api/v1/auth/login', {
          'username': fields[8].text.trim(),
          'password': fields[9].text,
          'deviceName': 'Sunset Bet Android',
        });
        widget.api.accessToken = result['accessToken'] as String?;
        widget.api.refreshToken = result['refreshToken'] as String?;
        if (widget.api.accessToken == null)
          throw ApiFailure('The sign-in response was incomplete.');
        widget.onSuccess();
      }
    } catch (e) {
      if (mounted) setState(() => error = e.toString());
    } finally {
      if (mounted) setState(() => busy = false);
    }
  }

  String? requiredValue(String? value) =>
      (value == null || value.trim().isEmpty)
      ? 'This field is required.'
      : null;
  @override
  Widget build(BuildContext context) => Scaffold(
    body: SafeArea(
      child: Center(
        child: SingleChildScrollView(
          padding: const EdgeInsets.all(24),
          child: ConstrainedBox(
            constraints: const BoxConstraints(maxWidth: 440),
            child: Form(
              key: form,
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  const CircleAvatar(
                    radius: 31,
                    backgroundColor: _navy,
                    child: Text(
                      'S',
                      style: TextStyle(
                        color: _orange,
                        fontSize: 30,
                        fontWeight: FontWeight.bold,
                      ),
                    ),
                  ),
                  const SizedBox(height: 14),
                  const Text(
                    'SUNSET BET',
                    textAlign: TextAlign.center,
                    style: TextStyle(
                      fontSize: 24,
                      fontWeight: FontWeight.w800,
                      color: _navy,
                    ),
                  ),
                  const SizedBox(height: 6),
                  Text(
                    widget.registering
                        ? 'Create your player account'
                        : 'Sign in to your account',
                    textAlign: TextAlign.center,
                  ),
                  const SizedBox(height: 22),
                  if (widget.registering) ...[
                    TextFormField(
                      controller: fields[0],
                      decoration: const InputDecoration(
                        labelText: 'First name',
                      ),
                      validator: requiredValue,
                    ),
                    const SizedBox(height: 12),
                    TextFormField(
                      controller: fields[1],
                      decoration: const InputDecoration(labelText: 'Last name'),
                      validator: requiredValue,
                    ),
                    const SizedBox(height: 12),
                    TextFormField(
                      controller: fields[2],
                      keyboardType: TextInputType.phone,
                      decoration: const InputDecoration(
                        labelText: 'Phone number',
                        hintText: '+251...',
                      ),
                      validator: (v) =>
                          (v == null ||
                              !RegExp(r'^\+[1-9][0-9]{7,14}$').hasMatch(v))
                          ? 'Use international format, e.g. +251…'
                          : null,
                    ),
                    const SizedBox(height: 12),
                    TextFormField(
                      controller: fields[3],
                      keyboardType: TextInputType.emailAddress,
                      decoration: const InputDecoration(
                        labelText: 'Email (optional)',
                      ),
                    ),
                    const SizedBox(height: 12),
                    TextFormField(
                      controller: fields[4],
                      keyboardType: TextInputType.datetime,
                      decoration: const InputDecoration(
                        labelText: 'Date of birth',
                        hintText: 'YYYY-MM-DD',
                      ),
                      validator: (v) =>
                          (v == null ||
                              !RegExp(r'^\d{4}-\d{2}-\d{2}$').hasMatch(v))
                          ? 'Enter date as YYYY-MM-DD'
                          : null,
                    ),
                    const SizedBox(height: 12),
                    TextFormField(
                      controller: fields[5],
                      obscureText: true,
                      decoration: const InputDecoration(
                        labelText: 'Password (12 characters minimum)',
                      ),
                      validator: (v) => v == null || v.length < 12
                          ? 'Use at least 12 characters.'
                          : null,
                    ),
                    const SizedBox(height: 12),
                    TextFormField(
                      controller: fields[6],
                      maxLines: 2,
                      decoration: const InputDecoration(labelText: 'Address'),
                      validator: requiredValue,
                    ),
                    const SizedBox(height: 12),
                    DropdownButtonFormField<String>(
                      value: fields[7].text.isEmpty ? 'en' : fields[7].text,
                      decoration: const InputDecoration(labelText: 'Preferred language'),
                      items: const [DropdownMenuItem(value: 'en', child: Text('English')), DropdownMenuItem(value: 'am', child: Text('አማርኛ'))],
                      onChanged: (value) => fields[7].text = value ?? 'en',
                    ),
                    CheckboxListTile(
                      value: terms,
                      onChanged: (v) => setState(() => terms = v ?? false),
                      contentPadding: EdgeInsets.zero,
                      title: const Text(
                        'I accept the Terms and Conditions',
                        style: TextStyle(fontSize: 14),
                      ),
                    ),
                    CheckboxListTile(
                      value: privacy,
                      onChanged: (v) => setState(() => privacy = v ?? false),
                      contentPadding: EdgeInsets.zero,
                      title: const Text(
                        'I accept the Privacy Policy',
                        style: TextStyle(fontSize: 14),
                      ),
                    ),
                    const Text(
                      'Phone verification alone does not confirm identity. Betting remains unavailable until eligibility checks pass.',
                      style: TextStyle(fontSize: 12, color: Colors.black54),
                    ),
                  ] else ...[
                    TextFormField(
                      controller: fields[8],
                      keyboardType: TextInputType.emailAddress,
                      decoration: const InputDecoration(
                        labelText: 'Phone or email',
                      ),
                      validator: requiredValue,
                    ),
                    const SizedBox(height: 12),
                    TextFormField(
                      controller: fields[9],
                      obscureText: true,
                      decoration: const InputDecoration(labelText: 'Password'),
                      validator: requiredValue,
                    ),
                  ],
                  if (error != null) ...[
                    const SizedBox(height: 12),
                    Semantics(
                      liveRegion: true,
                      child: Text(
                        error!,
                        style: TextStyle(
                          color: Theme.of(context).colorScheme.error,
                        ),
                      ),
                    ),
                  ],
                  const SizedBox(height: 18),
                  FilledButton(
                    onPressed: busy ? null : submit,
                    child: busy
                        ? const SizedBox(
                            width: 20,
                            height: 20,
                            child: CircularProgressIndicator(
                              strokeWidth: 2,
                              color: Colors.white,
                            ),
                          )
                        : Text(
                            widget.registering ? 'Create account' : 'Sign in',
                          ),
                  ),
                  TextButton(
                    onPressed: busy
                        ? null
                        : () => widget.onMode(!widget.registering),
                    child: Text(
                      widget.registering
                          ? 'Already have an account? Sign in'
                          : 'New to Sunset Bet? Create account',
                    ),
                  ),
                  const SizedBox(height: 4),
                  const Text(
                    'ETB · Ethiopia · Development environment · simulated events and funds',
                    textAlign: TextAlign.center,
                    style: TextStyle(fontSize: 11, color: Colors.black54),
                  ),
                ],
              ),
            ),
          ),
        ),
      ),
    ),
  );
}

class PlayerShell extends StatefulWidget {
  const PlayerShell({
    super.key,
    required this.api,
    required this.language,
    required this.onLanguage,
    required this.calendar,
    required this.timeZone,
    required this.onCalendar,
    required this.onTimeZone,
    required this.tab,
    required this.onTab,
    required this.onLogout,
  });
  final PlayerApi api;
  final String language;
  final ValueChanged<String> onLanguage;
  final String calendar;
  final String timeZone;
  final ValueChanged<String> onCalendar;
  final ValueChanged<String> onTimeZone;
  final int tab;
  final ValueChanged<int> onTab;
  final VoidCallback onLogout;
  @override
  State<PlayerShell> createState() => _PlayerShellState();
}

class _PlayerShellState extends State<PlayerShell> {
  String? error;
  bool busy = false;
  dynamic eligibility;
  int refreshSequence = 0;
  Future<dynamic> request(Future<dynamic> Function() action) async {
    setState(() {
      busy = true;
      error = null;
    });
    try {
      return await action();
    } catch (e) {
      setState(() => error = e.toString());
      return null;
    } finally {
      if (mounted) setState(() => busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final titles = ['Home', 'Sports', 'Bet slip', 'My bets', 'Wallet', 'More'];
    final pages = <Widget>[
      HomePage(
        key: ValueKey('home-$refreshSequence'),
        api: widget.api,
        onSports: () => widget.onTab(1),
        onNotification: () => widget.onTab(5),
      ),
      SportsPage(key: ValueKey('sports-$refreshSequence'), api: widget.api),
      BetSlipPage(
        key: ValueKey('slip-$refreshSequence'),
        api: widget.api,
        eligibility: eligibility,
        loadEligibility: () async {
          eligibility = await request(
            () => widget.api.get('/api/v1/player/eligibility'),
          );
          if (mounted) setState(() {});
        },
      ),
      DataPage(
        key: ValueKey('bets-$refreshSequence'),
        title: 'My bets',
        endpoint: '/api/v1/player/bets',
        api: widget.api,
        empty: 'Your bet history will appear here after you place a bet.',
      ),
      WalletPage(key: ValueKey('wallet-$refreshSequence'), api: widget.api),
      MorePage(
        key: ValueKey('more-$refreshSequence'),
        api: widget.api,
        onLogout: widget.onLogout,
      ),
    ];
    return Scaffold(
      appBar: AppBar(
        title: Text(localized(widget.language, titles[widget.tab])),
        actions: [
          PopupMenuButton<String>(tooltip: 'Display preferences', icon: const Icon(Icons.translate), onSelected: (value) { if (value == 'en' || value == 'am') widget.onLanguage(value); else if (value.startsWith('calendar:')) widget.onCalendar(value.substring(9)); else if (value.startsWith('timezone:')) widget.onTimeZone(value.substring(9)); }, itemBuilder: (_) => [const PopupMenuItem(value: 'en', child: Text('English')), const PopupMenuItem(value: 'am', child: Text('አማርኛ')), const PopupMenuDivider(), PopupMenuItem(value: 'calendar:${widget.calendar == 'GREGORIAN' ? 'ETHIOPIAN' : 'GREGORIAN'}', child: Text(widget.calendar == 'GREGORIAN' ? 'Use Ethiopian calendar' : 'Use Gregorian calendar')), const PopupMenuItem(value: 'timezone:Africa/Addis_Ababa', child: Text('Timezone: Africa/Addis_Ababa')), const PopupMenuItem(value: 'timezone:UTC', child: Text('Timezone: UTC'))]),
          IconButton(
            tooltip: 'Refresh',
            onPressed: () => setState(() => refreshSequence++),
            icon: const Icon(Icons.refresh),
          ),
        ],
      ),
      body: Column(
        children: [
          if (!widget.api.online)
            const MaterialBanner(
              content: Text(
                'Offline · betting is disabled until connection is restored.',
              ),
              leading: Icon(Icons.wifi_off),
              actions: [SizedBox.shrink()],
            ),
          if (error != null)
            MaterialBanner(
              content: Text(error!),
              leading: const Icon(Icons.cloud_off),
              actions: [
                TextButton(
                  onPressed: () => setState(() => error = null),
                  child: const Text('Dismiss'),
                ),
              ],
            ),
          Expanded(child: pages[widget.tab]),
          if (busy) const LinearProgressIndicator(minHeight: 2),
        ],
      ),
      bottomNavigationBar: NavigationBar(
        selectedIndex: widget.tab,
        onDestinationSelected: widget.onTab,
        destinations: [
          NavigationDestination(
            icon: Icon(Icons.home_outlined),
            selectedIcon: Icon(Icons.home),
            label: localized(widget.language, 'Home'),
          ),
          NavigationDestination(
            icon: Icon(Icons.sports_soccer_outlined),
            label: localized(widget.language, 'Sports'),
          ),
          NavigationDestination(
            icon: Icon(Icons.receipt_long_outlined),
            label: localized(widget.language, 'Slip'),
          ),
          NavigationDestination(icon: Icon(Icons.history), label: localized(widget.language, 'My bets')),
          NavigationDestination(
            icon: Icon(Icons.account_balance_wallet_outlined),
            label: localized(widget.language, 'Wallet'),
          ),
          NavigationDestination(icon: Icon(Icons.more_horiz), label: localized(widget.language, 'More')),
        ],
      ),
    );
  }
}

class HomePage extends StatelessWidget {
  const HomePage({
    super.key,
    required this.api,
    required this.onSports,
    required this.onNotification,
  });
  final PlayerApi api;
  final VoidCallback onSports;
  final VoidCallback onNotification;
  @override
  Widget build(BuildContext context) => ListView(
    padding: const EdgeInsets.all(16),
    children: [
      Container(
        padding: const EdgeInsets.all(20),
        decoration: BoxDecoration(
          color: _navy,
          borderRadius: BorderRadius.circular(18),
        ),
        child: const Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text(
              'Welcome to Sunset Bet',
              style: TextStyle(
                color: Colors.white,
                fontSize: 21,
                fontWeight: FontWeight.bold,
              ),
            ),
            SizedBox(height: 6),
            Text(
              'Sports, odds and account information from verified services.',
              style: TextStyle(color: Colors.white70),
            ),
          ],
        ),
      ),
      const SizedBox(height: 16),
      Row(
        children: [
          Expanded(
            child: _QuickCard(
              icon: Icons.sports_soccer,
              label: 'Browse sports',
              onTap: onSports,
            ),
          ),
          const SizedBox(width: 10),
          Expanded(
            child: _QuickCard(
              icon: Icons.notifications_none,
              label: 'Notifications',
              onTap: onNotification,
            ),
          ),
        ],
      ),
      const SizedBox(height: 18),
      const SectionTitle('Upcoming events'),
      const SizedBox(height: 6),
      EventList(api: api, limit: 5),
      const SizedBox(height: 18),
      const Text(
        'Bet responsibly. If betting stops being enjoyable, take a break and use the official support channel for help.',
        style: TextStyle(color: Colors.black54, fontSize: 13),
      ),
    ],
  );
}

class _QuickCard extends StatelessWidget {
  const _QuickCard({
    required this.icon,
    required this.label,
    required this.onTap,
  });
  final IconData icon;
  final String label;
  final VoidCallback onTap;
  @override
  Widget build(BuildContext context) => Card(
    child: InkWell(
      borderRadius: BorderRadius.circular(14),
      onTap: onTap,
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Row(
          children: [
            Icon(icon, color: _orange),
            const SizedBox(width: 10),
            Expanded(
              child: Text(
                label,
                style: const TextStyle(fontWeight: FontWeight.w600),
              ),
            ),
          ],
        ),
      ),
    ),
  );
}

class SectionTitle extends StatelessWidget {
  const SectionTitle(this.title, {super.key});
  final String title;
  @override
  Widget build(BuildContext context) => Text(
    title,
    style: const TextStyle(
      fontSize: 18,
      fontWeight: FontWeight.bold,
      color: _navy,
    ),
  );
}

class SportsPage extends StatefulWidget {
  const SportsPage({super.key, required this.api});
  final PlayerApi api;
  @override
  State<SportsPage> createState() => _SportsPageState();
}

class _SportsPageState extends State<SportsPage> {
  String status = '';
  final search = TextEditingController();
  @override
  void dispose() {
    search.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => Column(
    children: [
      Padding(
        padding: const EdgeInsets.fromLTRB(16, 14, 16, 8),
        child: Column(
          children: [
            TextField(
              controller: search,
              textInputAction: TextInputAction.search,
              decoration: InputDecoration(
                labelText: 'Search teams or competitions',
                prefixIcon: const Icon(Icons.search),
                suffixIcon: IconButton(
                  onPressed: () => setState(() {}),
                  icon: const Icon(Icons.arrow_forward),
                ),
              ),
              onSubmitted: (_) => setState(() {}),
            ),
            const SizedBox(height: 8),
            SingleChildScrollView(
              scrollDirection: Axis.horizontal,
              child: Row(
                children: [
                  for (final s in ['', 'SCHEDULED', 'LIVE'])
                    Padding(
                      padding: const EdgeInsets.only(right: 8),
                      child: ChoiceChip(
                        label: Text(
                          s.isEmpty
                              ? 'All'
                              : s == 'LIVE'
                              ? 'Live'
                              : 'Upcoming',
                        ),
                        selected: status == s,
                        onSelected: (_) => setState(() => status = s),
                      ),
                    ),
                ],
              ),
            ),
          ],
        ),
      ),
      Expanded(
        child: EventList(api: widget.api, search: search.text, status: status),
      ),
    ],
  );
}

class EventList extends StatefulWidget {
  const EventList({
    super.key,
    required this.api,
    this.search = '',
    this.status = '',
    this.limit,
  });
  final PlayerApi api;
  final String search;
  final String status;
  final int? limit;
  @override
  State<EventList> createState() => _EventListState();
}

class _EventListState extends State<EventList> {
  late Future<dynamic> data;
  String get path {
    final q = Uri(
      queryParameters: {
        'q': widget.search,
        if (widget.status.isNotEmpty) 'status': widget.status,
        'page': '0',
        'size': '${widget.limit ?? 50}',
      },
    ).query;
    return '/api/v1/player/sports/events?$q';
  }

  @override
  void initState() {
    super.initState();
    data = widget.api.get(path);
  }

  @override
  void didUpdateWidget(covariant EventList oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.search != widget.search ||
        oldWidget.status != widget.status ||
        oldWidget.limit != widget.limit)
      data = widget.api.get(path);
  }

  @override
  Widget build(BuildContext context) => FutureBuilder<dynamic>(
    future: data,
    builder: (context, snapshot) {
      if (snapshot.connectionState == ConnectionState.waiting)
        return const Center(child: CircularProgressIndicator());
      if (snapshot.hasError)
        return _Retry(
          message: snapshot.error.toString(),
          onRetry: () => setState(() => data = widget.api.get(path)),
        );
      final rows = snapshot.data is List
          ? snapshot.data as List
          : (snapshot.data is Map && snapshot.data['content'] is List
                ? snapshot.data['content'] as List
                : <dynamic>[]);
      if (rows.isEmpty)
        return const _Empty(
          message: 'No events are available from the sports data service.',
        );
      return ListView.builder(
        shrinkWrap: widget.limit != null,
        physics: widget.limit != null
            ? const NeverScrollableScrollPhysics()
            : null,
        itemCount: rows.length,
        itemBuilder: (context, i) {
          final event = Map<String, dynamic>.from(rows[i] as Map);
          return EventTile(api: widget.api, event: event);
        },
      );
    },
  );
}

class EventTile extends StatelessWidget {
  const EventTile({super.key, required this.api, required this.event});
  final PlayerApi api;
  final Map<String, dynamic> event;
  @override
  Widget build(BuildContext context) {
    final home = event['homeName'] ?? event['home'] ?? 'Home';
    final away = event['awayName'] ?? event['away'] ?? 'Away';
    final scheduled = event['scheduledAtUtc'];
    final time = scheduled is String
        ? DateTime.tryParse(scheduled)?.toLocal()
        : null;
    return Card(
      margin: const EdgeInsets.symmetric(horizontal: 16, vertical: 5),
      child: InkWell(
        borderRadius: BorderRadius.circular(14),
        onTap: () => showModalBottomSheet(
          context: context,
          isScrollControlled: true,
          builder: (_) => EventMarkets(api: api, event: event),
        ),
        child: Padding(
          padding: const EdgeInsets.all(14),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Text(
                '${event['competitionName'] ?? event['sportKey'] ?? 'Football'} · ${event['status'] ?? 'SCHEDULED'}',
                style: const TextStyle(color: Colors.black54, fontSize: 12),
              ),
              const SizedBox(height: 8),
              Row(
                children: [
                  Expanded(
                    child: Text(
                      '$home  v  $away',
                      style: const TextStyle(fontWeight: FontWeight.w700),
                    ),
                  ),
                  if (time != null)
                    Text(
                      formatLocalDateTime(time, language: api.language, calendar: api.calendar),
                      style: const TextStyle(fontSize: 12),
                    ),
                ],
              ),
              const SizedBox(height: 6),
              const Text(
                'View markets and current odds  ›',
                style: TextStyle(color: _orange, fontSize: 13),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

class EventMarkets extends StatefulWidget {
  const EventMarkets({super.key, required this.api, required this.event});
  final PlayerApi api;
  final Map<String, dynamic> event;
  @override
  State<EventMarkets> createState() => _EventMarketsState();
}

class _EventMarketsState extends State<EventMarkets> {
  late Future<dynamic> marketsFuture;
  @override
  void initState() {
    super.initState();
    refresh();
  }

  void refresh() => marketsFuture = widget.api.get(
    '/api/v1/player/events/${widget.event['id']}/odds',
  );
  @override
  Widget build(BuildContext context) => SafeArea(
    child: Padding(
      padding: const EdgeInsets.all(18),
      child: SizedBox(
        height: MediaQuery.sizeOf(context).height * .7,
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text(
              '${widget.event['homeName'] ?? 'Home'} v ${widget.event['awayName'] ?? 'Away'}',
              style: Theme.of(context).textTheme.titleLarge,
            ),
            const SizedBox(height: 12),
            Expanded(
              child: FutureBuilder<dynamic>(
                future: marketsFuture,
                builder: (context, snapshot) {
                  if (snapshot.connectionState == ConnectionState.waiting)
                    return const Center(child: CircularProgressIndicator());
                  if (snapshot.hasError)
                    return _Retry(
                      message: snapshot.error.toString(),
                      onRetry: () => setState(refresh),
                    );
                  final data = snapshot.data;
                  final markets = data is List
                      ? data
                      : (data is Map && data['markets'] is List
                            ? data['markets'] as List
                            : <dynamic>[]);
                  if (markets.isEmpty)
                    return const _Empty(
                      message: 'No open markets are available.',
                    );
                  return ListView(
                    children: [
                      for (final item in markets)
                        _MarketCard(
                          api: widget.api,
                          market: Map<String, dynamic>.from(item as Map),
                        ),
                    ],
                  );
                },
              ),
            ),
          ],
        ),
      ),
    ),
  );
}

class _MarketCard extends StatelessWidget {
  const _MarketCard({required this.api, required this.market});
  final PlayerApi api;
  final Map<String, dynamic> market;
  @override
  Widget build(BuildContext context) {
    final outcomes = market['outcomes'] is List
        ? market['outcomes'] as List
        : <dynamic>[];
    return Card(
      child: Padding(
        padding: const EdgeInsets.all(12),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text(
              '${market['marketName'] ?? market['marketType'] ?? 'Market'}',
              style: const TextStyle(fontWeight: FontWeight.bold),
            ),
            const SizedBox(height: 8),
            Wrap(
              spacing: 8,
              runSpacing: 8,
              children: [
                for (final outcomeRaw in outcomes)
                  Builder(
                    builder: (context) {
                      final outcome = Map<String, dynamic>.from(
                        outcomeRaw as Map,
                      );
                      final odds = outcome['decimalOdds'] ?? outcome['odds'];
                      final valid =
                          odds != null &&
                          double.tryParse('$odds') != null &&
                          (double.parse('$odds') > 1);
                      final expiry = DateTime.tryParse(
                        '${outcome['expiresAt'] ?? ''}',
                      );
                      final fresh =
                          expiry != null &&
                          expiry.isAfter(DateTime.now().toUtc());
                      return OutlinedButton(
                        onPressed:
                            valid &&
                                fresh &&
                                market['status'] == 'OPEN' &&
                                api.online
                            ? () async {
                                try {
                                  await api.post(
                                    '/api/v1/player/bet-slip/selections',
                                    {
                                      'outcomeId':
                                          outcome['outcomeId'] ?? outcome['id'],
                                    },
                                  );
                                  if (context.mounted) {
                                    Navigator.pop(context);
                                    ScaffoldMessenger.of(context).showSnackBar(
                                      const SnackBar(
                                        content: Text(
                                          'Selection added to your bet slip.',
                                        ),
                                      ),
                                    );
                                  }
                                } catch (e) {
                                  if (context.mounted)
                                    ScaffoldMessenger.of(context).showSnackBar(
                                      SnackBar(content: Text(e.toString())),
                                    );
                                }
                              }
                            : null,
                        child: Text(
                          '${outcome['label'] ?? outcome['outcome'] ?? 'Outcome'}\n${valid ? odds : '—'}',
                        ),
                      );
                    },
                  ),
              ],
            ),
          ],
        ),
      ),
    );
  }
}

class BetSlipPage extends StatefulWidget {
  const BetSlipPage({
    super.key,
    required this.api,
    required this.eligibility,
    required this.loadEligibility,
  });
  final PlayerApi api;
  final dynamic eligibility;
  final Future<void> Function() loadEligibility;
  @override
  State<BetSlipPage> createState() => _BetSlipPageState();
}

class _BetSlipPageState extends State<BetSlipPage> {
  final stake = TextEditingController();
  dynamic quote;
  bool busy = false;
  String? error;
  late Future<dynamic> slipFuture;
  dynamic slipData;
  String? pendingSubmitKey;
  @override
  void initState() {
    super.initState();
    refreshSlip();
  }

  void refreshSlip() => slipFuture = widget.api.get('/api/v1/player/bet-slip');
  @override
  void dispose() {
    stake.dispose();
    super.dispose();
  }

  Future<dynamic> post(String path, Map<String, dynamic> data) async {
    setState(() {
      busy = true;
      error = null;
    });
    try {
      final value = await widget.api.post(path, data);
      if (mounted) setState(() => quote = value);
      return value;
    } catch (e) {
      if (mounted) setState(() => error = e.toString());
      return null;
    } finally {
      if (mounted) setState(() => busy = false);
    }
  }

  Future<void> place() async {
    if (!widget.api.online) {
      setState(() => error = 'Reconnect before placing a bet.');
      return;
    }
    await widget.loadEligibility();
    final eligible =
        widget.eligibility is Map &&
        widget.eligibility['eligibleToBet'] == true;
    if (!eligible) {
      setState(
        () => error = 'Your account is not currently eligible to bet. Review your identity verification and account status.',
      );
      return;
    }
    if (quote is! Map || (quote['selections'] as List? ?? []).isEmpty) return;
    final selections = (quote['selections'] as List)
        .map((v) => Map<String, dynamic>.from(v as Map))
        .toList();
    final stale = selections.any((s) {
      final expiry = DateTime.tryParse('${s['oddsExpireAt'] ?? ''}');
      return expiry == null || !expiry.isAfter(DateTime.now().toUtc());
    });
    if (stale) {
      setState(
        () => error = 'Odds have expired. Refresh the bet slip for a new server quote before placing.',
      );
      return;
    }
    final changed = selections.any(
      (s) => '${s['currentOdds']}' != '${s['quotedOdds']}',
    );
    if (changed) {
      final accepted = await showDialog<bool>(
        context: context,
        builder: (context) => AlertDialog(
          title: const Text('Odds have changed'),
          content: const Text(
            'Review the current odds in your bet slip. Confirm only if you want to accept the updated prices.',
          ),
          actions: [
            TextButton(
              onPressed: () => Navigator.pop(context, false),
              child: const Text('Review slip'),
            ),
            FilledButton(
              onPressed: () => Navigator.pop(context, true),
              child: const Text('Accept updated odds'),
            ),
          ],
        ),
      );
      if (accepted != true) return;
    }
    final payload = {
      'stake': stake.text,
      'confirmChangedOdds': changed,
      'acceptedOdds': selections
          .map(
            (s) => {'outcomeId': s['outcomeId'], 'version': s['oddsVersion']},
          )
          .toList(),
      'idempotencyKey': pendingSubmitKey ??=
          '${DateTime.now().microsecondsSinceEpoch}-${selections.first['outcomeId']}',
    };
    final receipt = await post('/api/v1/player/bet-slip/submit', payload);
    if (receipt == null &&
        error != null &&
        error!.startsWith('Request failed (')) {
      pendingSubmitKey = null;
    }
    if (receipt != null && mounted) {
      pendingSubmitKey = null;
      await showDialog<void>(
        context: context,
        builder: (context) => AlertDialog(
          title: const Text('Bet accepted'),
          content: Text(
            'Receipt ${receipt['receiptId']}\nStake ${_formatEtb(receipt['stake'])}\nPotential gross return ${_formatEtb(receipt['potentialGrossReturns'])}\nPotential net winnings ${_formatEtb(receipt['potentialNetWinnings'])}\nThese are potential, not guaranteed returns.',
          ),
          actions: [
            FilledButton(
              onPressed: () => Navigator.pop(context),
              child: const Text('Done'),
            ),
          ],
        ),
      );
      setState(() {
        quote = null;
        refreshSlip();
      });
    }
  }

  @override
  Widget build(BuildContext context) => FutureBuilder<dynamic>(
    future: slipFuture,
    builder: (context, snapshot) {
      if (snapshot.connectionState == ConnectionState.waiting)
        return const Center(child: CircularProgressIndicator());
      if (snapshot.hasError)
        return _Retry(
          message: snapshot.error.toString(),
          onRetry: () => setState(refreshSlip),
        );
      final data = snapshot.data;
      if (data is Map) slipData = data;
      final slip = quote is Map
          ? quote as Map
          : (slipData is Map ? slipData as Map : <dynamic, dynamic>{});
      final selections = slip['selections'] is List
          ? slip['selections'] as List
          : <dynamic>[];
      return ListView(
        padding: const EdgeInsets.all(16),
        children: [
          const SectionTitle('Your selections'),
          if (selections.isEmpty)
            const _Empty(
              message:
                  'Choose an event and add an outcome to start a bet slip.',
            ),
          for (final raw in selections)
            Builder(
              builder: (context) {
                final s = Map<String, dynamic>.from(raw as Map);
                final oddsChanged =
                    '${s['quotedOdds']}' != '${s['currentOdds']}';
                return Card(
                  child: ListTile(
                    title: Text('${s['event'] ?? 'Event'}'),
                    subtitle: Text(
                      '${s['market'] ?? ''} · ${s['outcome'] ?? ''} · ${oddsChanged ? 'Price changed: ' : ''}${s['currentOdds'] ?? s['quotedOdds']}',
                    ),
                    trailing: TextButton(
                      onPressed: () async {
                        await widget.api.delete(
                          '/api/v1/player/bet-slip/selections/${s['outcomeId']}',
                        );
                        setState(() {
                          quote = null;
                          refreshSlip();
                        });
                      },
                      child: const Text('Remove'),
                    ),
                  ),
                );
              },
            ),
          const SizedBox(height: 12),
          TextField(
            controller: stake,
            onChanged: (_) => pendingSubmitKey = null,
            keyboardType: const TextInputType.numberWithOptions(decimal: true),
            decoration: const InputDecoration(
              labelText: 'Stake amount',
              prefixText: 'ETB ',
            ),
          ),
          const SizedBox(height: 10),
          OutlinedButton(
            onPressed: busy || selections.isEmpty
                ? null
                : () => post('/api/v1/player/bet-slip/quote', {
                    'stake': stake.text,
                  }),
            child: const Text('Get server quote'),
          ),
          if (slip['potentialGrossReturns'] != null)
            Card(
              child: Padding(
                padding: const EdgeInsets.all(14),
                child: Text(
                  'Server quote · ${slip['combinedOdds']} odds\nPotential gross return: ${_formatEtb(slip['potentialGrossReturns'])}\nPotential net winnings: ${_formatEtb(slip['potentialNetWinnings'])}\nPotential returns are not guaranteed.',
                ),
              ),
            ),
          if (error != null)
            Text(
              error!,
              style: TextStyle(color: Theme.of(context).colorScheme.error),
            ),
          const SizedBox(height: 12),
          FilledButton(
            onPressed: busy || selections.isEmpty || !widget.api.online
                ? null
                : place,
            child: const Text('Place bet'),
          ),
          if (!widget.api.online)
            const Text(
              'Betting is disabled while offline.',
              style: TextStyle(color: Colors.red),
            ),
        ],
      );
    },
  );
}

class WalletPage extends StatefulWidget {
  const WalletPage({super.key, required this.api});
  final PlayerApi api;
  @override
  State<WalletPage> createState() => _WalletPageState();
}

class _WalletPageState extends State<WalletPage> {
  late Future<dynamic> wallet;
  late Future<dynamic> transactions;
  @override
  void initState() {
    super.initState();
    refresh();
  }

  void refresh() {
    wallet = widget.api.get('/api/v1/player/wallet');
    transactions = widget.api.get('/api/v1/player/wallet/transactions');
  }

  Future<void> requestFunds({required bool deposit}) async {
    final amount = TextEditingController();
    final destination = TextEditingController();
    final form = GlobalKey<FormState>();
    final accepted = await showDialog<bool>(
      context: context,
      builder: (context) => AlertDialog(
        title: Text(deposit ? 'Request a deposit' : 'Request a withdrawal'),
        content: Form(
          key: form,
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              TextFormField(
                controller: amount,
                keyboardType: const TextInputType.numberWithOptions(
                  decimal: true,
                ),
                decoration: const InputDecoration(labelText: 'Amount (ETB)'),
                validator: (v) {
                  final n = double.tryParse(v ?? '');
                  return n == null || n <= 0 ? 'Enter a valid amount.' : null;
                },
              ),
              if (!deposit)
                TextFormField(
                  controller: destination,
                  keyboardType: TextInputType.number,
                  decoration: const InputDecoration(
                    labelText: 'Verified beneficiary ID',
                  ),
                  validator: (v) => v == null || int.tryParse(v) == null
                      ? 'Choose an existing verified beneficiary.'
                      : null,
                ),
              const SizedBox(height: 8),
              Text(
                deposit
                    ? 'Payment confirmation is required before funds are credited.'
                    : 'Withdrawals require verified identity and an eligible account. No extra bets are required.',
                style: const TextStyle(fontSize: 12, color: Colors.black54),
              ),
            ],
          ),
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(context, false),
            child: const Text('Cancel'),
          ),
          FilledButton(
            onPressed: () {
              if (form.currentState?.validate() ?? false)
                Navigator.pop(context, true);
            },
            child: const Text('Continue'),
          ),
        ],
      ),
    );
    if (accepted != true || !mounted) {
      amount.dispose();
      destination.dispose();
      return;
    }
    try {
      final idempotencyKey = 'player-${DateTime.now().microsecondsSinceEpoch}';
      final result = deposit
          ? await widget.api.post('/api/v1/player/wallet/deposits', {
              'amount': amount.text,
              'idempotencyKey': idempotencyKey,
            })
          : await widget.api.post('/api/v1/player/wallet/withdrawals', {
              'amount': amount.text,
              'idempotencyKey': idempotencyKey,
              'beneficiaryId': int.parse(destination.text),
            });
      if (mounted) {
        await showDialog<void>(
          context: context,
          builder: (context) => AlertDialog(
            title: Text(
              deposit
                  ? 'Deposit request created'
                  : 'Withdrawal request submitted',
            ),
            content: Text(
              'Status: ${result is Map ? result['status'] ?? 'PENDING' : 'PENDING'}\nThe status will update only after the backend receives reliable confirmation.',
            ),
            actions: [
              FilledButton(
                onPressed: () => Navigator.pop(context),
                child: const Text('Done'),
              ),
            ],
          ),
        );
        setState(refresh);
      }
    } catch (e) {
      if (mounted)
        ScaffoldMessenger.of(context)
            .showSnackBar(SnackBar(content: Text(e.toString())));
    } finally {
      amount.dispose();
      destination.dispose();
    }
  }

  @override
  Widget build(BuildContext context) => ListView(
    padding: const EdgeInsets.all(16),
    children: [
      const SectionTitle('Wallet'),
      const SizedBox(height: 8),
      FutureBuilder<dynamic>(
        future: wallet,
        builder: (context, snapshot) {
          if (snapshot.connectionState == ConnectionState.waiting)
            return const LinearProgressIndicator();
          if (snapshot.hasError)
            return _Retry(
              message: snapshot.error.toString(),
              onRetry: () => setState(refresh),
            );
          final value = snapshot.data;
          return Card(
            child: Padding(
              padding: const EdgeInsets.all(18),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  const Text(
                    'Available balance',
                    style: TextStyle(color: Colors.black54),
                  ),
                  Text(
                    _formatEtb(value is Map ? value['available'] : null),
                    style: const TextStyle(
                      fontSize: 25,
                      fontWeight: FontWeight.bold,
                      color: _navy,
                    ),
                  ),
                  const SizedBox(height: 8),
                  const Text(
                    'Balance comes from your account service. Sunset Bet never estimates or stores wallet balances on this device.',
                    style: TextStyle(fontSize: 12),
                  ),
                ],
              ),
            ),
          );
        },
      ),
      const SizedBox(height: 12),
      Wrap(
        spacing: 10,
        children: [
          OutlinedButton.icon(
            onPressed: () => requestFunds(deposit: true),
            icon: const Icon(Icons.add),
            label: const Text('Deposit'),
          ),
          OutlinedButton.icon(
            onPressed: () => requestFunds(deposit: false),
            icon: const Icon(Icons.call_made),
            label: const Text('Withdraw'),
          ),
        ],
      ),
      const SizedBox(height: 10),
      const SectionTitle('Recent transactions'),
      FutureBuilder<dynamic>(
        future: transactions,
        builder: (context, snapshot) {
          if (snapshot.connectionState == ConnectionState.waiting)
            return const LinearProgressIndicator();
          if (snapshot.hasError)
            return _Retry(
              message: snapshot.error.toString(),
              onRetry: () => setState(refresh),
            );
          final rows = snapshot.data is List
              ? snapshot.data as List
              : <dynamic>[];
          if (rows.isEmpty)
            return const _Empty(message: 'No wallet transactions yet.');
          return Column(
            children: [
              for (final item in rows)
                if (item is Map)
                  Card(
                    child: ListTile(
                      title: Text(
                        '${item['transactionType'] ?? 'Transaction'}',
                      ),
                      subtitle: Text(
                        '${item['createdAtUtc'] ?? ''} · ${item['sourceType'] ?? ''}',
                      ),
                      trailing: Text(
                        _formatEtb(item['amount']),
                      ),
                    ),
                  ),
            ],
          );
        },
      ),
    ],
  );
}

class DataPage extends StatelessWidget {
  const DataPage({
    super.key,
    required this.api,
    required this.title,
    required this.endpoint,
    required this.empty,
  });
  final PlayerApi api;
  final String title;
  final String endpoint;
  final String empty;
  @override
  Widget build(BuildContext context) =>
      _RemoteDataPage(api: api, title: title, endpoint: endpoint, empty: empty);
}

class _RemoteDataPage extends StatefulWidget {
  const _RemoteDataPage({
    required this.api,
    required this.title,
    required this.endpoint,
    required this.empty,
  });
  final PlayerApi api;
  final String title;
  final String endpoint;
  final String empty;
  @override
  State<_RemoteDataPage> createState() => _RemoteDataPageState();
}

class _RemoteDataPageState extends State<_RemoteDataPage> {
  late Future<dynamic> dataFuture;
  @override
  void initState() {
    super.initState();
    refresh();
  }

  void refresh() => dataFuture = widget.api.get(widget.endpoint);
  @override
  Widget build(BuildContext context) => FutureBuilder<dynamic>(
    future: dataFuture,
    builder: (context, snapshot) {
      if (snapshot.connectionState == ConnectionState.waiting)
        return const Center(child: CircularProgressIndicator());
      if (snapshot.hasError)
        return _Retry(
          message: snapshot.error.toString(),
          onRetry: () => setState(refresh),
        );
      final values = snapshot.data is List
          ? snapshot.data as List
          : (snapshot.data is Map && snapshot.data['content'] is List
                ? snapshot.data['content'] as List
                : <dynamic>[]);
      if (values.isEmpty) return _Empty(message: widget.empty);
      return ListView(
        padding: const EdgeInsets.all(16),
        children: [
          SectionTitle(widget.title),
          for (final raw in values)
            if (raw is Map)
              Builder(
                builder: (context) {
                  final actual = raw['actualReturn'] ?? raw['payoutAmount'];
                  final potential =
                      raw['potentialGrossReturns'] ?? raw['potentialPayout'];
                  return Card(
                    child: ListTile(
                      title: Text(
                        '${raw['event'] ?? raw['receiptId'] ?? raw['status'] ?? 'Record'}',
                      ),
                      subtitle: Text(
                    '${raw['status'] ?? ''} · ${_formatEtb(raw['stake'])}',
                      ),
                      trailing: actual != null
                          ? Column(
                              mainAxisAlignment: MainAxisAlignment.center,
                              crossAxisAlignment: CrossAxisAlignment.end,
                              children: [
                                const Text(
                                  'Settled return',
                                  style: TextStyle(fontSize: 10),
                                ),
                                Text(_formatEtb(actual)),
                              ],
                            )
                          : potential != null
                          ? Column(
                              mainAxisAlignment: MainAxisAlignment.center,
                              crossAxisAlignment: CrossAxisAlignment.end,
                              children: [
                                const Text(
                                  'Potential gross return',
                                  style: TextStyle(fontSize: 10),
                                ),
                                Text(_formatEtb(potential)),
                              ],
                            )
                          : null,
                    ),
                  );
                },
              ),
        ],
      );
    },
  );
}

class MorePage extends StatelessWidget {
  const MorePage({super.key, required this.api, required this.onLogout});
  final PlayerApi api;
  final VoidCallback onLogout;
  @override
  Widget build(BuildContext context) => ListView(
    padding: const EdgeInsets.all(16),
    children: [
      const SectionTitle('More'),
      const SizedBox(height: 10),
      _MoreLink(
        icon: Icons.notifications_outlined,
        label: 'Notifications',
        child: DataPage(
          api: api,
          title: 'Notifications',
          endpoint: '/api/v1/player/notifications',
          empty: 'You have no notifications.',
        ),
      ),
      _MoreLink(
        icon: Icons.person_outline,
        label: 'Profile',
        child: DataPage(
          api: api,
          title: 'Profile',
          endpoint: '/api/v1/player/profile',
          empty: 'Profile service is unavailable.',
        ),
      ),
      _MoreLink(
        icon: Icons.verified_user_outlined,
        label: 'Identity verification',
        child: EligibilityPage(api: api),
      ),
      _MoreLink(
        icon: Icons.health_and_safety_outlined,
        label: 'Help and responsible gambling',
        child: const ResponsiblePage(),
      ),
      Card(
        child: ListTile(
          leading: const Icon(Icons.logout),
          title: const Text('Sign out'),
          onTap: onLogout,
        ),
      ),
      const Padding(
        padding: EdgeInsets.all(12),
        child: Text(
          'No bet is guaranteed to return winnings. If you need help or want to take a break, contact Sunset Bet through its official support channel.',
          style: TextStyle(color: Colors.black54),
        ),
      ),
    ],
  );
}

class EligibilityPage extends StatefulWidget {
  const EligibilityPage({super.key, required this.api});
  final PlayerApi api;
  @override
  State<EligibilityPage> createState() => _EligibilityPageState();
}

class _EligibilityPageState extends State<EligibilityPage> {
  late Future<dynamic> data;
  @override
  void initState() {
    super.initState();
    refresh();
  }

  void refresh() => data = widget.api.get('/api/v1/player/eligibility');
  @override
  Widget build(BuildContext context) => FutureBuilder<dynamic>(
    future: data,
    builder: (context, snapshot) {
      if (snapshot.connectionState == ConnectionState.waiting)
        return const Center(child: CircularProgressIndicator());
      if (snapshot.hasError)
        return _Retry(
          message: snapshot.error.toString(),
          onRetry: () => setState(refresh),
        );
      final value = snapshot.data;
      if (value is! Map)
        return const _Empty(message: 'Verification status is unavailable.');
      final reasons = value['reasons'] is List
          ? (value['reasons'] as List).join('\n')
          : '';
      return ListView(
        padding: const EdgeInsets.all(16),
        children: [
          const SectionTitle('Identity verification'),
          Card(
            child: Padding(
              padding: const EdgeInsets.all(16),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    'Status: ${value['identityStatus'] ?? 'PENDING'}',
                    style: const TextStyle(
                      fontSize: 18,
                      fontWeight: FontWeight.bold,
                    ),
                  ),
                  const SizedBox(height: 8),
                  Text('Account: ${value['playerStatus'] ?? '—'}'),
                  const SizedBox(height: 8),
                  Text(
                    value['eligibleToBet'] == true
                        ? 'Your account is currently eligible to bet.'
                        : 'Betting is unavailable until all identity, age and account checks are satisfied.',
                  ),
                  if (reasons.isNotEmpty) ...[
                    const SizedBox(height: 10),
                    Text(reasons),
                  ],
                  const SizedBox(height: 10),
                  const Text(
                    'Phone verification alone does not establish identity. Verification decisions are made by the compliance team.',
                  ),
                ],
              ),
            ),
          ),
          TextButton.icon(
            onPressed: () => setState(refresh),
            icon: const Icon(Icons.refresh),
            label: const Text('Refresh status'),
          ),
        ],
      );
    },
  );
}

class _MoreLink extends StatelessWidget {
  const _MoreLink({
    required this.icon,
    required this.label,
    required this.child,
  });
  final IconData icon;
  final String label;
  final Widget child;
  @override
  Widget build(BuildContext context) => Card(
    child: ListTile(
      leading: Icon(icon, color: _navy),
      title: Text(label),
      trailing: const Icon(Icons.chevron_right),
      onTap: () => Navigator.push(
        context,
        MaterialPageRoute<void>(
          builder: (_) => Scaffold(
            appBar: AppBar(title: Text(label)),
            body: child,
          ),
        ),
      ),
    ),
  );
}

class ResponsiblePage extends StatelessWidget {
  const ResponsiblePage({super.key});
  @override
  Widget build(BuildContext context) => ListView(
    padding: const EdgeInsets.all(20),
    children: const [
      SectionTitle('Play on your terms'),
      SizedBox(height: 14),
      Text(
        'Betting should be entertainment, never a way to make money. Stop if it no longer feels enjoyable, and ask for help if betting affects your wellbeing.',
      ),
      SizedBox(height: 18),
      Text(
        'Account restrictions are enforced by Sunset Bet services. Contact support through the official channel for self-exclusion or account safety.',
      ),
      SizedBox(height: 18),
      Text(
        'For account support or to request a break, use the official Sunset Bet support channel.',
      ),
    ],
  );
}

class _Retry extends StatelessWidget {
  const _Retry({required this.message, required this.onRetry});
  final String message;
  final VoidCallback onRetry;
  @override
  Widget build(BuildContext context) => Center(
    child: Padding(
      padding: const EdgeInsets.all(24),
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: [
          const Icon(Icons.cloud_off_outlined, size: 38, color: Colors.black45),
          const SizedBox(height: 12),
          Text(message, textAlign: TextAlign.center),
          const SizedBox(height: 12),
          OutlinedButton.icon(
            onPressed: onRetry,
            icon: const Icon(Icons.refresh),
            label: const Text('Try again'),
          ),
        ],
      ),
    ),
  );
}

class _Empty extends StatelessWidget {
  const _Empty({required this.message});
  final String message;
  @override
  Widget build(BuildContext context) => Center(
    child: Padding(
      padding: const EdgeInsets.all(24),
      child: Text(
        message,
        textAlign: TextAlign.center,
        style: const TextStyle(color: Colors.black54),
      ),
    ),
  );
}
