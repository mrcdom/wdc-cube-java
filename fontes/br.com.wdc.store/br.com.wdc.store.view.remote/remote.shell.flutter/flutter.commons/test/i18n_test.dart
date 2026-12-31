import 'package:material_ui/material_ui.dart';
import 'package:flutter_commons/flutter_commons.dart';
import 'package:flutter_commons/src/generated/messages.dart' as messages;
import 'package:flutter_test/flutter_test.dart';
import 'package:flutter_commons/src/generated/contract/wire.dart' show IsoDate;

void main() {
  tearDown(() => StoreI18n.init('en-US'));

  test('the platform tag maps to a catalog language', () async {
    expect(languageOf('pt-BR'), 'pt-BR');
    expect(languageOf('pt-PT'), 'pt-BR');
    expect(languageOf('pt_BR'), 'pt-BR');
    expect(languageOf('en-GB'), 'en-US');
    expect(languageOf('fr-FR'), defaultLanguage);
    expect(languageOf(null), defaultLanguage);
  });

  test('dates follow the language patterns; prices stay in US dollars', () async {
    final morning = DateTime(2026, 3, 7, 9, 5).millisecondsSinceEpoch;
    final evening = DateTime(2026, 3, 7, 21, 30).millisecondsSinceEpoch;

    await StoreI18n.init('en-US');
    expect(formatDate(IsoDate.of('2026-03-07')), '03/07/2026');
    expect(formatDateTime(morning), '03/07/2026 9:05 AM');
    expect(formatDateTime(evening), '03/07/2026 9:30 PM');
    expect(formatDate(null), 'Date unavailable');
    expect(formatCurrency(1234.5), r'$1,234.50');
    // to the cent, half up, as every view rounds it
    expect(formatCurrency(0.125), r'$0.13');
    expect(formatCurrency(1234.567), r'$1,234.57');

    await StoreI18n.init('pt-BR');
    expect(formatDate(IsoDate.of('2026-03-07')), '07/03/2026');
    expect(formatDateTime(evening), '07/03/2026 21:30');
    expect(formatDate(null), StoreI18n.text(MessageKeys.formatDateUnavailable));
    expect(formatCurrency(1234.5), r'$1,234.50');
  });

  test('a presenter message translates from its wire map, with its args', () async {
    final wire = {
      'key': MessageKeys.errorSigninTooManySeconds,
      'args': {'seconds': '30'},
    };
    await StoreI18n.init('pt-BR');
    final pt = StoreI18n.message(wire);
    expect(pt, contains('30'));
    expect(pt, isNot(contains('{seconds}')));
    await StoreI18n.init('en-US');
    expect(StoreI18n.message(wire), 'Too many failed sign-ins. Try again in 30 s.');
    expect(StoreI18n.message(null), '');
  });

  test('a number argument is grouped with the separators of each language', () async {
    expect(messages.numberText('en-US', '1234567.25'), '1,234,567.25');
    expect(messages.numberText('pt-BR', '1234567.25'), '1.234.567,25');
    expect(messages.numberText('en-US', '-3'), '-3');
    expect(messages.numberText('pt-BR', '999'), '999');
    await StoreI18n.init('pt-BR');
    expect(StoreI18n.text(MessageKeys.errorCartQuantityAboveMaximum, {'max': '9999'}), contains('máximo 9.999 de'));
    await StoreI18n.init('en-US');
    expect(StoreI18n.text(MessageKeys.errorCartQuantityAboveMaximum, {'max': '9999'}), contains('at most 9,999 of'));
  });

  test('date and date-time arguments follow the patterns of each language', () async {
    expect(messages.dateText('en-US', '2026-12-18'), '12/18/2026');
    expect(messages.dateText('pt-BR', '2026-12-18'), '18/12/2026');

    // the date-time shows in the device's time zone
    final local = DateTime.utc(2026, 12, 18, 13, 40).toLocal();
    String two(int n) => n.toString().padLeft(2, '0');
    final hour12 = local.hour % 12 == 0 ? 12 : local.hour % 12;
    final amPm = local.hour < 12 ? 'AM' : 'PM';
    expect(messages.dateTimeText('en-US', '2026-12-18T13:40:00Z'),
        '${two(local.month)}/${two(local.day)}/${local.year} $hour12:${two(local.minute)} $amPm');
    expect(messages.dateTimeText('pt-BR', '2026-12-18T10:40:00.250-03:00'),
        '${two(local.day)}/${two(local.month)}/${local.year} ${two(local.hour)}:${two(local.minute)}');
  });

  test('a value that does not read as its type shows as it is', () async {
    expect(messages.numberText('en-US', '12a'), '12a');
    expect(messages.numberText('en-US', '1e3'), '1e3');
    expect(messages.dateText('en-US', '2026-02-30'), '2026-02-30');
    expect(messages.dateText('en-US', '18/12/2026'), '18/12/2026');
    expect(messages.dateTimeText('en-US', '2026-12-18 13:40'), '2026-12-18 13:40');
    await StoreI18n.init('en-US');
    expect(StoreI18n.message({
      'key': MessageKeys.errorSigninTooManySeconds,
      'args': {'seconds': 'soon'},
    }), 'Too many failed sign-ins. Try again in soon s.');
  });

  test('a nested message is shown in the same language', () async {
    final wire = {
      'key': MessageKeys.errorUnexpectedWithCause,
      'args': {
        'cause': {
          'key': MessageKeys.errorSigninTooManySeconds,
          'args': {'seconds': '1500'},
        },
      },
    };
    await StoreI18n.init('en-US');
    expect(StoreI18n.message(wire), 'An unexpected error occurred: Too many failed sign-ins. Try again in 1,500 s.');
    await StoreI18n.init('pt-BR');
    expect(StoreI18n.message(wire),
        'Ocorreu um erro inesperado: Muitas tentativas de entrada sem sucesso. Tente de novo em 1.500 s.');
    expect(StoreI18n.message({'key': MessageKeys.errorAccessDenied, 'args': {'reason': null}}), 'Acesso negado: ');
  });

  testWidgets('a status banner draws the error tokens and the translated OK', (tester) async {
    await StoreI18n.init('pt-BR');
    await tester.pumpWidget(MaterialApp(
      home: Scaffold(body: StatusBanner(message: 'x', onDismiss: () {})),
    ));
    expect(find.text(StoreI18n.text(MessageKeys.alertOk)), findsOneWidget);
    final text = tester.widget<Text>(find.text('x'));
    expect(text.style?.color, StoreTokens.errorText);
  });
}
