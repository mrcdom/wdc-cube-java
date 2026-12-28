import 'dart:ui' show PlatformDispatcher;

import 'generated/messages.dart' as messages;

/// The language the views show: one of the catalog's, picked from the platform locale at startup.
abstract final class StoreI18n {
  /// The current catalog language (`en-US`, `pt-BR`), the platform's until [init] or a test sets it.
  static String language = _platformLanguage();

  /// Picks the language from [tag], or from the platform locale when [tag] is absent, and loads its texts: until
  /// they come, its keys show in the default language.
  static Future<void> init([String? tag]) async {
    language = messages.languageOf(tag ?? PlatformDispatcher.instance.locale.toLanguageTag());
    await messages.loadLanguage(language);
  }

  /// The text of [key] in the current language, each placeholder replaced by its argument, formatted by its type.
  static String text(String key, [Map<String, Object?>? args]) => messages.text(language, key, args);

  /// The text of a presenter message as it travels (`{"key", "args"}`), in the current language.
  static String message(Object? message) => messages.translate(language, message);

  /// The message of an error a screen shows (`{"code", "message"}` on the wire), in the language; empty when there is none.
  static String error(Object? error) => error is Map ? message(error['message']) : '';

  static String _platformLanguage() => messages.languageOf(PlatformDispatcher.instance.locale.toLanguageTag());
}
