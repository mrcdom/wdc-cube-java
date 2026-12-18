const String browserVid = '7b32e816a191';
const String browserVsid = '$browserVid:0';

/// Keepalive interval to prevent "Idle Timeout" errors (15 seconds).
const Duration keepAliveInterval = Duration(seconds: 15);

/// How long a navigation's message that says loads are still pending (`uri`
/// with `"pending": true`) is held, with the messages after it, waiting for
/// the one that says they are all answered (docs/bridge-skeleton-protocol.md
/// §9.3).
const Duration pendingHold = Duration(milliseconds: 1000);

/// Close code: invalid/forged `appId`, or a handshake with an invalid key.
const int closeReloadRequired = 4001;

/// Close code: the handshake did not carry a protocol version the host speaks.
const int closeUnsupportedProtocol = 4002;

/// Close code: another tab, window or app instance took the session over; this
/// one stops, and does not reconnect, which would take it back.
const int closeSessionReplaced = 4004;
