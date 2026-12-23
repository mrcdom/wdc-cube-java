const String browserVid = '7b32e816a191';
const String browserVsid = '$browserVid:0';

/// The browser view's codes: the page's start (form `p.path`).
const int browserStart = -1;

/// The browser view's codes: the history changed, Back or Forward (form
/// `p.path`).
const int browserHistoryChanged = -2;

/// The browser view's codes: the alert's OK.
const int browserAlertOk = 1;

/// The browser view's codes: the keep-alive.
const int browserKeepAlive = 2;

/// Keepalive interval to prevent "Idle Timeout" errors (15 seconds).
const Duration keepAliveInterval = Duration(seconds: 15);

/// How long a message that follows a step of the user's and says more is
/// coming (`uri` with `"pending": true`) is held, with the messages after it,
/// waiting for the one that says the loads are all answered
/// (conformance/README.md).
const Duration pendingHold = Duration(milliseconds: 1000);

/// Close code: the host does not accept the session id, or the handshake's
/// key: forget the id and reload.
const int closeReloadRequired = 4001;

/// Close code: the handshake did not carry a protocol version the host speaks.
const int closeUnsupportedProtocol = 4002;

/// Close code: the host is full; the client connects again later, as after
/// any drop.
const int closeHostFull = 4003;

/// Close code: another tab, window or app instance took the session over; this
/// one stops, and does not reconnect, which would take it back.
const int closeSessionReplaced = 4004;

/// Close code: the host could not make the session; the client connects again
/// later, with the same id, as after any drop.
const int closeSessionNotMade = 1011;

/// What the user is told when the host does not speak this client's version,
/// unless the application gives it in the user's language.
const String outdatedMessage =
    'This page is out of date. Reload it to continue.';

/// What the user is told when another connection took this page's session
/// over, unless the application gives it in the user's language.
const String takenOverMessage =
    'This page was opened in another tab or window. Reload it to continue here.';

/// What the user is told when the client cannot make the key pair of the
/// connection, unless the application gives it in the user's language.
const String insecureMessage =
    'This page needs a secure connection (HTTPS) to work.';
