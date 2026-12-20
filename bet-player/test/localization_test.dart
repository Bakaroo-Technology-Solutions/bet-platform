import 'package:flutter_test/flutter_test.dart';
import 'package:sunset_bet/l10n/sunset_localizations.dart';

void main() {
  test('Ethiopian calendar conversion handles the year boundary and leap month', () {
    expect(
      formatLocalDateTime(DateTime(2023, 9, 11, 12), language: 'en', calendar: 'ETHIOPIAN'),
      '6 Pagume 2015 12:00',
    );
    expect(
      formatLocalDateTime(DateTime(2023, 9, 12, 12), language: 'en', calendar: 'ETHIOPIAN'),
      '1 Meskerem 2016 12:00',
    );
  });

  test('Gregorian preference retains Gregorian date and local time', () {
    expect(
      formatLocalDateTime(DateTime(2026, 12, 19, 9, 5), language: 'en', calendar: 'GREGORIAN'),
      '19/12/2026 09:05',
    );
  });
}
