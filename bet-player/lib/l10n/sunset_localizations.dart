/// Reviewed general-navigation strings. Bet, wallet and safer-play copy falls
/// back to English until its domain-specific translation review is complete.
String localized(String language, String key) {
  const Map<String, String> am = {
    'Home': 'መነሻ',
    'Sports': 'ስፖርቶች',
    'Bet slip': 'Bet slip',
    'Slip': 'Slip',
    'My bets': 'My bets',
    'Wallet': 'Wallet',
    'More': 'ተጨማሪ',
  };
  return language == 'am' ? (am[key] ?? key) : key;
}

String formatLocalDateTime(DateTime instant, {required String language, required String calendar}) {
  final local = instant.toLocal();
  String date;
  if (calendar == 'ETHIOPIAN') {
    final year = local.year;
    final thisStart = DateTime(year, 9, _gregorianLeap(year + 1) ? 12 : 11);
    final beforeNewYear = local.isBefore(thisStart);
    final start = beforeNewYear ? DateTime(year - 1, 9, _gregorianLeap(year) ? 12 : 11) : thisStart;
    final ethYear = beforeNewYear ? year - 8 : year - 7;
    final days = DateTime(local.year, local.month, local.day).difference(start).inDays;
    final month = days ~/ 30;
    final day = days % 30 + 1;
    const monthsEn = ['Meskerem','Tikimt','Hidar','Tahsas','Tir','Yekatit','Megabit','Miazia','Ginbot','Sene','Hamle','Nehase','Pagume'];
    const monthsAm = ['መስከረም','ጥቅምት','ኅዳር','ታኅሣሥ','ጥር','የካቲት','መጋቢት','ሚያዝያ','ግንቦት','ሰኔ','ሐምሌ','ነሐሴ','ጳጉሜ'];
    final names = language == 'am' ? monthsAm : monthsEn;
    date = '$day ${names[month]} $ethYear';
  } else {
    date = '${local.day.toString().padLeft(2, '0')}/${local.month.toString().padLeft(2, '0')}/${local.year}';
  }
  return '$date ${local.hour.toString().padLeft(2, '0')}:${local.minute.toString().padLeft(2, '0')}';
}

bool _gregorianLeap(int year) => year % 4 == 0 && (year % 100 != 0 || year % 400 == 0);
