import 'package:flutter/services.dart';
import 'package:flutter_commons/flutter_commons.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

// The dialogs' frame: the buttons answer, and closing it any other way (Escape, a tap on the barrier, Back) is its
// dismissal, which the confirmation sends as no and the alert as closed.
void main() {
  late int dismissed;
  late int pressed;

  Widget app() => MaterialApp(
    home: Scaffold(
      body: Stack(
        children: [
          const Positioned.fill(child: Text('content')),
          Positioned.fill(
            child: DialogFrame(
              accent: StoreTokens.success,
              accentBackground: StoreTokens.successBackground,
              icon: Icons.check_circle_outline,
              title: 'The title',
              message: 'The message',
              onDismiss: () => dismissed++,
              actions: [FilledButton(onPressed: () => pressed++, child: const Text('OK'))],
            ),
          ),
        ],
      ),
    ),
  );

  setUp(() {
    dismissed = 0;
    pressed = 0;
  });

  testWidgets('shows the title, the message and the buttons; a button answers', (tester) async {
    await tester.pumpWidget(app());
    expect(find.text('The title'), findsOneWidget);
    expect(find.text('The message'), findsOneWidget);
    await tester.tap(find.text('OK'));
    expect(pressed, 1);
    expect(dismissed, 0);
  });

  testWidgets('a tap on the card is not a dismissal', (tester) async {
    await tester.pumpWidget(app());
    await tester.tap(find.text('The message'));
    expect(dismissed, 0);
  });

  testWidgets('Escape dismisses it', (tester) async {
    await tester.pumpWidget(app());
    await tester.pump();
    await tester.sendKeyEvent(LogicalKeyboardKey.escape);
    expect(dismissed, 1);
  });

  testWidgets('a tap on the barrier dismisses it', (tester) async {
    await tester.pumpWidget(app());
    await tester.tapAt(const Offset(4, 4));
    expect(dismissed, 1);
  });

  testWidgets('Back dismisses it and leaves the page where it is', (tester) async {
    await tester.pumpWidget(app());
    await tester.binding.handlePopRoute();
    await tester.pump();
    expect(dismissed, 1);
    expect(find.text('content'), findsOneWidget);
  });
}
