/**
 * A form value that goes out ciphered with the connection key (a password): kept as typed until its request is sent,
 * and ciphered then, with the key of the connection it goes on. Ciphered when typed, a value queued while the
 * connection was down would carry the old connection's key, which the next handshake replaces: unreadable.
 */
export class SecretValue {
  constructor(readonly text: string) {}

  /** Never written as it is: a secret that reaches JSON.stringify without being ciphered is a bug. */
  toJSON(): never {
    throw new Error("A secret form value must be ciphered before it goes out")
  }

  toString() {
    return "SecretValue(***)"
  }
}
